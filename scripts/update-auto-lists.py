#!/usr/bin/env python3
"""Rebuilds the playlists that follow the outside world, such as "In Theatres".

config/auto-lists.json says which playlists to keep up to date. For each one this
script asks TMDB (themoviedb.org) what belongs in it and writes
config/lists/<id>.json. A playlist written for the first time is also added to
"playlists" and "home.rows" in config/app.json so the app shows it.

It needs a TMDB API key in the environment variable TMDB_API_KEY. Either kind
TMDB issues works: the short "API Key" or the long "API Read Access Token".
The key is never written to any file.

    TMDB_API_KEY=... python3 scripts/update-auto-lists.py

This product uses the TMDB API but is not endorsed or certified by TMDB.
"""
import datetime
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SETTINGS = ROOT / "config" / "auto-lists.json"
APP_CONFIG = ROOT / "config" / "app.json"
LISTS = ROOT / "config" / "lists"
API = "https://api.themoviedb.org/3"
PAGES = 3  # 20 movies a page, per region


class Failure(Exception):
    pass


def api(path, params):
    """One request to TMDB. Returns the decoded JSON."""
    key = os.environ.get("TMDB_API_KEY", "").strip()
    if not key:
        raise Failure("TMDB_API_KEY is not set")
    params = {k: v for k, v in params.items() if v is not None}
    headers = {"Accept": "application/json", "User-Agent": "auto-lists"}
    if key.startswith("eyJ"):  # the long token goes in a header, the short key in the address
        headers["Authorization"] = "Bearer " + key
    else:
        params["api_key"] = key
    url = f"{API}{path}?{urllib.parse.urlencode(params)}"
    for attempt in range(4):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=headers), timeout=30) as resp:
                return json.load(resp)
        except urllib.error.HTTPError as e:
            if e.code == 401:
                raise Failure("TMDB rejected the API key")
            if e.code in (429, 500, 502, 503, 504) and attempt < 3:
                time.sleep(2 * (attempt + 1))
                continue
            raise Failure(f"TMDB replied with error {e.code} for {path}")
        except (urllib.error.URLError, TimeoutError) as e:
            if attempt < 3:
                time.sleep(2 * (attempt + 1))
                continue
            raise Failure(f"TMDB could not be reached ({e})")


def discover(params):
    """Every movie from the first few pages of a search, in TMDB's order."""
    found = []
    for page in range(1, PAGES + 1):
        data = api("/discover/movie", dict(params, page=page))
        found += data.get("results") or []
        if page >= (data.get("total_pages") or 1):
            break
    return found


def provider_ids(names, region):
    """TMDB's numbers for a streaming service in one country, looked up by its name."""
    wanted = {n.strip().lower() for n in names}
    data = api("/watch/providers/movie", {"watch_region": region})
    return [str(p["provider_id"]) for p in data.get("results") or []
            if str(p.get("provider_name", "")).strip().lower() in wanted]


def theatres(spec, regions, language, today):
    """Films that opened in cinemas in the last weeks, most popular first."""
    since = today - datetime.timedelta(days=int(spec.get("days", 60)))
    movies = {}
    for region in regions:
        for m in discover({
            "region": region,
            "with_release_type": "2|3",  # limited and wide cinema releases
            "release_date.gte": since.isoformat(),
            "release_date.lte": today.isoformat(),
            "with_original_language": language,
            "include_adult": "false",
            "sort_by": "popularity.desc",
        }):
            movies.setdefault(m["id"], m)
    return sorted(movies.values(), key=lambda m: -(m.get("popularity") or 0))


def streaming(spec, regions, language, today):
    """Recent films a streaming service carries, newest first."""
    since = today - datetime.timedelta(days=30 * int(spec.get("months", 18)))
    movies = {}
    matched = False
    for region in regions:
        ids = provider_ids(spec.get("providers") or [], region)
        if not ids:
            continue
        matched = True
        for m in discover({
            "watch_region": region,
            "with_watch_providers": "|".join(ids),
            "with_watch_monetization_types": "flatrate",  # included with the subscription
            "primary_release_date.gte": since.isoformat(),
            "primary_release_date.lte": today.isoformat(),
            "with_original_language": language,
            "include_adult": "false",
            "vote_count.gte": 20,  # leaves out titles almost nobody has heard of
            "sort_by": "primary_release_date.desc",
        }):
            movies.setdefault(m["id"], m)
    if not matched:
        raise Failure(f"TMDB lists no streaming service named {spec.get('providers')} in {regions}")
    return sorted(movies.values(), key=lambda m: m.get("release_date") or "", reverse=True)


def entries(movies, limit):
    """Playlist entries, "Title (YYYY)", in order and without repeats."""
    out, seen = [], set()
    for m in movies:
        title = " ".join(str(m.get("title") or "").split())
        year = str(m.get("release_date") or "")[:4]
        if not title or not year.isdigit():
            continue
        entry = f"{title} ({year})"
        if entry.lower() in seen:
            continue
        seen.add(entry.lower())
        out.append(entry)
        if len(out) >= limit:
            break
    return out


def write_list(spec, titles):
    """Writes the playlist file. Returns True if it changed."""
    path = LISTS / f"{spec['id']}.json"
    text = json.dumps({"name": spec["name"], "sort": "listed", "titles": titles},
                      indent=2, ensure_ascii=False) + "\n"
    if path.exists() and path.read_text(encoding="utf-8") == text:
        return False
    LISTS.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding="utf-8")
    return True


def add_to_array(text, key, value):
    """Appends a string to the JSON array called `key`, leaving the rest of the file as written."""
    match = re.search(r'("%s"\s*:\s*\[)([^\]]*)(\])' % re.escape(key), text)
    if not match:
        return text
    body = match.group(2)
    if re.search(r'"%s"' % re.escape(value), body, re.IGNORECASE):
        return text
    joined = body.rstrip() + (", " if body.strip() else "") + json.dumps(value)
    return text[:match.start(2)] + joined + text[match.end(2):]


def register(list_id):
    """Makes the app show a playlist: lists it under "playlists" and gives it a home row."""
    text = APP_CONFIG.read_text(encoding="utf-8")
    updated = add_to_array(text, "playlists", list_id)
    updated = add_to_array(updated, "rows", f"playlist:{list_id}")
    json.loads(updated)  # must still be valid
    if updated != text:
        APP_CONFIG.write_text(updated, encoding="utf-8")


def main():
    settings = json.loads(SETTINGS.read_text(encoding="utf-8"))
    regions = settings.get("regions") or ["US"]
    language = settings.get("language") or "en"
    today = datetime.date.today()
    failed = False
    for spec in settings.get("lists") or []:
        try:
            if not re.fullmatch(r"[a-z0-9]+(-[a-z0-9]+)*", spec.get("id", "")):
                raise Failure("its id must be lower-case words joined by hyphens")
            build = {"theatres": theatres, "streaming": streaming}.get(spec.get("type"))
            if build is None:
                raise Failure(f"unknown type {spec.get('type')!r}")
            titles = entries(build(spec, regions, language, today), int(spec.get("limit", 60)))
            if len(titles) < 5:
                # A near-empty answer is more likely a fault than the truth; keep the last good file.
                raise Failure(f"TMDB returned only {len(titles)} films, so the existing file was kept")
            is_new = not (LISTS / f"{spec['id']}.json").exists()
            changed = write_list(spec, titles)
            if is_new:
                register(spec["id"])
            print(f"{spec['name']}: {len(titles)} films" + (" (updated)" if changed else " (no change)"))
        except Failure as e:
            failed = True
            print(f"ERROR: {spec.get('name') or spec.get('id')}: {e}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
