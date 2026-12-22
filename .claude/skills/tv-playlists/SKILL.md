---
name: tv-playlists
description: Create, fill, edit or remove the Fire TV app's playlists, the hand-picked sets of movies kept as files in config/lists/. Use when the owner asks for a new playlist or collection (a genre, decade, actor, director, franchise, season or mood), wants movies added to or removed from one, wants one renamed, reordered, shown on or taken off the home screen, or says a movie is missing from or wrongly included in a playlist.
---

# Curating playlists

A playlist is a JSON file in `config/lists/` naming the movies that belong to
it. The app shows whichever of those movies the provider actually has.
`config/app.json` decides which playlists appear. Both are read from `main`.

## Steps for a new playlist

1. `git pull --rebase origin main`.
2. Pick the file name: the playlist's name in lower case with hyphens.
   "Tom Hanks Movies" becomes `config/lists/tom-hanks-movies.json`.
3. Write the file (format below).
4. In `config/app.json`, add the file name (without `.json`) to `playlists`.
   Unless the owner says otherwise, also add `"playlist:<file-name>"` to
   `home.rows` so it gets a row on the home screen.
5. Run `python3 scripts/validate-config.py` and fix every error.
6. Commit and publish to `main` as `CLAUDE.md` describes.
7. Report: the playlist's name, roughly how many films, what you based the
   selection on, and that the count on the TV will be lower because only
   movies the provider carries appear.

To edit a playlist, change its file and follow steps 5 to 7. To remove one,
delete the file **and** remove it from `playlists` and `home.rows`.

## File format

```json
{
  "name": "Tom Hanks Movies",
  "sort": "listed",
  "titles": [
    "Big (1988)",
    "Forrest Gump (1994)",
    "Toy Story"
  ]
}
```

- `name`: shown in the app, written the way the owner said it.
- `sort`: `"listed"` keeps the order of the entries (use it when the order
  means something, such as by year or ranked), `"title"` is A–Z (use it for
  series and big mixed collections), `"added"` is newest arrivals first.
- `titles`: one entry per film or series, as below.

## The two kinds of entry

**One film: title plus year in brackets.** `"Heat (1995)"` matches only that
film. The provider's title, without tags or a language prefix, must be the same
title, and any year it shows must be within one year. This is the default:
**use it for every individual film.**

**A series: no year.** `"Aurora Teagarden"` matches every title containing
those words, so one entry covers the whole series. `*` stands for any text:
`"Garage Sale Myster*"`. Use it only for a franchise or recurring series whose
name is distinctive.

Case, punctuation, accents and look-alike characters never matter, and a
leading "The" is optional.

## Getting good matches

You cannot see how the provider titles its movies, so cover the likely
spellings:

- **Use the original release year.** Check it; a year that is off by more than
  one hides the film.
- **Add a second entry for other common names.** Numerals and words
  (`"Se7en (1995)"` and `"Seven (1995)"`), Roman and Arabic sequel numbers
  (`"Rocky IV (1985)"` and `"Rocky 4 (1985)"`), "Part II" and "II".
- **Subtitles are handled.** For `"Léon: The Professional (1994)"` the app also
  accepts "Leon" or "The Professional" from that year, and a longer provider
  title that ends with the entry.
- **Never use a short series entry for one film.** `"Big"` without a year
  matches every title containing the word "big". The validator warns about
  this.
- **A whole franchise**: a series entry (`"Harry Potter"`) is fine when the
  owner wants all of them. For specific films list each with its year.
- **Remakes**: the year keeps them apart only if the provider shows years. If
  the owner reports a remake slipping in, there is no config fix; say so.

## Choosing what goes in

- Take the owner's intent literally: "Top 80's Movies" means well-known,
  well-regarded films released 1980 to 1989, not everything from the decade.
- Aim for a generous list (the provider will only have part of it): around 40
  to 150 films for a broad theme, and everything that qualifies for a narrow
  one such as a director's films.
- Work from what you know. If web search is available, use it to check release
  years and to fill a list you are unsure of. Do not invent titles; leave out
  anything you cannot place.
- Say in the report that the list is your selection, so the owner knows they
  can ask for additions and removals.

## When the owner says a movie is missing or wrong

- **Missing from a playlist:** ask how the title appears on the TV if they have
  not said, then add an entry in that spelling with the year.
- **Wrongly included:** find the entry that caught it. If it is a series
  entry, replace it with individual film entries. If it is a film entry, the
  provider is showing no year for a same-named film; tell the owner it cannot
  be told apart.
- **A playlist shows nothing:** check it is in `playlists`, that the validator
  passes, and that the movies are not in a category the config hides.

## Playlists that update themselves

Playlists named in `config/auto-lists.json` (such as "In Theatres" and "New on
Netflix") are rewritten every day by a job on GitHub. Never edit their files in
`config/lists/`: the change would be overwritten. To add, remove or adjust one
(another streaming service, more films, a different country), edit
`config/auto-lists.json` as `docs/CONFIG.md` describes. A new one appears after
the job's next daily run, or when the owner runs it from the repository's
Actions tab.
