package com.xaytag.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import com.xaytag.app.data.Door
import com.xaytag.app.data.Reminders
import com.xaytag.app.data.Widgets
import com.xaytag.app.ui.CalendarModel
import com.xaytag.app.ui.Root
import com.xaytag.app.ui.View
import java.time.LocalDate
import kotlinx.coroutines.launch

class AppActivity : ComponentActivity() {
    private val model: CalendarModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Sonst legt Android einen weißen Streifen hinter die drei Knöpfe.
        window.isNavigationBarContrastEnforced = false
        if (savedInstanceState == null) handle(intent)
        setContent { AppTheme { Root(model) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onStart() {
        super.onStart()
        model.started()
    }

    override fun onStop() {
        super.onStop()
        model.stopped()
    }

    private fun handle(intent: Intent) {
        val action = intent.action
        if (action == Intent.ACTION_INSERT) {
            if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
            intent.action = null
            lifecycleScope.launch { model.store.ready.await(); model.insert(intent) }
            return
        }
        if (action != Reminders.OPEN && action != Door.SHOW && action != Widgets.NEW && action != Widgets.SHOW) return
        val key = intent.data?.schemeSpecificPart.orEmpty()
        intent.action = null
        lifecycleScope.launch {
            model.store.ready.await()
            when (action) {
                Reminders.OPEN, Door.SHOW -> model.openKey(key)
                Widgets.NEW -> model.fresh { model.new() }
                else -> model.fresh { model.zoom(if (key.startsWith("month")) View.MONTH else View.DAY, runCatching { LocalDate.parse(key.substringAfterLast('|')) }.getOrDefault(model.today)) }
            }
        }
    }
}
