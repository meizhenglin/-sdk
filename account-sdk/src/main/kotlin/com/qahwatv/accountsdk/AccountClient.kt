package com.qahwatv.accountsdk

import android.content.Context
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID
import android.provider.Settings

/**
 * 纯 Kotlin 账号内核。无 Flutter / Firebase / 任何 UI 依赖。
 * 所有能力通过 suspend 方法调用，事件通过 [events] SharedFlow 广播。
 */
class AccountClient private constructor(
    private val context: Context,
    private val config: SdkConfig,
    private val store: TokenStore,
    transport: ApiTransport?,
    private val json: Json,
) {
    private val api: ApiTransport = transport ?: OkHttpTransport(config, store)

    private val _events = MutableSharedFlow<SdkEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<SdkEvent> = _events.asSharedFlow()

    @Volatile
    private var currentUser: SdkUser? = null

    private var initialized = false

    companion object {
        fun create(
            context: Context,
            config: SdkConfig,
            store: TokenStore,
            transport: ApiTransport? = null,
        ): AccountClient = AccountClient(
            context = context.applicationContext,
            config = config,
            store = store,
            transport = transport,
            json = Json { ignoreUnknownKeys = true },
        )
    }

    /** 初始化。必须先调用。 */
    suspend fun initialize() {
        if (initialized) return
        api.onSessionExpired = { status -> handleSessionExpired(status) }
        // 从本地恢复内存用户态（不发网络）。
        store.readUser()?.let { raw ->
            try {
                val obj = json.parseToJsonElement(raw) as? JsonObject
                if (obj != null) currentUser = SdkUser.fromJson(obj, config.userFields)
            } catch (_: Exception) {
            }
        }
        initialized = true
    }

    fun getCurrentUser(): SdkUser? = currentUser

    /** 当前 token（门面组装 {userId, token} 用）。 */
    fun getToken(): String? = store.readToken()

    /** 供支付模块复用的网络层（模块内部使用）。 */
    internal fun apiForPayment(): ApiTransport = api

    /** 组装对外契约 {userId, token}。 */
    fun getLoginResult(): LoginResult? {
        val user = currentUser ?: return null
        val token = store.readToken() ?: return null
        return LoginResult(user.id, token)
    }

    fun setLanguage(language: String) {
        api.language = language
    }

    // ==================== 会话 ====================

    /** 恢复本地会话；无 token 时按需游客登录。 */
    suspend fun restoreSession(autoGuest: Boolean = true): SdkUser? {
        checkInit()
        val token = store.readToken()
        if (!token.isNullOrEmpty()) {
            return try {
                refreshUser()
            } catch (e: Exception) {
                currentUser
            }
        }
        return if (autoGuest) ensureGuestSession() else null
    }

    /** 确保游客 token。已有 token 直接返回当前用户。 */
    suspend fun ensureGuestSession(): SdkUser {
        checkInit()
        val token = store.readToken()
        if (!token.isNullOrEmpty() && currentUser != null) return currentUser!!

        val deviceId = getOrCreateDeviceId()
        val reply = api.request(
            config.endpoints.authorize,
            mapOf(
                "passportType" to config.passportTypes.guest.toString(),
                "passportName" to deviceId,
            ),
        )
        return applyAuth(
            reply,
            fallback = buildJsonObject {
                put("userId", deviceId)
                put("isGuest", true)
                put("passportType", config.passportTypes.guest)
            },
        )
    }

    // ==================== 邮箱 ====================

    suspend fun signInWithEmail(email: String, password: String): SdkUser {
        checkInit()
        val reply = api.request(
            config.endpoints.authorize,
            mapOf(
                "passportType" to config.passportTypes.email.toString(),
                "email" to email.trim(),
                "passportPassword" to password,
            ),
        )
        return applyAuth(
            reply,
            fallback = buildJsonObject {
                put("email", email.trim())
                put("passportType", config.passportTypes.email)
            },
        )
    }

    suspend fun register(email: String, password: String, nickname: String? = null): SdkUser {
        checkInit()
        val reply = api.request(
            config.endpoints.register,
            mapOf("email" to email.trim(), "passportPassword" to password),
        )
        if (!reply.ok) throw SdkException(reply.error ?: "Registration failed", "register_failed")

        val data = reply.data
        val token = data?.pick(config.userFields.tokenKeys)
        if (!token.isNullOrEmpty()) {
            val obj = buildJsonObject {
                data.forEach { (k, v) -> put(k, v) }
                put("email", email.trim())
                put("passportType", config.passportTypes.email)
                nickname?.let { put("nickName", it) }
            }
            return saveUser(SdkUser.fromJson(obj, config.userFields), token)
        }
        return signInWithEmail(email, password)
    }

    suspend fun sendEmailCode(email: String, type: Int = 0) {
        checkInit()
        val reply = api.request(
            config.endpoints.sendCode,
            mapOf("email" to email, "type" to type.toString()),
            form = true,
        )
        if (!reply.ok) throw SdkException(reply.error ?: "Failed to send code", "send_code_failed")
    }

    suspend fun verifyEmailCode(email: String, code: String) {
        checkInit()
        val reply = api.request(
            config.endpoints.verifyCode,
            mapOf("email" to email, "code" to code),
            form = true,
        )
        if (!reply.ok) throw SdkException(reply.error ?: "Verification failed", "verify_code_failed")
    }

    // ==================== 第三方凭证 ====================

    /** provider: google/apple/facebook/tiktok/wechat/douyin。 */
    suspend fun signInWithCredential(provider: String, credential: Map<String, String>): SdkUser {
        checkInit()
        val p = provider.lowercase()
        val passport = config.passportTypes.of(p)
            ?: throw SdkException("Unsupported provider: $provider", "unsupported_provider")

        val data = mutableMapOf<String, String>("passportType" to passport.toString())
        fun req(key: String, alt: String? = null): String {
            val v = credential[key] ?: alt?.let { credential[it] }
            if (v.isNullOrEmpty()) throw SdkException("$key is required for $p", "missing_credential")
            return v
        }
        fun opt(key: String, alt: String? = null) {
            (credential[key] ?: alt?.let { credential[it] })?.takeIf { it.isNotEmpty() }?.let { data[key] = it }
        }

        when (p) {
            "google" -> {
                val idToken = req("idToken")
                // 与主工程一致：passportName 包装为 JSON。
                val wrapped = json.encodeToString(mapOf(
                    "idToken" to idToken, "code" to 0, "message" to "Sign in successful",
                ))
                data["passportName"] = wrapped
                data["idToken"] = idToken
                opt("accessToken")
                opt("email")
                (credential["displayName"] ?: credential["nickname"])?.let { data["nickName"] = it }
                credential["avatar"]?.let { data["userAvatar"] = it }
            }
            "apple" -> {
                val token = credential["identityToken"] ?: credential["idToken"]
                if (token.isNullOrEmpty()) throw SdkException("identityToken is required", "missing_credential")
                data["passportName"] = token
                data["idToken"] = token
                opt("authorizationCode")
                (credential["fullName"] ?: credential["displayName"])?.let { data["nickName"] = it }
            }
            "facebook" -> {
                val token = credential["accessToken"] ?: credential["passportName"]
                if (token.isNullOrEmpty()) throw SdkException("accessToken is required", "missing_credential")
                data["passportName"] = token
                data["accessToken"] = token
                opt("email")
                (credential["displayName"] ?: credential["nickname"])?.let { data["nickName"] = it }
                credential["avatar"]?.let { data["userAvatar"] = it }
            }
            "tiktok" -> {
                val code = credential["code"] ?: credential["passportName"]
                if (code.isNullOrEmpty()) throw SdkException("code is required", "missing_credential")
                data["passportName"] = code
                data["code"] = code
                opt("redirectUri"); opt("codeVerifier"); opt("invitedCode")
            }
            "wechat", "douyin" -> {
                data["code"] = req("code")
            }
        }

        val reply = api.request(config.endpoints.authorize, data)
        return applyAuth(reply, fallback = buildJsonObject {
            put("passportType", passport)
            credential["email"]?.let { put("email", it) }
        })
    }

    // ==================== 用户态 ====================

    /** 拉取最新用户资料。 */
    suspend fun refreshUser(): SdkUser {
        checkInit()
        val reply = api.request(config.endpoints.userCenter)
        if (!reply.ok || reply.data == null) {
            throw SdkException(reply.error ?: "Failed to refresh user", "refresh_failed")
        }
        val obj = reply.data!!
        val token = obj.pick(config.userFields.tokenKeys) ?: store.readToken().orEmpty()
        return saveUser(SdkUser.fromJson(obj, config.userFields), token)
    }

    /** 修改资料：nickname / avatar / language。 */
    suspend fun updateProfile(field: String, value: String): SdkUser {
        checkInit()
        val (setId, key) = when (field.lowercase()) {
            "nickname" -> 1 to "nickName"
            "avatar" -> 2 to "avatarUrl"
            "language" -> 3 to "language"
            else -> throw SdkException("Unsupported field: $field", "unsupported_field")
        }
        val reply = api.request(
            config.endpoints.userSettings,
            mapOf("setId" to setId.toString(), key to value),
        )
        if (!reply.ok) throw SdkException(reply.error ?: "Failed to update", "update_failed")
        if (field.lowercase() == "language") api.language = value
        return refreshUser()
    }

    suspend fun logout() {
        checkInit()
        store.clearAuth()
        currentUser = null
        _events.tryEmit(SdkEvent(SdkEvent.USER_CHANGED))
    }

    suspend fun deleteAccount() {
        checkInit()
        val reply = api.request(config.endpoints.cancelAccount)
        if (!reply.ok) throw SdkException(reply.error ?: "Failed to delete account", "delete_failed")
        store.clearAll()
        currentUser = null
        _events.tryEmit(SdkEvent(SdkEvent.USER_CHANGED))
    }

    // ==================== 内部 ====================

    private fun checkInit() {
        check(initialized) { "AccountClient.initialize() must be called first" }
    }

    private suspend fun applyAuth(reply: ApiReply, fallback: JsonObject): SdkUser {
        if (!reply.ok) throw SdkException(reply.error ?: "Auth failed", "auth_failed")
        val merged = buildJsonObject {
            fallback.forEach { (k, v) -> put(k, v) }
            reply.data?.forEach { (k, v) -> put(k, v) }
        }
        val token = merged.pick(config.userFields.tokenKeys)
        if (token.isNullOrEmpty()) {
            throw SdkException("Auth succeeded but token is missing", "missing_token")
        }
        return saveUser(SdkUser.fromJson(merged, config.userFields), token)
    }

    private fun saveUser(user: SdkUser, token: String): SdkUser {
        currentUser = user
        store.writeToken(token)
        store.writeUser(json.encodeToString(user.raw))
        _events.tryEmit(SdkEvent(SdkEvent.USER_CHANGED, user = user))
        return user
    }

    private suspend fun handleSessionExpired(status: Int?) {
        store.clearAuth()
        currentUser = null
        _events.emit(SdkEvent(SdkEvent.SESSION_EXPIRED, message = status?.let { "HTTP $it" }))
    }

    private fun getOrCreateDeviceId(): String {
        store.readDeviceId()?.let { if (it.isNotEmpty()) return it }
        val id = try {
            @Suppress("MissingPermission")
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
                .takeUnless { it.isNullOrEmpty() }
                ?: UUID.randomUUID().toString()
        } catch (e: Exception) {
            UUID.randomUUID().toString()
        }
        store.writeDeviceId(id)
        return id
    }

    private fun JsonObject.pick(keys: List<String>): String? =
        keys.firstNotNullOfOrNull { this[it]?.toString()?.trim('"')?.takeIf { v -> v.isNotEmpty() && v != "null" } }
}
