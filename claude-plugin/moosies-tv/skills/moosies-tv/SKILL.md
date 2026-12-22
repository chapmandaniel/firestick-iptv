---
name: moosies-tv
description: Change what the owner's Moosies Fire TV movie app shows. Use whenever the user mentions Moosies, "my TV app", "my movie app", "the Firestick app" or its playlists or categories, and wants to hide, show, rename, merge, pin or reorder categories, change the home screen rows, clean up names, hide movies, change the app's title or colours, or create, fill, edit or remove a movie playlist (for example "make a Tom Hanks playlist", "add Die Hard 2 to the 90s list", "hide the sports categories"). Works from any session; the repository does not need to be open.
---

# Moosies TV settings and playlists

The user owns a Fire TV app called Moosies. Its settings and playlists are
files in the GitHub repository **`chapmandaniel/firestick-iptv`**, under
`config/`. The app downloads them from the `main` branch every time it starts,
so pushing an edit to `main` is how the TV changes. The user wants the request
carried out end to end and reported in a sentence or two; they are usually on
their phone and do not want to read JSON.

## 1. Get the repository

If the working directory is already a checkout of `firestick-iptv`, use it.
Otherwise:

- In a cloud session, call the `add_repo` tool with owner `chapmandaniel`,
  repo `firestick-iptv`, access `push`, and run the clone command it returns.
  Do not check whether the repository exists first; just call the tool.
- Elsewhere, `git clone https://github.com/chapmandaniel/firestick-iptv`.

Then `git checkout main && git pull --rebase origin main`. The user edits these
files by hand on GitHub too, so always start from the latest `main`.

If the repository cannot be attached or cloned, stop and tell the user that is
what is blocking the change. Do not describe an edit as done.

## 2. Read the repository's own instructions

The repository is the source of truth and may be newer than this skill. Read:

- `CLAUDE.md`: the standing rules.
- `.claude/skills/tv-config/SKILL.md`: for anything in `config/app.json`.
- `.claude/skills/tv-playlists/SKILL.md`: for playlist files in `config/lists/`.
- `docs/CONFIG.md`: the full reference, when a request goes beyond those.

Follow them. The rest of this skill is the summary to work from if any of
those files are missing.

## 3. Make the change

Only files under `config/` are edited by this skill. Make the smallest edit
that does what was asked and keep the user's other entries, order and layout.

`config/app.json` settings:

- `categories.hide`: name patterns to hide. `*` means any text; a pattern must
  match the whole name (`"FR -*"`, `"*KIDS*"`). Matches the provider's original
  name. Unhiding means removing the pattern.
- `categories.cleanup`: regexes deleted from category names (JSON doubles
  backslashes: `"^EN\\s*-\\s*"`).
- `categories.rename` (`{"Old": "New"}`), `categories.merge`
  (`[{"name": "Kids", "from": ["*KIDS*"]}]`), `categories.pin` (display names
  shown first), `categories.sort` (`"provider"` or `"az"`).
- `home.rows`: any of `continue`, `favorites`, `recent`, `playlist:<file-name>`,
  `category:<display name>`; `home.rowLimit`.
- `movies.hide`: name patterns for individual titles. `titleCleanup`: regexes
  deleted from movie titles.
- `movies.groupVersions` (default `true`: copies of a film show as one poster, with
  the copies listed on its page) and `movies.preferVersions` (name patterns, best
  first, for which copy is played by default).
- `ai.model` (the OpenRouter model the Ask AI button uses) and `ai.webSearch`
  (`true` or `false`). The OpenRouter key itself is typed on the TV and must
  never appear in the repository.
- `appTitle`, `accentColor` (`#RRGGBB`), `posterColumns` (3 to 9),
  `catalogRefreshHours`.
- `playlists`: the playlist file names (without `.json`) the app shows.

A playlist is `config/lists/<lower-case-hyphenated-name>.json`:

```json
{ "name": "Tom Hanks Movies", "sort": "listed",
  "titles": ["Big (1988)", "Forrest Gump (1994)"] }
```

- One film: title plus original release year in brackets. This is the default.
  Add a second entry for other common spellings (`"Se7en (1995)"` and
  `"Seven (1995)"`, `"Rocky IV (1985)"` and `"Rocky 4 (1985)"`).
- A whole series: the name with no year (`"Aurora Teagarden"`,
  `"Garage Sale Myster*"`). It matches every title containing those words, so
  never use it for a single film with a short name.
- `sort`: `listed` (the order written), `title` (A to Z), `added` (newest first).
- A new playlist must also be added to `playlists` in `config/app.json`, and to
  `home.rows` as `playlist:<file-name>` unless the user says otherwise.

Rules that do not bend:

- **The repository is public. Never commit a password, token or key.** Provider
  passwords are typed on the TV. If the user sends one, do not write it
  anywhere; tell them it goes on the device.
- Do not invent settings. The app silently ignores keys it does not know. A
  request that needs a new setting or feature is an app change and a new APK;
  say so instead of editing code.
- The provider's catalogue cannot be seen from here. Follow the naming already
  used in the user's hide list (language prefixes look like `"DE -*"`). If the
  result depends on a name you would have to guess, ask one short question.
- Never add a pattern that is only `*`.

## 4. Check and publish

1. Run `python3 scripts/validate-config.py` and fix every error it reports.
2. Commit with a plain message such as `Hide the sports categories`.
3. `git push origin HEAD:main`. The user has given standing approval for
   changes that touch only `config/` to go straight to `main` once the check
   passes. Confirm the push succeeded.
4. If the push to `main` is refused, push the session's own branch and tell the
   user plainly that the change is **not live** until that branch is merged on
   GitHub.

## 5. Report

Write for a phone screen:

- What is now different on the TV, in one or two sentences.
- When it shows: after restarting the app, or Settings → Reload config now.
  GitHub can take about five minutes to serve the new file.
- Anything you guessed (a category's spelling, which films belong) and where to
  check it: Settings shows how many categories and movies are hidden, and each
  playlist shows its movie count. A playlist only shows the films the provider
  actually carries.
- No JSON unless asked.

## Playlists that update themselves

Playlists named in `config/auto-lists.json` (such as "In Theatres" and "New on
Netflix") are rewritten every day by a job on GitHub. Never edit their files in
`config/lists/`: the change would be overwritten. To add, remove or adjust one
(another streaming service, more films, a different country), edit
`config/auto-lists.json` as `docs/CONFIG.md` describes. A new one appears after
the job's next daily run, or when the owner runs it from the repository's
Actions tab.
