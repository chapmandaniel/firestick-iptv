---
name: tv-config
description: Change the Fire TV app's settings in config/app.json. Use when the owner wants to hide, show, rename, merge, pin or reorder categories, strip text from category names or movie titles, hide movies by title, change the home screen rows, the app title, the accent colour or the number of posters per row, or add or remove a provider account.
---

# Changing the app's settings

All settings live in `config/app.json`. The app downloads it from `main` at
every start. `docs/CONFIG.md` describes every setting; read it when a request
goes beyond the cases below.

## Steps

1. `git pull --rebase origin main` so you start from the owner's latest edits.
2. Read `config/app.json`. Make the smallest edit that does what was asked.
   Keep every other entry, the ordering and the layout as they are.
3. Run `python3 scripts/validate-config.py`. Fix every error.
4. Commit with a message that says what changed in plain words
   (`Hide the French and Spanish categories`), then publish as `CLAUDE.md`
   describes: straight to `main` for config-only changes.
5. Tell the owner what changed, that it shows after restarting the app (or
   Settings → Reload config now, allowing up to five minutes), and anything
   you had to guess.

## Translating requests into settings

| The owner says | Setting to change |
|---|---|
| "Hide the X categories" | Add patterns to `categories.hide` |
| "Bring back X" / "unhide X" | Remove the matching pattern from `categories.hide` |
| "Remove the 'EN - ' from category names" | Add a regex to `categories.cleanup` |
| "Call X 'Y'" | Add `"X": "Y"` to `categories.rename` |
| "Put all the kids stuff together" | Add `{ "name": "Kids", "from": [...] }` to `categories.merge` |
| "Put X at the top" | Add the display name to `categories.pin` |
| "Sort the categories alphabetically" | `categories.sort` = `"az"` |
| "Hide CAM copies" / "hide movies with X in the title" | Add patterns to `movies.hide` |
| "Play the 4K copy by default" / "prefer the English one" | Put patterns in `movies.preferVersions`, best first |
| "Stop grouping copies" / "show every version separately" | `movies.groupVersions` = `false` |
| "Use a different AI model" / "turn off AI web search" | `ai.model` (an OpenRouter model name), `ai.webSearch` |
| "Strip [4K] from titles" | Add a regex to `titleCleanup` |
| "Add a row for X" / "remove the X row" | Edit `home.rows` |
| "Bigger posters" / "more per row" | `posterColumns` (3 to 9; fewer columns means bigger posters) |
| "Change the name / colour" | `appTitle`, `accentColor` (`#RRGGBB`) |

## How the two kinds of pattern work

**Name patterns** (`hide`, `rename` keys, `merge.from`, `pin`, `movies.hide`):
plain text where `*` stands for any text. They must match the **whole** name,
so use `"FR -*"` for names starting with "FR -" and `"*KIDS*"` for names
containing "KIDS". Case does not matter. Look-alike characters are treated as
ordinary ones, so `"*4K*"` also matches `⁴ᴷ`.

**Clean-up patterns** (`categories.cleanup`, `titleCleanup`): regular
expressions; whatever they match is deleted. In JSON every backslash is
doubled: the regex `^EN\s*-\s*` is written `"^EN\\s*-\\s*"`.

Which names each rule sees:

- `hide`, `rename` and `merge` match the provider's **original** category name
  (`EN - Action`), before clean-up.
- `pin` and `category:NAME` home rows use the name **as shown in the app**
  (`Action`), after rename, merge and clean-up.

## Getting it right

- **You cannot see the provider's names.** If the owner says "hide the German
  ones", follow the pattern already used in their hide list (they write
  language prefixes as `"DE -*"`). If the request does not say how the
  categories are named and the existing rules give no clue, ask how the name
  appears on the TV rather than guessing.
- **Hiding is thorough.** Movies in a hidden category disappear from search,
  rows, playlists and favourites too. Mention this if the owner might not
  expect it.
- **Broad patterns are risky.** `"*IN*"` would hide "Animation" and "Christmas
  Films". Prefer patterns anchored to a prefix. Never add a pattern that is
  only `*`.
- **Unhiding means deleting a pattern**, and one pattern can cover several
  categories. If removing it would bring back more than was asked for, replace
  it with narrower patterns for the ones that should stay hidden.
- **`playlist:NAME` home rows** need that playlist listed under `playlists`.
  For the playlist files themselves use the `tv-playlists` skill.
- **Accounts:** `accounts` entries take `name`, `server` and `username` only.
  Never a password; the app asks for it on the TV.
- **A setting the app does not have** is not a config edit. Do not invent
  keys: the app ignores them silently. Tell the owner it needs an app change
  and a new APK.
