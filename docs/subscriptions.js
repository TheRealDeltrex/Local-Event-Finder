const subscriptions = (() => {
  const key = "lef_calendars", get = id => document.getElementById(id);
  let urls = [];
  function valid(s) {
    try {
      const url = new URL(s);
      return url.protocol === "https:" && !url.username && !url.password;
    } catch { return false; }
  }
  try { urls = JSON.parse(localStorage.getItem(key) || "[]").filter(valid).slice(0,5); } catch {}
  function update(next) {
    try {
      localStorage.setItem(key,JSON.stringify(next));
      urls = next;
      draw();
      get("feed-info").textContent = tr("Subscription saved");
    } catch { get("feed-info").textContent = tr("Could not save search"); }
  }
  function draw() {
    get("feeds").replaceChildren();
    urls.forEach((url,i) => {
      const row = document.createElement("div"), button = document.createElement("button");
      row.textContent = "ICS "+(i+1)+" · "+new URL(url).hostname+" ";
      button.type = "button";
      button.className = "tag-btn";
      button.textContent = tr("Remove");
      button.onclick = () => update(urls.filter(u => u !== url));
      row.append(button);
      get("feeds").append(row);
    });
  }
  get("subscribe").onclick = () => {
    const input = get("feed-url"), url = input.value.trim();
    if (!valid(url) || urls.includes(url) || urls.length >= 5) {
      get("feed-info").textContent = tr("Enter a new HTTPS URL (maximum five)");
      return;
    }
    update([...urls,url]);
    input.value = "";
  };
  draw();
  return () => urls;
})();

async function readSubscriptions() {
  return Promise.all(subscriptions().map(async url => {
    try {
      const response = await fetch(url,{credentials:"omit",referrerPolicy:"no-referrer",
        redirect:"error", signal:AbortSignal.timeout(10000)});
      if (!response.ok || Number(response.headers.get("content-length")) > 1000000) return "";
      const reader = response.body.getReader(), decoder = new TextDecoder();
      let bytes = 0, text = "";
      while (true) {
        const {done,value} = await reader.read();
        if (done) break;
        bytes += value.length;
        if (bytes > 1000000) { await reader.cancel(); return ""; }
        text += decoder.decode(value,{stream:true});
      }
      return text.includes("BEGIN:VCALENDAR") ? text + decoder.decode() : "";
    } catch { return ""; }
  }));
}

function reportSources(log) {
  const failed = log.filter(line => /could not fetch|unavailable|failed/i.test(line));
  document.getElementById("source-report").textContent = failed.length ?
    tr("Unavailable sources")+" · "+failed.map(s => s.split(/:| unavailable/)[0]).join(", ") : "";
  const list = document.getElementById("log");
  list.replaceChildren(...log.map(line => {
    const li = document.createElement("li");
    li.textContent = line;
    return li;
  }));
}

function sampleRows(place) {
  return ["Jazz concert","Farmers market","Open-air cinema"].map((title,i) => ({
    id:"sample-"+i, source:"Sample", title:"Demo · "+title, type:["music","market","cinema"][i],
    distance_km:0.2*(i+1), lat:place.lat+0.0018*(i+1), lon:place.lon, tags:[], auto_tags:[],
    start:new Date(Date.now()+86400000*(i+1)).toISOString(), url:"", description:"", venue:""
  }));
}

function enableDemo(show) {
  const get = id => document.getElementById(id);
  get("demo").onclick = () => {
    if (get("btn-search").disabled) return;
    get("saved-only").checked = false;
    get("events-tab").click();
    reportSources([]);
    show({label:"Demo",city:"Demo",lat:49.035,lon:11.475});
  };
}
