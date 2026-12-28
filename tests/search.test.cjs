// Run from the repository root with Node 20+, jsdom and the Flask dependencies.
const { test } = require("node:test");
const assert = require("node:assert/strict");
const { readFileSync } = require("node:fs");
const { execFileSync } = require("node:child_process");
const { JSDOM } = require("jsdom");
const read = path => readFileSync(path, "utf8");

function load(browser, language = "en") {
  const html = browser ? read("docs/app.html") : execFileSync("python", ["-c",
    "import app,sys; sys.stdout.buffer.write(app.app.test_client().get('/').data)"]);
  const dom = new JSDOM(html, { url: "https://example.org/", runScripts: "outside-only" });
  const { window } = dom;
  window.localStorage.setItem("lef_language", language);
  window.localStorage.setItem("lef_geo", '{"venue":null}');
  for (const script of window.document.scripts) {
    const path = new URL(script.src || window.location).pathname;
    new (require("node:vm").Script)(!script.src ? script.textContent :
      read(path.startsWith("/static/") ? path.slice(1) : "docs" + path)).runInContext(dom.getInternalVMContext());
  }
  return window;
}

for (const browser of [true, false]) {
  test((browser ? "Pages" : "Flask") + " tabs and expanded searches", async () => {
    const w = load(browser);
    const get = id => w.document.getElementById(id);
    const place = { label: "Test", lat: 52, lon: 9 };
    const calls = [];
    function results(origin, km) {
      calls.push([origin.lat, origin.lon, km]);
      return [
        { id: "1", title: "Concert", tickets: [{low: 12, currency: "EUR", url: "https://tickets.example/"}], type: "music", distance_km: 1, tags: [] },
        { id: "2", title: "Garden", type: "park", permanent: true, distance_km: 2, tags: [] },
      ];
    }
    w.runSearch = results;
    w.fetch = async (_, options) => {
      const body = JSON.parse(options.body);
      return { ok: true, json: () => ({ events: results(body, body.range_km), place, range_km: body.range_km }) };
    };
    get("range").value = 5;
    await w.search(browser ? () => place : place);
    assert.match(get("results").textContent, /Concert/);
    assert.doesNotMatch(get("results").textContent, /Garden/);
    assert.match(get("results").textContent, /12 EUR/);
    assert.equal(get("results").querySelector(".ticket-info a").href, "https://tickets.example/");
    get("price-filter").value = "free";
    get("price-filter").dispatchEvent(new w.Event("change"));
    assert.doesNotMatch(get("results").textContent, /Concert/);
    get("places-tab").click();
    get("results").querySelector(".plan-actions button").click();
    assert.equal(JSON.parse(w.localStorage.getItem("lef_favorites_v1"))[0].title, "Garden");
    get("saved-only").click();
    assert.match(get("results").textContent, /Garden/);
    get("results").querySelector(".plan-actions button").click();
    assert.match(get("results").textContent, /No favorites/);
    get("saved-only").click();
    w.document.querySelector('[data-period="week"]').click();
    assert.equal(get("day-max").value, "6");
    assert.equal(get("date-controls").hidden, true);
    assert.match(get("results").textContent, /Garden/);
    assert.doesNotMatch(get("results").textContent, /Concert/);
    get("range").value = 20;
    get("range").dispatchEvent(new w.Event("input"));
    assert.equal(get("expand-range").hidden, false);
    await get("expand-range").onclick();
    assert.deepEqual(calls, [[52, 9, 5], [52, 9, 20]]);
    assert.equal(get("expand-range").hidden, true);
    assert.match(get("results").textContent, /Garden/);
    get("places-tab").dispatchEvent(new w.KeyboardEvent("keydown", { key: "ArrowLeft" }));
    assert.equal(get("date-controls").hidden, false);
    assert.equal(get("price-filter").value, "free");
    get("price-filter").value = "paid";
    get("price-filter").dispatchEvent(new w.Event("change"));
    assert.match(get("results").textContent, /Concert/);
    w.close();
  });
}

test("calendar overlap, date-only ends, expired listings and DST", () => {
  const w = load(true);
  const check = (start, end, lo = 0, hi = 0) =>
    w.matchesDates({start, end}, lo, hi, new Date(2026, 2, 28, 12));
  assert.ok(check("2026-03-25", "2026-03-28"));
  assert.ok(check("2026-03-25", "2026-03-30", 2, 2));
  assert.ok(!check("2026-03-28T09:00", "2026-03-28T10:00"));
  assert.ok(!check("2026-03-27", ""));
  assert.ok(check("2026-03-28", ""));
  assert.ok(!check("2026-03-28", "2026-03-29T00:00", 1, 1));
  assert.ok(check("2026-03-30T00:00", "", 2, 2));
  w.close();
});

test("Pages skips cancellations, labels postponements and retries failed geocoding", async () => {
  const w = load(true);
  const events = ["Cancelled", "Postponed"].map(name => ({
    "@type": "Event", name, eventStatus: "https://schema.org/Event" + name
  }));
  const found = w.extractEvents('<script type="application/ld+json">' + JSON.stringify(events) + '</script>', "Test");
  assert.equal(found.length, 1);
  assert.match(w.formatSchedule(found[0]), /Postponed/);
  let attempts = 0;
  w.nominatim = async () => {
    if (++attempts === 1) throw Error("offline");
    return [{ lat: "52", lon: "9" }];
  };
  assert.equal(await w.geocode("venue"), null);
  assert.equal((await w.geocode("venue")).lat, 52);
  assert.equal((await w.geocode("venue")).lon, 9);
  assert.equal(attempts, 2);
  w.close();
});

test("Pages parses nested offers and keeps separate times, venues and distances", () => {
  const w = load(true);
  const html = '<script type="application/ld+json">' + read("tests/fixtures/listings.json") + '</script>';
  const listings = w.extractEvents(html, "Test");
  assert.equal(listings.length, 5);
  const events = w.deduplicate(listings);
  assert.equal(events.length, 4);
  const [jazz, distant, later, studio] = events;
  assert.equal(jazz.alternatives[0], "https://second.example/jazz");
  assert.ok(w.matchesPrice(jazz, "paid") && w.matchesPrice(jazz, "free"));
  assert.ok(w.matchesPrice(distant, "unknown") && !w.matchesPrice(distant, "free"));
  assert.equal(distant.tickets[0].url, "");
  assert.ok(w.matchesPrice(studio, "free"));
  const card = w.document.createElement("div");
  w.showTickets(card, jazz);
  assert.match(card.textContent, /12.5–28 EUR · In Stock/);
  assert.equal(card.querySelector("a").href, "https://tickets.example/jazz");
  w.showTickets(card, later);
  assert.match(card.textContent, /17 .currency unknown. · Sold Out/);
  assert.equal(w.buildUrl("https://stayhappening.com/{city_lower}", {city:"Bad Oeynhausen"}),
    "https://stayhappening.com/bad-oeynhausen");
  w.close();
});

test("calendar dates, line folding and weekend boundaries", () => {
  const w = load(true);
  const event = {id:"abc", title:"Jazz, Brass; Live " + "ü".repeat(90), start:"2030-12-30", end:"2030-12-31"};
  const file = w.calendarFile(event);
  assert.ok(file.includes("SUMMARY:Jazz\\, Brass\\; Live"));
  assert.ok(file.includes("DTEND;VALUE=DATE:20310101"));
  assert.ok(file.split("\r\n").every(line => Buffer.byteLength(line) <= 75));
  assert.ok(w.calendarFile({...event,start:"2030-01-02T18:30+02:00"}).includes("DTSTART:20300102T163000Z"));
  assert.equal(w.calendarFile({...event, permanent:true}), "");
  assert.deepEqual([...w.quickDates("weekend", 0)], [0,0]);
  assert.deepEqual([...w.quickDates("weekend", 5)], [1,2]);
  w.close();
});

test("map groups nearby markers and removes stale results", () => {
  const dom = new JSDOM(read("docs/map/frame.html"), {runScripts:"outside-only"});
  const w = dom.window;
  w.SVGSVGElement.prototype.createSVGRect = () => ({});
  const box = w.document.getElementById("map");
  Object.defineProperties(box,{clientWidth:{value:640}, clientHeight:{value:360}});
  for (const f of ["leaflet.js","frame.js"])
    new (require("node:vm").Script)(read("docs/map/"+f)).runInContext(dom.getInternalVMContext());
  const point = {title:"Show",lat:52,lon:9,color:"#fff"};
  w.updateMap({points:[point,point],center:[52,9],km:5});
  assert.equal(box.querySelector(".pin").textContent, "2");
  w.updateMap({points:[]});
  assert.equal(box.querySelector(".pin"), null);
  w.close();
});

test("municipal feeds handle folded lines, German time and exclusive date ends", () => {
  const w = load(true);
  const items = w.cityEvents(read("tests/fixtures/municipal.ics"), "Beilngries");
  assert.equal(items.length, 2);
  assert.equal(items[0].title, "Jazz, Folk und Klassik");
  assert.equal(items[0].lat, 49.035);
  assert.equal(items[0].start, "2030-06-01T17:00:00.000Z");
  assert.equal(items[1].end, "2030-12-31");
  const rows = w.cityEvents(read("tests/fixtures/municipal.html"), "Bückeburg");
  assert.equal(rows.length, 2);
  assert.equal(rows[0].start, "2030-01-15T09:00:00.000Z");
  assert.equal(rows[0].end, "2030-01-15T11:00:00.000Z");
  assert.equal(rows[1].end, "2030-04-05");
  w.close();
});

for (const browser of [true,false]) {
  test((browser ? "Pages" : "Flask") + " German labels and admission", () => {
    const w = load(browser,"de");
    const doc = w.document;
    assert.equal(doc.documentElement.lang, "de");
    assert.equal(doc.getElementById("btn-search").textContent, "Suchen");
    assert.equal(doc.getElementById("events-tab").textContent, "Veranstaltungen");
    assert.equal(doc.getElementById("date-label").textContent, "nächste 2 Wochen");
    assert.ok(doc.body.textContent.includes("Musik"));
    const card = doc.createElement("div");
    w.showTickets(card, {tickets:[{low:9.5,currency:"EUR",availability:"InStock"}]});
    assert.match(card.textContent, /9,5 EUR · Verfügbar/);
    w.close();
  });
}

test("stream handles UTF-8 split across chunks and requires a complete response", async () => {
  const w = load(false);
  w.TextDecoder = TextDecoder;
  const bytes = Buffer.from('{"events":["Köln"],"final":false}\n{"events":["Bonn"],"final":true}\n');
  const chunks = [bytes.subarray(0,14),bytes.subarray(14)];
  const response = {headers:{get:()=>"application/x-ndjson"},body:{getReader:() => ({
    read:async () => ({done:!chunks.length,value:chunks.shift()})
  })}};
  let early;
  const last = await w.readBatches(response, (_,__,items) => early = items[0]);
  assert.equal(early,"Köln");
  assert.equal(last.events[0],"Bonn");
  await assert.rejects(w.readBatches(response,()=>{}));
  w.close();
});

test("only complete real results persist and automatic refresh is opt-in", () => {
  const w = load(true), place = {lat:52,lon:9,label:"Test"};
  let calls = 0, restored;
  const storage = w.localStorage, key = "lef_recent_v1";
  const recent = w.recentSearch(()=>calls++, (_,__,rows)=>restored=rows);
  recent.preview(place,5,[{title:"Early"}]);
  recent.save(place,5,[{source:"Sample"}]);
  assert.equal(storage.getItem(key),null);
  recent.save(place,5,[{title:"Real"}]);
  recent.save(place,5,[]);
  recent.restore();
  assert.equal(restored[0].title,"Real");
  recent.current().time = 1;
  Object.defineProperty(w.document,"hidden",{value:false});
  recent.check();
  assert.equal(calls,0);
  w.document.getElementById("auto-refresh").click();
  recent.check();
  assert.equal(calls,1);
  w.document.getElementById("clear-cache").click();
  assert.equal(storage.getItem(key),null);
  w.close();
});

for (const browser of [true, false]) {
  test((browser ? "Pages" : "Flask") + " saved searches, alerts and recommendations", async () => {
    const w = load(browser);
    try {
      const get = id => w.document.getElementById(id);
      const place = { label: "Test", city: "Test", lat: 52, lon: 9 };
      const concert = { id: "1", title: "Concert", type: "music", distance_km: 1, tags: [] };
      const rows = [concert];
      w.runSearch = () => rows.slice();
      w.fetch = async (_, options) => ({
        ok: true, json: () => ({ events: rows.slice(), place, range_km: JSON.parse(options.body).range_km })
      });
      const run = () => w.search(browser ? () => place : place);
      get("range").value = 5;
      await run();
      get("search-name").value = "Nearby";
      get("save-search").click();
      const rule = JSON.parse(w.localStorage.getItem("lef_rules_v1"))[0];
      assert.deepEqual(rule.seen, ["1"]);
      assert.equal(rule.alert, false);
      get("rules").querySelectorAll("button")[1].click();
      assert.match(get("alerts").textContent, /In-app/);
      rows.push({...concert, id:"2", title:"Encore"});
      rows.push({...concert, id:"3", title:"Gallery", permanent:true});
      await run();
      assert.match(get("alerts").textContent, /Nearby.*[(]1[)].*Encore/);
      await run();
      assert.equal(get("alerts").textContent, "");
      assert.equal(w.matchingArea(rule, {place:{...place, lat:53}, km:5}), false);
      assert.equal(w.matchingArea(rule, {place, km:2}), false);
      get("range").value = 10;
      get("places-tab").click();
      get("rules").querySelector("button").click();
      await new Promise(resolve => setImmediate(resolve));
      assert.equal(get("range").value, "5");
      assert.match(get("results").textContent, /Encore/);
      const other = { type: "theatre" };
      const ordered = w.favoriteOrder([other, concert, rows[1]], [concert]);
      assert.deepEqual(Array.from(ordered), [concert, rows[1], other]);
      get("rules").querySelectorAll("button")[2].click();
      assert.equal(get("rules").children.length, 0);
    } finally { w.close(); }
  });
}

test("Pages preserves recurring wall times across DST and skips exclusions", () => {
  const w = load(true);
  try {
    const rows = w.cityEvents(read("tests/fixtures/series.ics"), "ICS 1");
    assert.deepEqual(Array.from(rows, e => e.start), [
      "2024-03-24T09:00:00.000Z","2024-03-31T08:00:00.000Z","2024-01-05","2024-02-02"]);
    assert.equal(rows[3].end, "2024-02-02");
  } finally { w.close(); }
});

for (const browser of [true,false]) {
  test((browser ? "Pages" : "Flask")+" explicit demo and public subscriptions", () => {
    const w = load(browser);
    try {
      const get = id => w.document.getElementById(id);
      get("demo").click();
      assert.match(get("results").textContent, /Demo · Jazz/);
      assert.equal(w.localStorage.getItem("lef_recent_v1"), null);
      for (const url of ["http://localhost", "https://example.org/a.ics","https://example.org/a.ics"]) {
        get("feed-url").value = url;
        get("subscribe").click();
      }
      assert.equal(get("feeds").children.length, 1);
      get("feeds").querySelector("button").click();
      assert.equal(get("feeds").children.length, 0);
      w.reportSources(["ICS 1: calendar unavailable"]);
      assert.match(get("source-report").textContent, /ICS 1/);
    } finally { w.close(); }
  });
}

test("recent areas are capped, selectable offline and cleared together", () => {
  const w = load(true);
  try {
    let label;
    const cache = w.recentSearch(()=>assert.fail(), place => label = place.label);
    for (let lat=1;lat<=4;lat++) cache.save({lat,lon:9,label:"Town "+lat},10,[{id:"1"}]);
    const areas = w.document.getElementById("recent-areas");
    assert.equal(areas.children.length,2);
    areas.firstChild.click();
    assert.equal(label,"Town 3");
    w.document.getElementById("clear-cache").click();
    assert.equal(areas.children.length,0);
    assert.equal(w.localStorage.getItem("lef_other_areas"),null);
  } finally { w.close(); }
});

test("venue features and opening times never infer unknown accessibility or hours", () => {
  const w = load(true);
  try {
    const [row] = w.extractEvents('<script type="application/ld+json">'+read("tests/fixtures/access.json")+'</script>', "Test");
    assert.ok(row.wheelchair);
    assert.equal(row.accessible_wc,false);
    assert.equal(row.setting,"indoor");
    const at = (hours,date) => w.openAt(hours,new w.Date("2024-01-"+date));
    assert.ok(at("Mo-Fr 09:00-17:00","05T09:00"));
    assert.ok(!at("Mo-Fr 09:00-17:00","05T17:00"));
    assert.ok(at("Fr 22:00-02:00","06T01:00"));
    assert.ok(!at("Fr 22:00-02:00","06T02:00"));
    assert.ok(!at("Mo-Su 09:00-17:00; PH off","05T10:00"));
  } finally { w.close(); }
});

for (const browser of [true,false]) {
  test((browser?"Pages":"Flask")+" advanced filters, ordering and saved search replay", async () => {
    const w = load(browser);
    try {
      const get = id => w.document.getElementById(id);
      const place = {label:"Town",lat:52,lon:9};
      const base = {tags:[],distance_km:2,type:"music",title:"Concert",id:"a",venue:"Jazz bar"};
      const rows = [
        {...base,tickets:[{currency:"EUR",low:5}]},
        {...base,id:"b",title:"Open-air jazz",venue:"Park",tickets:[{currency:"EUR",low:10}]},
        {...base,id:"c",title:"Hall",permanent:true,wheelchair:true,hours:"Fr 10:00-16:00"},
        {...base,id:"d",title:"Pool",permanent:true,hours:"24/7"}
      ];
      w.runSearch = () => rows;
      w.fetch = async () => ({ok:true,json:()=>({events:rows,place,range_km:40})});
      await w.search(browser ? () => place : place);
      const set = (key,v) => {
        const input = get("adv-"+key);
        if (input.type==="checkbox") input.checked = v; else input.value = v;
        input.dispatchEvent(new w.Event("input",{bubbles:true}));
      };
      const shown = () => get("results").textContent;
      set("query","JAZZ");
      set("order","relevance");
      assert.ok(shown().indexOf("Open-air") < shown().indexOf("Concert"));
      set("order","price");
      assert.ok(shown().indexOf("Open-air") > shown().indexOf("Concert"));
      set("maxprice","7");
      assert.doesNotMatch(shown(),/Open-air/);
      set("currency","USD");
      assert.doesNotMatch(shown(),/Concert/);
      set("maxprice","");
      set("exclude","rock, bar");
      set("setting","outdoor");
      assert.match(shown(),/Open-air/);
      assert.doesNotMatch(shown(),/Concert/);
      get("save-search").click();
      get("reset-advanced").click();
      get("places-tab").click();
      set("visit","2024-01-05");
      set("wheelchair",true);
      assert.match(shown(),/Hall/);
      assert.doesNotMatch(shown(),/Pool/);
      set("visit","2024-01-06");
      assert.doesNotMatch(shown(),/Hall/);
      get("rules").querySelector("button").click();
      await new Promise(resolve => setImmediate(resolve));
      assert.equal(get("adv-query").value,"JAZZ");
      assert.equal(get("adv-wheelchair").checked,false);
      assert.match(shown(),/Open-air/);
    } finally { w.close(); }
  });
}

test("personal export excludes feed URLs and search cache", async () => {
  const w = load(true);
  try {
    w.localStorage.setItem("lef_calendars", '["https://example.org/private"]');
    w.localStorage.setItem("lef_recent_v1", '{"label":"cached area"}');
    w.localStorage.setItem("lef_favorites_v1", '[{"title":"Jazz"}]');
    const exportData = await w.personalData(false);
    assert.equal(exportData.favorites[0].title,"Jazz");
    assert.doesNotMatch(JSON.stringify(exportData), /private|cached area/);
  } finally { w.close(); }
});
