package com.therealdeltrex.localeventfinder

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.therealdeltrex.localeventfinder.data.Admission
import com.therealdeltrex.localeventfinder.data.matchesPrice
import com.therealdeltrex.localeventfinder.data.matchesDates
import com.therealdeltrex.localeventfinder.data.Event
import com.therealdeltrex.localeventfinder.data.Filters
import com.therealdeltrex.localeventfinder.data.Geo
import com.therealdeltrex.localeventfinder.data.Place
import com.therealdeltrex.localeventfinder.data.Scraper
import com.therealdeltrex.localeventfinder.data.Sources
import com.therealdeltrex.localeventfinder.data.TagOverride
import com.therealdeltrex.localeventfinder.data.TagStore
import com.therealdeltrex.localeventfinder.data.Tagging
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit


data class RecentSearch(val place: Place, val km: Int, val events: List<Event>, val time: Long) {
    fun due(now: Long, attempt: Long) = now - maxOf(time, attempt) >= 3 * 60 * 60 * 1000L
}

data class SavedSearch(
    val id: String,
    val name: String,
    val place: Place,
    val km: Int,
    val hidden: Set<String>,
    val kids: Boolean,
    val permanent: Boolean,
    val price: Admission,
    val from: Int,
    val to: Int,
    val span: Int,
    val alerts: Boolean = false,
    val seen: List<String> = emptyList(),
    val filters: Filters? = null,
) {
    fun applyTo(state: UiState) = state.copy(
        filters = filters ?: Filters(), rangeKm = km, hiddenTypes = hidden, onlyKids = kids, showPermanent = permanent,
        admission = price, dayMin = from, dayMax = to, viewWindowDays = span, savedOnly = false,
    )

    fun check(result: RecentSearch): Pair<SavedSearch, List<Event>> {
        if (place.lat != result.place.lat || place.lon != result.place.lon || result.km < km)
            return this to emptyList()
        val known = seen.toMutableSet()
        val fresh = applyTo(UiState(events = result.events)).visible.filter { known.add(it.id) }
        return copy(seen = known.toList().takeLast(3000)) to if (alerts) fresh else emptyList()
    }
}

data class UiState(
    val filters: Filters = Filters(),
    val feeds: List<String> = emptyList(),
    val rules: List<SavedSearch> = emptyList(),
    val personalized: Boolean = false,
    val notice: String = "",
    val notification: String = "",
    val others: List<RecentSearch> = emptyList(),
    val recent: RecentSearch? = null,
    val autoRefresh: Boolean = false,
    val loading: Boolean = false,
    val status: String = "Share your location or type a place to start.",
    val savedOnly: Boolean = false,
    val favorites: List<Event> = emptyList(),
    val events: List<Event> = emptyList(),
    val rangeKm: Int = 40,
    val dayMin: Int = 0,           // date-window start (days from today)
    val dayMax: Int = 14,          // date-window end; two weeks by default
    val viewWindowDays: Int = 14,  // slider span: 14 (2 weeks) or 365 (1 year)
    val hiddenTypes: Set<String> = emptySet(),  // type keys switched off in the filter
    val admission: Admission = Admission.ALL,
    val onlyKids: Boolean = false,
    val showPermanent: Boolean = false,
    val searchedKm: Int? = null,
    val origin: Place? = null,
    val log: List<String> = emptyList(),
) {
    val needsExpansion: Boolean get() = searchedKm != null && rangeKm > searchedKm

    /** Events after live type + kid friendly + distance + date + events/places filtering. */
    val visible: List<Event>
        get() {
            if (savedOnly) return filters.refine(favorites.filter { it.permanent == showPermanent })
            val rows = events.filter { ev ->
                val within = (ev.distanceKm ?: Double.MAX_VALUE) <= rangeKm
                val typeOk = ev.type !in hiddenTypes
                val kidsOk = !onlyKids || Tagging.TAG_KIDS in ev.tags
                val kindOk = ev.permanent == showPermanent
                within && typeOk && kidsOk && kindOk && ev.matchesPrice(admission) && ev.matchesDates(dayMin, dayMax)
            }
            if (!personalized) return filters.refine(rows)
            val counts = favorites.filter { it.type != Tagging.TYPE_UNKNOWN }.groupingBy { it.type }.eachCount()
            return filters.refine(rows.sortedByDescending { counts[it.type] ?: 0 })
        }
}

const val WINDOW_DAYS = 365

class EventsViewModel(app: Application) : AndroidViewModel(app) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()
    private val geo = Geo(client)
    private val scraper = Scraper(client, geo)
    private val store = TagStore(app)
    private val overrides: MutableMap<String, TagOverride> = store.loadOverrides()

    private val prefs = app.getSharedPreferences("planner", 0)
    private val gson = com.google.gson.Gson()
    private fun loadFavorites() = runCatching {
        gson.fromJson(prefs.getString("saved", "[]"), Array<Event>::class.java).toList()
    }.getOrDefault(emptyList())

    private fun persist(events: List<Event>) {
        prefs.edit().putString("saved", gson.toJson(events)).apply()
    }

    fun personalData(language: String): String {
        val s = _state.value
        return gson.toJson(mapOf("format" to 1, "client" to "android", "language" to language,
            "favorites" to s.favorites, "searches" to s.rules, "tags" to overrides,
            "rangeKm" to s.rangeKm, "hiddenTypes" to s.hiddenTypes, "filters" to s.filters,
            "personalized" to s.personalized, "autoRefresh" to s.autoRefresh))
    }

    fun setFilters(filters: Filters) = _state.update { it.copy(filters = filters) }

    fun setFeeds(urls: List<String>) {
        prefs.edit().putStringSet("feeds", urls.toSet()).apply()
        _state.update { it.copy(feeds = urls.sorted()) }
    }

    fun demo() {
        val place = Place(49.035, 11.475, "Demo")
        val rows = listOf("Jazz concert", "Farmers market", "Open-air cinema").mapIndexed { i, title ->
            Event("sample-$i", "Demo · $title", "", "Sample", type = listOf("music", "market", "cinema")[i],
                lat = place.lat + (i+1)*0.0018, lon = place.lon, distanceKm = (i+1)*0.2,
                start = java.time.Instant.now().plusSeconds(86400L*(i+1)).toString())
        }
        _state.update { it.copy(events = rows, origin = place, log = emptyList(), savedOnly = false,
            showPermanent = false, status = "Demo · sample events") }
    }

    fun showSaved(on: Boolean) = _state.update { it.copy(savedOnly = on) }

    fun toggleFavorite(ev: Event) {
        val old = _state.value.favorites
        val next = if (old.any { it.id == ev.id }) old.filterNot { it.id == ev.id } else old + ev
        persist(next)
        _state.update { it.copy(favorites = next) }
    }

    private fun loadRules() = runCatching {
        gson.fromJson(prefs.getString("rules", "[]"), Array<SavedSearch>::class.java).toList()
    }.getOrDefault(emptyList())

    private fun saveRules(rules: List<SavedSearch>) {
        prefs.edit().putString("rules", gson.toJson(rules)).apply()
        _state.update { it.copy(rules = rules) }
    }

    fun saveSearch(name: String): Boolean {
        val s = _state.value
        val last = s.recent
        if (last == null || s.savedOnly || s.loading || last.km < s.rangeKm ||
            last.place != s.origin || s.events.isEmpty()) return false
        val rule = SavedSearch(java.util.UUID.randomUUID().toString(), name.ifBlank { shorten(last.place.label) },
            last.place, s.rangeKm, s.hiddenTypes, s.onlyKids, s.showPermanent, s.admission,
            s.dayMin, s.dayMax, s.viewWindowDays, filters = s.filters)
        saveRules(s.rules + rule.check(last).first)
        return true
    }

    fun removeRule(rule: SavedSearch) = saveRules(_state.value.rules.filterNot { it.id == rule.id })
    fun toggleAlerts(rule: SavedSearch) = saveRules(_state.value.rules.map {
        if (it.id == rule.id) it.copy(alerts = !it.alerts) else it
    })

    fun runRule(rule: SavedSearch) {
        if (_state.value.loading) return
        _state.update { rule.applyTo(it) }
        store.saveRangeKm(rule.km)
        store.saveHiddenTypes(rule.hidden)
        runSearch(rule.km) { rule.place }
    }

    fun personalize(on: Boolean) {
        prefs.edit().putBoolean("rank", on).apply()
        _state.update { it.copy(personalized = on) }
    }

    private fun checkAlerts(snapshot: RecentSearch) {
        val messages = mutableListOf<String>()
        val rules = _state.value.rules.map { rule ->
            val (next, fresh) = rule.check(snapshot)
            if (fresh.isNotEmpty()) messages.add(rule.name + " (" + fresh.size + ") · " + fresh.first().title)
            next
        }
        if (rules.isNotEmpty()) saveRules(rules)
        val message = messages.joinToString(" / ")
        _state.update { it.copy(notice = message, notification = message) }
    }

    fun notified() = _state.update { it.copy(notification = "") }

    private val _state = MutableStateFlow(
        UiState(feeds = prefs.getStringSet("feeds", emptySet()).orEmpty().sorted(), rules = loadRules(), personalized = prefs.getBoolean("rank", false), favorites = loadFavorites(), rangeKm = store.loadRangeKm(), hiddenTypes = store.loadHiddenTypes())
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var lastAttempt = 0L
    fun setAuto(on: Boolean) {
        prefs.edit().putBoolean("auto", on).apply()
        _state.update { it.copy(autoRefresh = on) }
    }

    private fun previous(snapshot: RecentSearch) = with(_state.value) {
        (listOfNotNull(recent) + others).filter {
            it.place.lat != snapshot.place.lat || it.place.lon != snapshot.place.lon
        }.take(2)
    }

    fun restore(snapshot: RecentSearch) {
        val history = previous(snapshot)
        prefs.edit().putString("recent", gson.toJson(snapshot)).putString("others", gson.toJson(history)).apply()
        _state.update { it.copy(others = history, recent = snapshot, origin = snapshot.place, events = snapshot.events,
            searchedKm = snapshot.km, rangeKm = snapshot.km, savedOnly = false, log = emptyList(),
            status = "Showing cached results") }
    }

    fun clearCache() {
        prefs.edit().remove("recent").remove("others").apply()
        _state.update { it.copy(recent = null, others = emptyList()) }
    }

    fun refresh(automatic: Boolean = false) {
        val state = _state.value
        val cached = state.recent ?: return
        val now = System.currentTimeMillis()
        if (state.loading || (automatic && (!state.autoRefresh || state.savedOnly || !cached.due(now, lastAttempt)))) return
        lastAttempt = now
        runSearch(cached.km) { cached.place }
    }

    init {
        val cached = runCatching { gson.fromJson(prefs.getString("recent", null), RecentSearch::class.java) }.getOrNull()
        setAuto(prefs.getBoolean("auto", false))
        if (cached != null) {
            val history = runCatching {
                gson.fromJson(prefs.getString("others", "[]"), Array<RecentSearch>::class.java).take(2)
            }.getOrDefault(emptyList())
            _state.update { it.copy(others = history, recent = cached, events = cached.events, origin = cached.place,
                searchedKm = cached.km, rangeKm = cached.km, status = "Showing cached results") }
        } else store.loadHomeLabel()?.let { label ->
            _state.update {
                it.copy(status = "Last searched near ${shorten(label)}. Search again to refresh.")
            }
        }
    }

    fun setRange(km: Int) {
        _state.update { it.copy(rangeKm = km) }
        store.saveRangeKm(km)
    }

    fun setDayRange(min: Int, max: Int) {
        _state.update {
            it.copy(
                dayMin = min.coerceIn(0, it.viewWindowDays),
                dayMax = max.coerceIn(0, it.viewWindowDays),
            )
        }
    }

    /** Extend the date slider to a year (events are already fetched for a year). */
    fun setExtended(extended: Boolean) {
        val span = if (extended) WINDOW_DAYS else 14
        _state.update { it.copy(viewWindowDays = span, dayMin = 0, dayMax = span) }
    }

    /** Show or hide one type; hidden types are remembered between launches. */
    fun setTypeShown(type: String, shown: Boolean) {
        setHiddenTypes(_state.value.hiddenTypes.let { if (shown) it - type else it + type })
    }

    fun setAllTypesShown(shown: Boolean) {
        setHiddenTypes(if (shown) emptySet() else Tagging.TYPES.map { it.key }.toSet())
    }

    private fun setHiddenTypes(hidden: Set<String>) {
        _state.update { it.copy(hiddenTypes = hidden) }
        store.saveHiddenTypes(hidden)
    }

    fun setAdmission(value: Admission) = _state.update { it.copy(admission = value) }
    fun setOnlyKids(on: Boolean) = _state.update { it.copy(onlyKids = on) }
    fun expandSearch() {
        val place = _state.value.origin ?: return
        runSearch { place }
    }

    fun setShowPermanent(on: Boolean) = _state.update { it.copy(showPermanent = on) }

    fun searchByName(name: String) {
        val q = name.trim()
        if (q.isEmpty()) {
            _state.update { it.copy(status = "Type a town or city, or use your location.") }
            return
        }
        runSearch { geo.resolvePlace(q) }
    }

    fun searchByCoords(lat: Double, lon: Double) {
        runSearch { geo.resolveCoords(lat, lon) }
    }

    private fun runSearch(refreshKm: Int? = null, resolve: suspend () -> Place?) {
        if (_state.value.loading) return
        _state.update { it.copy(loading = true, status = "Searching for events…") }
        val before = _state.value
        viewModelScope.launch {
            try {
                val place = resolve()
                if (place == null) {
                    _state.update {
                        it.copy(loading = false, status = "Could not resolve that location. Try a nearby town.")
                    }
                    return@launch
                }
                val range = (refreshKm ?: before.rangeKm).toDouble()
                val log = ArrayList<String>()
                val cached = before.recent?.takeIf { it.km == range.toInt() &&
                    it.place.lat == place.lat && it.place.lon == place.lon }
                val events = scraper.runSearch(place, Sources.DEFAULTS, range, overrides, log, feeds = before.feeds) { partial ->
                    if (cached == null) _state.update { it.copy(events = partial, origin = place,
                        searchedKm = range.toInt(), status = "Partial results · still searching…") }
                }
                if (events.isEmpty() && cached != null) {
                    _state.update { it.copy(loading = false, log = log, origin = place, events = cached.events,
                        searchedKm = cached.km, status = "Refresh unavailable · showing cached results") }
                    return@launch
                }
                val snapshot = if (events.isEmpty()) null else RecentSearch(place, range.toInt(), events, System.currentTimeMillis())
                if (snapshot != null) {
                    val json = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { gson.toJson(snapshot) }
                    val history = previous(snapshot)
                    prefs.edit().putString("recent", json).putString("others", gson.toJson(history)).apply()
                    _state.update { it.copy(others = history) }
                    checkAlerts(snapshot)
                }
                store.saveHomeLabel(place.label)
                val fresh = events.associateBy { it.id }
                val saved = _state.value.favorites.map { fresh[it.id] ?: it }
                persist(saved)
                _state.update {
                    it.copy(
                        loading = false,
                        favorites = saved, savedOnly = false, recent = snapshot ?: it.recent,
                        events = events,
                        searchedKm = range.toInt(),
                        origin = place,
                        log = log,
                        status = "${events.size} results within ${range.toInt()} km of ${shorten(place.label)}.",
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(events = before.events, origin = before.origin, searchedKm = before.searchedKm,
                    loading = false, status = "Network error while searching.") }
            }
        }
    }

    fun toggleTag(event: Event, tag: String) {
        val currentlyOn = tag in event.tags
        val wasAuto = tag in event.autoTags
        val newState = !currentlyOn
        store.toggle(overrides, event.id, tag, newState, wasAuto)
        fun updated(events: List<Event>) = events.map {
            if (it.id != event.id) it else it.copy(tags = if (newState) it.tags + tag else it.tags - tag)
        }
        val saved = updated(_state.value.favorites)
        persist(saved)
        val recent = _state.value.recent?.let { it.copy(events = updated(it.events)) }
        if (recent != null) prefs.edit().putString("recent", gson.toJson(recent)).apply()
        _state.update { it.copy(events = updated(it.events), favorites = saved, recent = recent) }
    }

    private fun shorten(label: String) = label.split(",").take(2).joinToString(",").trim()
}
