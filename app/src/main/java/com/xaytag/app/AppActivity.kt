package com.xaytag.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import com.xaytag.app.data.Reminders
import com.xaytag.app.ui.CalendarModel
import com.xaytag.app.ui.Root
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
        if (intent.action != Reminders.OPEN) return
        val key = intent.data?.schemeSpecificPart ?: return
        intent.action = null
        lifecycleScope.launch {
            model.store.ready.await()
            model.openKey(key)
        }
    }
}
