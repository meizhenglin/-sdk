package com.qahwatv.accountsdk

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * 存储抽象。宿主可自行实现并注入，从而复用自己的账号/密钥存储。
 * 所有 key 均按 namespace 前缀隔离。
 */
interface TokenStore {
    fun readToken(): String?
    fun writeToken(token: String?)
    fun readUser(): String?
    fun writeUser(user: String?)
    fun readDeviceId(): String?
    fun writeDeviceId(id: String?)
    fun readString(key: String): String?
    fun writeString(key: String, value: String?)
    fun clearAuth()
    fun clearAll()
}

/** 默认实现：token 加密存储，其余明文 prefs。 */
class DefaultTokenStore(
    context: Context,
    private val namespace: String,
) : TokenStore {
    private val appContext = context.applicationContext

    private val masterKey = MasterKey.Builder(appContext)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val secure: SharedPreferences = try {
        EncryptedSharedPreferences.create(
            appContext,
            "${namespace}_secure",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (e: Exception) {
        // 某些设备/环境下 AndroidKeyStore 不可用，降级为普通 prefs，保证功能可用。
        appContext.getSharedPreferences("${namespace}_secure_fallback", Context.MODE_PRIVATE)
    }

    private val prefs: SharedPreferences =
        appContext.getSharedPreferences("${namespace}_prefs", Context.MODE_PRIVATE)

    private fun k(name: String) = "${namespace}_$name"

    override fun readToken(): String? = secure.getString(k("token"), null)
    override fun writeToken(token: String?) =
        secure.edit().apply { if (token.isNullOrEmpty()) remove(k("token")) else putString(k("token"), token) }.apply()

    override fun readUser(): String? = prefs.getString(k("user"), null)
    override fun writeUser(user: String?) =
        prefs.edit().apply { if (user == null) remove(k("user")) else putString(k("user"), user) }.apply()

    override fun readDeviceId(): String? = prefs.getString(k("device_id"), null)
    override fun writeDeviceId(id: String?) =
        prefs.edit().apply { if (id.isNullOrEmpty()) remove(k("device_id")) else putString(k("device_id"), id) }.apply()

    override fun readString(key: String): String? = prefs.getString(k(key), null)
    override fun writeString(key: String, value: String?) =
        prefs.edit().apply { if (value == null) remove(k(key)) else putString(k(key), value) }.apply()

    override fun clearAuth() {
        secure.edit().remove(k("token")).apply()
        prefs.edit().remove(k("user")).apply()
    }

    override fun clearAll() {
        clearAuth()
        prefs.edit().remove(k("device_id")).apply()
        prefs.all.keys.filter { it.startsWith("${namespace}_") }.forEach { prefs.edit().remove(it).apply() }
    }
}
