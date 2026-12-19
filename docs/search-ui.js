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
  const format = (d, iso) => d.toLocaleString(undefined, iso.length === 10 ? date : { ...date, ...time });
  let label = isNaN(start) ? "Date TBC" : format(start, ev.start);
  if (end > start) {
    const sameDay = start.toDateString() === end.toDateString();
    label += " – " + (sameDay ? end.toLocaleTimeString(undefined, time) : format(end, ev.end));
  }
  return ev.postponed ? "Postponed · " + label : label;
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
    expand.textContent = `Results cover ${searchedKm} km · Search ${range.value} km`;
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
      tabs[0].textContent = `Scheduled events (${events.length - places})`;
      tabs[1].textContent = `Permanent places (${places})`;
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
    row.append(status ? price + " · " + status : price);
    link(row, t.url, "Tickets");
    block.append(row);
  }
  for (const url of ev.alternatives || []) {
    if (webLink(url)) link(block, url, new URL(url).hostname);
  }
  container.append(block);
}
