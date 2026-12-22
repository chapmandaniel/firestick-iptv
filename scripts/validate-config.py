#!/usr/bin/env python3
"""Checks config/app.json and config/lists/*.json before they are published.

The app reads these files straight from the main branch, so a mistake here
reaches the TV. Run from the repository root:

    python3 scripts/validate-config.py

Exit status is 1 if there are errors. Warnings do not fail the check.
"""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CONFIG = ROOT / "config" / "app.json"
LISTS = ROOT / "config" / "lists"

errors, warnings = [], []


def err(msg):
    errors.append(msg)


def warn(msg):
    warnings.append(msg)


def slug(text):
    """Same rule the app uses to turn a playlist name into its file name."""
    if text.endswith(".json"):
        text = text[: -len(".json")]
    return re.sub(r"[^a-z0-9]+", "-", text.lower()).strip("-") or "playlist"


def load(path):
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except json.JSONDecodeError as e:
        err(f"{path.relative_to(ROOT)}: not valid JSON (line {e.lineno}, column {e.colno}: {e.msg})")
    except OSError as e:
        err(f"{path.relative_to(ROOT)}: cannot be read ({e})")
    return None


def strings(value, where):
    if value is None:
        return []
    if not isinstance(value, list):
        err(f"{where}: must be a list")
        return []
    out = []
    for item in value:
        if isinstance(item, str) and item.strip():
            out.append(item)
        else:
            err(f"{where}: every entry must be a non-empty string, found {item!r}")
    return out


def check_regexes(patterns, where):
    for p in patterns:
        try:
            re.compile(p)
        except re.error as e:
            warn(f"{where}: pattern {p!r} may be invalid ({e}); the app skips patterns it cannot read")


def find_passwords(node, path="config/app.json"):
    if isinstance(node, dict):
        for key, value in node.items():
            if "password" in key.lower() or key.lower() in ("pass", "pwd", "secret", "token"):
                err(f"{path}: has a \"{key}\" field. This repository is public; passwords are typed on the TV, never stored here")
            find_passwords(value, path)
    elif isinstance(node, list):
        for item in node:
            find_passwords(item, path)


def check_config():
    cfg = load(CONFIG)
    if cfg is None:
        return []
    if not isinstance(cfg, dict):
        err("config/app.json: must be a JSON object")
        return []

    known = {"appTitle", "accentColor", "posterColumns", "catalogRefreshHours", "accounts",
             "playlists", "home", "categories", "movies", "titleCleanup", "ai"}
    for key in cfg:
        if key not in known:
            warn(f"config/app.json: \"{key}\" is not a setting the app knows; it will be ignored")

    find_passwords(cfg)

    colour = cfg.get("accentColor")
    if colour is not None and not (isinstance(colour, str) and re.fullmatch(r"#[0-9A-Fa-f]{6}", colour)):
        err(f"accentColor: must look like \"#F5B841\", found {colour!r}")

    for key, low, high in (("posterColumns", 3, 9), ("catalogRefreshHours", 1, 10000)):
        v = cfg.get(key)
        if v is not None and not (isinstance(v, int) and not isinstance(v, bool) and low <= v <= high):
            err(f"{key}: must be a whole number from {low} to {high}, found {v!r}")

    for i, acct in enumerate(cfg.get("accounts") or []):
        if not isinstance(acct, dict):
            err(f"accounts[{i}]: must be an object with name, server and username")
            continue
        for field in ("name", "server", "username"):
            if not isinstance(acct.get(field), str) or not acct[field].strip():
                err(f"accounts[{i}]: missing \"{field}\"")

    playlist_ids = []
    for entry in cfg.get("playlists") or []:
        if isinstance(entry, dict):
            warn("playlists: provider logins belong under \"accounts\" now; this entry is still read as an account")
            continue
        if not isinstance(entry, str) or not entry.strip():
            err(f"playlists: entries must be playlist names, found {entry!r}")
            continue
        pid = slug(entry.strip())
        playlist_ids.append(pid)
        if not (LISTS / f"{pid}.json").exists():
            err(f"playlists: \"{entry}\" needs the file config/lists/{pid}.json, which does not exist")
    if len(playlist_ids) != len(set(playlist_ids)):
        warn("playlists: a playlist is listed more than once")

    home = cfg.get("home") or {}
    if not isinstance(home, dict):
        err("home: must be an object")
        home = {}
    limit = home.get("rowLimit")
    if limit is not None and not (isinstance(limit, int) and 5 <= limit <= 100):
        err(f"home.rowLimit: must be a whole number from 5 to 100, found {limit!r}")
    for row in strings(home.get("rows"), "home.rows"):
        key = row.strip().lower()
        if key in ("continue", "favorites", "favourites", "recent"):
            continue
        if key.startswith("playlist:"):
            pid = slug(row.split(":", 1)[1].strip())
            if pid not in playlist_ids:
                err(f"home.rows: \"{row}\" refers to a playlist that is not in \"playlists\"")
        elif key.startswith("category:"):
            if not row.split(":", 1)[1].strip():
                err(f"home.rows: \"{row}\" names no category")
        else:
            err(f"home.rows: \"{row}\" is not a row the app knows "
                "(use continue, favorites, recent, playlist:NAME or category:NAME)")

    cats = cfg.get("categories") or {}
    if not isinstance(cats, dict):
        err("categories: must be an object")
        cats = {}
    for key in cats:
        if key not in {"hide", "cleanup", "rename", "merge", "pin", "sort"}:
            warn(f"categories: \"{key}\" is not a setting the app knows; it will be ignored")
    strings(cats.get("hide"), "categories.hide")
    strings(cats.get("pin"), "categories.pin")
    check_regexes(strings(cats.get("cleanup"), "categories.cleanup"), "categories.cleanup")
    rename = cats.get("rename") or {}
    if not isinstance(rename, dict) or any(not isinstance(v, str) or not v.strip() for v in rename.values()):
        err("categories.rename: must map each provider name to the new name")
    for i, rule in enumerate(cats.get("merge") or []):
        if not isinstance(rule, dict) or not isinstance(rule.get("name"), str) or not rule.get("name", "").strip():
            err(f"categories.merge[{i}]: needs a \"name\"")
        elif not strings(rule.get("from"), f"categories.merge[{i}].from"):
            err(f"categories.merge[{i}]: needs a non-empty \"from\" list")
    sort = cats.get("sort")
    if sort is not None and str(sort).lower() not in ("provider", "az"):
        err(f"categories.sort: must be \"provider\" or \"az\", found {sort!r}")

    movies = cfg.get("movies") or {}
    if not isinstance(movies, dict):
        err("movies: must be an object")
    else:
        for p in strings(movies.get("hide"), "movies.hide"):
            if p.strip("* ") == "":
                err("movies.hide: a pattern of only \"*\" would hide every movie")
    for p in strings(cats.get("hide"), "categories.hide"):
        if p.strip("* ") == "":
            err("categories.hide: a pattern of only \"*\" would hide every category")

    if isinstance(movies, dict):
        for key in movies:
            if key not in {"hide", "groupVersions", "preferVersions"}:
                warn(f"movies: \"{key}\" is not a setting the app knows; it will be ignored")
        if "groupVersions" in movies and not isinstance(movies["groupVersions"], bool):
            err("movies.groupVersions: must be true or false, without quotes")
        strings(movies.get("preferVersions"), "movies.preferVersions")

    ai = cfg.get("ai") or {}
    if not isinstance(ai, dict):
        err("ai: must be an object")
    else:
        if "model" in ai and (not isinstance(ai["model"], str) or "/" not in ai["model"]):
            err("ai.model: must be an OpenRouter model name such as \"anthropic/claude-sonnet-5.6\"")
        if "webSearch" in ai and not isinstance(ai["webSearch"], bool):
            err("ai.webSearch: must be true or false, without quotes")
        for key in ai:
            if key not in {"model", "webSearch"}:
                warn(f"ai: \"{key}\" is not a setting the app knows; it will be ignored")

    check_regexes(strings(cfg.get("titleCleanup"), "titleCleanup"), "titleCleanup")
    return playlist_ids


FILM = re.compile(r"^(.*\S)\s*\(((?:19|20)\d{2})\)$")


def check_lists(playlist_ids):
    if not LISTS.is_dir():
        return
    for path in sorted(LISTS.glob("*.json")):
        rel = path.relative_to(ROOT)
        pid = path.stem
        if slug(pid) != pid:
            err(f"{rel}: file names must be lower-case words joined by hyphens, such as {slug(pid)}.json")
        data = load(path)
        if data is None:
            continue
        if not isinstance(data, dict):
            err(f"{rel}: must be a JSON object")
            continue
        if not isinstance(data.get("name"), str) or not data["name"].strip():
            err(f"{rel}: needs a \"name\"")
        sort = data.get("sort")
        if sort is not None and str(sort).lower() not in ("title", "listed", "added", "provider"):
            err(f"{rel}: \"sort\" must be title, listed, added or provider, found {sort!r}")
        titles = strings(data.get("titles"), f"{rel} titles")
        if not titles:
            err(f"{rel}: has no titles")
        seen = set()
        for t in titles:
            key = t.strip().lower()
            if key in seen:
                warn(f"{rel}: \"{t}\" is listed twice")
            seen.add(key)
            if FILM.match(t.strip()):
                continue
            words = re.sub(r"[^\w*]+", " ", t).split()
            if "*" not in t and len(words) == 1 and len(words[0]) < 6:
                warn(f"{rel}: \"{t}\" has no year, so it matches every title containing that word. "
                     f"For one film write it with its year, such as \"{t} (1995)\"")
            if t.strip("* ") == "":
                err(f"{rel}: an entry of only \"*\" would match every movie")
        if pid not in playlist_ids:
            warn(f"{rel}: not listed under \"playlists\" in config/app.json, so the app will not show it")


def main():
    ids = check_config()
    check_lists(ids)
    for w in warnings:
        print(f"warning: {w}")
    for e in errors:
        print(f"ERROR:   {e}")
    if errors:
        print(f"\n{len(errors)} error(s). Do not publish until these are fixed.")
        return 1
    print(f"OK: config and {len(list(LISTS.glob('*.json'))) if LISTS.is_dir() else 0} playlist file(s) are valid"
          + (f" ({len(warnings)} warning(s))" if warnings else ""))
    return 0


if __name__ == "__main__":
    sys.exit(main())
