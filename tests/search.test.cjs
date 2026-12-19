// Run from the repository root with Node 20+, jsdom and the Flask dependencies.
const { test } = require("node:test");
const assert = require("node:assert/strict");
const { readFileSync } = require("node:fs");
const { execFileSync } = require("node:child_process");
const { JSDOM } = require("jsdom");
const read = path => readFileSync(path, "utf8");

function load(browser) {
  const html = browser ? read("docs/app.html") : execFileSync("python", ["-c",
    "import app,sys; sys.stdout.buffer.write(app.app.test_client().get('/').data)"]);
  const dom = new JSDOM(html, { url: "https://example.org/", runScripts: "outside-only" });
  const { window } = dom;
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
