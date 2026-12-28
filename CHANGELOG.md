# Changelog

All three versions of Local Events Finder (the local web app, the Android app
and the in-browser version) share one version number, kept in the
[`VERSION`](VERSION) file. Each release below applies to all three.

The format follows [Keep a Changelog](https://keepachangelog.com/), and version
numbers follow [Semantic Versioning](https://semver.org/).

## [Unreleased]

## [2.2.0]

- Search and exclude text, filter by setting, venue access, hours and ticket budget.
- Sort by relevance, distance, date or lowest listed admission in a chosen currency.
- Apply these options to saved searches, alerts, favorites and the map.
- Export personal data as a private JSON file.

## [2.1.0]

- Add Eichstätt and Greding, public calendar subscriptions and recurring events.
- Report source failures and try direct access before the browser proxy.
- Keep up to three recent areas and offer a separate demo mode.
- Match equivalent title spellings and run Android unit tests during debug builds.

## [2.0.0]

- Save and rerun searches with their original area, tab and filters.
- Enable new-match alerts per saved search. System notifications are optional.
- Prioritize favorite categories locally without removing other matches.

## [1.6.0]

- Show early results while slow sources and venue lookups continue.
- Restore the most recent nonempty live search offline, with its time and location.
- Add manual refresh, cache clearing and optional three-hour refresh while open.

## [1.5.0]

- Add German and English interface selection on the website, in Flask and on Android.
- Read local iCalendar feeds for Beilngries and Nennslingen and municipal listings
  for Bückeburg. Apply the existing distance and date filters to local listings.

## [1.4.0]

- Explore results on a map, group nearby markers and search around the map center.
- Save favorite events and places on this device and export scheduled events as .ics.
- Jump to today, tomorrow, this weekend or the next seven days.

## [1.3.0]

- Search Eventbrite and StayHappening alongside Meetup and AllEvents.
- Read nested JSON-LD listings and combine matching performances across sources.
- Show ticket prices, currencies, availability and booking links when published.
- Filter scheduled events by free, paid or unknown admission.

## [1.2.1]

- Split results into Scheduled events and Permanent places tabs.
- Skip cancellations, flag postponed listings and filter by the full date range.
- Retry failed venue lookups and ignore old cached failures.
- Offer a new search at the same location when the radius increases.

## [1.2.0] - 2026-11-09

### Changed
- The Android app is now built and signed by GitHub and published as a
  [GitHub release](https://github.com/TheRealDeltrex/Local-Event-Finder/releases);
  the website's download button always fetches the latest one.
- The Android app has a new signing key. If you installed an earlier version,
  uninstall it once before installing this one.

### Added
- Every event and place now gets a colour-coded type tag, such as Music,
  Theatre & shows, Park & nature, Swimming & beach or Food & drink, and
  "Unknown" when the type can't be worked out.
- A type filter: show or hide each type of event and place, with All and None
  shortcuts. The choice is remembered.
- A "Kid friendly" tag for things actually aimed at children (playgrounds, zoos,
  puppet shows, kids' workshops…), but not for places that are merely fine for
  kids, like parks. You can still switch it on or off by hand, and an "Only kid
  friendly" filter shows just those.
- Separate "Events" and "Permanent places" switches.
- Tests for the tagging rules.

### Removed
- The "Possible date" and "Family friendly" tags and their filters. Manual
  choices made for them are ignored.

## [1.1.0] - 2026-11-06

### Added
- One shared version number for every version of the app, shown in each app's
  footer and on the download page.
- The browser version now also searches the towns around you, not just your
  own town, like the local and Android apps already did.
- An automatic check that the three versions stay in step (same keywords,
  place types, sources and search features).

### Changed
- The Android app's version code now follows the shared version, so each new
  APK installs as an update.
- The README describes the app in general terms.

## [1.0.0] - 2026-07-22

First release: event search from public event listings and OpenStreetMap
places within 40 km, distance and direction, "possible date" and "family
friendly" tags with manual overrides, a date range slider, and three ways to
run it (local web app, Android app, in-browser version).
