# Config file

The app reads `config/app.json` from the `main` branch of this repository every
time it starts:

    https://raw.githubusercontent.com/chapmandaniel/firestick-iptv/main/config/app.json

Edit the file on GitHub, commit, and restart the app (or use Settings → Reload
config now). GitHub can take up to about five minutes to serve a new version.
No reinstall is needed.

If the file can't be downloaded, the app uses the last copy it downloaded, and
failing that the copy that was built into the APK. If the file has a mistake in
it, the app keeps its current settings and shows the error under Settings.

**This repository is public. Never put a password in this file.** Passwords are
typed once on the Firestick and stay there.

Every setting is optional. Anything you leave out keeps its default.

## Appearance

| Setting | Default | Meaning |
|---|---|---|
| `appTitle` | `"My Movies"` | Name shown at the top of the menu |
| `accentColor` | `"#F5B841"` | Highlight colour, as `#RRGGBB` |
| `posterColumns` | `6` | Posters per row in grids (3 to 9) |
| `catalogRefreshHours` | `12` | How often the movie list is re-downloaded |

## Playlists

A playlist is a hand-picked set of movies, such as "Hallmark Mysteries". Each
one is a file in [`config/lists/`](../config/lists), and the config names the
ones to show:

```json
"playlists": ["hallmark-mysteries", "christmas"]
```

That shows `config/lists/hallmark-mysteries.json` and `config/lists/christmas.json`
in the menu, in that order. To also get a playlist as a row on the home screen,
add `"playlist:hallmark-mysteries"` to the home rows.

A playlist file looks like this:

```json
{
  "name": "Christmas",
  "sort": "title",
  "titles": [
    "Home Alone (1990)",
    "Die Hard (1988)",
    "The Santa Clause",
    "*Grinch*"
  ]
}
```

| Setting | Meaning |
|---|---|
| `name` | Name shown in the app |
| `titles` | What belongs in the playlist (see below) |
| `sort` | `"title"` (A–Z, the default), `"listed"` (the order of the entries in the file), `"added"` (newest first) or `"provider"` |

There are two kinds of entry.

**A single film** ends with its year: `"Heat (1995)"`. It matches only that
film. The provider's title, minus tags and language prefixes, has to be that
title, and if the provider shows a year it has to be within one year of yours.
So `"Heat (1995)"` finds `EN - Heat (1995) [4K]` but not "Dead Heat" or "The
Heat (2013)", and `"Total Recall (1990)"` skips the 2012 remake. Where a film
goes by more than one name, list each: `"Se7en (1995)"` and `"Seven (1995)"`.

**A series** has no year: `"Aurora Teagarden"`. It matches every title that
contains those words, so one entry covers a whole film series, such as
`EN - Aurora Teagarden Mysteries: A Bone to Pick (2015)`. `*` stands for any
text: `"Garage Sale Myster*"` covers both "Mystery" and "Mysteries". A short
series entry can pull in unrelated movies (`"Jane Doe"` would also match "The
Autopsy of Jane Doe"), so use single-film entries when a name is that common.

Case, punctuation, accents and look-alike characters never matter.

Only movies your provider actually has can appear, and movies hidden by the
category or title rules stay hidden. To add a playlist: create the file in
`config/lists/`, add its name to `"playlists"`, commit, and restart the app.

## Playlists that update themselves

Some playlists follow the outside world: what is in cinemas, what a streaming
service added recently. `config/auto-lists.json` names them, and a job on
GitHub rewrites their files in `config/lists/` once a day from TMDB
(themoviedb.org). The app reads them like any other playlist, so no app update
is involved. As always, only the films your provider carries appear.

```json
{
  "regions": ["US", "CA"],
  "language": "en",
  "lists": [
    { "id": "in-theatres", "name": "In Theatres", "type": "theatres", "days": 60, "limit": 60 },
    { "id": "new-on-netflix", "name": "New on Netflix", "type": "streaming",
      "providers": ["Netflix"], "months": 18, "limit": 80 }
  ]
}
```

- `regions`: the countries whose cinemas and streaming catalogues count.
- `language`: only films originally made in this language (`en` = English).
- `type: "theatres"`: films that opened in cinemas in the last `days` days,
  most popular first.
- `type: "streaming"`: films released in the last `months` months that the
  service includes with its subscription, newest first. `providers` is the
  service's name as TMDB writes it ("Netflix", "Amazon Prime Video",
  "Disney Plus", "Max", "Apple TV+", "Crave"); give alternatives if unsure.
- `limit`: the most films to list.

The first time a playlist is written it is added to `playlists` and to the home
screen. After that you can move or remove its home row and the job leaves your
choice alone. To stop a playlist, delete its entry here, its file in
`config/lists/`, and its name from `config/app.json`.

**Don't edit these playlist files by hand**: the next run overwrites them.

The job needs a free TMDB API key, stored as a repository secret named
`TMDB_API_KEY` (GitHub → the repository → Settings → Secrets and variables →
Actions). It must never be written into a file here. To run the job straight
away: Actions → "Update automatic playlists" → Run workflow.

## Accounts

Each account is an Xtream Codes login. The app asks for the password the first
time you open one.

```json
"accounts": [
  { "name": "Main", "server": "http://example.com:8080", "username": "myuser" },
  { "name": "Backup", "server": "http://other.example:80", "username": "myuser2" }
]
```

`id` is optional and defaults to the name in lower case. Favourites and watch
history are stored per `id`, so keep it stable if you rename an account.

The server address and username are visible to anyone who finds this
repository. If you'd rather not publish them, leave `accounts` empty and sign
in on the device instead (Accounts → Add an account on this device).

## Home screen

```json
"home": {
  "rows": ["continue", "favorites", "recent", "playlist:hallmark-mysteries", "category:Kids"],
  "rowLimit": 30
}
```

| Row | Shows |
|---|---|
| `continue` | Movies you started and haven't finished |
| `favorites` | Your favourites, newest first |
| `recent` | The newest additions to the catalogue |
| `playlist:NAME` | The first movies of a playlist, using its file name |
| `category:NAME` | The first movies of a category, using its name as shown in the app |

Rows appear in the order listed. A row with nothing in it is left out.
`rowLimit` is the most posters per row (5 to 100).

## Categories

```json
"categories": {
  "hide":   ["Adult*", "*XXX*"],
  "cleanup": ["^EN\\s*-\\s*"],
  "rename": { "EN - Action": "Action", "VOD | Comedy": "Comedy" },
  "merge":  [ { "name": "Kids", "from": ["Kids*", "*Cartoon*"] } ],
  "pin":    ["Kids", "Action"],
  "sort":   "provider"
}
```

| Setting | Meaning |
|---|---|
| `hide` | Categories to remove. Their movies also disappear from search, Recently Added and everywhere else. |
| `cleanup` | Text to strip from every category name. The example removes a leading `EN - `, so "EN - Action" shows as "Action". These are regular expressions, written the same way as in Title clean-up below. |
| `rename` | Provider name → the name you want. Wins over `cleanup` for that category. |
| `merge` | Combine several provider categories into one. |
| `pin` | Categories to list first, in this order. Uses the names as shown in the app (after renaming and merging). |
| `sort` | Order of the rest: `"provider"` (as the provider lists them) or `"az"`. |

Names ignore upper and lower case, and look-alike characters count as the
ordinary ones: `"*4K*"` matches `4K`, `⁴ᴷ`, `4ᴋ` and `４Ｋ` alike, and `"*HD*"`
matches `ᴴᴰ`. `*` stands for any text, so `"Adult*"`
matches every category starting with "Adult" and `"*4K*"` matches any category
containing "4K". Rules are applied in this order: merge, hide, rename, clean-up,
then pin and sort. `hide`, `rename` and `merge` match the provider's original
names; `pin` and home rows use the names as shown after clean-up. Categories that end up with the same name are combined.

## TV shows

When the account has TV series, a **TV Shows** entry appears in the menu. It
needs no settings of its own: the rules under `categories` (hide, rename,
merge, clean-up, pin, order), `movies.hide` and `titleCleanup` apply to show
categories and show titles exactly as they do to movies. So a hide pattern
written for movie categories also hides the show categories it matches.

Curated playlists and the home screen rows in `home.rows` are movies only. The
TV Shows front page builds its own rows: Continue Watching, Favourite Shows,
Recently Updated, then the first twelve show categories.

## Hiding individual movies

```json
"movies": {
  "hide": ["*4K*", "*CAM*"]
}
```

Any movie whose title matches is removed everywhere, whichever category it is
in. The patterns work the same way as for categories. Settings shows how many
categories and movies the config is currently hiding, which is the quickest way
to check that a new rule matched something.

## Copies of the same movie

Providers often carry a film several times: in HD and 4K, in different
categories, with different prefixes. From version 0.7 the app shows each film
**once** everywhere (categories, rows, playlists, search, favourites). Opening
it lists every copy under "versions", each with the provider's own name and its
category, so you can pick the one to play.

Two entries count as the same film when their titles agree once language and
quality prefixes (`EN - `, `4K - `), bracketed tags (`[4K]`, `(MULTI)`) and
quality words (`HD`, `HEVC`, `1080p`) are removed, and their years agree. A
copy that shows no year joins the film of that name if the catalogue has only
one; if there are two (an original and a remake) it stays separate.

Favourites, "watched" and Continue Watching belong to the film, whichever copy
you used. Copies in hidden categories are not listed.

```json
"movies": {
  "groupVersions": true,
  "preferVersions": ["*4K*", "EN -*"]
}
```

- `groupVersions`: `false` goes back to showing every copy separately.
- `preferVersions`: which copy the main Play button and the poster use, best
  first. Each pattern is matched against the copy's original title and its
  original category name. Leave it out and the first copy in the provider's
  order is used.

## Ask AI

Each movie's page has an **Ask AI** button. It asks a model on
[OpenRouter](https://openrouter.ai) for the film's IMDb, Rotten Tomatoes and
Metacritic scores and a short summary of what critics and audiences thought.

The OpenRouter key is typed once on the TV, under Settings → Ask AI, and is
stored only on that device. **Never put the key in this file**: the repository
is public. Each press is billed to that key's OpenRouter account.

```json
"ai": {
  "model": "anthropic/claude-sonnet-5.6",
  "webSearch": true
}
```

- `model`: any model name from openrouter.ai/models. Leave the section out to
  use the app's default.
  Tested in December 2026 with web search on, three to four films each
  (ten for Sonnet):

  | Model | Typical cost per press | Time | Notes |
  |---|---|---|---|
  | `anthropic/claude-sonnet-5.6` | 4–13 cents | 4–9 s | Cleanest answers; all ten test films came back right |
  | `anthropic/claude-haiku-5.5` | 2–4 cents | 5–7 s | Good; wordier consensus |
  | `openai/gpt-5.6-luna` | 1–4 cents | 3–12 s | Good; once reported "0%" for a film with no reviews |
  | `openai/gpt-6-luna` | 2 cents | 6–19 s | Complete scores; slow on new releases |
  | `google/gemini-3.5-flash-lite` | under 1 cent | 1.5 s | Fastest; 42 of 42 answered. Often lacks Metacritic, and sometimes Rotten Tomatoes, for films still in cinemas |
  | `google/gemini-3.8-flash` | about 1 cent | 3–9 s | Unreliable: about a third of requests failed |
  | `openai/gpt-6.1-terra` | 4 cents | 40–150 s | Correct but far too slow |

- `webSearch`: `true` lets the model search the web, so scores are looked up
  rather than recalled; it is slower and costs a little more per press.
  `false` answers from the model's memory, which is often wrong or out of date
  for scores and knows nothing of recent films.

### Getting the key onto the TV without typing it

GitHub never shows a secret again once it is saved, and this repository is
public, so the app cannot simply read the key from the repository's secrets.
Instead a workflow encrypts it:

1. In the repository's secrets, keep `OPEN_ROUTER_API_KEY` and add
   `SECRETS_PASSPHRASE`: at least 16 characters, long and random (five or six
   unrelated words work well).
2. Actions → "Publish encrypted keys" → Run workflow. It writes
   `config/secrets.enc`.
3. On the TV: Settings → Ask AI, type the passphrase, press
   **Pull key from GitHub**. The passphrase is remembered, so after changing
   the key and running the workflow again, the button alone is enough.

Anyone can download `config/secrets.enc`, and old copies stay in the
repository's history, so the passphrase is the only thing protecting the key.
A short or guessable passphrase gives the key away. Setting a spending limit on
the key at openrouter.ai keeps a leak cheap.

Answers come from an AI model and can be wrong. An answer is kept until the app
is closed, so pressing the button again for the same film costs nothing.

## Title clean-up

```json
"titleCleanup": ["\\[4K\\]", "^EN\\s*-\\s*", "\\(\\d{4}\\)$"]
```

Each entry is a regular expression; whatever it matches is removed from movie
titles. Case is ignored. Backslashes must be doubled because this is JSON. The
three examples remove `[4K]`, a leading `EN - `, and a trailing year like
`(2021)`. A pattern with a mistake in it is skipped.
