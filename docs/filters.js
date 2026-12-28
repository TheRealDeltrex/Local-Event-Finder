// Simple OSM hours only. Unsupported schedules never count as a confirmed match.
function openAt(hours, when, wholeDay = false) {
  if (!hours || isNaN(+when)) return false;
  if (hours.trim() === "24/7") return true;
  const names = ["Mo","Tu","We","Th","Fr","Sa","Su"];
  const day = (when.getDay()+6)%7, now = when.getHours()*60+when.getMinutes();
  const schedule = Array.from({length:7}, () => []);
  const clock = s => Number(s.slice(0,2))*60 + Number(s.slice(3));
  for (const part of hours.split(";")) {
    const m = /^(?:([A-Za-z,-]+)\s+)?(.+)$/.exec(part.trim());
    if (!m) return false;
    const days = new Set();
    for (const range of (m[1] || "Mo-Su").split(",")) {
      const [a,b=a,...extra] = range.split("-");
      if (extra.length || !names.includes(a) || !names.includes(b)) return false;
      for (let d=names.indexOf(a);;d=(d+1)%7) {
        days.add(d);
        if (d===names.indexOf(b)) break;
      }
    }
    const spans = [];
    if (!["off","closed"].includes(m[2])) {
      for (const span of m[2].split(",")) {
        const times = /^([01]\d|2[0-3]):[0-5]\d-(?:[01]\d|2[0-3]):[0-5]\d$|^(?:[01]\d|2[0-3]):[0-5]\d-24:00$/.test(span.trim());
        if (!times) return false;
        const [start,end] = span.trim().split("-").map(clock);
        if (start===end) return false;
        spans.push([start,end]);
      }
    }
    for (const d of days) schedule[d] = spans;
  }
  return schedule[day].some(([a,b]) => wholeDay || (now>=a && (a>b || now<b))) ||
    schedule[(day+6)%7].some(([a,b]) => a>b && b>0 && (wholeDay || now<b));
}

const filterIds = ["query","exclude","setting","wheelchair","toilets","maxprice","currency","opennow","visit","order"];
function readFilters() {
  const values = {};
  for (const key of filterIds) {
    const el = document.getElementById("adv-"+key);
    values[key] = el.type==="checkbox" ? el.checked : el.value.trim();
  }
  return values;
}
function applyFilters(f = {}) {
  for (const key of filterIds) {
    const el = document.getElementById("adv-"+key);
    if (el.type==="checkbox") el.checked = Boolean(f[key]);
    else el.value = f[key] ?? (key==="currency" ? "EUR" : "");
  }
}
function offerCost(e,f) {
  let cost = Infinity;
  for (const t of e.tickets || []) {
    if (t.low === 0 || (t.low != null && t.currency === (f.currency || "EUR").toUpperCase()))
      cost = Math.min(cost,t.low);
  }
  return cost;
}
function searchText(e) {
  return [e.title,e.description,e.venue,e.address,e.locality,e.category,e.type,e.source,...(e.tags || [])]
    .join(" ").toLowerCase();
}
function advancedMatch(e,f,now = new Date()) {
  if (!f) return true;
  const text = searchText(e);
  if (!(f.query || "").toLowerCase().split(/\s+/).every(word => text.includes(word))) return false;
  if ((f.exclude || "").toLowerCase().split(",").some(word => word.trim() && text.includes(word.trim()))) return false;
  if (f.wheelchair && !e.wheelchair || f.toilets && !e.accessible_wc) return false;
  if (f.setting) {
    const inside = e.setting ? e.setting==="indoor" : /\b(indoor|indoors|drinnen)\b/.test(text);
    const outside = e.setting ? e.setting==="outdoor" : /\b(outdoors?|open[ -]?air|im freien|draußen|freiluft)\b/.test(text);
    if (f.setting==="indoor" ? !inside : !outside) return false;
  }
  if (!e.permanent) return !f.maxprice || offerCost(e,f) <= Number(f.maxprice.replace(",","."));
  return (!f.opennow || openAt(e.hours,now)) && (!f.visit || openAt(e.hours,localDate(f.visit),true));
}
function refine(rows,f) {
  const result = rows.filter(e => advancedMatch(e,f));
  if (!f.order) return result;
  const words = f.query.toLowerCase().split(/\s+/).filter(Boolean);
  function score(e) {
    if (f.order==="distance") return e.distance_km ?? Infinity;
    if (f.order==="date") return +localDate(e.start) || Infinity;
    if (f.order==="price") return offerCost(e,f);
    const title = e.title.toLowerCase();
    return -(title.includes(f.query.toLowerCase()) ? 5 : 0) -
      words.reduce((n,w) => n+(title.includes(w) ? 2 : (e.venue || "").toLowerCase().includes(w) ? 1 : 0),0);
  }
  return result.sort((a,b) => score(a)-score(b));
}
function setupFilters() {
  const controls = document.getElementById("advanced");
  controls.addEventListener("input", () => render());
  document.getElementById("reset-advanced").onclick = () => { applyFilters(); render(); };
  window.setInterval(() => {
    if (!document.hidden && document.getElementById("adv-opennow").checked) render();
  },60000);
}

async function personalData(flask) {
  const read = (key,def) => JSON.parse(localStorage.getItem("lef_"+key) || def);
  const local = {tags:read("tags","{}"),rangeKm:Number(document.getElementById("range").value)};
  if (flask) {
    const response = await fetch("/api/backup",{cache:"no-store"});
    if (!response.ok) throw Error();
    Object.assign(local,await response.json());
  }
  return {format:1,client:flask ? "flask" : "pages",...local,
    favorites:read("favorites_v1","[]"), searches:read("rules_v1","[]"),
    hiddenTypes:read("hidden_types","[]"), filters:readFilters(),
    personalized:localStorage.getItem("lef_rank")==="yes",
    autoRefresh:localStorage.getItem("lef_auto_v1")==="true", language:uiLocale};
}
function setupBackup(flask) {
  const status = document.getElementById("backup-status");
  document.getElementById("backup").onclick = async () => {
    status.textContent = "";
    try {
      const file = new Blob([JSON.stringify(await personalData(flask),null,2)],{type:"application/json"});
      const link = document.createElement("a");
      link.download = "LocalEventFinder.json";
      link.href = URL.createObjectURL(file);
      link.click();
      setTimeout(() => URL.revokeObjectURL(link.href),30000);
    } catch { status.textContent = tr("Export failed"); }
  };
}
