# Local Events Finder

Find things to do near you. Pick a place (or use your location), choose how far you're willing
to go, and browse what's on: scheduled events and places you can visit any day. Every result is
tagged with a colour-coded **type** (music, park, theatre, …) and, when it's meant for children,
as **kid friendly**.

[![Local Events Finder](docs/logo.png)](https://therealdeltrex.github.io/Local-Event-Finder/)

**Just want to use it? Go to the [website](https://therealdeltrex.github.io/Local-Event-Finder/)**
to use it in your browser or download the Android app, no code needed. You can also take the APK
from the [latest release](../../releases/latest) directly.

All three versions share one version number, shown on the website and in each app's footer.
Licensed GPL-3.0; what changed in each release is in the [changelog](CHANGELOG.md).

## What it does

- **Find events** from the structured event data that event sites publish, for your town and
  the towns around it.
- **Compare tickets** with the admission filter. Free and paid options can appear on
  the same listing. Unknown means no numeric price or explicit free admission was
  published. Check the booking link for current availability.
- **Plan a visit** with date shortcuts and local favorites. Use the map to explore
  filtered results or search around its center. Map tiles come from OpenStreetMap
  when you open the map. Leaflet 1.9.4 is bundled under its [license](docs/map/LICENSE).
- **Add to calendar** exports an iCalendar file for a dated event. Import it into
  your calendar app. Saved listings remain available across searches on this device.
- **Find places** you can visit any day, like museums, parks, pools and viewpoints, from
  OpenStreetMap, with opening hours where known.
- **Stay in range**: everything is measured from you, with distance and compass direction, and
  dropped if it's too far.
- **Tag by type**: every result gets a colour-coded type (or "unknown") you can filter by.
- **Mark kid friendly** only what is aimed at children, with a manual on/off switch that is
  remembered for next time.
- **Switch tabs** between Scheduled events and Permanent places without repeating a search.
  Date filters apply to scheduled events and include events already in progress.
  Listings without an end time stay visible through their local start day.
- **Adjust distance** to narrow results instantly. To go beyond the last search, use
  the expanded search button to fetch more results at the same location.

No accounts or API keys are needed. Tags stay on your device. Location searches
contact mapping services and event sites. The browser version also uses a public proxy.

## Finding a match

**Search results** matches all entered words across the title, venue, address,
description, type, tags and source. **More filters** can exclude comma-separated
phrases. The existing type controls exclude whole categories. The new filters
also apply to favorites, the map and saved searches. Relevance prioritizes the
full phrase in the title, then individual title and venue matches. Explicit
sorting takes precedence over favorite categories. Ties keep their previous order.

- **Maximum ticket price** and price sorting compare the lowest advertised offer
  in the selected currency (EUR by default). Free offers count in any currency.
  Unknown or unrelated prices sort last and do not pass a budget filter.
- **Indoor** and **Outdoor** use venue metadata or explicit wording in listings.
  Wheelchair access and accessible toilets require affirmative OpenStreetMap or
  structured venue data. Missing or limited access does not qualify.
- **Open now** uses device time. **Open on date** checks for any opening that
  day. Both handle 24/7, simple weekday schedules, split hours and overnight
  periods. Complex expressions such as holiday exceptions are excluded. Check
  with the venue before travelling.
- **Export personal data** downloads a client-specific JSON snapshot of favorites,
  saved searches, filters, manual tags and preferences. It includes saved locations.
  Calendar subscription URLs and recent result caches are omitted. Automatic
  restore and cross-client import are not included.

## Personalization

After a search, open **Saved searches** to name and save the current area, tab
and filters. Tap the saved name to run it again. Date ranges are offsets from
today. The saved location, filter settings and match history stay on this device.
Remove the search to delete its settings and history.

**Alerts** are off by default. When you enable them, the app checks for new
matches on a completed search with the same center and at least the saved
radius. It remembers the last 3,000 matching IDs per search. It shows an in-app
notice and, if allowed, a system notification. Automatic refresh checks the latest
area while open. Other areas are checked when you run them. No server monitors
your searches while the app is closed.

**Show favorite categories first** ranks results by how often you have saved
that category. It preserves all filters and keeps the original order for ties.

## Results and refresh

Early results appear as sources finish. The final list applies the complete
deduplication and distance checks. Up to three nonempty searches for different areas, including
their origins and timestamps, are stored on the device as space allows. Clear cache removes these
snapshots without deleting favorites. Refresh checks the same area again.
Automatic refresh is optional and runs after three hours while the app is visible.
The GitHub Pages app also stores its interface after the first online visit.
Offline use of Flask requires the local server. Map tiles and new searches need
a connection. Use **Try sample events** to enter demo mode explicitly. It never replaces a cached search.

## Language and regional coverage

Use **Deutsch** or **English** to switch languages. The interface starts in the
device or browser language if supported and remembers your selection. Switching
language on the web reloads the page. Listing text stays in the source language.

Searches near [Eichstätt](https://www.eichstaett.de/events.ics), [Greding](https://www.greding.de/events.ics), [Beilngries](https://www.beilngries.de/veranstaltungskalender/) and
[Nennslingen](https://www.vg-nennslingen.de/veranstaltungen/) read their public
iCalendar feeds. Near [Bückeburg](https://www.bueckeburg.de/de/Veranstaltungen/Veranstaltungskalender)
the app reads the municipal calendar, including highlighted entries. It checks a
calendar when its town center is within 15 km of the search area, then applies
the selected radius to each venue. To limit waiting and geocoding traffic, each
search looks up at most 12 new municipal venue addresses in addition to cached
locations. Entries with no usable coordinates or address match are omitted.

The calendar reader handles individual occurrences, UTC, German local times,
date-only spans and cancellations in these feeds. Common daily, weekly and monthly
rules support intervals, weekday selection, monthly ordinals (first through fifth
and last), count, end date and matching EXDATE values. Expansion stops at one
year ahead or 3,000 listings per calendar. Complex rules, individual overrides
and time zones outside UTC and Europe/Berlin are not fully supported.

Under **Calendar subscriptions**, add up to five public HTTPS feeds (1 MB each).
Provide GEO coordinates or a geocodable location. Feed addresses stay on this
device. Web clients require direct browser access (CORS, no redirects) and
Flask receives calendar text to parse locally. Venue lookups can send addresses
to OpenStreetMap. Use public event feeds only. Open **Search details & sources**
for counts and failures. The browser may receive fewer listings
if the source or proxy blocks a request.

## Getting it

| Version | Best for | How to get it |
| --- | --- | --- |
| **Android app** | Everyday use on your phone | Download the APK from the [website](https://therealdeltrex.github.io/Local-Event-Finder/) or the [latest release](../../releases/latest) |
| **Local web app** | The most complete results on a computer | Run it yourself (see below) |
| **Browser version** | A quick try with nothing to install | Open the [website](https://therealdeltrex.github.io/Local-Event-Finder/) |

All three do the same search. The browser version has one built-in limitation: browsers can't
read some event sites directly, so it may find fewer scheduled events than the other two.

## How it works

1. **Where you are.** Your device location or a typed town is turned into
   coordinates using OpenStreetMap.
2. **What's on.** The app reads the structured event data that event sites
   publish for search engines (schema.org `Event`), for your town and the towns
   around it. It searches Meetup, Eventbrite and StayHappening for the origin city
   and AllEvents for the city and nearby towns. It follows nested lists and graphs.
   Listings with the same normalized title and start, compatible venue names and
   coordinates within 75 metres share one card. Date-only listings only match
   other date-only listings. Undated listings skip this additional comparison.
3. **What's always there.** It adds places like museums, parks, pools and
   viewpoints from OpenStreetMap, with opening hours where known.
4. **What's close enough.** Everything is located, measured from you (distance
   and compass direction), and dropped if it's out of range.
5. **What it is.** Each result gets a type from its category or description
   ("unknown" when it can't tell), and a kid-friendly tag only when it is aimed
   at children. You can switch the kid-friendly tag on or off by hand, and
   your choice is kept the next time you search.

## Run the local web app

You need Python 3.10 or newer.

```bash
git clone https://github.com/TheRealDeltrex/Local-Event-Finder
cd Local-Event-Finder
python3 -m venv .venv && source .venv/bin/activate   # optional
pip install -r requirements.txt
python app.py
```

It opens in your browser at <http://127.0.0.1:5001>.

| Setting | Default | What it does |
| --- | --- | --- |
| `PORT` | `5001` | Port to serve on |
| `EVENTFINDER_DATA` | `~/Documents/LocalEventsFinder` | Folder for the cache, your tags and settings |
| `EVENTFINDER_OPEN` | `1` | Set to `0` to not open a browser on start |
| `FLASK_DEBUG` | *(unset)* | Set to turn on Flask debug mode |

To build the Android app yourself, see [android/README.md](android/README.md).

## Repository layout

| Folder | Contents |
| --- | --- |
| `eventfinder/`, `app.py`, `templates/`, `static/` | Local web app (Python + Flask) |
| `android/` | Android app (Kotlin + Jetpack Compose) |
| `docs/` | Website, browser version, shared web UI script and the logo (served by GitHub Pages) |
| `scripts/` | Version and consistency tools |

## Versions and releases

There is one version number for the whole project, in the [`VERSION`](VERSION)
file, and every version shows it in its footer.

To make a release:

1. Add the changes under a new heading in `CHANGELOG.md`.
2. Run `python scripts/version.py set X.Y.Z` to set the new version everywhere.
3. Push a tag named after the version (for example `v1.2.0`). GitHub then
   builds and signs the APK and publishes it as a
   [release](https://github.com/TheRealDeltrex/Local-Event-Finder/releases).
   The website's download button always points at the latest release.

## Keeping the three versions in step

Each version has its own copy of the search logic, so a change to one has to be
made in all three. `python scripts/check_parity.py` compares them (keywords,
place types, sources and search features) and fails if they've drifted, and
`python scripts/version.py check` confirms the version is set everywhere. Both
run automatically on every pull request.

### Regression tests

From the repository root with the Python dependencies installed, run
`python -m unittest discover -s tests -v`. To test both web clients, use Node 20
or newer and run `npm install --no-save --ignore-scripts jsdom@26.1.0`, then
`node --test tests/search.test.cjs`. These tests use simulated search results.

For Android, run `./gradlew :app:testDebugUnitTest` from `android/` with
JDK 17 and the Android SDK installed. On Windows use `gradlew.bat`.

## Good to know

- Results depend on what event sites publish. If a site changes, it may return
  fewer events until the source is updated.
- Distances are straight-line, not travel distance.
- OpenStreetMap's public services are shared and rate-limited, so a search can
  take a minute or two. Lookups are cached to keep later searches faster.

## License

Released under the **GNU General Public License v3.0**. See [LICENSE](LICENSE).
