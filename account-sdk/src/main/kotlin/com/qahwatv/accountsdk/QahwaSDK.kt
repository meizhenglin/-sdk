package com.qahwatv.accountsdk

import android.content.Context
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.CancellableContinuation
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** 内部便捷：在模块 scope 里启动协程。 */
private fun CoroutineScope.launchCompat(block: suspend () -> Unit) = launch { block() }

/**
 * Qahwa SDK 门面 —— 对齐 Web 安全版（QahwaSDK）的 API 形态。
 *
 * 设计原则（与 Web 版一致）：
 * - 对外只暴露简单结构：登录返回 {userId, token}，第三方拿 token 去自己后端校验；
 * - 第三方只传 appId/appKey，内部实现（端点/广告位/签名规则）不暴露；
 * - 不做签名（按当前决策保留可配置直连）；
 * - 默认自带登录 UI 与悬浮菜单，宿主可通过 [QahwaOptions.uiProvider] 替换。
 *
 * 用法：
 *   QahwaSDK.init(context, QahwaOptions(appId="...", appKey="..."))
 *   val user = QahwaSDK.login()          // 弹登录 UI
 *   val user = QahwaSDK.guestLogin()     // 游客
 *   QahwaSDK.isLoggedIn()
 *   QahwaSDK.getUserInfo()               // {userId, token}
 *   QahwaSDK.logout()
 */
object QahwaSDK {
    @Volatile
    private var options: QahwaOptions? = null
    private var client: AccountClient? = null
    private var payment: PaymentManager? = null
    private var ads: AdManager? = null
    private var ui: QahwaUiProvider? = null
    private var appContext: Context? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var initDeferred: CompletableDeferred<Unit>? = null

    /** 初始化（唯一入口），对齐 Web 版 QahwaSDK.init。 */
    @JvmStatic
    fun init(context: Context, options: QahwaOptions) {
        this.options = options
        this.appContext = context.applicationContext
        (context.applicationContext as? android.app.Application)?.let { ActivityLifecycle.install(it) }

        val config = SdkConfig.Builder(options.apiBaseUrl)
            .storageNamespace(options.storageNamespace)
            .language(options.language)
            .clientIdentity(
                ClientIdentity(
                    platformId = "2",
                    platformAppId = options.platformAppId.toString(),
                    channel = "sdk",
                    version = "1.0.9",
                    osName = "Android",
                ),
            )
            .enableLogging(options.enableLogging)
            .build()

        val store = options.store ?: DefaultTokenStore(context, options.storageNamespace)
        val c = AccountClient.create(context, config, store, options.transport)
        client = c

        // 把内部账号事件转成对外回调。
        c.events.onEach { event ->
            when (event.type) {
                SdkEvent.USER_CHANGED -> {
                    val result = c.getLoginResult()
                    if (result != null) options.callbacks?.onLogin(result)
                    else options.callbacks?.onLogout()
                }
                SdkEvent.SESSION_EXPIRED -> {
                    options.callbacks?.onError(
                        QahwaError(QahwaError.TOKEN_EXPIRED, event.message ?: "Session expired")
                    )
                }
            }
        }.launchIn(scope)

        payment = PaymentManager(c, config, scope, options.callbacks)
        ads = AdManager(context, config, options, scope, options.callbacks)
        ui = options.uiProvider ?: DefaultQahwaUi(options)

        // 悬浮菜单（默认自带，可关闭）。
        if (options.showMenu) {
            FloatingMenu.install(context.applicationContext, ui!!)
        }

        val initDone = CompletableDeferred<Unit>()
        initDeferred = initDone
        scope.launchCompat {
            try {
                c.initialize()
                initDone.complete(Unit)
            } catch (e: Exception) {
                initDone.completeExceptionally(e)
            }
        }
    }

    /** 门面方法调用前等待初始化完成。 */
    private suspend fun awaitInit() {
        initDeferred?.await()
            ?: throw IllegalStateException("QahwaSDK.init() first")
    }

    // ==================== 登录 ====================

    /** 打开登录界面（默认自带 UI），对齐 Web 版 login()。 */
    @JvmStatic
    suspend fun login(): LoginResult = suspendCancellableCoroutine { cont ->
        scope.launchCompat {
            try { awaitInit() } catch (e: Exception) {
                if (cont.isActive) cont.resumeWithException(e)
                return@launchCompat
            }
            showLoginUi(cont)
        }
    }

    private fun showLoginUi(cont: CancellableContinuation<LoginResult>) {
        val ctx = ActivityLifecycle.currentActivity() ?: requireContext()
        val u = requireUi()
        u.showLogin(ctx) { result ->
            if (!cont.isActive) return@showLogin
            if (result != null) cont.resume(result)
            else cont.resumeWithException(IllegalStateException("Login cancelled"))
        }
    }

    /** 游客快速登录，对齐 Web 版 guestLogin()。 */
    @JvmStatic
    suspend fun guestLogin(): LoginResult = toLoginResult { requireClient().ensureGuestSession() }

    /** 邮箱密码登录（静默），对齐 Web 版 loginWithEmail()。 */
    @JvmStatic
    suspend fun loginWithEmail(email: String, password: String): LoginResult =
        toLoginResult { requireClient().signInWithEmail(email, password) }

    /** Google 登录：用宿主提供的 idToken 换登录态。 */
    @JvmStatic
    suspend fun loginWithGoogle(googleUser: GoogleCredential): LoginResult =
        toLoginResult {
            requireClient().signInWithCredential(
                "google",
                mapOf(
                    "idToken" to googleUser.idToken,
                    "email" to (googleUser.email ?: ""),
                    "displayName" to (googleUser.name ?: ""),
                    "avatar" to (googleUser.picture ?: ""),
                ),
            )
        }

    /** TikTok/Douyin 登录：用宿主提供的凭证换登录态。 */
    @JvmStatic
    suspend fun loginWithTikTok(tiktokUser: TikTokCredential): LoginResult =
        toLoginResult {
            requireClient().signInWithCredential(
                "tiktok",
                mapOf(
                    "openId" to tiktokUser.openId,
                    "accessToken" to (tiktokUser.accessToken ?: ""),
                    "nickname" to (tiktokUser.nickname ?: ""),
                    "avatar" to (tiktokUser.avatar ?: ""),
                ),
            )
        }

    // ==================== 用户 ====================

    @JvmStatic
    fun getUserInfo(): LoginResult? = client?.getLoginResult()

    @JvmStatic
    fun isLoggedIn(): Boolean {
        val c = client ?: return false
        return c.getCurrentUser() != null && c.getToken() != null &&
            c.getCurrentUser()?.isTourist != true
    }

    @JvmStatic
    suspend fun refreshUser(): LoginResult = toLoginResult { requireClient().refreshUser() }

    @JvmStatic
    fun logout() {
        val c = client ?: return
        scope.launchCompat {
            try { awaitInit() } catch (_: Exception) { return@launchCompat }
            c.logout()
        }
    }

    @JvmStatic
    suspend fun deleteAccount() { awaitInit(); requireClient().deleteAccount() }

    // ==================== 菜单 ====================

    @JvmStatic
    fun showMenu() {
        val ctx = ActivityLifecycle.currentActivity() ?: requireContext()
        requireUi().showMenu(ctx)
    }

    @JvmStatic
    fun hideMenu() = requireUi().hideMenu()

    // ==================== 支付 ====================

    @JvmStatic
    suspend fun getRechargeProducts(): List<ProductInfo> {
        awaitInit()
        return requirePayment().getProducts()
    }

    @JvmStatic
    suspend fun showRechargeList(): OrderResult = suspendCancellableCoroutine { cont ->
        val ctx = ActivityLifecycle.currentActivity() ?: requireContext()
        val p = requirePayment()
        scope.launchCompat {
            try {
                awaitInit()
                val products = p.getProducts()
                requireUi().showRechargeProducts(
                    ctx,
                    products,
                    onSelect = { product ->
                        scope.launchCompat {
                            try {
                                if (cont.isActive) cont.resume(p.recharge(product))
                            } catch (e: Exception) {
                                if (cont.isActive) cont.resumeWithException(e)
                            }
                        }
                    },
                    onCancel = {
                        if (cont.isActive) cont.resumeWithException(IllegalStateException("Payment cancelled"))
                    },
                )
            } catch (e: Exception) {
                if (cont.isActive) cont.resumeWithException(e)
            }
        }
    }

    /** 充值，对齐 Web 版 recharge(options)。 */
    @JvmStatic
    suspend fun recharge(
        productId: String,
        amount: Double,
        productDesc: String,
        extend: String? = null,
    ): OrderResult {
        awaitInit()
        return requirePayment().recharge(
            ProductInfo(productId, productDesc, amount, productDesc), extend
        )
    }

    // ==================== 广告 ====================

    /** 插屏广告，对齐 Web 版 showAd()。 */
    @JvmStatic
    suspend fun showAd(extend: String? = null): AdResult {
        awaitInit()
        return requireAds().showInterstitial(extend)
    }

    /** 激励广告，看完发放奖励。 */
    @JvmStatic
    suspend fun showRewardedAd(extend: String? = null): AdResult {
        awaitInit()
        return requireAds().showRewarded(extend)
    }

    @JvmStatic
    fun isRewardedAdReady(): Boolean = ads?.isRewardedReady() ?: false

    // ==================== 内部 ====================

    private suspend fun toLoginResult(action: suspend () -> Any): LoginResult {
        awaitInit()
        action()
        return requireClient().getLoginResult()
            ?: throw IllegalStateException("Login succeeded but no token")
    }

    /** 供 SDK 自带 UI 读取配置（模块内部）。 */
    @JvmStatic
    fun currentOptions(): QahwaOptions? = options

    /** 供 SDK 自带 UI 读取 Context（模块内部）。 */
    @JvmStatic
    fun currentContext(): Context? = appContext

    private fun requireContext(): Context = appContext ?: throw IllegalStateException("QahwaSDK.init() first")
    private fun requireClient(): AccountClient = client ?: throw IllegalStateException("QahwaSDK.init() first")
    private fun requirePayment(): PaymentManager = payment ?: throw IllegalStateException("QahwaSDK.init() first")
    private fun requireAds(): AdManager = ads ?: throw IllegalStateException("QahwaSDK.init() first")
    private fun requireUi(): QahwaUiProvider = ui ?: throw IllegalStateException("QahwaSDK.init() first")
}
