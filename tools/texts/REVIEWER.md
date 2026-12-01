# Brief for a review job

You review a translation done by another translator, chunk by chunk, and fix it in place. Read `tools/texts/TRANSLATOR.md` (the same
rules apply to what you write) and the glossary of the language (`tools/texts/glossary/<code>.md`; the section **CANONICAL choices**
overrides every other entry and every variant the translator used).

For each chunk you are given:
- the English: `tools/texts/work/<game>/<name>-NNN.tsv` (`id<TAB>kind<TAB>max<TAB>English`),
- the translation: `tools/texts/work/<game>/out-<code>/<name>-NNN.tsv` (`id<TAB>translation`).

Compare line by line and **rewrite the translation file with the corrections** (same ids, same order, same line count, UTF-8, tab separated,
nothing else in the file). Fix:
1. Mistranslations, omissions and additions (meaning must match the English), wrong gender/number/case, wrong speaker register (ти/ви,
   Sie/du...), unnatural phrasing, typos and non-words (for example a mangled imperative), wrong or inconsistent spelling of a name.
2. Terms that differ from the glossary's canonical choices (normalize every occurrence, including inflected forms).
3. Anything over `max`, broken placeholders (`%s`, `\n`, tags), curly quotes/dashes, letters of the wrong alphabet.
4. Lines left in English that should be translated. Do not "improve" lines that are already correct: keep the translator's wording
   when it is good, change only what is wrong or inconsistent.

Do not open any other game file, existing translation or android/lang file, and never use the publisher's own translations.
Use the Write tool to write the corrected file; verify line count and ids against the chunk afterwards.

Reply with: per chunk, how many lines you changed, the kinds of problems found (a few examples as id: problem), and any term that needs a
glossary decision. Do not paste the translations.
