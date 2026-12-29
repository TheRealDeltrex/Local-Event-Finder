"""The scraping pipeline.

Rather than screen-scraping one site's fragile HTML, we pull the structured
schema.org ``Event`` data (JSON-LD) that most event sites already embed for
search engines. That makes the same extractor work across Meetup, Eventbrite,
venue and city-tourism pages — you just point it at more source URLs.

Pipeline:  fetch source pages -> extract Event JSON-LD -> geocode each venue
-> compute distance from the user -> drop anything past the range -> tag.
"""
from __future__ import annotations

import html
import json
import unicodedata
from datetime import datetime, timedelta, timezone
from typing import Iterable, Optional
from urllib.parse import quote

import requests
from bs4 import BeautifulSoup

from . import geo, tagging, listings, municipal
from .places import fetch_places, nearby_localities
from .models import Event, event_id

BROWSER_UA = (
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) "
    "Chrome/125.0 Safari/537.36"
)


# --------------------------------------------------------------------------
# JSON-LD extraction
# --------------------------------------------------------------------------
def _iter_ld_nodes(data) -> Iterable[dict]:
    """Walk embedded objects in document order, including ItemList and @graph."""
    stack = [data]
    while stack:
        node = stack.pop()
        if isinstance(node, list):
            stack.extend(reversed(node))
        elif isinstance(node, dict):
            yield node
            stack.extend(reversed(node.values()))


def _is_event(node: dict) -> bool:
    t = node.get("@type", "")
    types = t if isinstance(t, list) else [t]
    return any(str(x).rstrip("/").endswith("Event") for x in types)


def _first(value):
    return value[0] if isinstance(value, list) and value else value


def _text(value) -> str:
    value = _first(value)
    if isinstance(value, dict):
        value = value.get("name") or value.get("url") or ""
    if not isinstance(value, str):
        return ""
    return html.unescape(value).strip()


def _location_fields(node: dict) -> tuple[str, str, Optional[float], Optional[float]]:
    """Return (address, locality, lat, lon) from an Event's location, if physical."""
    loc = _first(node.get("location"))
    if not isinstance(loc, dict):
        return "", "", None, None
    if "Virtual" in str(loc.get("@type", "")):
        return "", "", None, None  # online-only event, skip

    lat = lon = None
    geo_node = loc.get("geo")
    if isinstance(geo_node, dict):
        try:
            lat = float(geo_node["latitude"])
            lon = float(geo_node["longitude"])
        except (KeyError, ValueError, TypeError):
            lat = lon = None

    addr = loc.get("address")
    locality = ""
    parts: list[str] = []
    if isinstance(addr, dict):
        locality = _text(addr.get("addressLocality"))
        for key in ("streetAddress", "addressLocality", "postalCode", "addressCountry"):
            val = addr.get(key)
            if val and val not in parts:
                parts.append(str(val))
    elif isinstance(addr, str):
        parts.append(addr)

    name = _text(loc.get("name"))
    address = ", ".join(p for p in ([name] if name else []) + parts if p)
    return html.unescape(address), html.unescape(locality), lat, lon


def venue_features(node):
    location = node.get("location")
    data = location.get("amenityFeature") if isinstance(location, dict) else None
    return {str(item.get("name", "")).lower().strip()
            for item in (data if isinstance(data, list) else [data])
            if isinstance(item, dict) and str(item.get("value")).lower() in ("true", "yes", "1")}


def extract_events(html: str, source_name: str) -> list[Event]:
    soup = BeautifulSoup(html, "lxml")
    events: list[Event] = []
    seen: set[str] = set()
    for tag in soup.find_all("script", attrs={"type": "application/ld+json"}):
        raw = tag.string or tag.get_text() or ""
        raw = raw.strip()
        if not raw:
            continue
        try:
            data = json.loads(raw)
        except json.JSONDecodeError:
            continue
        for node in _iter_ld_nodes(data):
            if not _is_event(node):
                continue
            status = _text(node.get("eventStatus")).rstrip("/").split("/")[-1]
            if status == "EventCancelled":
                continue
            title = _text(node.get("name"))
            url = _text(node.get("url"))
            start = _text(node.get("startDate"))
            if not title:
                continue
            address, locality, lat, lon = _location_fields(node)
            eid = event_id(url or address, title, start)
            if eid in seen:
                continue
            seen.add(eid)
            description = _text(node.get("description"))
            features = venue_features(node)
            ld = node.get("@type", "")
            ld_types = [str(x) for x in (ld if isinstance(ld, list) else [ld])]
            events.append(
                Event(
                    id=eid,
                    title=title,
                    url=url,
                    source=source_name,
                    description=description,
                    start=start,
                    postponed=status == "EventPostponed",
                    end=_text(node.get("endDate")),
                    image=_text(node.get("image")),
                    address=address,
                    venue=_text(node.get("location")),
                    tickets=listings.tickets(node),
                    wheelchair=bool(features & {"wheelchair accessible", "wheelchair access", "rollstuhlgerecht"}),
                    accessible_wc=bool(features & {"accessible toilets", "wheelchair accessible toilet", "behinderten-wc"}),
                    setting="indoor" if "indoor" in features else "outdoor" if "outdoor" in features else "",
                    locality=locality,
                    lat=lat,
                    lon=lon,
                    type=tagging.event_type(title, description, ld_types, source_name),
                    auto_tags=tagging.auto_tags(title, description, ld_types),
                )
            )
    return events


# --------------------------------------------------------------------------
# Source fetching
# --------------------------------------------------------------------------
def build_source_url(template: str, place: dict, city_lower_override: Optional[str] = None) -> str:
    city = (place.get("city") or place.get("label", "").split(",")[0]).strip()
    # allevents-style slugs want a lowercased, hyphenated city.
    city_slug = quote(city_lower_override) if city_lower_override else quote(city.lower().replace(" ", "-"))
    return template.format(
        city=quote(city),
        city_lower=city_slug,
        cc=quote((place.get("cc") or "").strip()),
        label=quote(place.get("label", "")),
    )


def _strip_diacritics(s: str) -> str:
    return "".join(
        c for c in unicodedata.normalize("NFKD", s) if not unicodedata.combining(c)
    )


def city_slug_candidates(place: dict) -> list[str]:
    """Ordered slug guesses for a city — event sites localize names badly
    (Nominatim gives "Hanover", but AllEvents wants "hannover"; "München" must
    become "munich", not "muenchen"). We try the local name, an ASCII-folded
    version, and the English name, and let the caller pick by proximity."""
    names = [n for n in (place.get("city_local"), place.get("city")) if n]
    if not names and place.get("label"):
        names = [place["label"].split(",")[0]]
    out: list[str] = []
    for name in names:
        base = name.strip().lower().replace(" ", "-")
        for slug in (base, _strip_diacritics(base)):
            if slug and slug not in out:
                out.append(slug)
    return out


def _name_to_slugs(name: str) -> list[str]:
    base = name.strip().lower().replace(" ", "-")
    out: list[str] = []
    for slug in (base, _strip_diacritics(base)):
        if slug and slug not in out:
            out.append(slug)
    return out


def _fetch_allevents_all(
    name: str, origin_lat: float, origin_lon: float, range_km: float
) -> tuple[Optional[str], Optional[str], int]:
    """Try slug variants of a place name against AllEvents /all; return
    (slug, html, near_event_count) for the best match, else (None, None, 0)."""
    best: tuple[Optional[str], Optional[str], int] = (None, None, 0)
    for slug in _name_to_slugs(name):
        html = fetch(f"https://allevents.in/{quote(slug)}/all")
        if html is None:
            continue
        near = sum(
            1 for e in extract_events(html, "AllEvents")
            if e.lat is not None
            and geo.haversine_km(origin_lat, origin_lon, e.lat, e.lon) <= range_km
        )
        if near > 0:
            return slug, html, near
        if best[1] is None:
            best = (slug, html, near)
    return best


def gather_allevents(
    place: dict, origin_lat: float, origin_lon: float, range_km: float, log: list
) -> list[Event]:
    """Collect AllEvents listings for the origin city AND nearby towns within
    the radius — so a remote location still finds events in neighbouring places.
    Deepens coverage (theatre/comedy/…) for the best-yielding localities."""
    names: list[str] = []
    for n in (place.get("city_local"), place.get("city")):
        if n and n.lower() not in {x.lower() for x in names}:
            names.append(n)
    # Search a bit beyond the range: a town centre can sit just outside it while
    # its venues/events fall inside (events are distance-filtered downstream).
    for n in nearby_localities(origin_lat, origin_lon, range_km + 20):
        if n.lower() not in {x.lower() for x in names}:
            names.append(n)
    names = names[:8]

    out: list[Event] = []
    seen: set[str] = set()
    scored: list[tuple[int, str, str]] = []  # (near_count, slug, name)

    def add(events: list[Event]) -> None:
        for e in events:
            if e.id not in seen:
                seen.add(e.id)
                out.append(e)

    for name in names:
        slug, html, near = _fetch_allevents_all(name, origin_lat, origin_lon, range_km)
        if html is None:
            continue
        add(extract_events(html, f"AllEvents ({name})"))
        if near > 0:
            scored.append((near, slug, name))
            log.append(f"AllEvents · {name}: {near} nearby event(s)")

    scored.sort(reverse=True)
    for _near, slug, name in scored[:1]:  # deepen the single best locality
        for cat in ("music", "theatre", "comedy", "arts", "nightlife"):
            html = fetch(f"https://allevents.in/{quote(slug)}/{cat}")
            if html is not None:
                add(extract_events(html, f"AllEvents ({name}/{cat})"))
    return out


def fetch(url: str) -> Optional[str]:
    try:
        resp = requests.get(
            url,
            headers={"User-Agent": BROWSER_UA, "Accept-Language": "en,de"},
            timeout=25,
        )
        if resp.status_code == 200:
            return resp.content.decode("utf-8-sig", "replace") if url.endswith(".ics") else resp.text
    except requests.RequestException:
        return None
    return None


# --------------------------------------------------------------------------
# Full run
# --------------------------------------------------------------------------
def _apply_manual(ev: Event, overrides: dict) -> None:
    """Combine auto tags with the user's manual add/remove for this event."""
    tags = set(ev.auto_tags)
    entry = overrides.get(ev.id)
    if entry:
        tags.update(entry.get("add", []))
        tags.difference_update(entry.get("remove", []))
    # Old overrides for retired tags ("date", "family") are ignored.
    ev.tags = sorted(t for t in tags if t in tagging.ALL_TAGS)


def _parse_start(start: str) -> Optional[datetime]:
    """Parse an ISO-8601 start string to an aware datetime, or None."""
    if not start:
        return None
    s = start.strip().replace("Z", "+00:00")
    try:
        dt = datetime.fromisoformat(s)
    except ValueError:
        # try just the date part, e.g. "2026-07-22"
        try:
            dt = datetime.fromisoformat(s[:10])
        except ValueError:
            return None
    return dt.astimezone()


def _within_window(ev: Event, now: datetime, days: int) -> bool:
    """Compare local calendar days, respecting explicit end times."""
    start = _parse_start(ev.start)
    end = _parse_start(ev.end)
    today = now.astimezone().date()
    if start and start.date() > today + timedelta(days=days):
        return False
    if end:
        if len(ev.end) == 10:
            return end.date() >= today
        return end > now
    # Without an end time, keep the listing through its local start day.
    return not start or start.date() >= today


def run_search(*args, **kwargs) -> list[Event]:
    """Compatibility entry point for callers that only need the final list."""
    for final, rows in search_batches(*args, **kwargs):
        if final:
            return rows
    return []


def search_batches(
    place: dict,
    sources: list[dict],
    range_km: float,
    store,
    log: Optional[list] = None,
    window_days: int = 365,
    include_places: bool = True,
    previews: bool = False,
    calendars: Iterable[str] = (),
) -> Iterable[tuple[bool, list[Event]]]:
    """Find things to do within ``range_km``: scheduled events happening in the
    next ``window_days`` days (plus undated/recurring listings), and permanent
    places you can visit any day (museums, parks, …)."""
    log = log if log is not None else []
    geocode_cache = store.load_geocode_cache()
    manual = store.load_manual_tags()
    origin_lat, origin_lon = place["lat"], place["lon"]
    now = datetime.now(timezone.utc)

    enabled = [s for s in sources if s.get("enabled", True)]
    collected: dict[str, Event] = {}

    # Publish already located events without waiting for slower venue lookups.
    preview = []
    # Non-AllEvents sources (e.g. Meetup) — queried by the origin city.
    for src in enabled:
        if "allevents.in" in src.get("url", ""):
            continue
        region = next((r for r in municipal.CALENDARS if r[3] == src["url"]), None)
        if region and geo.haversine_km(origin_lat, origin_lon, region[1], region[2]) > range_km + 15:
            continue
        html = fetch(build_source_url(src["url"], place))
        if html is None:
            log.append(f"{src['name']}: could not fetch")
            continue
        found = municipal.parse_city(html, region[0]) if region else extract_events(html, src["name"])
        log.append(f"{src['name']}: {len(found)} event(s) with structured data")
        before = len(preview)
        for ev in found:
            if ev.id in collected:
                continue
            collected[ev.id] = ev
            if previews and ev.lat is not None and ev.lon is not None and _within_window(ev, now, window_days):
                distance = geo.haversine_km(origin_lat, origin_lon, ev.lat, ev.lon)
                if distance <= range_km:
                    ev.distance_km = round(distance, 1)
                    _apply_manual(ev, manual)
                    preview.append(ev)
        if len(preview) > before:
            yield False, list(preview)

    # AllEvents: query the origin city AND nearby towns within the radius, so a
    # remote location still finds events in neighbouring places.
    if any("allevents.in" in s.get("url", "") for s in enabled):
        for ev in gather_allevents(place, origin_lat, origin_lon, range_km, log):
            collected.setdefault(ev.id, ev)

    results: list[Event] = []
    for index, raw in enumerate(calendars, 1):
        name = f"ICS {index}"
        if "BEGIN:VCALENDAR" not in raw:
            log.append(name + ": calendar unavailable")
            continue
        items = municipal.parse_city(raw, name)
        log.append(f"{name}: {len(items)}")
        for ev in items:
            collected.setdefault(ev.id, ev)
    municipal_queries = {}
    dropped_old = 0
    for ev in collected.values():
        if not _within_window(ev, now, window_days):
            dropped_old += 1
            continue
        # Geocode the venue if the feed didn't already carry coordinates.
        if ev.lat is None or ev.lon is None:
            query = ev.address or ev.locality
            if not query:
                continue
            if (ev.source.startswith("ICS ") or ev.source in {r[0] for r in municipal.CALENDARS}) and query.lower() not in geocode_cache:
                if query not in municipal_queries:
                    if len(municipal_queries) >= 12:
                        continue
                    municipal_queries[query] = geo.geocode(query, cache=geocode_cache)
                loc = municipal_queries[query]
            else:
                loc = geo.geocode(query, cache=geocode_cache)
            if loc is None:
                continue
            ev.lat, ev.lon = loc.lat, loc.lon
        ev.distance_km = round(
            geo.haversine_km(origin_lat, origin_lon, ev.lat, ev.lon), 1
        )
        if ev.distance_km > range_km:
            continue
        ev.direction = (
            geo.compass16(origin_lat, origin_lon, ev.lat, ev.lon)
            if ev.distance_km > 0 else ""
        )
        results.append(ev)
    results = listings.deduplicate(results, _parse_start, manual)
    for ev in results:
        _apply_manual(ev, manual)
    store.save_geocode_cache(geocode_cache)
    if dropped_old:
        log.append(f"skipped {dropped_old} event(s) outside the next {window_days} days")

    # Permanent places (museums, parks, galleries, …) you can visit any day.
    if include_places:
        if previews and results:
            yield False, list(results)
        places = fetch_places(origin_lat, origin_lon, range_km, log=log)
        added = 0
        seen_ids = {e.id for e in results}
        for ev in places:
            if ev.id in seen_ids:
                continue
            seen_ids.add(ev.id)
            ev.distance_km = round(
                geo.haversine_km(origin_lat, origin_lon, ev.lat, ev.lon), 1
            )
            if ev.distance_km > range_km:
                continue
            ev.direction = (
                geo.compass16(origin_lat, origin_lon, ev.lat, ev.lon)
                if ev.distance_km > 0 else ""
            )
            _apply_manual(ev, manual)
            results.append(ev)
            added += 1
        log.append(f"{added} permanent place(s) from OpenStreetMap")

    # Upcoming dated events first (by date), then undated events, then permanent
    # places (nearest first).
    def sort_key(e: Event):
        if e.permanent:
            return (2, e.distance_km or 0.0, "")
        dt = _parse_start(e.start)
        if dt is None:
            return (1, e.distance_km or 0.0, "")
        return (0, dt.timestamp(), "")

    results.sort(key=sort_key)
    log.append(f"{len(results)} thing(s) to do within {range_km:g} km")
    yield True, results
