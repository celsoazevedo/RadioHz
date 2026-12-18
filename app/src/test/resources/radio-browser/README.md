# Saved radio-browser responses

Real responses from the radio-browser API, saved byte for byte as received, for the data layer's tests. Tests serve them from a local server; no test calls the live API (docs/testing.md). The station data is in the public domain.

Captured on 6 December 2026 from `https://de1.api.radio-browser.info` (server software 0.7.51). Every response below came with `Content-Type: application/json`, except the error.

| File | Status | Request |
|---|---|---|
| `stations-country-gb-popular-p1.json` | 200 | `/json/stations/search?countrycode=GB&hidebroken=true&order=clickcount&reverse=true&offset=0&limit=50` |
| `stations-country-gb-popular-p2.json` | 200 | the same with `offset=50` |
| `stations-tag-jazz.json` | 200 | `/json/stations/search?tag=jazz&tagExact=true&hidebroken=true&order=clickcount&reverse=true&offset=0&limit=50` |
| `stations-search-name-with-filters.json` | 200 | `/json/stations/search?name=radio&countrycode=DE&language=german&languageExact=true&tag=rock&tagExact=true&hidebroken=true&order=clickcount&reverse=true&offset=0&limit=50` |
| `stations-random-100-with-broken.json` | 200 | `/json/stations/search?order=random&limit=100`: broken stations included, some with an empty `url_resolved` and `codec`, one `favicon` holding the text `null` |
| `stations-byuuid-batch.json` | 200 | POST `/json/stations/byuuid`, form-encoded, body `uuids=` followed by 9 IDs: the 8 in this file and `00000000-0000-0000-0000-000000000000`. The server returns the 8 it knows, sorted by `stationuuid` |
| `stations-byuuid-unknown.json` | 200 | `/json/stations/byuuid?uuids=00000000-0000-0000-0000-000000000000`: an empty array |
| `languages-top200.json` | 200 | `/json/languages?hidebroken=true&order=stationcount&reverse=true&limit=200` |
| `click.json` | 200 | `/json/url/d1a54d2e-623e-4970-ab11-35f7b56c5ec3` |
| `error-500-bad-order-tags.txt` | 500, `text/plain` | `/json/tags?order=bogus&limit=3` |

Captured on 11 December 2026 from the same server (server software 0.7.51), each with `Content-Type: application/json`:

| File | Status | Request |
|---|---|---|
| `stations-new.json` | 200 | `/json/stations/search?hidebroken=true&order=changetimestamp&reverse=true&offset=0&limit=50` |
| `countries.json` | 200 | `/json/countries?hidebroken=true&order=stationcount&reverse=true&limit=1000`: 234 countries, most stations first |
