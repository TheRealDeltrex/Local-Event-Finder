// Shared by the Flask and GitHub Pages clients.
function localDate(iso) {
  // Date-only ISO strings otherwise default to UTC in JavaScript.
  return new Date(iso?.length === 10 ? iso + "T00:00:00" : iso || NaN);
}

function matchesDates(ev, lo, hi, now = new Date()) {
  if (ev.permanent) return true;
  const first = new Date(now), after = new Date(now);
  first.setHours(0, 0, 0, 0);
  first.setDate(first.getDate() + lo);
  after.setHours(0, 0, 0, 0);
  after.setDate(after.getDate() + hi + 1);
  const start = localDate(ev.start), end = localDate(ev.end);
  if (start >= after) return false;
  if (isNaN(end)) return isNaN(start) || start >= first;
  if (ev.end.length === 10) return end >= first;
  return end > now && end > first;
}

function formatSchedule(ev) {
  const start = localDate(ev.start), end = localDate(ev.end);
  const time = { hour: "2-digit", minute: "2-digit" };
  const date = { weekday: "short", day: "numeric", month: "short" };
  const format = (d, iso) => d.toLocaleString(uiLocale, iso.length === 10 ? date : { ...date, ...time });
  let label = isNaN(start) ? tr("Date TBC") : format(start, ev.start);
  if (end > start) {
    const sameDay = start.toDateString() === end.toDateString();
    label += " – " + (sameDay ? end.toLocaleTimeString(uiLocale, time) : format(end, ev.end));
  }
  return ev.postponed ? tr("Postponed") + " · " + label : label;
}

function setupResults(render, repeatSearch) {
  const tabs = Array.from(document.querySelectorAll('[role="tab"]'));
  const range = document.querySelector("#range");
  const expand = document.querySelector("#expand-range");
  const panel = document.querySelector("#results");
  let searchedKm = null, origin, permanent = false;

  function select(index) {
    permanent = index === 1;
    tabs.forEach((tab, i) => {
      tab.setAttribute("aria-selected", String(index === i));
      tab.tabIndex = index === i ? 0 : -1;
    });
    panel.setAttribute("aria-labelledby", tabs[index].id);
    document.querySelector("#date-controls").hidden = permanent;
    document.getElementById("place-options").hidden = !permanent;
    document.getElementById("event-options").hidden = permanent;
    render();
  }

  tabs.forEach((tab, i) => {
    tab.onclick = () => select(i);
    tab.onkeydown = (event) => {
      const next = { ArrowLeft: 1 - i, ArrowRight: 1 - i, Home: 0, End: 1 }[event.key];
      if (next === undefined) return;
      event.preventDefault();
      tabs[next].focus();
      select(next);
    };
  });

  function updateRange() {
    expand.hidden = searchedKm === null || Number(range.value) <= searchedKm;
    expand.textContent = `${tr("Results cover")} ${searchedKm} km · ${tr("Search")} ${range.value} km`;
  }
  range.addEventListener("input", updateRange);
  expand.onclick = () => repeatSearch(origin);

  return {
    accepts: ev => Boolean(ev.permanent) === permanent,
    searched(km, location, events) {
      searchedKm = km;
      origin = location;
      updateRange();
      const places = events.filter(ev => ev.permanent).length;
      tabs[0].textContent = `${tr("Scheduled events")} (${events.length - places})`;
      tabs[1].textContent = `${tr("Permanent places")} (${places})`;
    },
  };
}

function webLink(value) {
  try {
    const url = new URL(value);
    return ["https:", "http:"].includes(url.protocol) ? url.href : "";
  } catch { return ""; }
}

function matchesPrice(ev, filter) {
  if (ev.permanent || filter === "all") return true;
  const offers = ev.tickets || [];
  if (filter === "unknown") return !offers.some(t => t.low != null);
  return offers.some(t => filter === "free" ? t.low === 0 : t.low > 0 || t.high > 0);
}

function showTickets(container, ev) {
  if (ev.permanent) return;
  const block = document.createElement("div");
  block.className = "ticket-info";
  function link(parent, url, label) {
    if (!webLink(url)) return;
    const a = document.createElement("a");
    a.href = webLink(url);
    a.target = "_blank";
    a.rel = "noopener";
    a.textContent = label;
    parent.append(a);
  }
  for (const t of ev.tickets?.length ? ev.tickets : [{}]) {
    const row = document.createElement("div");
    let price = "Price unknown";
    if (t.low != null) {
      const range = t.high > t.low;
      price = t.low === 0 && !range ? "Free" :
        [range ? t.low + "–" + t.high : t.low, t.currency || "(currency unknown)"].join(" ");
    }
    const status = (t.availability || "").replace(/([a-z])([A-Z])/g, "$1 $2");
    if (germanUI) price = tr(price).replace("(currency unknown)", tr("(currency unknown)")).replaceAll(".", ",");
    row.append(status ? price + " · " + tr(status) : price);
    link(row, t.url, "Tickets");
    block.append(row);
  }
  for (const url of ev.alternatives || []) {
    if (webLink(url)) link(block, url, new URL(url).hostname);
  }
  container.append(block);
}

function quickDates(key, day = new Date().getDay()) {
  const saturday = (6 - day + 7) % 7;
  const weekend = day === 0 ? [0, 0] : [saturday, saturday + 1];
  return { today: [0, 0], tomorrow: [1, 1], weekend, week: [0, 6] }[key];
}

function calendarFile(ev) {
  const start = localDate(ev.start), end = localDate(ev.end);
  if (ev.permanent || ev.postponed || isNaN(start)) return "";
  const escape = s => String(s).replace(/\\/g, "\\\\").replace(/\r\n?|\n/g, "\\n").replace(/[,;]/g, "\\$&");
  const utc = d => d.toISOString().replace(/[-:]/g, "").split(".")[0] + "Z";
  const day = d => [d.getFullYear(), d.getMonth()+1, d.getDate()].map(x => String(x).padStart(2,"0")).join("");
  const lines = ["BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Local Events Finder//EN", "BEGIN:VEVENT",
    "UID:" + escape(ev.id) + "@local-event-finder", "DTSTAMP:" + utc(new Date()), "SUMMARY:" + escape(ev.title)];
  if (ev.start.length === 10) {
    const until = end >= start ? end : new Date(start);
    until.setDate(until.getDate()+1);
    lines.push("DTSTART;VALUE=DATE:" + day(start), "DTEND;VALUE=DATE:" + day(until));
  } else {
    lines.push("DTSTART:" + utc(start));
    if (ev.end?.length === 10) end.setDate(end.getDate()+1);
    if (end > start) lines.push("DTEND:" + utc(end));
  }
  if (ev.address) lines.push("LOCATION:" + escape(ev.address));
  if (webLink(ev.url)) lines.push("URL:" + webLink(ev.url));
  lines.push("END:VEVENT", "END:VCALENDAR");
  return lines.map(line => {
    let out = "", bytes = 0;
    for (const c of line) {
      const n = encodeURIComponent(c).split("%").length - 1 || 1;
      if (bytes + n > 75) { out += "\r\n "; bytes = 1; }
      out += c;
      bytes += n;
    }
    return out;
  }).join("\r\n") + "\r\n";
}

function planner(render, searchHere) {
  const byId = id => document.getElementById(id);
  const saved = byId("saved-only"), mapToggle = byId("show-map"), frame = byId("map-frame");
  const key = "lef_favorites_v1";
  let favorites = new Map(), center = null, data;
  try {
    const list = JSON.parse(localStorage.getItem(key) || "[]");
    favorites = new Map(list.map(ev => [ev.id,ev]));
  } catch { /* Corrupt or unavailable storage. */ }
  function persist(next) {
    try {
      localStorage.setItem(key, JSON.stringify([...next.values()]));
      favorites = next;
    } catch { byId("status").textContent = tr("Could not save favorites on this device."); }
  }
  function updateMap() {
    if (mapToggle.checked && frame.contentWindow?.updateMap) frame.contentWindow.updateMap(data);
  }
  frame.onload = updateMap;
  saved.onchange = mapToggle.onchange = render;
  byId("search-here").onclick = () => {
    if (!frame.contentWindow?.mapCenter || byId("btn-search").disabled) return;
    saved.checked = false;
    searchHere(...frame.contentWindow.mapCenter());
  };
  for (const btn of document.querySelectorAll("[data-period]")) {
    btn.onclick = () => {
      const [a,b] = quickDates(btn.dataset.period);
      byId("day-min").value = a;
      byId("day-max").value = b;
      updateDateUI();
      render();
    };
  }
  return {
    preview(place) { center = [place.lat, place.lon]; },
    searched(place, events) {
      center = Number.isFinite(place?.lat) && Number.isFinite(place?.lon) ? [place.lat,place.lon] : null;
      saved.checked = false;
      const next = new Map(favorites);
      for (const ev of events) if (next.has(ev.id)) next.set(ev.id, ev);
      if (next.size) persist(next);
    },
    results(filtered, tabs) {
      const ranked = byId("for-you").checked && !saved.checked;
      byId("rank-note").hidden = !ranked || favorites.size > 0;
      const candidates = saved.checked ? [...favorites.values()].filter(tabs.accepts)
        : ranked ? favoriteOrder(filtered, favorites.values()) : filtered;
      const rows = refine(candidates,readFilters());
      byId("saved-count").textContent = favorites.size;
      byId("saved-note").hidden = !saved.checked;
      byId("map-panel").hidden = !mapToggle.checked;
      if (mapToggle.checked) {
        data = { center: saved.checked ? null : center, km: Number(byId("range").value),
          de: document.documentElement.lang === "de",
          points: rows.map(e => ({lat:e.lat,lon:e.lon,title:e.title,start:e.start,
            color: TYPE_BY_KEY[e.type]?.color || "#627589"})) };
        if (!frame.hasAttribute("src")) frame.src = frame.dataset.url;
        updateMap();
      }
      return rows;
    },
    actions(container, ev) {
      const access = [ev.wheelchair && tr("Wheelchair accessible"),ev.accessible_wc && tr("Accessible toilets")].filter(Boolean);
      if (access.length) {
        const label = document.createElement("small");
        label.textContent = access.join(" · ");
        container.append(label);
      }
      if (!saved.checked && byId("for-you").checked && ev.type !== "unknown" &&
          !favorites.has(ev.id) && [...favorites.values()].some(f => f.type === ev.type)) {
        const reason = document.createElement("div");
        reason.className = "recommendation";
        reason.textContent = tr("Based on your favorites");
        container.append(reason);
      }
      const row = document.createElement("div");
      row.className = "plan-actions";
      const button = document.createElement("button");
      button.type = "button";
      button.className = "tag-btn";
      const active = favorites.has(ev.id);
      button.textContent = tr(active ? "★ Saved" : "☆ Save");
      button.setAttribute("aria-pressed", active);
      button.onclick = () => {
        const next = new Map(favorites);
        if (active) next.delete(ev.id); else next.set(ev.id,ev);
        persist(next);
        render();
      };
      if (ev.source !== "Sample") row.append(button);
      const file = calendarFile(ev);
      if (file && ev.source !== "Sample") {
        const link = document.createElement("a");
        link.href = "data:text/calendar;charset=utf-8," + encodeURIComponent(file);
        link.download = "event.ics";
        link.textContent = tr("Add to calendar");
        row.append(link);
      }
      container.append(row);
    }
  };
}

// Only completed, real searches are persisted. A preview is never a cache hit.
function recentSearch(repeat, display) {
  const key = "lef_recent_v1", autoKey = "lef_auto_v1";
  const auto = document.getElementById("auto-refresh");
  const info = document.getElementById("cache-info");
  const refresh = document.getElementById("refresh");
  const clear = document.getElementById("clear-cache");
  const historyKey = "lef_other_areas";
  let last = null, attempt = 0, others = [];
  function select(snapshot) {
    others = [last, ...others].filter(s => s &&
      (s.place.lat !== snapshot.place.lat || s.place.lon !== snapshot.place.lon)).slice(0,2);
    last = snapshot;
    controls();
    try {
      localStorage.removeItem(historyKey);
      localStorage.setItem(key,JSON.stringify(last));
      while (others.length) {
        try { localStorage.setItem(historyKey,JSON.stringify(others)); break; }
        catch { others.pop(); }
      }
      controls();
    } catch { info.textContent += " · " + tr("Not saved offline"); }
  }
  try {
    auto.checked = localStorage.getItem(autoKey) === "true";
    const value = JSON.parse(localStorage.getItem(key));
    others = JSON.parse(localStorage.getItem(historyKey) || "[]").filter(s => s?.place && Array.isArray(s.events)).slice(0,2);
    if (value?.place?.label && Array.isArray(value.events) && value.time && value.km) last = value;
  } catch { /* Continue without storage. */ }

  function controls() {
    const areas = document.getElementById("recent-areas");
    areas.replaceChildren();
    for (const snapshot of others) {
      const button = document.createElement("button");
      button.type = "button";
      button.className = "tag-btn";
      button.textContent = tr("Showing cached results")+" · "+snapshot.place.label+" · "+snapshot.km+" km";
      button.onclick = () => {
        if (document.getElementById("btn-search").disabled) return;
        select(snapshot);
        document.getElementById("saved-only").checked = false;
        reportSources([]);
        restore();
      };
      areas.append(button);
    }
    clear.hidden = refresh.hidden = !last;
    info.textContent = last ? tr("Last update") + " · " + last.place.label + " · " + last.km +
      " km · " + new Date(last.time).toLocaleString(uiLocale) : "";
  }
  function restore() {
    if (!last) return;
    document.getElementById("range").value = last.km;
    document.getElementById("range-val").textContent = last.km;
    document.getElementById("loc-name").value = last.place.city || last.place.label.split(",")[0];
    display(last.place, last.km, last.events);
    setStatus(tr("Showing cached results"));
  }
  function update() {
    if (!last || document.getElementById("btn-search").disabled) return;
    attempt = Date.now();
    repeat(last.place, last.km);
  }
  function check() {
    if (last && auto.checked && !document.hidden && navigator.onLine !== false &&
        !document.getElementById("saved-only").checked &&
        Date.now() - Math.max(last.time, attempt) >= 3 * 3600000) update();
  }
  auto.onchange = () => {
    try { localStorage.setItem(autoKey, String(auto.checked)); } catch {}
    check();
  };
  refresh.onclick = update;
  clear.onclick = () => {
    last = null;
    others = [];
    localStorage.removeItem(historyKey);
    localStorage.removeItem(key);
    controls();
  };
  controls();
  restore();
  window.setInterval(check, 60000);
  document.addEventListener("visibilitychange", check);
  window.addEventListener("online", check);
  return {
    check,
    restore,
    current: () => last,
    updateTags(event) {
      const row = last?.events.find(e => e.id === event.id);
      if (!row) return;
      row.tags = event.tags;
      try { localStorage.setItem(key, JSON.stringify(last)); } catch {}
    },
    save(place, km, events) {
      if (!events.length || events.some(e => e.source === "Sample")) return;
      select({place, km, events, time:Date.now()});
      return true;
    },
    preview(place, km, events) {
      if (!events.length || (last && last.place.lat === place.lat && last.place.lon === place.lon && last.km === km)) return;
      display(place, km, events);
      setStatus(tr("Partial results · still searching…"), false, true);
    },
  };
}

async function readBatches(response, preview) {
  if (!response.headers?.get("content-type")?.includes("application/x-ndjson")) return response.json();
  const reader = response.body.getReader(), decoder = new TextDecoder();
  let buffer = "";
  while (true) {
    const {value,done} = await reader.read();
    buffer += decoder.decode(value, {stream:!done});
    const lines = buffer.split("\n");
    buffer = lines.pop();
    for (const line of lines) {
      if (!line) continue;
      const batch = JSON.parse(line);
      if (batch.final) return batch;
      preview(batch.place, batch.range_km, batch.events);
    }
    if (done) throw Error("Incomplete search response");
  }
}
