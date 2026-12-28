// Cache only this application's static shell. Never intercept API calls or tiles.
const version = new URL(self.location.href).searchParams.get("v");
const prefix = "lef-shell-", name = prefix + version;
const shell = ["./", "index.html", "app.html", "webapp.css", "webapp.js", "search-ui.js", "personal.js", "subscriptions.js", "filters.js",
  "version.js", "i18n/de.js", "i18n/language.js", "map/frame.html", "map/frame.js",
  "map/leaflet.js", "map/leaflet.css", "logo.png", "favicon.png"];
const urls = new Set(shell.map(path => new URL(path, self.registration.scope).href));
self.addEventListener("install", e => e.waitUntil(caches.open(name).then(cache =>
  cache.addAll(shell.map(path => new Request(new URL(path, self.registration.scope), {cache:"reload"}))))));
self.addEventListener("activate", e => e.waitUntil(caches.keys().then(keys =>
  Promise.all(keys.filter(k => k.startsWith(prefix) && k !== name).map(k => caches.delete(k))))));
self.addEventListener("fetch", e => {
  if (e.request.method !== "GET" || !urls.has(e.request.url)) return;
  e.respondWith(fetch(e.request).catch(() => caches.open(name).then(cache => cache.match(e.request))));
});