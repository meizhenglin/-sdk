package com.qahwatv.accountsdk

import android.content.Context

/**
 * 对齐 Web 安全版（QahwaSDK）的对外契约模型。
 * 对外只暴露简单结构：{userId, token}、订单、商品、广告结果。
 */

/** 登录结果 —— 对齐 Web 版 Promise 返回的 {userId, token}。 */
data class LoginResult(
    val userId: String,
    val token: String,
) {
    fun toMap(): Map<String, String> = mapOf("userId" to userId, "token" to token)
}

/** 商品信息。 */
data class ProductInfo(
    val goodsId: String,
    val name: String,
    val price: Double,
    val displayAmount: String,
    val bonusAmount: Int = 0,
)

/** 充值订单结果 —— 对齐 Web 版 OrderResult。 */
data class OrderResult(
    val orderId: String,
    val productId: String,
    val amount: Double,
    val status: String,
    val payUrl: String? = null,
) {
    fun toMap(): Map<String, Any?> = mapOf(
        "orderId" to orderId, "productId" to productId,
        "amount" to amount, "status" to status, "payUrl" to payUrl,
    )
}

/** 广告结果。 */
data class AdResult(val success: Boolean, val reward: Int = 0)

/** 错误类型 —— 对齐 Web 版 {type, message, code}。 */
data class QahwaError(
    val type: String,
    val message: String,
    val code: Int? = null,
) {
    companion object {
        const val TOKEN_EXPIRED = "token_expired"
        const val API_ERROR = "api_error"
        const val NETWORK_ERROR = "network_error"
    }
}

/** SDK 回调集合（对齐 Web 版 onLogin/onLogout/onError，并扩展支付/广告）。 */
interface QahwaCallbacks {
    fun onLogin(result: LoginResult) {}
    fun onLogout() {}
    fun onError(error: QahwaError) {}
    fun onRechargeSuccess(order: OrderResult) {}
    fun onAdCompleted(result: AdResult) {}
}

/** Google / TikTok 凭证 —— 由宿主 OAuth 流程提供，SDK 只做凭证交换。 */
data class GoogleCredential(
    val idToken: String,
    val email: String? = null,
    val name: String? = null,
    val picture: String? = null,
)

data class TikTokCredential(
    val openId: String,
    val accessToken: String? = null,
    val nickname: String? = null,
    val avatar: String? = null,
)

/** 宿主可替换的 UI 提供者。默认实现见 DefaultQahwaUi。 */
interface QahwaUiProvider {
    fun showLogin(context: Context, onResult: (LoginResult?) -> Unit)
    fun showMenu(context: Context)
    fun hideMenu()
    fun showRechargeProducts(
        context: Context,
        products: List<ProductInfo>,
        onSelect: (ProductInfo) -> Unit,
        onCancel: () -> Unit,
    )
    fun showUserCenter(context: Context)
    fun showPayment(context: Context, payUrl: String, onDone: (Boolean) -> Unit)
    fun showRewardedAd(context: Context, adUnitId: String, onReward: (Boolean) -> Unit)
}

/** 初始化选项。appId/appKey 由 Qahwa 分配；其余可配置（保留直连，不做签名）。 */
data class QahwaOptions(
    val appId: String,
    val appKey: String,
    val platformAppId: Int = 2002,
    val apiBaseUrl: String = "https://tvapi.qahwatv.com/",
    val language: String = "en-US",
    val showMenu: Boolean = true,
    val storageNamespace: String = "qahwa_sdk",
    val rewardedAdUnitId: String = "ca-app-pub-3738458657290827/6345591075",
    val interstitialAdUnitId: String = "ca-app-pub-3738458657290827/9060380177",
    val adTestMode: Boolean = false,
    val enableLogging: Boolean = false,
    val callbacks: QahwaCallbacks? = null,
    /** 宿主替换 UI；为空则使用 SDK 自带 UI。 */
    val uiProvider: QahwaUiProvider? = null,
    /** 宿主提供 Google/TikTok OAuth 凭证；为空则对应按钮提示"未集成"。 */
    val googleLoginHandler: ((Context, (GoogleCredential?) -> Unit) -> Unit)? = null,
    val tiktokLoginHandler: ((Context, (TikTokCredential?) -> Unit) -> Unit)? = null,
    /** 高级：注入网络层/存储层。 */
    val transport: ApiTransport? = null,
    val store: TokenStore? = null,
)
