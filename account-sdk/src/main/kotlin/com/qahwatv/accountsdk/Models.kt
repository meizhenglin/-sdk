package com.qahwatv.accountsdk

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** 对外用户模型。 */
data class SdkUser(
    val id: String = "",
    val userName: String? = null,
    val email: String? = null,
    val displayName: String? = null,
    val nickname: String? = null,
    val avatar: String? = null,
    val isGuest: Boolean = false,
    val passportType: Int? = null,
    val isVip: Boolean = false,
    val vipExpireDate: String? = null,
    /** 后端原始字段（已剔除 token），供宿主读取扩展字段。 */
    val raw: Map<String, JsonElement> = emptyMap(),
) {
    val displayNickname: String get() = nickname ?: displayName ?: userName ?: ""
    val isTourist: Boolean get() = isGuest || passportType == 0

    companion object {
        internal fun fromJson(obj: JsonObject, fields: UserFields): SdkUser {
            fun pick(keys: List<String>): JsonElement? =
                keys.firstNotNullOfOrNull { obj[it]?.takeIf { e -> e !is JsonPrimitive || !e.isString || e.contentOrNull != null } }

            fun str(keys: List<String>): String? =
                (pick(keys) as? JsonPrimitive)?.contentOrNull

            fun bool(keys: List<String>): Boolean {
                val v = pick(keys) ?: return false
                return when (v) {
                    is JsonPrimitive -> when {
                        v.isString -> v.content.equals("true", true) || v.content == fields.vipValue
                        else -> v.contentOrNull == "1" || v.contentOrNull.equals("true", true)
                    }
                    else -> false
                }
            }

            val isVip = bool(fields.isVipKeys)
            val raw = obj.toMap().filterKeys { key ->
                fields.tokenKeys.none { it.equals(key, ignoreCase = true) }
            }

            return SdkUser(
                id = str(fields.idKeys) ?: "",
                userName = str(fields.userNameKeys),
                email = str(fields.emailKeys),
                displayName = str(fields.nicknameKeys),
                nickname = str(fields.nicknameKeys),
                avatar = str(fields.avatarKeys),
                isGuest = bool(fields.isGuestKeys),
                passportType = (pick(fields.passportTypeKeys) as? JsonPrimitive)
                    ?.contentOrNull?.toIntOrNull(),
                isVip = isVip,
                vipExpireDate = str(fields.vipEndTimeKeys),
                raw = raw,
            )
        }
    }
}

/** 统一结果封装。 */
data class SdkResult<T>(
    val ok: Boolean,
    val data: T? = null,
    val code: String? = null,
    val message: String? = null,
) {
    companion object {
        fun <T> success(data: T) = SdkResult(ok = true, data = data)
        fun <T> failure(message: String, code: String = "sdk_error") =
            SdkResult<T>(ok = false, message = message, code = code)
    }
}

/** SDK 内部异常。 */
class SdkException(message: String, val code: String = "sdk_error") : Exception(message)

/** SDK → 宿主的事件。 */
data class SdkEvent(
    val type: String,
    val user: SdkUser? = null,
    val message: String? = null,
) {
    companion object {
        const val SESSION_EXPIRED = "session_expired"
        const val USER_CHANGED = "user_changed"
    }
}

/** 网络层响包。 */
data class ApiReply(
    val ok: Boolean,
    val data: JsonObject? = null,
    val error: String? = null,
    val code: Int? = null,
    val expired: Boolean = false,
) {
    companion object {
        fun success(data: JsonObject?) = ApiReply(ok = true, data = data)
        fun failure(error: String, code: Int? = null) =
            ApiReply(ok = false, error = error, code = code)
        fun expired(error: String) = ApiReply(ok = false, error = error, expired = true)
    }
}
