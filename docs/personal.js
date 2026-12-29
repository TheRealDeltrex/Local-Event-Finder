// Saved searches hold filter settings and previously matched IDs, never a remote account.
function savedMatches(rule, events) {
  return events.filter(e => e.source !== "Sample" && Boolean(e.permanent) === rule.places &&
    e.distance_km <= rule.km && !rule.hidden.includes(e.type || "unknown") &&
    (!rule.kids || e.tags?.includes("kids")) && matchesPrice(e,rule.price) &&
    matchesDates(e,rule.lo,rule.hi) && advancedMatch(e,rule.filters));
}

function matchingArea(rule, snapshot) {
  return rule.km <= snapshot.km && rule.place.lat === snapshot.place.lat &&
    rule.place.lon === snapshot.place.lon;
}

function favoriteOrder(rows, favorites) {
  const counts = new Map();
  for (const f of favorites) {
    if (f.type && f.type !== "unknown") counts.set(f.type,(counts.get(f.type) || 0) + 1);
  }
  return [...rows].sort((a,b) => (counts.get(b.type) || 0) - (counts.get(a.type) || 0));
}

async function notifyMatches(body) {
  if (!("Notification" in window) || Notification.permission !== "granted") return;
  try {
    const registration = await navigator.serviceWorker?.getRegistration();
    if (registration) await registration.showNotification("Local Events Finder", {body});
    else new Notification("Local Events Finder", {body});
  } catch { /* The same message remains visible in the app. */ }
}

function personalSearch(recent, repeat) {
  const get = id => document.getElementById(id);
  const key = "lef_rules_v1", list = get("rules");
  let rules = [];
  try {
    rules = JSON.parse(localStorage.getItem(key) || "[]");
    get("for-you").checked = localStorage.getItem("lef_rank") === "yes";
  } catch {}
  get("for-you").onchange = () => {
    render();
    try { localStorage.setItem("lef_rank", get("for-you").checked ? "yes" : "no"); } catch {}
  };
  function persist() {
    try { localStorage.setItem(key,JSON.stringify(rules)); }
    catch { get("alerts").textContent = tr("Could not save search"); }
    draw();
  }
  function apply(rule) {
    if (get("btn-search").disabled) return;
    get("loc-name").value = rule.place.city || rule.place.label.split(",")[0];
    get("range").value = get("range-val").textContent = rule.km;
    get("range").dispatchEvent(new Event("input"));
    applyFilters(rule.filters);
    get("only-kids").checked = rule.kids;
    get("price-filter").value = rule.price;
    get("saved-only").checked = false;
    get("extend-year").checked = rule.extended;
    setViewWindow(rule.extended ? 365 : 14);
    get("day-min").value = rule.lo;
    get("day-max").value = rule.hi;
    updateDateUI();
    for (const c of document.querySelectorAll(".type-filter")) c.checked = !rule.hidden.includes(c.value);
    saveTypeFilter();
    get(rule.places ? "places-tab" : "events-tab").click();
    repeat(rule.place,rule.km);
  }
  function draw() {
    list.replaceChildren();
    for (const rule of rules) {
      const row = document.createElement("div");
      row.className = "plan-actions";
      function button(label, fn) {
        const node = document.createElement("button");
        node.type = "button";
        node.className = "tag-btn";
        node.textContent = label;
        node.onclick = fn;
        row.append(node);
        return node;
      }
      button(rule.name + " · " + rule.km + " km", () => apply(rule));
      const toggle = button(tr(rule.alert ? "Alerts on" : "Alerts off"), async () => {
        rule.alert = !rule.alert;
        persist();
        if (rule.alert && "Notification" in window && Notification.permission === "default") {
          try { await Notification.requestPermission(); } catch {}
        }
        if (rule.alert && (!("Notification" in window) || Notification.permission !== "granted"))
          get("alerts").textContent = tr("In-app alerts only");
      });
      toggle.setAttribute("aria-pressed",rule.alert);
      button(tr("Remove"), () => { rules = rules.filter(r => r !== rule); persist(); });
      list.append(row);
    }
  }
  get("save-search").onclick = () => {
    const snapshot = recent.current();
    const km = Number(get("range").value);
    if (!snapshot || snapshot.events !== allEvents || km > snapshot.km || get("btn-search").disabled || get("saved-only").checked) {
      get("alerts").textContent = tr("Run this search first");
      return;
    }
    const places = get("places-tab").getAttribute("aria-selected") === "true";
    const rule = {
      name: get("search-name").value.trim() || snapshot.place.label.split(",")[0] + " · " +
        tr(places ? "Permanent places" : "Scheduled events"),
      place: snapshot.place, km, places, filters:readFilters(), price:get("price-filter").value, kids:get("only-kids").checked,
      lo:Number(get("day-min").value), hi:Number(get("day-max").value), extended:get("extend-year").checked,
      hidden:[...document.querySelectorAll(".type-filter:not(:checked)")].map(c => c.value), alert:false
    };
    rule.seen = savedMatches(rule, snapshot.events).map(e => e.id);
    rules.push(rule);
    get("search-name").value = "";
    get("alerts").textContent = tr("Search saved");
    persist();
  };
  draw();
  render();
  return snapshot => {
    const messages = [];
    for (const rule of rules) {
      if (!matchingArea(rule,snapshot)) continue;
      const matches = savedMatches(rule,snapshot.events);
      const known = new Set(rule.seen), fresh = matches.filter(e => !known.has(e.id));
      for (const e of fresh) known.add(e.id);
      rule.seen = [...known].slice(-3000);
      if (rule.alert && fresh.length)
        messages.push(rule.name + " · " + tr("New matches") + " (" + fresh.length + ") · " + fresh[0].title);
    }
    if (rules.length) persist();
    get("alerts").textContent = messages.join(" / ");
    if (messages.length) notifyMatches(messages.join(" / "));
  };
}