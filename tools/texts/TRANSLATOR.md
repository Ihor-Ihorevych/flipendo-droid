# Brief for a translation job

You translate one chunk of a Harry Potter game's player-visible text into one language. The result becomes a text file of the
open-source Flipendo port: **it must be your own wording**, written from the meaning of the English line. Never copy or look up
the games' own translations (no publisher Russian, Fargus/SoftClub, no installed `.rus`/`.ukr`/`.ger` etc. files of the games, no
existing translation files in the repository's other languages for the same ids): translate from the English only. A checker
rejects lines that equal or nearly equal the publisher's translation.

## Input and output
- The chunk: `tools/texts/work/<game>/<name>-NNN.tsv`, lines `id<TAB>kind<TAB>max<TAB>English`.
- Write `tools/texts/work/<game>/out-<code>/<name>-NNN.tsv` (same chunk name), lines `id<TAB>translation`: **every id of the
  chunk, in the same order, one line each, nothing else** (no header, no comments, no blank lines). UTF-8. The id is copied
  exactly as given.
- `max` is the most characters the field takes: stay under it, and aim at about the English length (subtitles sit in a timed box on a
  bitmap font).

## Rules
- Keep every placeholder and markup token exactly as in the English: `%s`, `%d`, `%1`, `\n` (the two characters backslash n: keep it
  where the English has it), `<...>`, `[...]` tags. Do not add new ones.
- Keep punctuation plain: straight quotes `"` and `'`, `-` for dashes, three dots `...` for an ellipsis. No curly quotes, no `...` character, no
  em dash (the games' bitmap fonts have no glyphs for them). Keep the English text's own quote marks where it has them.
- Spell incantations stay in Latin exactly as written (Wingardium Leviosa, Expelliarmus, Lumos, Alohomora, Flipendo, Rictusempra...).
  Names of people, houses, places, creatures, spells' effects, objects and the Wizard Cards follow the **glossary** of the language
  (`tools/texts/glossary/<code>.md`: read it first; it fixes the official/established translations). A term not in the glossary: use the
  language's established book/film translation; if there is none, translate literally and consistently.
- `kind`: `subtitle` is a spoken line: keep the speaker's tone, address (ty/vy, du/Sie...) and register of the character; keep
  contractions natural; do not explain. `ui`: menu and option labels, short and imperative as in games. `help`: instructions to the
  player: clear, same tense and person as the English. `keycap`: the name of a keyboard key (Enter, Left Arrow, Num Lock...): use the key name
  printed on keyboards of that language's market. `credit`: a heading of the credits: translate headings and role names, never names of
  people or companies. `tip`: a loading tip.
- Keep capitalisation style of the English (a menu item in capitals stays in capitals), numbers and digits unchanged.
- Do not leave a line in English unless it is a name, a spell, a brand or a symbol. Do not translate ids, section names or numbers.
- The `max` column counts characters of the translation. Cyrillic and accented letters count as one.
- The language's own letters only: `rsl`, `ukr`, `bel` are written in Cyrillic (ukr/bel: no `ы э ъ ё` in ukr; no `и щ ъ ї є ґ` in bel);
  `ger` `est` `ptb` `ptp` use only characters of Windows-1252 (ä ö ü ß, á é í ó ú ñ ¿ ¡, ã õ ç â ê ô à...) with straight punctuation;
  `fre` uses French letters of Windows-1252 (é è ê à â î ï ô û ù ç; write `oe`, never `œ`) with a normal space before `!` `?` `:` `;`;
  `lav` uses Latvian letters (ā č ē ģ ī ķ ļ ņ š ū ž);
  `slv` uses Slovenian letters (č š ž) and no other accented letter;
  `zhs` is Simplified Chinese with full-width punctuation (`，。！？：……`, against the plain-punctuation rule above; quotes stay straight), no
  spaces between characters, and a Chinese character counts as **two** towards `max`.

## When done
Reply with: the number of lines written, and a short list of anything you were unsure about (a term the glossary lacks, an
untranslatable pun, a line that could not fit `max`). Do not paste the translations in the reply.
