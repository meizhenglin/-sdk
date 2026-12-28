package com.qahwatv.accountsdk

import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** SDK 自带登录页（对齐 Web 版登录弹窗：游客/邮箱/Google/TikTok）。 */
class QahwaLoginActivity : AppCompatActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    companion object {
        const val EXTRA_ALLOW_GUEST = "allow_guest"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Sign in"

        val dp = { v: Int -> (v * resources.displayMetrics.density).toInt() }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#1A1A2A"))
            setPadding(dp(28), dp(40), dp(28), dp(28))
        }

        val logo = TextView(this).apply {
            text = "Q"
            textSize = 40f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#8F4EFF"))
            layoutParams = LinearLayout.LayoutParams(dp(92), dp(92)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(48)
            }
        }
        root.addView(logo)

        val email = EditText(this).apply {
            hint = "Email"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }
        val pass = EditText(this).apply {
            hint = "Password"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }
        root.addView(email)
        root.addView(pass)
        root.addView(space(dp(12)))

        root.addView(primaryButton("Use E-Mail") {
            val e = email.text.toString().trim()
            val p = pass.text.toString()
            if (e.isEmpty() || p.isEmpty()) {
                Toast.makeText(this, "Email and password required", Toast.LENGTH_SHORT).show()
                return@primaryButton
            }
            doLogin { QahwaSDK.loginWithEmail(e, p) }
        })
        root.addView(space(dp(10)))

        val opts = QahwaSDK.currentOptions()
        if (opts?.googleLoginHandler != null) {
            root.addView(primaryButton("Continue with Google") {
                opts.googleLoginHandler?.invoke(this) { cred ->
                    if (cred != null) scope.launch {
                        finishWith { QahwaSDK.loginWithGoogle(cred) }
                    }
                }
            })
            root.addView(space(dp(10)))
        }
        if (opts?.tiktokLoginHandler != null) {
            root.addView(primaryButton("Continue with TikTok") {
                opts.tiktokLoginHandler?.invoke(this) { cred ->
                    if (cred != null) scope.launch {
                        finishWith { QahwaSDK.loginWithTikTok(cred) }
                    }
                }
            })
            root.addView(space(dp(10)))
        }
        if (intent.getBooleanExtra(EXTRA_ALLOW_GUEST, true)) {
            root.addView(primaryButton("Continue as Guest") {
                doLogin { QahwaSDK.guestLogin() }
            })
        }

        setContentView(root)
    }

    private var loggedIn = false

    private fun doLogin(action: suspend () -> LoginResult) {
        scope.launch { finishWith(action) }
    }

    override fun onDestroy() {
        if (isFinishing && !loggedIn) QahwaLoginBus.cancel()
        super.onDestroy()
    }

    private suspend fun finishWith(action: suspend () -> LoginResult) {
        try {
            val result = action()
            loggedIn = true
            QahwaLoginBus.publish(result)
            finish()
        } catch (e: Exception) {
            Toast.makeText(this, e.message ?: "Login failed", Toast.LENGTH_SHORT).show()
        }
    }

    private fun space(h: Int) = android.view.View(this).apply {
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, h)
    }

    private fun primaryButton(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            setTextColor(Color.parseColor("#1F1F1F"))
            setBackgroundColor(Color.WHITE)
            setOnClickListener { onClick() }
        }
}

/** 登录结果总线：Activity 与 suspend 门面之间传递。 */
internal object QahwaLoginBus {
    @Volatile
    private var pending: ((LoginResult?) -> Unit)? = null

    fun setCallback(cb: (LoginResult?) -> Unit) {
        // 若上一次登录的等待者还在，先以取消结束它，避免旧协程永久挂起。
        val old = pending
        pending = cb
        old?.invoke(null)
    }

    fun publish(result: LoginResult) {
        val cb = pending
        pending = null
        cb?.invoke(result)
    }

    fun cancel() {
        val cb = pending
        pending = null
        cb?.invoke(null)
    }
}
