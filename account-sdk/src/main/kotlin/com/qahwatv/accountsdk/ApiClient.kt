package com.qahwatv.accountsdk

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** 网络传输抽象，便于测试/替换。 */
interface ApiTransport {
    suspend fun request(
        path: String,
        data: Map<String, String>? = null,
        method: String = "POST",
        form: Boolean = false,
    ): ApiReply

    var onSessionExpired: (suspend (Int?) -> Unit)?
    var language: String?
}

/** 基于 OkHttp 的实现。 */
class OkHttpTransport(
    private val config: SdkConfig,
    private val store: TokenStore,
) : ApiTransport {
    private val json = Json { ignoreUnknownKeys = true }
    private val mediaJson = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(config.connectTimeoutMs, TimeUnit.MILLISECONDS)
        .readTimeout(config.readTimeoutMs, TimeUnit.MILLISECONDS)
        .build()

    override var onSessionExpired: (suspend (Int?) -> Unit)? = null
    override var language: String? = null

    override suspend fun request(
        path: String,
        data: Map<String, String>?,
        method: String,
        form: Boolean,
    ): ApiReply = withContext(Dispatchers.IO) {
        try {
            val url = config.apiBaseUrl.trimEnd('/') + path
            val body = when {
                method.equals("GET", true) -> null
                form -> FormBody.Builder().apply {
                    data?.forEach { (k, v) -> add(k, v) }
                }.build()
                else -> {
                    val jsonBody = buildJson(data ?: emptyMap())
                    jsonBody.toRequestBody(mediaJson)
                }
            }

            val builder = Request.Builder().url(url)
            val token = store.readToken()
            if (!token.isNullOrEmpty()) builder.header(config.headers.token, token)

            config.clientIdentity.buildValue(language ?: config.language)?.let {
                builder.header(config.headers.clientId, it)
            }
            store.readString("client_params")?.takeIf { it.isNotEmpty() }?.let {
                builder.header(config.headers.clientParams, it)
                builder.header("clientparams", it)
            }

            builder.method(method, body)
            val response = client.newCall(builder.build()).execute()
            response.use { resp ->
                val raw = resp.body?.string().orEmpty()
                val status = resp.code
                if (raw.isBlank()) {
                    return@withContext if (status == 200) ApiReply.success(null)
                    else ApiReply.failure("HTTP $status", status)
                }
                parse(status, json.parseToJsonElement(raw) as? JsonObject)
            }
        } catch (e: Exception) {
            if (config.enableLogging) e.printStackTrace()
            ApiReply.failure(e.message ?: "Network error")
        }
    }

    private suspend fun parse(status: Int, obj: JsonObject?): ApiReply {
        if (obj == null) {
            return if (status == 200) ApiReply.success(null)
            else ApiReply.failure("HTTP $status", status)
        }
        val code = (obj["code"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
        val msg = (obj["msg"] as? JsonPrimitive)?.contentOrNull

        if (code == config.tokenExpiredCode) {
            onSessionExpired?.invoke(status)
            return ApiReply.expired(msg ?: "Token expired")
        }
        if (status == 200 && (code == null || code in config.successCodes)) {
            return ApiReply.success(obj["data"]?.jsonObject)
        }
        return ApiReply.failure(msg ?: "Request failed", code ?: status)
    }

    private fun buildJson(data: Map<String, String>): String {
        fun escape(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"")
        return data.entries.joinToString(",", "{", "}") { (k, v) ->
            "\"${escape(k)}\":\"${escape(v)}\""
        }
    }
}
