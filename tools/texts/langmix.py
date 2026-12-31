#!/usr/bin/env python3
"""Finds lines written in the wrong language (a translation job that picked up another job's text).

  tools/texts/langmix.py hp1 ger [est ptb ...]

Scores every line of android/lang/<game>/<code>/*.txt with the commonest function words of ger, est, ptb, ptp and English and reports a
line when another language scores clearly higher than the file's own. Cyrillic and Chinese files are checked for Latin-only lines.
"""
import re
import sys

import textlib as T

WORDS = {
    "ger": "der die das und ist nicht ich du er sie es wir ihr ein eine einen mit auf für von zu den dem des im auch aber wie wenn dass habe hast hat wird kann mich dich mir dir uns noch nur schon sehr hier da was wer".split(),
    "fre": "le la les un une des et est pas je tu il elle nous vous ce ça que qui ne dans pour avec sur au du mais comme quand très ici là sont as ai peux".split(),
    "est": "el la los las y es no yo tú él ella nosotros un una con en por para de del al que se lo su sus mi te me pero como cuando muy aquí ahí qué quién está son hay tengo tienes tiene puedo".split(),
    "ptb": "o a os as e é não eu você ele ela nós um uma com em por para de do da dos das ao que se lhe seu sua meu minha pra mas como quando muito aqui ali está são tem tenho posso né cê".split(),
    "ptp": "o a os as e é não eu tu ele ela nós um uma com em por para de do da dos das ao que se lhe seu sua meu minha mas como quando muito aqui ali está são tem tenho posso estás estou".split(),
    "en": "the and is are you your to of in it that this with for on be have not what who here there my me we they he she".split(),
}


def score(text, lang):
    toks = re.findall(r"[^\W\d_]+", text.lower())
    ws = set(WORDS[lang])
    return sum(1 for t in toks if t in ws)


def main():
    game = sys.argv[1]
    codes = sys.argv[2:]
    bad = 0
    for code in codes:
        own = code
        base = T.LANG_DIR / game / code
        for f in sorted(base.glob("*.txt")):
            entries, _ = T.load_entries(f)
            for i, (s, k, v) in entries.items():
                if code in ("rsl", "ukr", "bel"):
                    if len(v) > 25 and not re.search(r"[Ѐ-ӿ]", v):
                        bad += 1
                        print("%s/%s %s: no Cyrillic: %s" % (code, f.name, k, v[:60]))
                    continue
                if code == "zhs":
                    if len(v) > 25 and not re.search(r"[\u4e00-\u9fff]", v):
                        bad += 1
                        print("%s/%s %s: no Chinese: %s" % (code, f.name, k, v[:60]))
                    continue
                if code not in WORDS or len(v) < 25:
                    continue
                mine = score(v, own)
                other = max((score(v, l), l) for l in WORDS if l != own and not (own in ("ptb", "ptp") and l in ("ptb", "ptp")))
                if other[0] >= 3 and other[0] > mine + 1:
                    bad += 1
                    print("%s/%s %s: looks %s (%d vs %d): %s" % (code, f.name, k, other[1], other[0], mine, v[:70]))
    print("%d suspicious lines" % bad)
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
