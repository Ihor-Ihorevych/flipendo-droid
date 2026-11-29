# HD textures: download from the app (design)

Approved in conversation 2026-11-29. Small change: short design.

## Intent and why

Today an APK without the texture packs asks the player to find and pick a zip of the ESRGAN pack. The player wants the
app to fetch the HD textures itself, and to not have to tick the box again after the first time. HD textures are for
HP1 only.

## Goals

- Ticking "HD textures" in an APK without the packs offers a download (about 680 MB) from GitHub, with progress and a
  cancel button; on success the textures are installed on Play like the zip import does today.
- Once downloaded and installed, the box stays ticked and nothing is asked or downloaded again.
- The box is shown for HP1 only (hidden for HP2 and HP3); HP2 launches never install the packs.
- The menu art follows the game's language (`ru` gets the Russian set, every other language the English one).

## Non-goals

- Updating an installed pack when a newer one is published (the pack is identified by file name; a refresh is a later change).
- The other 15 menu-art languages (the APK itself only carries English and Russian).
- Changing how the self pack (APK that carries the packs) installs them, apart from the HP1-only box.

## Anti-goals

- A half-installed state after a cancelled or failed download, or a pack accepted with a wrong checksum.
- Silent 700 MB downloads: always a confirmation first.

## Constraints

- The files are release assets of `Ihor-Ihorevych/flipendo-droid`, tag `hd-textures-hp1` (a pre-release without an APK;
  `UpdateRules.pick` only considers tags starting `android-v` that carry an APK, so it is never offered as an app update):
  `hp1-hd-textures.zip` (ESRGAN + HD storybooks, 709,273,306 bytes), `hp1-hd-menuart-en.zip`, `hp1-hd-menuart-ru.zip`.
  Each asset's SHA-256 is read from the release API's `digest` field.
- Redistribution of the third-party pack was confirmed by the owner of this project (2026-11-29).
- Free space: the zip plus the unpacked textures (about 1.3 GB) must fit; refuse before downloading.
- Launcher code is plain Java 8 source level, no libraries; pure logic goes in a desktop-testable class (`android/tests/run.sh`).

## Approaches

1. Download on tick, install on Play (chosen): failures are shown where the player acted, Play stays fast; the same
   routine runs at Play for what is missing (language switched, zips cleared).
2. Download and install at Play only: the first Play would block for minutes on a mobile connection with no chance to
   decline; rejected.
3. Stream the download straight into the unpacker: no zip on disk, but the checksum can only be verified after files
   are written; rejected (a bad file would already be installed).

## Decided

- Marker: `.flipendo-hd.list` in the game folder, lines `<asset name> <sha256>`; a menu-art install replaces the other
  language's line. Downloaded zips live in `files/hdpack/` with a `<name>.sha256` sidecar and are deleted once installed.
- Both menu-art zips are complete sets of `Textures/MenuArt/*.dds` (8 files), so switching language only overwrites.
- The manual "choose a zip" import stays as a fallback link below the hint.

## Left to the builder

Exact dialog wording (English text is the translation key in `Tr.java`), view layout of the fallback link, and the
`say()` messages during install.
