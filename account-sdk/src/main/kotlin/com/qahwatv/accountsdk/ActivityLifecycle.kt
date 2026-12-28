package com.qahwatv.accountsdk

import android.app.Activity
import android.app.Application
import android.os.Bundle

/** 追踪当前前台 Activity，供广告展示 / 登录弹窗 / 悬浮菜单使用。 */
internal object ActivityLifecycle : Application.ActivityLifecycleCallbacks {
    @Volatile
    private var current: Activity? = null

    fun install(app: Application) {
        app.registerActivityLifecycleCallbacks(this)
    }

    /** 返回可用的前台 Activity；已 finishing/destroyed 的实例视为不可用。 */
    fun currentActivity(): Activity? {
        val activity = current ?: return null
        if (activity.isFinishing || activity.isDestroyed) return null
        return activity
    }

    override fun onActivityResumed(activity: Activity) {
        current = activity
    }

    override fun onActivityPaused(activity: Activity) {
        // 不在这里立即置空：页面切换时是 A.onPause → B.onResume，中间存在短暂空窗，
        // 且弹窗/跳转常常紧接着触发，置空会导致 currentActivity() 偶发返回 null。
        // 真正离开前台由 onActivityStopped / onActivityDestroyed 负责清理。
        if (current === activity && (activity.isFinishing || activity.isDestroyed)) {
            current = null
        }
    }

    override fun onActivityStopped(activity: Activity) {
        if (current === activity) current = null
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
    override fun onActivityStarted(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {
        if (current === activity) current = null
    }
}
