"use strict";

const TAGS = window.APP_TAGS || [];
const TAG_LABELS = window.APP_TAG_LABELS || {};
const TYPES = window.APP_TYPES || [];
const TYPE_BY_KEY = Object.fromEntries(TYPES.map((t) => [t.key, t]));
const TYPE_FILTER_KEY = "lef_hidden_types";

const el = (sel) => document.querySelector(sel);
const statusEl = el("#status");
const resultsEl = el("#results");
const rangeEl = el("#range");
const rangeVal = el("#range-val");
const dayMinEl = el("#day-min");
const dayMaxEl = el("#day-max");
const dateFillEl = el("#date-fill");
const dateLabelEl = el("#date-label");
// The backend fetches a year of events; the date slider *views* two weeks by
// default and extends to a year via the "1 year" toggle (no re-search).
let viewWindow = 14;

let allEvents = [];      // everything the last search returned
const plan = planner(render, (lat, lon) => search({lat, lon}));
const tabs = setupResults(render, search);

// ---------------------------------------------------------------- helpers
function setStatus(msg, isError = false, busy = false) {
  statusEl.classList.toggle("error", isError);
  statusEl.innerHTML = (busy ? '<span class="spinner"></span>' : "") + statusText(msg);
}

function mapsUrl(ev) {
  // drop a pin at the venue; fall back to searching the name if no coords
  if (ev.lat != null && ev.lon != null) {
    return `https://www.google.com/maps/search/?api=1&query=${ev.lat}%2C${ev.lon}`;
  }
  return `https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(ev.title)}`;
}

function prettyHours(s) {
  return String(s).replace(/\s*;\s*/g, " · ").trim();
}

function activeFilters() {
  const types = new Set();
  document.querySelectorAll(".type-filter:checked").forEach((c) => types.add(c.value));
  return {
    types,
    price: el("#price-filter").value, onlyKids: el("#only-kids").checked,
  };
}
// Remember which types were switched off (per browser).
function saveTypeFilter() {
  const hidden = [];
  document.querySelectorAll(".type-filter").forEach((c) => { if (!c.checked) hidden.push(c.value); });
  try { localStorage.setItem(TYPE_FILTER_KEY, JSON.stringify(hidden)); } catch (e) { /* ignore */ }
}
function loadTypeFilter() {
  let hidden = [];
  try { hidden = JSON.parse(localStorage.getItem(TYPE_FILTER_KEY) || "[]"); } catch (e) { /* ignore */ }
  document.querySelectorAll(".type-filter").forEach((c) => { c.checked = !hidden.includes(c.value); });
}

// ---- date range (dual slider, day offsets within the 2-week window) ----
function labelForDay(offset) {
  if (offset <= 0) return tr("today");
  if (offset === 1) return tr("tomorrow");
  const d = new Date(); d.setHours(0, 0, 0, 0); d.setDate(d.getDate() + offset);
  return d.toLocaleDateString(uiLocale, { weekday: "short", day: "numeric", month: "short" });
}
function updateDateUI() {
  const a = Number(dayMinEl.value), b = Number(dayMaxEl.value);
  const lo = Math.min(a, b), hi = Math.max(a, b);
  dateFillEl.style.left = (lo / viewWindow) * 100 + "%";
  dateFillEl.style.width = ((hi - lo) / viewWindow) * 100 + "%";
  dateLabelEl.textContent =
    lo === 0 && hi === viewWindow
      ? (viewWindow >= 365 ? tr("next 12 months") : tr("next 2 weeks"))
      : `${labelForDay(lo)} → ${labelForDay(hi)}`;
}
// Switch the date-slider span between 2 weeks and a year (client-side only).
function setViewWindow(days) {
  viewWindow = days;
  dayMinEl.max = String(days);
  dayMaxEl.max = String(days);
  dayMinEl.value = "0";
  dayMaxEl.value = String(days);   // show the full new range
  updateDateUI();
  render();
}
function inDateRange(ev) {
  const a = Number(dayMinEl.value), b = Number(dayMaxEl.value);
  return matchesDates(ev, Math.min(a, b), Math.max(a, b));
}

// --------------------------------------------------------------- rendering
function passesFilter(ev, filters, maxRange) {
  if (ev.distance_km != null && ev.distance_km > maxRange) return false;
  if (!inDateRange(ev)) return false;
  if (!tabs.accepts(ev) || !matchesPrice(ev, filters.price)) return false;
  if (!filters.types.has(ev.type || "unknown")) return false;
  if (filters.onlyKids && !(ev.tags || []).includes("kids")) return false;
  return true;
}

function render() {
  const filters = activeFilters();
  const maxRange = Number(rangeEl.value);
  resultsEl.innerHTML = "";

  const filtered = allEvents.filter((ev) => passesFilter(ev, filters, maxRange));
  const shown = plan.results(filtered, tabs);
  if (!shown.length && el("#saved-only").checked) {
    el("#results").innerHTML = '<p class="empty">' + tr("No favorites in this tab yet.") + '</p>';
    return;
  }
  if (!shown.length && !allEvents.length) return;
  if (shown.length === 0) {
    resultsEl.innerHTML =
      '<p class="empty">' + tr("Nothing matches these filters. Try widening the distance or date range, or turning on more types.") + '</p>';
    return;
  }

  const tpl = el("#card-tpl");
  for (const ev of shown) {
    const node = tpl.content.cloneNode(true);
    const a = node.querySelector(".event-title a");
    a.textContent = ev.title;
    a.href = webLink(ev.url) || "#";
    plan.actions(node.querySelector(".event-main"), ev);
    showTickets(node.querySelector(".event-main"), ev);
    node.querySelector(".event-when").textContent = ev.permanent
      ? `${tr(ev.category || "Place")} · ${ev.hours ? prettyHours(ev.hours) : tr("permanent")}`
      : formatSchedule(ev);
    const distEl = node.querySelector(".event-dist");
    if (ev.distance_km != null) {
      distEl.textContent = `${ev.distance_km} km${ev.direction ? " " + ev.direction : ""}`;
      distEl.href = mapsUrl(ev);
    } else {
      distEl.remove();
    }
    node.querySelector(".event-where").textContent = ev.locality ? `· ${ev.locality}` : "";
    // Permanent places show their category+hours in the "when" line already.
    node.querySelector(".event-desc").textContent = ev.permanent ? "" : (ev.description || "");

    const type = TYPE_BY_KEY[ev.type] || TYPE_BY_KEY.unknown || { label: "Unknown", color: "#757575" };
    const typeTag = node.querySelector(".type-tag");
    typeTag.textContent = tr(type.label);
    typeTag.style.setProperty("--type-color", type.color);
    node.querySelector(".card").style.setProperty("--type-color", type.color);

    const tagWrap = node.querySelector(".event-tags");
    for (const tag of TAGS) {
      const btn = document.createElement("button");
      btn.className = "tag-btn";
      btn.dataset.tag = tag;
      btn.type = "button";
      const on = (ev.tags || []).includes(tag);
      btn.classList.toggle("on", on);
      btn.textContent = (on ? "✓ " : "+ ") + tr(TAG_LABELS[tag] || tag);
      btn.addEventListener("click", () => toggleTag(ev, tag, btn));
      tagWrap.appendChild(btn);
    }
    resultsEl.appendChild(node);
  }
}

// ------------------------------------------------------------ tag toggling
async function toggleTag(ev, tag, btn) {
  const currentlyOn = (ev.tags || []).includes(tag);
  const wasAuto = (ev.auto_tags || []).includes(tag);
  const newState = !currentlyOn;

  // optimistic UI
  ev.tags = newState
    ? Array.from(new Set([...(ev.tags || []), tag]))
    : (ev.tags || []).filter((t) => t !== tag);
  recent.updateTags(ev);
  btn.classList.toggle("on", newState);
  btn.textContent = (newState ? "✓ " : "+ ") + tr(TAG_LABELS[tag] || tag);

  try {
    await fetch(`/api/events/${ev.id}/tags`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ tag, state: newState, auto: wasAuto }),
    });
  } catch (e) {
    setStatus("Couldn't save that tag (offline?)", true);
  }
  // If a now-hidden filter excludes it, re-render to respect the filter.
  render();
}

// --------------------------------------------------------------- searching
async function search(payload, refreshKm) {
  if (el("#btn-search").disabled) return;
  setStatus("Searching for events…", false, true);
  el("#expand-range").disabled = true;
  el("#btn-search").disabled = true;
  el("#btn-geo").disabled = true;
  try {
    const resp = await fetch("/api/search", {
      method: "POST",
      headers: { "Content-Type": "application/json", Accept: "application/x-ndjson" },
      body: JSON.stringify({ ...payload, calendars: await readSubscriptions(), range_km: refreshKm ?? Number(rangeEl.value) }),
    });
    const data = await readBatches(resp, recent.preview);
    if (!resp.ok) {
      setStatus(data.error || "Search failed.", true);
      return;
    }
    reportSources(data.log || []);
    if (!data.events?.length && recent.current()?.place.lat === data.place.lat &&
        recent.current().place.lon === data.place.lon && recent.current().km === data.range_km) {
      recent.restore();
      setStatus("Refresh unavailable · showing cached results", true);
      return;
    }
    allEvents = data.events || [];
    if (recent.save(data.place,data.range_km,allEvents)) checkAlerts(recent.current());
    plan.searched(data.place, allEvents);
    tabs.searched(data.range_km, payload, allEvents);
    const near = data.place && data.place.label ? data.place.label.split(",").slice(0, 2).join(", ") : "you";
    setStatus(`${allEvents.length} results within ${data.range_km} km of ${escapeHtml(near)}.`);
    render();
  } catch (e) {
    setStatus("Network error while searching.", true);
  } finally {
    el("#expand-range").disabled = false;
    el("#btn-search").disabled = false;
    el("#btn-geo").disabled = false;
  }
}

function escapeHtml(s) {
  return String(s).replace(/[&<>"']/g, (c) =>
    ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c])
  );
}

// ------------------------------------------------------------------ events
el("#btn-search").addEventListener("click", () => {
  const name = el("#loc-name").value.trim();
  if (!name) {
    setStatus("Type a town or city, or use your device location.", true);
    return;
  }
  search({ location: name });
});

el("#loc-name").addEventListener("keydown", (e) => {
  if (e.key === "Enter") el("#btn-search").click();
});

el("#btn-geo").addEventListener("click", () => {
  if (!navigator.geolocation) {
    setStatus("This browser can't share a location. Type a place name instead.", true);
    return;
  }
  setStatus("Asking your device for its location…", false, true);
  navigator.geolocation.getCurrentPosition(
    (pos) => search({ lat: pos.coords.latitude, lon: pos.coords.longitude }),
    (err) => setStatus("Location permission denied. Type a place name instead.", true),
    { enableHighAccuracy: false, timeout: 10000, maximumAge: 300000 }
  );
});

rangeEl.addEventListener("input", () => {
  rangeVal.textContent = rangeEl.value;
  render(); // live client-side range filtering
});

document.querySelectorAll(".type-filter").forEach((c) =>
  c.addEventListener("change", () => { saveTypeFilter(); render(); })
);
["#only-kids", "#price-filter"].forEach((id) =>
  el(id).addEventListener("change", render)
);
function setAllTypes(on) {
  document.querySelectorAll(".type-filter").forEach((c) => { c.checked = on; });
  saveTypeFilter();
  render();
}
el("#types-all").addEventListener("click", () => setAllTypes(true));
el("#types-none").addEventListener("click", () => setAllTypes(false));

function onDaySlide(e) {
  // keep the two thumbs from crossing
  let a = Number(dayMinEl.value), b = Number(dayMaxEl.value);
  if (a > b) {
    if (e.target === dayMinEl) dayMaxEl.value = a;
    else dayMinEl.value = b;
  }
  updateDateUI();
  render();
}
dayMinEl.addEventListener("input", onDaySlide);
dayMaxEl.addEventListener("input", onDaySlide);

const extendEl = el("#extend-year");
if (extendEl) {
  extendEl.addEventListener("change", () => setViewWindow(extendEl.checked ? 365 : 14));
}

// ------------------------------------------------------------------ startup
(function init() {
  if (window.APP_RANGE) {
    rangeEl.value = Math.min(40, window.APP_RANGE);
    rangeVal.textContent = rangeEl.value;
  }
  loadTypeFilter();
  setViewWindow(14);   // default to a two-week view
  if (window.APP_HOME && window.APP_HOME.label) {
    el("#loc-name").value = window.APP_HOME.label.split(",")[0];
    setStatus(`Last time you searched near ${escapeHtml(window.APP_HOME.label.split(",").slice(0,2).join(", "))}. Search again to refresh.`);
  } else {
    setStatus("Share your location or type a place to start.");
  }
})();

const recent = recentSearch((place, km) => search({lat:place.lat,lon:place.lon}, km), (place, km, events) => {
  allEvents = events;
  plan.preview(place);
  tabs.searched(km, place, events);
  render();
});
const checkAlerts = personalSearch(recent, (place, km) => search({lat:place.lat,lon:place.lon}, km));
setupFilters();
setupBackup(true);
enableDemo(place => {
  allEvents = sampleRows(place);
  plan.searched(place, allEvents);
  tabs.searched(Number(el("#range").value), place, allEvents);
  setStatus(tr("Demo · sample events"));
  render();
});
recent.check();
