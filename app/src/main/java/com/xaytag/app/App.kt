package com.xaytag.app

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.xaytag.app.data.DaysProvider
import com.xaytag.app.data.Reminders
import com.xaytag.app.data.Store
import com.xaytag.app.data.Widgets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Sichert, sobald man die App verlässt. */
class App : Application(), Application.ActivityLifecycleCallbacks {
    lateinit var store: Store
        private set
    lateinit var reminders: Reminders
        private set
    private var visible = 0

    override fun onCreate() {
        super.onCreate()
        store = Store(this)
        reminders = Reminders(this, store)
        store.onChanged = { reminders.plan(); Widgets.later(this); DaysProvider.changed(this) }
        CoroutineScope(Dispatchers.Main).launch {
            store.ready.await()
            reminders.fire()
        }
        registerActivityLifecycleCallbacks(this)
    }

    override fun onActivityStarted(activity: Activity) { visible++ }

    override fun onActivityStopped(activity: Activity) {
        visible--
        if (visible <= 0 && !activity.isChangingConfigurations) store.backup()
    }

    override fun onActivityCreated(activity: Activity, state: Bundle?) {}
    override fun onActivityResumed(activity: Activity) {}
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, out: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}
}
