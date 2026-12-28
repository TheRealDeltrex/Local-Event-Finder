package com.therealdeltrex.localeventfinder

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private fun sendAlert(context: Context, title: String, message: String) {
    if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
        != PackageManager.PERMISSION_GRANTED) return
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    manager.createNotificationChannel(NotificationChannel("matches", title, NotificationManager.IMPORTANCE_DEFAULT))
    val open = PendingIntent.getActivity(context, 0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    manager.notify(1, Notification.Builder(context, "matches")
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setVisibility(Notification.VISIBILITY_PRIVATE)
        .setContentTitle(title).setContentText(message).setContentIntent(open).setAutoCancel(true).build())
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SearchPreferences(state: UiState, vm: EventsViewModel, setName: (String) -> Unit) {
    val tr = LocalLanguage.current
    val context = LocalContext.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (!allowed) Toast.makeText(context, tr("In-app alerts only"), Toast.LENGTH_SHORT).show()
    }
    LaunchedEffect(state.notification) {
        if (state.notification.isNotEmpty()) {
            runCatching { sendAlert(context, tr("New matches"), state.notification) }
            vm.notified()
        }
    }
    TextButton(onClick = { expanded = !expanded }) {
        Text(tr("Saved searches") + " (" + state.rules.size + ") " + if (expanded) "▴" else "▾")
    }
    if (expanded) {
        OutlinedTextField(value = name, onValueChange = { name = it.take(60) },
            label = { Text(tr("Search name (optional)")) }, singleLine = true,
            modifier = Modifier.fillMaxWidth())
        OutlinedButton(enabled = !state.loading, onClick = {
            val ok = vm.saveSearch(name.trim())
            if (ok) name = ""
            Toast.makeText(context, tr(if (ok) "Search saved" else "Run this search first"), Toast.LENGTH_SHORT).show()
        }) { Text(tr("Save search")) }
        Text(tr("Alerts check new matches when this area refreshes. Dates are relative to today."),
            style = MaterialTheme.typography.bodySmall)
        state.rules.forEach { rule ->
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(enabled = !state.loading, onClick = {
                    setName(rule.place.city.ifBlank { rule.place.label.substringBefore(",") })
                    vm.runRule(rule)
                }) { Text(rule.name + " · " + rule.km + " km") }
                FilterChip(selected = rule.alerts, onClick = {
                    vm.toggleAlerts(rule)
                    if (!rule.alerts && Build.VERSION.SDK_INT >= 33 &&
                        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                        permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }, label = { Text(tr(if (rule.alerts) "Alerts on" else "Alerts off")) })
                TextButton(onClick = { vm.removeRule(rule) }) { Text(tr("Remove")) }
            }
        }
    }
    if (state.notice.isNotEmpty()) Text(tr("New matches") + " · " + state.notice)
    FilterChip(selected = state.personalized, onClick = { vm.personalize(!state.personalized) },
        label = { Text(tr("Show favorite categories first")) })
    if (state.personalized && state.favorites.isEmpty())
        Text(tr("Save listings to personalize the order."), style = MaterialTheme.typography.bodySmall)
}