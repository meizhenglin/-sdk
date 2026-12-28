package com.qahwatv.accountsdk

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView

/**
 * 悬浮菜单：可拖拽贴边的圆形按钮，点击弹出用户中心。
 * 叠在当前 Activity 的 DecorView 上，无需 SYSTEM_ALERT_WINDOW 权限。
 */
internal object FloatingMenu {
    private var bubble: View? = null
    private var uiProvider: QahwaUiProvider? = null
    private val main = Handler(Looper.getMainLooper())

    fun install(context: Context, ui: QahwaUiProvider) {
        uiProvider = ui
        main.post { attachIfNeeded() }
    }

    fun hide() {
        bubble?.parent?.let { (it as? FrameLayout)?.removeView(bubble) }
        bubble = null
    }

    private fun attachIfNeeded() {
        val activity = ActivityLifecycle.currentActivity() ?: run {
            main.postDelayed({ attachIfNeeded() }, 500)
            return
        }
        if (bubble != null) return
        val dp = { v: Int -> (v * activity.resources.displayMetrics.density).toInt() }
        val decor = activity.window.decorView as? FrameLayout ?: return

        val btn = TextView(activity).apply {
            text = "☰"
            textSize = 20f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#8F4EFF"))
        }
        val params = FrameLayout.LayoutParams(dp(48), dp(48)).apply {
            gravity = Gravity.TOP or Gravity.END
            topMargin = dp(80)
            marginEnd = dp(16)
        }
        btn.layoutParams = params

        var downX = 0f; var downY = 0f
        var initX = 0f; var initY = 0f
        var moved = false
        btn.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY
                    initX = v.x; initY = v.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (kotlin.math.abs(dx) > 10 || kotlin.math.abs(dy) > 10) moved = true
                    v.x = initX + dx
                    v.y = initY + dy
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        val ctx = v.context
                        uiProvider?.showMenu(ctx)
                    } else {
                        // 贴边
                        val screenW = v.resources.displayMetrics.widthPixels
                        val targetX = if (v.x + v.width / 2 > screenW / 2) (screenW - v.width - dp(16)).toFloat()
                        else dp(16).toFloat()
                        v.animate().x(targetX).setDuration(200).start()
                    }
                    true
                }
                else -> false
            }
        }
        decor.addView(btn, params)
        bubble = btn
    }
}
