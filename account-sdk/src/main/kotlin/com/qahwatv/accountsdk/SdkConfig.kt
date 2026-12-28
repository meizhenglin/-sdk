package com.qahwatv.accountsdk

/**
 * SDK 全量配置。所有协议点都可注入——后端未定也能接入。
 * 默认值对齐现有短剧后端，仅作参考。
 */
data class SdkConfig(
    /** 必填：后端网关地址，例如 https://tvapi.qahwatv.com/ */
    val apiBaseUrl: String,
    val endpoints: Endpoints = Endpoints(),
    val passportTypes: PassportTypes = PassportTypes(),
    val userFields: UserFields = UserFields(),
    val headers: Headers = Headers(),
    val clientIdentity: ClientIdentity = ClientIdentity(),
    /** 本地存储 key 前缀，用于多宿主隔离 */
    val storageNamespace: String = "account_sdk",
    val language: String = "en-US",
    val successCodes: List<Int> = listOf(0, 200),
    val tokenExpiredCode: Int = 23,
    val connectTimeoutMs: Long = 30_000,
    val readTimeoutMs: Long = 30_000,
    val enableLogging: Boolean = false,
) {
    init {
        require(apiBaseUrl.isNotBlank()) { "apiBaseUrl is required" }
    }

    companion object {
        @JvmStatic
        fun builder(apiBaseUrl: String) = Builder(apiBaseUrl)
    }

    class Builder(private val apiBaseUrl: String) {
        private var endpoints = Endpoints()
        private var passportTypes = PassportTypes()
        private var userFields = UserFields()
        private var headers = Headers()
        private var clientIdentity = ClientIdentity()
        private var storageNamespace = "account_sdk"
        private var language = "en-US"
        private var successCodes = listOf(0, 200)
        private var tokenExpiredCode = 23
        private var connectTimeoutMs = 30_000L
        private var readTimeoutMs = 30_000L
        private var enableLogging = false

        fun endpoints(v: Endpoints) = apply { endpoints = v }
        fun passportTypes(v: PassportTypes) = apply { passportTypes = v }
        fun userFields(v: UserFields) = apply { userFields = v }
        fun headers(v: Headers) = apply { headers = v }
        fun clientIdentity(v: ClientIdentity) = apply { clientIdentity = v }
        fun storageNamespace(v: String) = apply { storageNamespace = v }
        fun language(v: String) = apply { language = v }
        fun successCodes(v: List<Int>) = apply { successCodes = v }
        fun tokenExpiredCode(v: Int) = apply { tokenExpiredCode = v }
        fun timeouts(connectMs: Long, readMs: Long) = apply {
            connectTimeoutMs = connectMs
            readTimeoutMs = readMs
        }
        fun enableLogging(v: Boolean) = apply { enableLogging = v }

        fun build() = SdkConfig(
            apiBaseUrl = apiBaseUrl,
            endpoints = endpoints,
            passportTypes = passportTypes,
            userFields = userFields,
            headers = headers,
            clientIdentity = clientIdentity,
            storageNamespace = storageNamespace,
            language = language,
            successCodes = successCodes,
            tokenExpiredCode = tokenExpiredCode,
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs,
            enableLogging = enableLogging,
        )
    }
}

data class Endpoints(
    val authorize: String = "/api/user/userAuthorization",
    val sendCode: String = "/api/user/sendCode",
    val verifyCode: String = "/api/user/verifyCode",
    val register: String = "/api/user/mailRegister",
    val userCenter: String = "/api/user/userPersonalCenter",
    val userSettings: String = "/api/user/settings",
    val cancelAccount: String = "/api/user/cancelAccount",
)

/** passportType 取值映射。 */
data class PassportTypes(
    val guest: Int = 0,
    val email: Int = 1,
    val wechat: Int = 2,
    val douyin: Int = 3,
    val facebook: Int = 4,
    val google: Int = 5,
    val apple: Int = 6,
    val tiktok: Int = 7,
) {
    fun of(provider: String): Int? = when (provider.lowercase()) {
        "guest" -> guest
        "email" -> email
        "wechat", "weixin" -> wechat
        "douyin" -> douyin
        "facebook" -> facebook
        "google" -> google
        "apple" -> apple
        "tiktok" -> tiktok
        else -> null
    }
}

/** 用户 JSON 字段映射。不同后端字段名不同，全部可配。 */
data class UserFields(
    val idKeys: List<String> = listOf("userId", "id"),
    val nicknameKeys: List<String> = listOf("nickName", "nickname", "displayName"),
    val avatarKeys: List<String> = listOf("userAvatar", "avatar", "photoURL"),
    val emailKeys: List<String> = listOf("email"),
    val userNameKeys: List<String> = listOf("userName"),
    val tokenKeys: List<String> = listOf("token", "accessToken"),
    val isVipKeys: List<String> = listOf("isVip"),
    val vipEndTimeKeys: List<String> = listOf("vipEndTime", "membershipExpiryDate"),
    val passportTypeKeys: List<String> = listOf("passportType"),
    val isGuestKeys: List<String> = listOf("isGuest"),
    val vipValue: String = "1",
)

data class Headers(
    val token: String = "token",
    val clientId: String = "X-Client",
    val clientParams: String = "client_params",
)

/** X-Client 内容。全部为空时不发送该段。 */
data class ClientIdentity(
    val platformId: String? = null,
    val platformAppId: String? = null,
    val channel: String? = null,
    val version: String? = null,
    val build: String? = null,
    val osName: String? = null,
) {
    fun buildValue(language: String? = null): String? {
        val parts = mutableListOf<String>()
        fun add(key: String, value: String?) {
            if (!value.isNullOrEmpty()) parts.add("$key=$value")
        }
        add("platformId", platformId)
        add("platformAppId", platformAppId)
        add("version", version)
        if (!osName.isNullOrEmpty()) parts.add("osName=$osName")
        if (!language.isNullOrEmpty()) parts.add("x-lang=$language")
        add("channel", channel)
        add("build", build)
        return parts.joinToString(";").ifEmpty { null }
    }
}
