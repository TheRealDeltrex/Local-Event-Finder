package com.therealdeltrex.localeventfinder

import android.Manifest
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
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
    val scope = rememberCoroutineScope()
    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            runCatching {
                val json = vm.personalData(tr.locale.toLanguageTag())
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    checkNotNull(context.contentResolver.openOutputStream(uri)).bufferedWriter().use { it.write(json) }
                }
            }.onFailure { Toast.makeText(context, tr("Export failed"), Toast.LENGTH_LONG).show() }
        }
    }
    var exportOpen by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { exportOpen = !exportOpen }) { Text(tr("Export personal data")) }
    if (exportOpen) {
        Text(tr("Includes favorites, saved locations and preferences. Keep this file private."))
        TextButton(onClick = { backup.launch("LocalEventFinder.json") }) { Text(tr("Download JSON")) }
    }
    var calendarsOpen by rememberSaveable { mutableStateOf(false) }
    var url by remember { mutableStateOf("") }
    TextButton(onClick = { calendarsOpen = !calendarsOpen }) { Text(tr("Calendar subscriptions")) }
    if (calendarsOpen) {
        Text(tr("Public HTTPS calendars only. Venue addresses may be sent to OpenStreetMap."))
        OutlinedTextField(value = url, onValueChange = { url = it.trim() },
            label = { Text(tr("Calendar URL")) }, singleLine = true)
        TextButton(onClick = {
            val parsed = url.toHttpUrlOrNull()
            if (parsed == null || !parsed.isHttps || parsed.username.isNotEmpty() || parsed.password.isNotEmpty()
                || state.feeds.size >= 5 || url in state.feeds) {
                Toast.makeText(context, tr("Enter a new HTTPS URL (maximum five)"), Toast.LENGTH_SHORT).show()
            } else {
                vm.setFeeds(state.feeds + url)
                url = ""
            }
        }) { Text(tr("Subscribe")) }
        state.feeds.forEachIndexed { index, feed ->
            TextButton(onClick = { vm.setFeeds(state.feeds - feed) }) {
                Text("ICS " + (index+1) + " · " + feed.toHttpUrlOrNull()?.host + " · " + tr("Remove"))
            }
        }
    }
    TextButton(enabled = !state.loading, onClick = vm::demo) { Text(tr("Try sample events")) }
    var details by rememberSaveable { mutableStateOf(false) }
    val failed = state.log.filter { "unavailable" in it || "could not fetch" in it }
    if (failed.isNotEmpty()) Text(tr("Unavailable sources") + " · " + failed.joinToString { it.substringBefore(":") })
    if (state.log.isNotEmpty()) {
        TextButton(onClick = { details = !details }) { Text(tr("Search details & sources")) }
        if (details) Text(state.log.joinToString("\n"), style = MaterialTheme.typography.bodySmall)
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