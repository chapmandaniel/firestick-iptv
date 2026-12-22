# Moosies: a Fire TV movie app configured from this repository

This repository holds two things:

1. **Settings and playlists** in `config/`. The app on the TV downloads these
   from the `main` branch every time it starts. Editing them is how the owner
   changes what the app shows. This is the everyday work.
2. **The app's source** in `app/` (Kotlin, Compose for TV). Changing it means
   building and installing a new APK. This is occasional work.

The owner mostly works from the Claude Code phone app and wants requests like
"hide the Spanish categories" or "make a Christmas playlist" carried out end to
end, without having to review JSON.

## Changing settings or playlists

Use the skills: `tv-config` for anything in `config/app.json`, `tv-playlists`
for the playlist files in `config/lists/`. The `tv-curator` agent bundles both.
`docs/CONFIG.md` is the full reference for every setting.

Rules that always apply to `config/`:

- **Never write a password, token or API key anywhere in this repository.** It
  is public. Provider passwords are typed on the TV. If the owner pastes one,
  do not commit it; tell them it belongs on the device.
  The one exception is `config/secrets.enc`, which only the "Publish encrypted
  keys" workflow writes: it holds the owner's keys encrypted with a passphrase.
  Never edit it, never write its passphrase or a decrypted key anywhere.
- **Run `python3 scripts/validate-config.py` before every commit** and fix every
  error it reports. Read the warnings and act on the ones that apply.
- **Change only what was asked.** The owner edits these files by hand too. Keep
  their other entries, their ordering and their formatting.
- **Publish to `main`.** The app only reads `main`, so a change sitting on
  another branch does nothing. The owner has given standing approval for
  changes that touch only `config/` to be committed and pushed straight to
  `main` once the validator passes: `git pull --rebase origin main`, commit,
  `git push origin HEAD:main`. If the push to `main` is refused, push the
  session's branch instead and tell the owner plainly that the change is not
  live until that branch is merged.
- **Say when it takes effect.** A change shows after the app is restarted, or
  after Settings → Reload config now. GitHub can take up to about five minutes
  to serve a new version of a file.

## Playlists a job maintains

The playlists named in `config/auto-lists.json` ("In Theatres", "New on
Netflix" and so on) are rewritten daily by `.github/workflows/auto-lists.yml`
from TMDB. Do not edit their files in `config/lists/` by hand; change
`config/auto-lists.json` instead (see docs/CONFIG.md). The job's TMDB key is a
repository secret and never belongs in a file. Sessions here have no key, so
they cannot run the job; the owner runs it from the repository's Actions tab.

## Changing the app itself

Anything under `app/`, the build files, or `scripts/` is a code change: work on
a branch and ask before merging to `main`. A code change does nothing for the
owner until a new APK is built and installed, so say so. Building needs the
Android SDK (`./gradlew assembleDebug`); if the session has no SDK, say that the
change is written but not built or tested rather than implying it is done.
`./gradlew testDebugUnitTest` runs the tests.

A setting that the installed app does not understand is silently ignored. If a
request needs a setting that does not exist yet, that is a code change plus a
new APK, not a config edit; tell the owner before starting.

## Releasing a new build

The installed app updates itself from the `apk` branch: Settings → Update reads
`version.json` there and downloads `my-movies.apk`. To release, raise
`versionCode` and `versionName` in `app/build.gradle.kts`, build, then replace
`my-movies.apk` on the `apk` branch and set `version.json` to the new
`versionCode`, `versionName` and the APK's `sha256`. Push the APK and
`version.json` in the same commit.

An update only installs if it is signed with the same key as the build already
on the TV. If the signing key is not available, say so: the owner would have to
uninstall and reinstall, losing favourites and sign-in. Never commit a signing
key to this public repository.

## What cannot be known from here

Sessions cannot see the provider's catalogue: not its category names, not how
it titles movies. So a rule or playlist entry is a best guess until the owner
checks the TV. Say that, and tell them where to look: Settings shows how many
categories and movies the config hides, and each playlist shows its movie
count.

## The account plugin

`claude-plugin/moosies-tv/` is a copy of these instructions packaged as a
plugin for the owner's Claude account, so a session that is not opened on this
repository can still make config changes. It points back to the files here.
When the rules in this file or in `.claude/skills/` change in a way its summary
contradicts, update it and tell the owner it needs saving to their account
again.
