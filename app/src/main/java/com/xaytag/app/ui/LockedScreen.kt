package com.xaytag.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.xaytag.app.R
import com.xaytag.app.core.Item
import kotlinx.coroutines.launch

/** Steht vor allem, was gesperrt ist, bis entsperrt wurde. */
@Composable
fun LockedScreen(model: CalendarModel, item: Item) {
    // Fragt einmal von selbst. Nach einem Abbruch nur noch über den Knopf, sonst käme die Abfrage endlos wieder.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.askOnce(item.id) }
    Column(Modifier.fillMaxSize()) {
        BackHeader("", null, model::leaveLocked)
        Column(Modifier.weight(1f).fillMaxWidth().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(painterResource(R.drawable.lock), null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
            Text(item.open, Modifier.padding(top = 20.dp), style = MaterialTheme.typography.titleLarge)
            Button({ model.asking = {} }, Modifier.padding(top = 24.dp), colors = androidx.compose.material3.ButtonDefaults.buttonColors(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)) { Text("Unlock") }
        }
    }
}

/** [twice]: neues Passwort, zur Sicherheit zweimal. [onDone] liefert einen Fehler oder null. */
@Composable
fun PasswordDialog(title: String, note: String, action: String, twice: Boolean, onDismiss: () -> Unit, onDone: suspend (String) -> String?) {
    var one by remember { mutableStateOf("") }
    var two by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun done() {
        error = when {
            twice && one.length < 8 -> "Use at least 8 characters"
            twice && one != two -> "The two passwords are different"
            one.isEmpty() -> "Enter the password"
            else -> null
        }
        if (error != null || busy) return
        busy = true
        scope.launch {
            error = onDone(one)
            busy = false
            if (error == null) onDismiss()
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(title) },
        text = {
            Column {
                Text(note)
                val keys = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false)
                OutlinedTextField(one, { one = it }, Modifier.fillMaxWidth().padding(top = 12.dp), singleLine = true, label = { Text("Password") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = keys)
                if (twice) OutlinedTextField(two, { two = it }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true, label = { Text("Repeat password") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = keys)
                error?.let { Text(it, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error) }
                if (busy) Box(Modifier.fillMaxWidth().padding(top = 12.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp)) }
            }
        },
        confirmButton = { TextButton(::done, enabled = !busy) { Text(action) } },
        dismissButton = { TextButton(onDismiss, enabled = !busy) { Text("Cancel") } },
    )
}
