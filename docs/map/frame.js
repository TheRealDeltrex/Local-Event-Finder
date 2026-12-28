"use strict";
const map = L.map("map").setView([51, 10], 5);
const markers = L.layerGroup().addTo(map);
const area = L.layerGroup().addTo(map);
let points = [], lastView = "", german = false;
L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png", {
  maxZoom: 19, attribution: '© <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noopener">OpenStreetMap</a>',
}).on("tileerror", () => {
  const notice = document.getElementById("notice");
  notice.textContent = german ? "Kartenkacheln nicht verfügbar" : "Map tiles unavailable";
  notice.hidden = false;
}).addTo(map);

function draw() {
  markers.clearLayers();
  const buckets = new Map();
  for (const p of points) {
    const pixel = map.project([p.lat, p.lon]);
    const cell = Math.round(pixel.x / 34) + "," + Math.round(pixel.y / 34);
    if (!buckets.has(cell)) buckets.set(cell, []);
    buckets.get(cell).push(p);
  }
  for (const group of buckets.values()) {
    const p = group[0], multi = group.length > 1;
    const pin = document.createElement("span");
    pin.className = "pin";
    pin.style.backgroundColor = multi ? "#205490" : p.color;
    pin.style.height = pin.style.width = "26px";
    pin.textContent = multi ? group.length : "•";
    const marker = L.marker([p.lat,p.lon], {
      title: multi ? String(group.length) : p.title,
      icon: L.divIcon({ className: "", html: pin, iconSize: [30,30] }),
    }).addTo(markers);
    const popup = document.createElement("div");
    for (const item of group) {
      const link = document.createElement("a");
      link.textContent = item.title + (item.start ? " · " + item.start : "") + " ↗";
      link.href = "https://www.google.com/maps/search/?api=1&query=" + item.lat + "," + item.lon;
      link.target = "_blank";
      link.rel = "noopener";
      popup.append(link);
    }
    marker.bindPopup(popup, {maxHeight:175});
  }
}
map.on("zoomend", draw);

function updateMap(data) {
  map.invalidateSize();
  german = data.de;
  points = data.points.filter(p => Number.isFinite(p.lat) && Number.isFinite(p.lon));
  area.clearLayers();
  let bounds = L.latLngBounds(points.map(p => [p.lat, p.lon]));
  if (data.center) {
    bounds = L.circle(data.center, { radius: data.km * 1000, weight: 2, fillOpacity: .05 }).addTo(area).getBounds();
    L.circleMarker(data.center, {radius: 5, color: "white", fillColor: "#1677dd", fillOpacity:1}).addTo(area);
  }
  const key = JSON.stringify(data.center ? [data.center, data.km] : bounds);
  if (key !== lastView && bounds.isValid()) map.fitBounds(bounds, {padding:[10,10], maxZoom:16});
  lastView = key;
  draw();
}
function mapCenter() {
  const c = map.getCenter().wrap();
  return [c.lat,c.lng];
}
