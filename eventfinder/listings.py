"""Ticket offers and conservative cross-source matching for scheduled events."""
import re
from urllib.parse import urlsplit

from . import geo


def _amount(value):
    text = str(value).strip().replace(",", ".")
    if not re.fullmatch(r"[0-9]{1,12}(?:\.[0-9]{1,6})?", text):
        return None
    return float(text)


def tickets(node):
    """Preserve each offer separately so currencies and booking links stay paired."""
    offers = node.get("offers", [])
    result = []
    for offer in offers if isinstance(offers, list) else [offers]:
        if not isinstance(offer, dict):
            continue
        low = _amount(offer.get("lowPrice", offer.get("price")))
        high = _amount(offer.get("highPrice"))
        currency = str(offer.get("priceCurrency", "")).strip().upper()
        url = str(offer.get("url", "")).strip()
        try:
            if urlsplit(url).scheme not in ("https", "http") or not urlsplit(url).hostname:
                url = ""
        except ValueError:
            url = ""
        availability = str(offer.get("availability", "")).rstrip("/").split("/")[-1]
        ticket = {
            "low": low, "high": high if low is not None and high is not None and high >= low else None,
            "currency": currency if re.fullmatch("[A-Z]{3}", currency) else "",
            "availability": availability, "url": url,
        }
        if ticket not in result:
            result.append(ticket)
    if str(node.get("isAccessibleForFree")).lower() == "true" and not any(t["low"] == 0 for t in result):
        result.append({"low": 0, "high": None, "currency": "", "availability": "", "url": ""})
    return result


def normalized(value):
    return "".join(c for c in value.lower() if c.isalnum())


def deduplicate(events, parse_start, manual):
    """Group timed performances by instant, and date-only listings by calendar date."""
    groups = {}
    output = []
    for event in events:
        start = parse_start(event.start)
        title = normalized(event.title.replace("&", " and ").replace("ß", "ss"))
        if not title or not start or event.permanent:
            output.append(event)
            continue
        key = (title, event.start if len(event.start) == 10 else start.timestamp())
        group = groups.setdefault(key, [])
        match = next((other for other in group
                      if (not event.venue or not other.venue or normalized(event.venue) == normalized(other.venue))
                      and geo.haversine_km(event.lat, event.lon, other.lat, other.lon) <= 0.075), None)
        if match is None:
            group.append(event)
            output.append(event)
            continue
        if event.id in manual and match.id not in manual:
            match.id = event.id
        if event.url and event.url != match.url and event.url not in match.alternatives:
            match.alternatives.append(event.url)
        match.tickets.extend(t for t in event.tickets if t not in match.tickets)
        match.wheelchair |= event.wheelchair
        match.accessible_wc |= event.accessible_wc
        match.setting = match.setting or event.setting
        match.postponed |= event.postponed
        match.end = match.end or event.end
    return output
