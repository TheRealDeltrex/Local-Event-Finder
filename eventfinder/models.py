"""The Event record passed between the scraper, the store and the frontend."""
from __future__ import annotations

import hashlib
from dataclasses import dataclass, field, asdict
from typing import Optional


def event_id(url: str, title: str, start: str) -> str:
    """Stable id for an event so manual tags survive re-scrapes."""
    basis = (url or "") + "|" + (title or "") + "|" + (start or "")
    return hashlib.sha1(basis.encode("utf-8")).hexdigest()[:16]


@dataclass
class Event:
    id: str
    title: str
    url: str
    source: str
    description: str = ""
    start: str = ""            # ISO 8601 string as published
    end: str = ""
    postponed: bool = False
    image: str = ""
    venue: str = ""
    tickets: list[dict] = field(default_factory=list)
    alternatives: list[str] = field(default_factory=list)
    address: str = ""
    locality: str = ""
    lat: Optional[float] = None
    lon: Optional[float] = None
    distance_km: Optional[float] = None
    direction: str = ""        # 16-point compass bearing from the search origin
    permanent: bool = False    # a place you can visit anytime (no fixed date)
    category: str = ""         # e.g. "Museum", "Park" (mostly for permanent places)
    wheelchair: bool = False
    accessible_wc: bool = False
    setting: str = ""
    hours: str = ""            # opening hours (OSM opening_hours, for permanent places)
    type: str = "unknown"      # primary type: music, park, … (see tagging.TYPES)
    auto_tags: list[str] = field(default_factory=list)  # secondary tags, e.g. "kids"
    tags: list[str] = field(default_factory=list)   # effective tags (auto + manual)

    def as_dict(self) -> dict:
        return asdict(self)
