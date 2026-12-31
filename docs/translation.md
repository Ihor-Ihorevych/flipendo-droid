# Translating the games' texts

Every game's player-visible text (menus, help, pickups, subtitles, credits headings) can exist in each language of the launcher
(`Tr.java`: en, ru, uk, be, ka, lv, de, es, pt-BR, pt-PT, sl, fr). The texts are **our own translations**: files that hold only our wording under
the games' own line ids. The publisher's English (or Russian) text is read from the player's own install while translating and
checking, and is never copied into the repository.

## What is where

| | |
|---|---|
| `android/lang/<game>/<code>/<Name>.txt` | our translation of one game text file (`hp1`, `hp2`, `hp3`), UTF-8, ini shape (`[section]`, `key=value`); the section/key is the game's id |
| `tools/texts/` | the tools below, `TRANSLATOR.md` and `REVIEWER.md` (the briefs for translation and review jobs), `glossary/<code>.md` |
| `tools/texts/work/` | **gitignored**: the English chunks (the publisher's text) and the translators' answers |

Codes: `rsl` (our Russian, never `rus`, which is the editions' own), `ukr`, `bel`, `ger`, `est` (Spanish), `ptb` (pt-BR), `ptp` (pt-PT),
`lav`, `geo`, `slv` (Slovenian), `fre` (French), `zhs` (Simplified Chinese, never `sim`, the editions' own). HP1 and HP2 read single-byte text on Android: Windows-1252 for `ger fre est ptb ptp` (`fre` has no `œ`, the fonts lack it: `oe`; `assemble.py` puts a non-breaking space before `! ? : ;`), Windows-1251 for `rsl ukr bel`,
Windows-1257 for `lav`, Windows-1250 for `slv` (only č š ž are drawn from Noto Sans: the fonts have è, not č, and no š ž), and a table of our own for `geo` (the 33 letters of Mkhedruli in the bytes 0xC0..0xE0, Windows-1252 for the
rest). The letters the games' fonts lack are drawn from Noto Sans (Noto Sans Georgian for `geo`) by `src/hp1/HP1Cyrillic.cpp`, which
takes the encoding from `--text-encoding=cp1251|cp1257|cp1250|geo|utf8` (`--cyrillic` is `cp1251`); the byte tables are `src/knowwonder/KWTextEncoding.cpp`
(unit tests: `src/tests/TestKWTextEncoding.cpp`) and `textlib.encode_text` writes the same table in Python.
`tools/texts/encode.py` writes the files in that encoding at build time (`android/build-apk.sh` packs them as
`assets/text/<game>/<code>/`).

**Chinese** does not fit in a byte: `zhs` is UTF-8 with a byte order mark (`utf8`), drawn from Noto Sans SC in all three games. The font is
`resources/noto/NotoSansSC-Regular.ttf` (SIL Open Font License), cut by `tools/texts/subset_font.py` to GB2312's common characters and those the
texts use (1.1 MB): run it again when a text brings a new one; `check_texts.py` reports characters the font lacks. Chinese has no
spaces, so lines break between characters, not before closing or after opening punctuation: `src/knowwonder/KWTextWrap.cpp` (HP1, HP2),
`linebreak.rs` in R3paro (HP3). How it is drawn: [re/engine/fonts.md](re/engine/fonts.md#letters-the-font-textures-lack-translated-texts).

## State

HP1 and HP2 exist in all twelve languages (`android/lang/hp1|hp2/<code>`), HP3 too (`android/lang/hp3`). `fre` (all three games, and the launcher: `Tr.java` T6) passed `check_texts.py` and one review pass (`REVIEWER.md`, 2026-12-28: about 290 game lines and 14 launcher strings corrected); no native reader has read it yet. `zhs` (all three games, and the launcher: `Tr.java` T7) is a machine translation with its own glossary (`zhs.md`), one review pass and `check_texts.py`; no native reader has read it either. `slv` (all three games, and the launcher: `Tr.java` T5) is a first translation too: its glossary (`slv.md`) was written from general knowledge of the Slovenian editions, not from them, and it wants a native reader. `lav` and `geo` (HP1 and HP2) are first
translations that passed `check_texts.py` and nothing more: their glossaries (`lav.md`, `geo.md`) were written from the HP3 files and are best effort,
and they want a native reader. The HP3 sets have not been through a review pass either. Georgian letters are wide: a long line can be clipped by
the box of a menu item (the main menu's "Start Game" is just "დაწყება"), which the character limits of the checker do not catch.

## Workflow

1. `tools/texts/extract.py <game>` cuts the player's English files (paths in `textlib.GAMES`, override with `--src` or
   `HP1_TEXT_SRC` ...) into chunks of 150 texts in `work/<game>/`.
2. Translate each chunk (a job following `TRANSLATOR.md` and the language's glossary) into `work/<game>/out-<code>/`; then a review
   job (`REVIEWER.md`) corrects it in place. The glossary's **CANONICAL choices** section overrides everything: names and terms are
   fixed there so a word reads the same in every game.
3. `tools/texts/assemble.py <game> <code>` orders the answers like the game's own file and writes `android/lang/<game>/<code>/`.
4. `tools/texts/check_texts.py <game> <code>` (with the install) must report 0 errors: missing or extra ids, empty values, changed
   placeholders (`%s`, `\n`, tags), text longer than the field takes, characters the encoding cannot write, letters of the wrong
   alphabet, typographic quotes (no glyphs in the games' fonts), and the **copy guard** (our text may not equal or nearly equal the
   publisher's own translation in the install's other-language files). `--no-source` checks the structure only (no install needed).
5. Run the game with the texts (desktop: install the encoded files as the game's `.int` files in a scratch copy and start with
   `--text-encoding=cp1251` (`rsl ukr bel`), `cp1257` (`lav`), `cp1250` (`slv`), `geo` or `utf8` (`zhs`), with `SurrealEngine.pk3` next to the exe; Android: the launcher does it, see below) and look at the menu, an options page, a subtitle.

## How the launcher puts a translation in (HP1)

`SetupActivity.applyTextTranslation` copies `assets/text/hp1/<code>/<Name>.txt` over the game's `System/<Name>.int` (the originals are kept in
`.text-backup`, the keys a translation lacks fall back to the English ones, `IniRepair.merge`) and `Language=int` stays: a new `Language=` code
would take the scripts' default font branch (smaller fonts), silence Harry's spoken incantations and look for another splash logo. The
marker `.flipendo-text` holds the encoding (`cp1251`, `cp1257`, `cp1250`, `geo`, `utf8`; `android_main.cpp` passes it as `--text-encoding=`; an older marker with any other text means Russian, `--cyrillic`) and is written only for translations whose letters the fonts lack (`SetupActivity.textEncoding`): bytes 0xC0 and up of a Latin-1 translation must stay the fonts' own. By
default the game's texts follow the launcher's language (`SetupActivity.textOfLauncher`), the **Language** row of Settings > Game folders
overrides it, and English removes the translation again. See also `docs/android.md` (Languages).

## Rules

- Own wording, from the meaning of the English. Never use the publisher's translations, existing fan or edition translations, or another
  language's file for the same ids as a source.
- Plain punctuation (straight quotes, `...`, `-`); no curly quotes or dashes (no glyphs in the bitmap fonts). Names in the Latin script
  keep their letters without accents in Cyrillic files.
- Spell incantations stay in Latin. Placeholders and markup stay exactly as in the English.
- Keep the length near the English: subtitles sit in a timed box on a bitmap font, menu labels in buttons.
- Voices are not translated (HP1/HP2: English; HP3: the edition's).
