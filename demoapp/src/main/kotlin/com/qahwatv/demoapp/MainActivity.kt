package com.qahwatv.demoapp

import android.graphics.Color
import android.os.Bundle
import android.os.Looper
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.qahwatv.accountsdk.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** 宿主 Demo：验证新门面 QahwaSDK（对齐 Web 安全版形态）。 */
class MainActivity : AppCompatActivity() {
    private lateinit var userView: TextView
    private lateinit var logView: TextView
    private lateinit var emailEdit: EditText
    private lateinit var passEdit: EditText
    private val logs = StringBuilder()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Qahwa SDK · 门面演示"

        // 初始化：只传 appId/appKey（内部实现隐藏），保留真实后端直连。
        QahwaSDK.init(
            this,
            QahwaOptions(
                appId = "demo_app_id",
                appKey = "demo_app_key",
                apiBaseUrl = "https://tvapi.qahwatv.com/",
                showMenu = true,
                callbacks = object : QahwaCallbacks {
                    override fun onLogin(result: LoginResult) {
                        log("callback: onLogin → ${result.userId}")
                        runOnUiThread { renderUser(result.userId) }
                    }
                    override fun onLogout() { log("callback: onLogout"); runOnUiThread { renderUser(null) } }
                    override fun onError(error: QahwaError) { log("callback: onError → ${error.type}: ${error.message}") }
                    override fun onRechargeSuccess(order: OrderResult) { log("callback: rechargeSuccess → ${order.orderId}") }
                    override fun onAdCompleted(result: AdResult) { log("callback: adCompleted → ${result.success}") }
                },
            ),
        )

        setContentView(buildUi())
        log("QahwaSDK 已初始化（门面版）")
    }

    private fun buildUi(): ScrollView {
        val dp = { v: Int -> (v * resources.displayMetrics.density).toInt() }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#14141B"))
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        root.addView(TextView(this).apply {
            text = "Qahwa SDK · 门面演示"
            textSize = 20f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(12))
        })
        userView = TextView(this).apply {
            text = "当前用户：未登录"
            textSize = 15f
            setTextColor(Color.parseColor("#B08CFF"))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(Color.parseColor("#1C1A26"))
        }
        root.addView(userView)
        root.addView(space(dp(12)))

        emailEdit = EditText(this).apply {
            hint = "邮箱"; setText("demo@example.com")
            setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
        }
        passEdit = EditText(this).apply {
            hint = "密码"; setText("123456")
            setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
        }
        root.addView(emailEdit); root.addView(passEdit)

        root.addView(button("login() · 弹登录UI") { run(timeoutMs = 90_000L) { QahwaSDK.login() } })
        root.addView(button("guestLogin()") { run { QahwaSDK.guestLogin() } })
        root.addView(button("loginWithEmail()") {
            run { QahwaSDK.loginWithEmail(emailEdit.text.toString(), passEdit.text.toString()) }
        })
        root.addView(button("refreshUser()") { run { QahwaSDK.refreshUser() } })
        root.addView(button("getUserInfo()") {
            val u = QahwaSDK.getUserInfo()
            log("getUserInfo → ${u?.toMap() ?: "null"}")
        })
        root.addView(button("isLoggedIn()") { log("isLoggedIn → ${QahwaSDK.isLoggedIn()}") })
        root.addView(button("showMenu()") {
            try {
                QahwaSDK.showMenu()
                log("showMenu() 已调用")
            } catch (e: Exception) {
                log("✗ showMenu: ${e.message}")
            }
        })
        root.addView(button("logout()") { QahwaSDK.logout(); renderUser(null) })
        root.addView(button("清空日志") { clearLogs() })

        logView = TextView(this).apply {
            text = "日志：\n"
            textSize = 12f
            setTextColor(Color.parseColor("#8E88A0"))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(Color.parseColor("#1C1A26"))
        }
        root.addView(logView)
        return ScrollView(this).apply { addView(root) }
    }

    private fun button(label: String, action: () -> Unit): Button = Button(this).apply {
        text = label
        setTextColor(Color.WHITE)
        setBackgroundColor(Color.parseColor("#2A2340"))
        setOnClickListener { action() }
    }

    private fun space(h: Int) = android.view.View(this).apply {
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, h)
    }

    private fun renderUser(id: String?) { userView.text = "当前用户：${id ?: "未登录"}" }

    private fun log(msg: String) {
        // SDK 回调可能来自任意线程，统一回到主线程更新 UI。
        if (Looper.myLooper() != Looper.getMainLooper()) {
            runOnUiThread { log(msg) }
            return
        }
        logs.insert(0, "$msg\n")
        logView.text = "日志：\n$logs"
    }

    private fun clearLogs() { logs.clear(); logView.text = "日志：\n（已清空）" }

    /** 每个按钮独立协程执行，互不阻塞；超时后自动释放，避免按钮永久无反馈。 */
    private fun run(timeoutMs: Long = 20_000L, action: suspend () -> LoginResult) {
        lifecycleScope.launch {
            try {
                val r = withTimeoutOrNull(timeoutMs) { action() }
                if (r == null) {
                    log("✗ 超时（${timeoutMs / 1000}s）")
                    return@launch
                }
                log("✓ ${r.userId}  token=${r.token.take(16)}…")
                renderUser(r.userId)
            } catch (e: Exception) {
                log("✗ ${e.message}")
            }
        }
    }
}
