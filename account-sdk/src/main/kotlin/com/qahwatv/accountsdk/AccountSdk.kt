package com.qahwatv.accountsdk

import android.content.Context
import kotlinx.coroutines.flow.SharedFlow

/**
 * 纯原生 Android 账号 SDK 的公开入口。
 *
 * 用法：
 *   AccountSdk.init(context, config)
 *   val user = AccountSdk.client().signInWithEmail("a@b.com", "123456")
 *   AccountSdk.client().events.collect { event -> ... }
 */
object AccountSdk {
    @Volatile
    private var instance: AccountClient? = null

    /**
     * 初始化。重复调用安全（已初始化时忽略新配置）。
     * @param customStore 可选：注入自己的 TokenStore；为空则使用默认加密存储。
     * @param customTransport 可选：注入自己的网络实现（测试/特殊网络栈）。
     */
    @JvmStatic
    @JvmOverloads
    fun init(
        context: Context,
        config: SdkConfig,
        customStore: TokenStore? = null,
        customTransport: ApiTransport? = null,
    ): AccountClient {
        instance?.let { return it }
        synchronized(this) {
            instance?.let { return it }
            val store = customStore ?: DefaultTokenStore(context, config.storageNamespace)
            val client = AccountClient.create(context, config, store, customTransport)
            instance = client
            return client
        }
    }

    /** 已初始化时返回实例；未初始化抛异常。 */
    @JvmStatic
    fun client(): AccountClient =
        instance ?: throw IllegalStateException("AccountSdk.init() must be called first")

    @JvmStatic
    fun isInitialized(): Boolean = instance != null

    /** 事件流（登录/登出/会话过期）。 */
    @JvmStatic
    fun events(): SharedFlow<SdkEvent> = client().events
}
