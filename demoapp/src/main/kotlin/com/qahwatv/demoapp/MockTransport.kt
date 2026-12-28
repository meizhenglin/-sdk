package com.qahwatv.demoapp

import com.qahwatv.accountsdk.ApiReply
import com.qahwatv.accountsdk.ApiTransport
import com.qahwatv.accountsdk.SdkConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** 演示用假后端：不发网络，验证 SDK 接入与账号流程。 */
class MockTransport(private val config: SdkConfig) : ApiTransport {
    override var onSessionExpired: (suspend (Int?) -> Unit)? = null
    override var language: String? = null

    private val json = Json { ignoreUnknownKeys = true }
    private val accounts = mutableMapOf<String, String>()
    private var token: String? = null
    private var serverUser: JsonObject? = null
    private var seq = 0

    override suspend fun request(
        path: String,
        data: Map<String, String>?,
        method: String,
        form: Boolean,
    ): ApiReply {
        kotlinx.coroutines.delay(250)
        return when (path) {
            config.endpoints.authorize -> authorize(data ?: emptyMap())
            config.endpoints.register -> register(data ?: emptyMap())
            config.endpoints.sendCode, config.endpoints.verifyCode -> ApiReply.success(null)
            config.endpoints.userCenter -> {
                if (token.isNullOrEmpty()) {
                    val r = ApiReply.expired("未登录")
                    onSessionExpired?.invoke(null)
                    r
                } else ApiReply.success(serverUser)
            }
            config.endpoints.userSettings -> {
                val setId = data?.get("setId")
                if (setId == "1" && data?.get("nickName") != null) {
                    serverUser = buildJsonObject {
                        serverUser?.forEach { (k, v) -> put(k, v) }
                        put("nickName", data["nickName"]!!)
                    }
                }
                ApiReply.success(serverUser)
            }
            config.endpoints.cancelAccount -> {
                accounts.clear(); serverUser = null; ApiReply.success(null)
            }
            else -> ApiReply.failure("Unknown path: $path")
        }
    }

    private suspend fun authorize(data: Map<String, String>): ApiReply {
        val type = data["passportType"]?.toIntOrNull()
        val user: JsonObject
        if (type == config.passportTypes.guest) {
            val id = data["passportName"] ?: "device"
            user = buildJsonObject {
                put("userId", id); put("isGuest", true); put("passportType", type)
            }
        } else if (type == config.passportTypes.email) {
            val email = data["email"] ?: ""
            val pw = data["passportPassword"] ?: ""
            if (accounts[email] != pw) return ApiReply.failure("邮箱或密码错误")
            user = buildJsonObject {
                put("userId", "u_${++seq}")
                put("email", email)
                put("nickName", email.substringBefore("@"))
                put("passportType", type)
            }
        } else {
            user = buildJsonObject {
                put("userId", "third_${++seq}")
                put("nickName", "Third-party User")
                put("isVip", 1)
                put("passportType", type ?: 0)
            }
        }
        token = "mock_${++seq}"
        serverUser = buildJsonObject {
            user.forEach { (k, v) -> put(k, v) }
            put("token", token!!)
        }
        return ApiReply.success(serverUser)
    }

    private fun register(data: Map<String, String>): ApiReply {
        val email = data["email"] ?: ""
        val pw = data["passportPassword"] ?: ""
        if (email.isEmpty() || pw.isEmpty()) return ApiReply.failure("邮箱或密码不能为空")
        if (accounts.containsKey(email)) return ApiReply.failure("该邮箱已注册")
        accounts[email] = pw
        return ApiReply.success(null)
    }
}
