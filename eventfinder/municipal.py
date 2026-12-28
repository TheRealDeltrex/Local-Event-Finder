"""Nearby municipal calendars. Calendar feeds publish individual occurrences."""
import re
from datetime import datetime, timedelta, timezone
from zoneinfo import ZoneInfo
from bs4 import BeautifulSoup
from . import tagging
from .models import Event, event_id

CALENDARS = [
    ("Eichstätt", 48.892, 11.183, "https://www.eichstaett.de/events.ics"),
    ("Greding", 49.047, 11.357, "https://www.greding.de/events.ics"),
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
    if address and not city.startswith("ICS ") and city.lower() not in address.lower() and city != "Nennslingen":
        address += ", " + city
    if address and not city.startswith("ICS "):
        address += ", Deutschland"
    return Event(
        id=event_id(uid or url or address, title, start), source=city, title=title,
        url=url, start=start, end=end, address=address, venue=venue, locality="" if city.startswith("ICS ") else city,
        description=description, lat=lat, lon=lon,
        type=tagging.event_type(title, description, [], city),
        auto_tags=tagging.auto_tags(title, description, []),
    )


def occurrences(fields):
    """Expand common civil-time rules, keeping the local hour across DST."""
    value = fields["DTSTART"]
    if not fields.get("RRULE"):
        yield fields
        return
    rule = dict(part.split("=", 1) for part in fields["RRULE"].upper().split(";") if "=" in part)
    freq = rule.get("FREQ")
    if freq not in ("DAILY", "WEEKLY", "MONTHLY") or rule.keys() - {
            "FREQ", "INTERVAL", "COUNT", "UNTIL", "BYDAY", "BYMONTHDAY"}:
        yield fields
        return
    first = datetime.strptime(value[:8], "%Y%m%d").date()
    last = datetime.now(BERLIN).date() + timedelta(days=366)
    step = max(1, int(rule.get("INTERVAL", 1)))
    count = int(rule.get("COUNT", 100000))
    weekdays = rule.get("BYDAY", "").split(",")
    skip = set(fields.get("EXDATE", "").split(","))
    end = fields.get("DTEND", "")
    until = rule.get("UNTIL", "")
    for offset in range(min(36600, (last - first).days + 1)):
        day = first + timedelta(days=offset)
        name = ("MO", "TU", "WE", "TH", "FR", "SA", "SU")[day.weekday()]
        if freq == "MONTHLY":
            if ((day.year - first.year) * 12 + day.month - first.month) % step:
                continue
            if "BYDAY" in rule:
                if not {name, str((day.day-1)//7+1)+name,
                        "-1"+name if (day+timedelta(days=7)).month != day.month else None}.intersection(weekdays):
                    continue
            elif day.day != int(rule.get("BYMONTHDAY", first.day)):
                continue
        else:
            period = offset if freq == "DAILY" else (offset + first.weekday()) // 7
            if period % step or ("BYDAY" in rule and name not in weekdays):
                continue
            if freq == "WEEKLY" and "BYDAY" not in rule and day.weekday() != first.weekday():
                continue
        start = day.strftime("%Y%m%d") + value[8:]
        if count <= 0 or (until and start[:8] > until[:8]):
            break
        if len(until) > 8 and len(start) > 8 and datetime.fromisoformat(_stamp(start)) > datetime.fromisoformat(_stamp(until)):
            break
        count -= 1
        if start in skip:
            continue
        copy = dict(fields, DTSTART=start)
        if end:
            copy["DTEND"] = (datetime.strptime(end[:8], "%Y%m%d") + timedelta(days=offset)).strftime("%Y%m%d") + end[8:]
        yield copy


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
            key = key.split(";")[0].upper()
            if key == "EXDATE" and key in fields:
                val = fields[key] + "," + val
            fields[key] = re.sub(
                r'\\(.)', lambda m: "\n" if m[1] in "nN" else m[1], val.strip())
        if fields.get("STATUS") == "CANCELLED" or not fields.get("SUMMARY") or not fields.get("DTSTART"):
            continue
        try:
            for occurrence in occurrences(fields):
                yield _listing(city, occurrence["SUMMARY"], occurrence.get("URL", ""),
                               _stamp(occurrence["DTSTART"]), _stamp(occurrence.get("DTEND"), True),
                               occurrence.get("LOCATION", ""), occurrence.get("DESCRIPTION", ""),
                               occurrence.get("UID", ""), occurrence.get("GEO", ""))
        except (ValueError, OverflowError):
            continue


def parse_city(raw, city):
    if city != "Bückeburg":
        from itertools import islice
        return list(islice(parse_ics(raw, city), 3000))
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
