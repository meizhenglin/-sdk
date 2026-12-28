package com.qahwatv.accountsdk

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** SDK 默认 UI 实现：登录页、悬浮菜单、充值列表、用户中心、支付页。宿主可替换。 */
class DefaultQahwaUi(private val options: QahwaOptions) : QahwaUiProvider {
    private val tag = "QahwaSDK"

    /** 解析可用的 Activity：优先直接用传入的 Activity，其次取当前前台 Activity。 */
    private fun resolveActivity(context: Context): Activity? {
        val direct = context as? Activity
        if (direct != null && !direct.isFinishing && !direct.isDestroyed) return direct
        val live = ActivityLifecycle.currentActivity()
        if (live != null && !live.isFinishing && !live.isDestroyed) return live
        return null
    }

    private fun notifyNoActivity(action: String) {
        val msg = "$action skipped: no foreground Activity"
        Log.w(tag, msg)
        options.callbacks?.onError(QahwaError(QahwaError.API_ERROR, msg))
    }

    override fun showLogin(context: Context, onResult: (LoginResult?) -> Unit) {
        QahwaLoginBus.setCallback(onResult)
        val activity = resolveActivity(context)
        val appCtx = context.applicationContext ?: context
        val intent = if (activity != null) {
            Intent(activity, QahwaLoginActivity::class.java)
        } else {
            // 没有前台 Activity 时仍可借助 NEW_TASK 拉起登录页，避免调用方永久挂起。
            Intent(appCtx, QahwaLoginActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            (activity ?: appCtx).startActivity(intent)
        } catch (e: Exception) {
            Log.w(tag, "showLogin failed: ${e.message}")
            // 回传 null 让门面 login() 的挂起协程正常结束，而不是一直等待。
            QahwaLoginBus.cancel()
        }
    }

    override fun showMenu(context: Context) {
        val activity = resolveActivity(context)
        if (activity == null) {
            notifyNoActivity("showMenu")
            return
        }
        showUserCenter(activity)
    }

    override fun hideMenu() {
        FloatingMenu.hide()
    }

    override fun showRechargeProducts(
        context: Context,
        products: List<ProductInfo>,
        onSelect: (ProductInfo) -> Unit,
        onCancel: () -> Unit,
    ) {
        val activity = resolveActivity(context)
        if (activity == null) {
            // 没有前台 Activity 也要回调取消，避免 showRechargeList() 的挂起协程永远等待。
            notifyNoActivity("showRechargeProducts")
            onCancel()
            return
        }
        val dp = { v: Int -> (v * activity.resources.displayMetrics.density).toInt() }
        val dialog = Dialog(activity)
        val scroll = ScrollView(activity)
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#1C1A26"))
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        box.addView(TextView(activity).apply {
            text = "Choose Package"
            textSize = 18f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(16))
        })
        products.forEach { p ->
            box.addView(Button(activity).apply {
                text = "${p.name}  $${p.price}"
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.parseColor("#2A2340"))
                setOnClickListener { dialog.dismiss(); onSelect(p) }
            })
            box.addView(space(dp(8)))
        }
        box.addView(Button(activity).apply {
            text = "Cancel"
            setTextColor(Color.GRAY)
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { dialog.dismiss(); onCancel() }
        })
        scroll.addView(box)
        dialog.setContentView(scroll)
        dialog.show()
    }

    override fun showUserCenter(context: Context) {
        val activity = resolveActivity(context)
        if (activity == null) {
            notifyNoActivity("showUserCenter")
            return
        }
        val dp = { v: Int -> (v * activity.resources.displayMetrics.density).toInt() }
        val dialog = Dialog(activity)
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#1C1A26"))
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        val user = QahwaSDK.getUserInfo()
        box.addView(TextView(activity).apply {
            text = "User Center"
            textSize = 18f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(12))
        })
        box.addView(TextView(activity).apply {
            text = "User ID: ${user?.userId ?: "-"}"
            textSize = 13f
            setTextColor(Color.parseColor("#B08CFF"))
        })
        box.addView(TextView(activity).apply {
            text = "Logged in: ${QahwaSDK.isLoggedIn()}"
            textSize = 13f
            setTextColor(Color.GRAY)
        })
        box.addView(space(dp(16)))
        box.addView(Button(activity).apply {
            text = "Log out"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#7A2A2A"))
            setOnClickListener { QahwaSDK.logout(); dialog.dismiss() }
        })
        dialog.setContentView(box)
        dialog.show()
    }

    override fun showPayment(context: Context, payUrl: String, onDone: (Boolean) -> Unit) {
        val activity = resolveActivity(context)
        if (activity == null) {
            notifyNoActivity("showPayment")
            onDone(false)
            return
        }
        val dialog = Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val web = WebView(activity).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = WebViewClient()
            loadUrl(payUrl)
        }
        dialog.setContentView(web)
        dialog.setOnDismissListener { onDone(true) }
        dialog.show()
    }

    override fun showRewardedAd(context: Context, adUnitId: String, onReward: (Boolean) -> Unit) {
        // 广告由 AdManager 直接展示；此钩子保留给自定义 UI 场景。
        onReward(false)
    }

    private fun space(h: Int) = View(QahwaSDK.currentContext()).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h)
    }
}
