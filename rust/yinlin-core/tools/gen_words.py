#!/usr/bin/env python3
"""Build app/src/main/assets/words.tsv (word TAB score) from the wordfreq package.

    pip install wordfreq
    python3 tools/gen_words.py ../../app/src/main/assets/words.tsv

wordfreq data (c) Robyn Speer and contributors, CC BY-SA 4.0:
https://github.com/rspeer/wordfreq
"""
import re
import sys

from wordfreq import top_n_list, zipf_frequency

WORD = re.compile(r"^[a-z]{2,18}$")
# Curated words (data/words.tsv) score up to 999; these stay below them.
TOP = 290


def main(out):
    scores = {}
    for lang, n in (("id", 18000), ("en", 22000)):
        for w in top_n_list(lang, n):
            if not WORD.match(w):
                continue
            z = zipf_frequency(w, lang)
            s = max(1, min(TOP, int((z - 2.5) * 65)))
            scores[w] = max(s, scores.get(w, 0))
    with open(out, "w", encoding="ascii") as f:
        for w in sorted(scores):
            f.write("%s\t%d\n" % (w, scores[w]))
    print(len(scores), "words")


if __name__ == "__main__":
    main(sys.argv[1])
