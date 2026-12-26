"""Expands a Hunspell dictionary (.dic + .aff, suffixes only) into all its word forms."""
import re
from collections import defaultdict


def read(folder, name="ru_RU"):
    raw = open(f"{folder}/{name}.aff", "rb").read()
    encoding = re.search(rb"SET (\S+)", raw)[1].decode()
    rules = defaultdict(lambda: defaultdict(list))  # flag -> last letter -> rules
    for line in raw.decode(encoding).splitlines():
        p = line.split()
        if len(p) < 5 or p[0] != "SFX":
            continue
        cut, add, cond = ("" if p[2] == "0" else p[2]), ("" if p[3] == "0" else p[3]), p[4]
        last = re.search(r"\[(\^?)([^\]]*)\]$|(.)$", cond)
        letters = last[2] if last[2] and not last[1] else last[3] if last[3] and last[3] != "." else None
        rule = (cut, add, re.compile(f"(?:{cond})$"))
        for c in letters or ["*"]:
            rules[p[1]][c].append(rule)
    for line in open(f"{folder}/{name}.dic", encoding=encoding).read().splitlines()[1:]:
        lemma, _, flags = line.strip().partition("/")
        if not lemma:
            continue
        forms = {lemma}
        for flag in flags:
            for cut, add, cond in rules[flag][lemma[-1]] + rules[flag]["*"]:
                if lemma.endswith(cut) and cond.search(lemma):
                    forms.add(lemma[: len(lemma) - len(cut)] + add)
        yield lemma, forms
