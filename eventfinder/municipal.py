"""Nearby municipal calendars. Calendar feeds publish individual occurrences."""
import re
from datetime import datetime, timedelta, timezone
from zoneinfo import ZoneInfo
from bs4 import BeautifulSoup
from . import tagging
from .models import Event, event_id

CALENDARS = [
    ("Beilngries", 49.035, 11.475, "https://www.beilngries.de/events.ics"),
    ("Nennslingen", 49.047, 11.13, "https://www.vg-nennslingen.de/veranstaltungen.ics"),
    ("Bückeburg", 52.26, 9.05, "https://www.bueckeburg.de/de/Veranstaltungen/Veranstaltungskalender"),
]
BERLIN = ZoneInfo("Europe/Berlin")


def _stamp(value, exclusive=False):
    if not value:
        return ""
    if len(value) == 8:
        day = datetime.strptime(value, "%Y%m%d").date()
        return (day - timedelta(days=int(exclusive))).isoformat()
    dt = datetime.strptime(value.rstrip("Z"), "%Y%m%dT%H%M%S")
    return dt.replace(tzinfo=timezone.utc if value.endswith("Z") else BERLIN).isoformat()


def _listing(city, title, url, start, end, venue, description="", uid="", point=""):
    lat = lon = None
    if point:
        a, b = map(float, point.split(";"))
        if abs(a) <= 90 and abs(b) <= 180:
            lat, lon = a, b
    address = venue.replace(" - ", ", ")
    if address and city.lower() not in address.lower() and city != "Nennslingen":
        address += ", " + city
    if address:
        address += ", Deutschland"
    return Event(
        id=event_id(uid or url or address, title, start), source=city, title=title,
        url=url, start=start, end=end, address=address, venue=venue, locality=city,
        description=description, lat=lat, lon=lon,
        type=tagging.event_type(title, description, [], city),
        auto_tags=tagging.auto_tags(title, description, []),
    )


def parse_ics(raw, city):
    text = re.sub(r"\r*\n[ \t]", "", raw)
    for block in text.split("BEGIN:VEVENT")[1:]:
        if "END:VEVENT" not in block:
            continue
        fields = {}
        for line in block.split("END:VEVENT")[0].splitlines():
            if line == "BEGIN:VALARM":
                break
            key, _, val = line.partition(":")
            fields[key.split(";")[0].upper()] = re.sub(
                r'\\(.)', lambda m: "\n" if m[1] in "nN" else m[1], val.strip())
        if fields.get("STATUS") == "CANCELLED" or not fields.get("SUMMARY") or not fields.get("DTSTART"):
            continue
        try:
            yield _listing(city, fields["SUMMARY"], fields.get("URL", ""),
                           _stamp(fields["DTSTART"]), _stamp(fields.get("DTEND"), True),
                           fields.get("LOCATION", ""), fields.get("DESCRIPTION", ""),
                           fields.get("UID", ""), fields.get("GEO", ""))
        except ValueError:
            continue


def parse_city(raw, city):
    if city != "Bückeburg":
        return list(parse_ics(raw, city))
    out = []
    for row in BeautifulSoup(raw, "lxml").select(".cVeka_box_eventDate, .cVeka_box_eventDateHighlight"):
        def text(key):
            el = row.select_one(".cVeka_box_" + key)
            return el.get_text(" ", strip=True) if el else ""
        link = row.select_one(".cVeka_box_title a")
        dates = re.findall(r"(\d\d)\.(\d\d)\.(\d\d)\b", text("date"))
        if not dates or not link:
            continue
        days = ["20" + y + m + d for d, m, y in dates]
        times = re.findall(r"(\d\d?):(\d\d)", text("time")) if len(days) == 1 else []
        values = [days[0] + "T" + h.zfill(2) + m + "00" for h, m in times[:2]] or days
        try:
            out.append(_listing(city, link.get_text(strip=True), link.get("href", ""),
                                _stamp(values[0]), _stamp(values[1]) if len(values) > 1 else "",
                                text("location").partition(":")[-1].strip(), text("time")))
        except ValueError:
            continue
    return out
