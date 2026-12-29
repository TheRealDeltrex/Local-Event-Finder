package com.therealdeltrex.localeventfinder

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.therealdeltrex.localeventfinder.data.Admission
import com.therealdeltrex.localeventfinder.data.Ticket
import com.therealdeltrex.localeventfinder.data.webLink
import com.therealdeltrex.localeventfinder.data.Event
import com.therealdeltrex.localeventfinder.data.Tagging
import com.therealdeltrex.localeventfinder.ui.theme.KidsYellow
import com.therealdeltrex.localeventfinder.ui.theme.LocalEventFinderTheme
import com.therealdeltrex.localeventfinder.data.calendarFile
import com.therealdeltrex.localeventfinder.data.weekend
import com.therealdeltrex.localeventfinder.data.parseDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

class MainActivity : ComponentActivity() {
    private val vm: EventsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            LocalEventFinderTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    LanguageProvider { switch -> AppScreen(vm, ::requestDeviceLocation, switch) }
                }
            }
        }
    }

    /** Ask the fused location provider for a fresh fix, then kick off a search. */
    private fun requestDeviceLocation() {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (fine != PackageManager.PERMISSION_GRANTED && coarse != PackageManager.PERMISSION_GRANTED) {
            return
        }
        val client = LocationServices.getFusedLocationProviderClient(this)
        client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, null)
            .addOnSuccessListener { loc ->
                if (loc != null) vm.searchByCoords(loc.latitude, loc.longitude)
                else client.lastLocation.addOnSuccessListener { last ->
                    if (last != null) vm.searchByCoords(last.latitude, last.longitude)
                }
            }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppScreen(vm: EventsViewModel, onUseLocation: () -> Unit, switch: () -> Unit) {
    val tr = LocalLanguage.current
    val state by vm.state.collectAsStateWithLifecycle()
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, state.autoRefresh) {
        if (state.autoRefresh) lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                vm.refresh(automatic = true)
                kotlinx.coroutines.delay(60_000)
            }
        }
    }
    var showMap by rememberSaveable { mutableStateOf(false) }
    var calendar by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val saveCalendar = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/calendar")) { uri ->
        if (uri != null) runCatching {
            checkNotNull(context.contentResolver.openOutputStream(uri)).use { it.write(calendar.toByteArray()) }
        }.onFailure { android.widget.Toast.makeText(context, tr("Calendar export failed"), android.widget.Toast.LENGTH_LONG).show() }
    }
    var locName by rememberSaveable { mutableStateOf("") }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result.values.any { it }) onUseLocation()
    }

    fun useLocation() {
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) onUseLocation()
        else permLauncher.launch(
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        )
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        TextButton(onClick = switch, modifier = Modifier.align(Alignment.End)) { Text(if (tr.de) "English" else "Deutsch") }
        Text("📍 Local Events Finder", style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(
            tr("Find things to do near you. Pick a spot, set a range, and filter by the kind of thing you're in the mood for."),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))

        // ---- location controls ----
        OutlinedTextField(
            value = locName,
            onValueChange = { locName = it },
            label = { Text(tr("Town or city (e.g. Cologne)")) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { vm.searchByName(locName) }),
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = ::useLocation, modifier = Modifier.weight(1f)) {
                Text(tr("📡 Use my location"))
            }
            Button(
                onClick = { vm.searchByName(locName) },
                enabled = !state.loading,
                modifier = Modifier.weight(1f),
            ) { Text(tr("Search")) }
        }

        Spacer(Modifier.height(12.dp))
        Text(tr("Range:") + " ${state.rangeKm} km", color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = state.rangeKm.toFloat(),
            onValueChange = { vm.setRange(it.toInt()) },
            valueRange = 1f..40f,
            steps = 38,
        )

        if (state.needsExpansion) {
            OutlinedButton(onClick = vm::expandSearch, enabled = !state.loading) {
                Text(tr("Results cover") + " ${state.searchedKm} km · " + tr("Search") + " ${state.rangeKm} km")
            }
        }
        val places = state.events.count { it.permanent }
        TabRow(selectedTabIndex = if (state.showPermanent) 1 else 0) {
            Tab(selected = !state.showPermanent, onClick = { vm.setShowPermanent(false) },
                text = { Text(tr("Scheduled events") + " (${state.events.size - places})") })
            Tab(selected = state.showPermanent, onClick = { vm.setShowPermanent(true) },
                text = { Text(tr("Permanent places") + " ($places)") })
        }
        AdvancedFilters(state.filters, state.showPermanent, vm::setFilters)
        if (!state.showPermanent) {
            Text(tr("Admission"), style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Admission.values().forEach { option ->
                    FilterChip(
                        selected = state.admission == option,
                        onClick = { vm.setAdmission(option) },
                        label = { Text(tr(option.label)) },
                    )
                }
            }
            // ---- date window (drag both ends) ----
            Text(tr("When:") + " " + dateRangeLabel(state.dayMin, state.dayMax, state.viewWindowDays, tr),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("Today" to (0 to 0), "Tomorrow" to (1 to 1),
                    "This weekend" to weekend(), "Next 7 days" to (0 to 6)).forEach { (label, span) ->
                    TextButton(onClick = { vm.setDayRange(span.first, span.second) }) { Text(tr(label)) }
                }
            }
            RangeSlider(
                value = state.dayMin.toFloat()..state.dayMax.toFloat(),
                onValueChange = { r -> vm.setDayRange(r.start.toInt(), r.endInclusive.toInt()) },
                valueRange = 0f..state.viewWindowDays.toFloat(),
                steps = 0,  // continuous; day precision comes from toInt()
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(
                    checked = state.viewWindowDays >= 365,
                    onCheckedChange = { vm.setExtended(it) },
                )
                Spacer(Modifier.width(8.dp))
                Text(tr("Show up to 1 year ahead"), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // ---- type filters (coloured like the type tags) ----
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Types"), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { vm.setAllTypesShown(true) }) { Text(tr("All")) }
            TextButton(onClick = { vm.setAllTypesShown(false) }) { Text(tr("None")) }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            Tagging.TYPES.forEach { type ->
                val shown = type.key !in state.hiddenTypes
                val color = Color(type.color)
                FilterChip(
                    selected = shown,
                    onClick = { vm.setTypeShown(type.key, !shown) },
                    label = { Text(tr(type.label)) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = color,
                        selectedLabelColor = Color.White,
                        selectedLeadingIconColor = Color.White,
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true, selected = shown, borderColor = color,
                    ),
                )
            }
        }

        // ---- other filters ----
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = state.onlyKids,
                onClick = { vm.setOnlyKids(!state.onlyKids) },
                label = { Text(tr("Only kid friendly")) },
            )
        }

        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (state.loading) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text(tr.status(state.status), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            tr("⏳ A search can take a minute or two — it checks several event sources and OpenStreetMap."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )

        Spacer(Modifier.height(12.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = state.autoRefresh, onCheckedChange = vm::setAuto)
            Spacer(Modifier.width(8.dp))
            Text(tr("Refresh every 3 hours while open"), style = MaterialTheme.typography.bodySmall)
        }
        state.recent?.let { last ->
            val time = java.text.DateFormat.getDateTimeInstance(3, 3, tr.locale).format(java.util.Date(last.time))
            Text(tr("Last update") + " · " + last.place.label + " · " + last.km + " km · " + time,
                style = MaterialTheme.typography.bodySmall)
            Row {
                TextButton(enabled = !state.loading, onClick = { vm.refresh() }) { Text(tr("Refresh")) }
                TextButton(enabled = !state.loading, onClick = vm::clearCache) { Text(tr("Clear cache")) }
            }
        }
        state.others.forEach { cached ->
            TextButton(enabled = !state.loading, onClick = {
                vm.restore(cached)
                locName = cached.place.city.ifBlank { cached.place.label.substringBefore(",") }
            }) { Text(tr("Showing cached results") + " · " + cached.place.label + " · " + cached.km + " km") }
        }
        SearchPreferences(state, vm) { locName = it }
        // ---- results ----
        var minute by remember { mutableStateOf(0L) }
        LaunchedEffect(state.filters.openNow) {
            while (state.filters.openNow) {
                kotlinx.coroutines.delay(60000)
                minute++
            }
        }
        val visible = remember(state, minute) { state.visible }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = state.savedOnly, onClick = { vm.showSaved(!state.savedOnly) },
                label = { Text(tr("★ Favorites (") + "${state.favorites.size})") })
            FilterChip(selected = showMap, onClick = { showMap = !showMap }, label = { Text(tr("Map")) })
        }
        if (state.savedOnly) Text(tr("Saved listings for this tab, across searches. Search text and advanced filters apply. Distances are from the original search."),
            style = MaterialTheme.typography.bodySmall)
        if (showMap) ResultMap(state, visible, vm::searchByCoords)
        if ((state.savedOnly || state.events.isNotEmpty()) && visible.isEmpty()) {
            Text(
                if (state.savedOnly) tr("No favorites in this tab yet.") else tr("Nothing matches these filters. Widen the range or turn on more types."),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 24.dp).fillMaxWidth(),
            )
        }
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.heightIn(max = 4000.dp),
        ) {
            items(visible, key = { it.id }) { ev ->
                if (state.personalized && !state.savedOnly && ev.type != Tagging.TYPE_UNKNOWN &&
                    state.favorites.none { it.id == ev.id } && state.favorites.any { it.type == ev.type }) {
                    Text(tr("Based on your favorites"), color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodySmall)
                }
                EventCard(ev, state.favorites.any { it.id == ev.id }, { vm.toggleFavorite(ev) }, {
                    calendar = it
                    saveCalendar.launch("event.ics")
                }) { tag -> vm.toggleTag(ev, tag) }
            }
        }

        Spacer(Modifier.height(20.dp))
        Text(
            "Local Events Finder v${BuildConfig.VERSION_NAME} · " + tr("Created by Deltrex"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

@Composable
private fun EventCard(ev: Event, saved: Boolean, save: () -> Unit, export: (String) -> Unit, onToggleTag: (String) -> Unit) {
    val tr = LocalLanguage.current
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(14.dp)) {
            val homepage = webLink(ev.url)
            // Title links to the event/place homepage.
            Text(
                ev.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textDecoration = if (homepage.isNotEmpty()) TextDecoration.Underline else null,
                modifier = Modifier.clickableIf(homepage.isNotEmpty()) {
                    runCatching { uriHandler.openUri(homepage) }
                },
            )
            Spacer(Modifier.height(4.dp))
            if (ev.source != "Sample") Row {
                TextButton(onClick = save) { Text(if (saved) tr("★ Saved") else tr("☆ Save")) }
                remember(ev) { ev.calendarFile() }?.let { file ->
                    TextButton(onClick = { export(file) }) { Text(tr("Add to calendar")) }
                }
            }
            val access = listOfNotNull(
                if (ev.wheelchair) tr("Wheelchair accessible") else null,
                if (ev.accessibleWc) tr("Accessible toilets") else null)
            if (access.isNotEmpty()) Text(access.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
            val muted = MaterialTheme.colorScheme.onSurfaceVariant
            val small = MaterialTheme.typography.bodySmall
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (ev.permanent) tr(ev.category.ifEmpty { "Place" }) + " · " + tr("permanent")
                    else (if (ev.postponed) tr("Postponed") + " · " else "") + formatWhenRange(ev.start, ev.end, tr),
                    style = small, color = muted,
                )
                ev.distanceKm?.let { km ->
                    Text("  ·  ", style = small, color = muted)
                    // Distance opens the location in Google Maps.
                    Text(
                        "$km km" + if (ev.direction.isNotEmpty()) " ${ev.direction}" else "",
                        style = small,
                        color = MaterialTheme.colorScheme.primary,
                        textDecoration = TextDecoration.Underline,
                        modifier = Modifier.clickable { openMaps(context, ev) },
                    )
                }
                if (ev.locality.isNotEmpty()) {
                    Text("  ·  ${ev.locality}", style = small, color = muted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (!ev.permanent) {
                ev.tickets.ifEmpty { listOf(Ticket()) }.forEach { ticket ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tr.price(ticket.label()), style = small, modifier = Modifier.weight(1f))
                        if (ticket.url.isNotEmpty()) {
                            TextButton(onClick = { runCatching { uriHandler.openUri(ticket.url) } }) {
                                Text("Tickets")
                            }
                        }
                    }
                }
                ev.alternatives.map(::webLink).filter { it.isNotEmpty() }.forEach { url ->
                    TextButton(onClick = { runCatching { uriHandler.openUri(url) } }) {
                        Text(java.net.URI(url).host)
                    }
                }
            }
            if (ev.permanent && ev.hours.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text("🕒 ${prettyHours(ev.hours)}", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            } else if (!ev.permanent && ev.description.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(ev.description, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Primary type tag, coloured by type.
                val type = Tagging.typeInfo(ev.type)
                Surface(color = Color(type.color), shape = MaterialTheme.shapes.small) {
                    Text(
                        tr(type.label),
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
                Tagging.ALL_TAGS.forEach { tag ->
                    val on = tag in ev.tags
                    val color = KidsYellow
                    AssistChip(
                        onClick = { onToggleTag(tag) },
                        label = { Text((if (on) "✓ " else "+ ") + tr(Tagging.TAG_LABELS[tag] ?: tag)) },
                        colors = if (on) AssistChipDefaults.assistChipColors(
                            containerColor = color, labelColor = Color(0xFF10121A)
                        ) else AssistChipDefaults.assistChipColors(),
                    )
                }
            }
        }
    }
}

/** Format an ISO-8601 start string for display; falls back to the raw text. */
private fun formatWhen(iso: String, tr: Language): String {
    if (iso.isBlank()) return tr("Date TBC")
    val dt = parseDate(iso) ?: return iso
    val fmt = if (iso.length == 10) DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
        else DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
    return dt.format(fmt.withLocale(tr.locale))
}

private fun formatWhenRange(start: String, end: String, tr: Language): String {
    val base = formatWhen(start, tr)
    val s = parseDate(start) ?: return base
    val e = parseDate(end) ?: return base
    if (!e.isAfter(s)) return base
    if (s.toLocalDate() != e.toLocalDate()) return base + " – " + formatWhen(end, tr)
    return base + " – " + e.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(tr.locale))
}

/** Lightly tidy an OSM opening_hours string for display. */
private fun prettyHours(s: String): String = s.replace(Regex("\\s*;\\s*"), " · ").trim()

private fun Modifier.clickableIf(enabled: Boolean, onClick: () -> Unit): Modifier =
    if (enabled) this.clickable(onClick = onClick) else this

/** Open the event's location in Google Maps (by coordinates, else by name). */
private fun openMaps(context: android.content.Context, ev: Event) {
    val query = if (ev.lat != null && ev.lon != null) "${ev.lat},${ev.lon}"
    else android.net.Uri.encode(ev.title)
    val uri = android.net.Uri.parse("https://www.google.com/maps/search/?api=1&query=$query")
    runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri)) }
}

/** Friendly label for the selected day window, e.g. "today → Sat, 2 Aug". */
private fun dateRangeLabel(dayMin: Int, dayMax: Int, viewWindowDays: Int, tr: Language): String {
    if (dayMin <= 0 && dayMax >= viewWindowDays) {
        return if (viewWindowDays >= 365) tr("next 12 months") else tr("next 2 weeks")
    }
    fun lbl(off: Int): String = when {
        off <= 0 -> tr("today")
        off == 1 -> tr("tomorrow")
        else -> java.time.LocalDate.now().plusDays(off.toLong())
            .format(DateTimeFormatter.ofPattern("EEE, d MMM", tr.locale))
    }
    return "${lbl(dayMin)} → ${lbl(dayMax)}"
}
