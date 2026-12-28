package com.qahwatv.accountsdk

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** 广告模块 —— 对齐 Web 版 showAd（插屏）与激励奖励。 */
class AdManager internal constructor(
    private val context: Context,
    private val config: SdkConfig,
    private val options: QahwaOptions,
    private val scope: CoroutineScope,
    private val callbacks: QahwaCallbacks?,
) {
    private var rewardedAd: RewardedAd? = null
    private var interstitialAd: InterstitialAd? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val initLock = Any()
    private var initDeferred: CompletableDeferred<Boolean>? = null

    init {
        // 不在构造函数里同步初始化 AdMob：QahwaSDK.init 通常在 Application/Activity.onCreate 的
        // 主线程调用，同步初始化会绑定 GMS 服务、拖慢宿主首帧甚至触发启动超时。
        // 这里延后到首帧之后异步初始化；广告 SDK 失败不影响账号功能。
        mainHandler.postDelayed({ startInit() }, INIT_DELAY_MS)
    }

    /** 幂等：启动 AdMob 初始化，返回完成信号（true=成功，false=失败）。 */
    private fun startInit(): CompletableDeferred<Boolean> {
        synchronized(initLock) {
            initDeferred?.let { return it }
            val d = CompletableDeferred<Boolean>()
            initDeferred = d
            try {
                MobileAds.initialize(context) {
                    d.complete(true)
                    preloadRewarded()
                    preloadInterstitial()
                }
            } catch (e: Exception) {
                // 广告 SDK 初始化失败不应影响账号功能
                d.complete(false)
                initDeferred = null
            }
            return d
        }
    }

    /** 等待广告初始化完成；失败/超时返回 false（不阻塞过久）。 */
    private suspend fun ensureInitialized(): Boolean {
        val d = startInit()
        val ok = try {
            withTimeoutOrNull(INIT_TIMEOUT_MS) { d.await() } ?: false
        } catch (e: Exception) {
            false
        }
        if (!ok) synchronized(initLock) { if (initDeferred === d) initDeferred = null }
        return ok
    }

    fun isRewardedReady(): Boolean = rewardedAd != null

    /** 插屏广告：对齐 Web 版 showAd()。 */
    suspend fun showInterstitial(extend: String? = null): AdResult {
        val activity = currentActivity() ?: return AdResult(false)
        if (!ensureInitialized()) return AdResult(false)
        val ad = interstitialAd ?: loadInterstitial() ?: return AdResult(false)
        return suspendCancellableCoroutine { cont ->
            ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                override fun onAdDismissedFullScreenContent() {
                    interstitialAd = null
                    preloadInterstitial()
                    val r = AdResult(true)
                    callbacks?.onAdCompleted(r)
                    if (cont.isActive) cont.resume(r)
                }
                override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                    interstitialAd = null
                    if (cont.isActive) cont.resume(AdResult(false))
                }
            }
            ad.show(activity)
        }
    }

    /** 激励广告：看完发放奖励。 */
    suspend fun showRewarded(extend: String? = null): AdResult {
        val activity = currentActivity() ?: return AdResult(false)
        if (!ensureInitialized()) return AdResult(false)
        val ad = rewardedAd ?: loadRewarded() ?: return AdResult(false)
        return suspendCancellableCoroutine { cont ->
            var rewarded = false
            ad.setOnPaidEventListener(null)
            ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                override fun onAdDismissedFullScreenContent() {
                    rewardedAd = null
                    preloadRewarded()
                    val r = AdResult(true, if (rewarded) 1 else 0)
                    callbacks?.onAdCompleted(r)
                    if (cont.isActive) cont.resume(r)
                }
                override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                    rewardedAd = null
                    if (cont.isActive) cont.resume(AdResult(false))
                }
            }
            ad.show(activity) { rewardItem ->
                rewarded = true
                callbacks?.onAdCompleted(AdResult(true, rewardItem.amount))
            }
        }
    }

    private fun preloadRewarded() {
        try {
            val req = AdRequest.Builder().build()
            RewardedAd.load(context, options.rewardedAdUnitId, req,
                object : RewardedAdLoadCallback() {
                    override fun onAdLoaded(ad: RewardedAd) { rewardedAd = ad }
                    override fun onAdFailedToLoad(error: LoadAdError) { rewardedAd = null }
                })
        } catch (e: Exception) {
            rewardedAd = null
        }
    }

    private fun preloadInterstitial() {
        try {
            val req = AdRequest.Builder().build()
            InterstitialAd.load(context, options.interstitialAdUnitId, req,
                object : InterstitialAdLoadCallback() {
                    override fun onAdLoaded(ad: InterstitialAd) { interstitialAd = ad }
                    override fun onAdFailedToLoad(error: LoadAdError) { interstitialAd = null }
                })
        } catch (e: Exception) {
            interstitialAd = null
        }
    }

    private suspend fun loadRewarded(): RewardedAd? = suspendCancellableCoroutine { cont ->
        RewardedAd.load(context, options.rewardedAdUnitId, AdRequest.Builder().build(),
            object : RewardedAdLoadCallback() {
                override fun onAdLoaded(ad: RewardedAd) { if (cont.isActive) cont.resume(ad) }
                override fun onAdFailedToLoad(error: LoadAdError) { if (cont.isActive) cont.resume(null) }
            })
    }

    private suspend fun loadInterstitial(): InterstitialAd? = suspendCancellableCoroutine { cont ->
        InterstitialAd.load(context, options.interstitialAdUnitId, AdRequest.Builder().build(),
            object : InterstitialAdLoadCallback() {
                override fun onAdLoaded(ad: InterstitialAd) { if (cont.isActive) cont.resume(ad) }
                override fun onAdFailedToLoad(error: LoadAdError) { if (cont.isActive) cont.resume(null) }
            })
    }

    private fun currentActivity(): Activity? = ActivityLifecycle.currentActivity()

    private companion object {
        /** 延后初始化的延迟：让宿主首帧先绘制。 */
        const val INIT_DELAY_MS = 800L
        /** 等待 AdMob 初始化完成的超时，避免 GMS 异常时卡住调用方。 */
        const val INIT_TIMEOUT_MS = 4_000L
    }
}
