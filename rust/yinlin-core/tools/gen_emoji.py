#!/usr/bin/env python3
"""Bangun data/emoji.tsv dari emoji-test.txt (Unicode) dan CLDR annotations (id, en).

Pakai (butuh internet, hanya saat membangun data, bukan di aplikasi):
    python3 tools/gen_emoji.py EMOJI_TEST ID EN ID_DERIVED EN_DERIVED data/emoji.tsv

Sumber:
  emoji-test.txt : https://unicode.org/Public/emoji/latest/emoji-test.txt
                   (salinan identik ada di unicode-org/cldr, folder tools/cldr-code/.../util/data/emoji/)
  id, en         : unicode-org/cldr-json, cldr-json/cldr-annotations-full/annotations/{id,en}/annotations.json
  *_DERIVED      : unicode-org/cldr-json, cldr-json/cldr-annotations-derived-full/annotationsDerived/{id,en}/annotations.json
                   (bendera dan urutan ZWJ; hanya melengkapi, tidak menimpa anotasi utama)

Berkas keluaran lama (kolom 2 atau 3) dibaca dulu: barisnya yang Populer tetap di atas.

Format keluaran (satu emoji per baris, dipisah TAB):
    emoji <TAB> kategori <TAB> kata kunci dipisah koma (huruf kecil)
Kategori: w wajah, o orang, h hewan/alam, m makanan, a aktivitas, t perjalanan,
          b benda, s simbol, g bendera. Tanda "+" di belakang = juga masuk tab Populer.
Baris Populer (data lama) tetap di urutan teratas; sisanya urutan emoji-test.txt.
Hanya status fully-qualified, tanpa varian warna kulit.
"""
import json
import re
import sys

GROUPS = {
    "Smileys & Emotion": "w",
    "People & Body": "o",
    "Animals & Nature": "h",
    "Food & Drink": "m",
    "Activities": "a",
    "Travel & Places": "t",
    "Objects": "b",
    "Symbols": "s",
    "Flags": "g",
}
SKIN = set(range(0x1F3FB, 0x1F400))
FE0F = "\ufe0f"


def norm(s):
    return s.replace(FE0F, "")


def read_test(path):
    out = []
    group = None
    for line in open(path, encoding="utf-8"):
        line = line.rstrip("\n")
        m = re.match(r"# group: (.+)", line)
        if m:
            group = m.group(1)
            continue
        if not line or line.startswith("#"):
            continue
        m = re.match(r"([0-9A-F ]+?)\s*;\s*([a-z-]+)\s*#\s*(\S+)\s+E[0-9.]+\s+(.*)$", line)
        if not m:
            continue
        cps = [int(x, 16) for x in m.group(1).split()]
        if m.group(2) != "fully-qualified" or group not in GROUPS:
            continue
        if any(c in SKIN for c in cps):
            continue
        out.append((m.group(3), GROUPS[group], m.group(4).strip()))
    return out


def read_annotations(path):
    d = json.load(open(path, encoding="utf-8"))
    d = d[next(iter(d))]["annotations"]
    return {norm(k): v for k, v in d.items()}


def split_tts(t):
    """"bendera: Indonesia" -> frasa utuh + tiap bagian, supaya "indonesia" cocok persis."""
    parts = [t] + [p for p in re.split(r"[:,]", t)]
    return parts


def words(*entries):
    res = []
    for entry in entries:
        if not entry:
            continue
        res += entry.get("default", [])
        for t in entry.get("tts", []):
            res += split_tts(t)
    return res


def clean(ws):
    seen = set()
    out = []
    for w in ws:
        w = re.sub(r"\s+", " ", w.replace(",", " ").strip().lower())
        if w and w not in seen:
            seen.add(w)
            out.append(w)
    return out


def main():
    test_path, id_path, en_path, idd_path, end_path, out_path = sys.argv[1:7]
    emoji = read_test(test_path)
    ann_id = read_annotations(id_path)
    ann_en = read_annotations(en_path)
    der_id = read_annotations(idd_path)
    der_en = read_annotations(end_path)
    # Komentar dikenali dari tidak adanya TAB (keycap "#" juga diawali tanda pagar).
    old_rows = []
    try:
        for line in open(out_path, encoding="utf-8"):
            parts = line.rstrip("\n").split("\t")
            if len(parts) == 3 and parts[1].endswith("+"):
                old_rows.append((parts[0], parts[2].split(",")))
            elif len(parts) == 2:
                old_rows.append((parts[0], parts[1].split(",")))
    except FileNotFoundError:
        pass

    by_norm = {norm(e): (e, g, n) for e, g, n in emoji}
    rows = []
    used = set()
    missing = []
    for e, kws in old_rows:
        hit = by_norm.get(norm(e))
        if not hit:
            missing.append(e)
            continue
        full, g, name = hit
        key = norm(full)
        used.add(key)
        extra = words(ann_id.get(key), der_id.get(key)) + words(ann_en.get(key), der_en.get(key)) + [name]
        rows.append((full, g + "+", clean(kws + extra)))
    for full, g, name in emoji:
        key = norm(full)
        if key in used:
            continue
        rows.append((full, g, clean(words(ann_id.get(key), der_id.get(key)) + words(ann_en.get(key), der_en.get(key)) + [name])))

    no_id = sum(1 for full, _, _ in emoji if norm(full) not in ann_id and norm(full) not in der_id)
    no_en = sum(1 for full, _, _ in emoji if norm(full) not in ann_en and norm(full) not in der_en)
    with open(out_path, "w", encoding="utf-8", newline="\n") as f:
        f.write("# Dibuat oleh tools/gen_emoji.py dari emoji-test.txt dan CLDR annotations (id, en).\n")
        f.write("# Data (c) Unicode, Inc., dilisensikan di bawah Unicode License v3 (lihat UNICODE-LICENSE.txt).\n")
        f.write("# Kolom: emoji TAB kategori TAB kata kunci. Kategori + = juga tab Populer.\n")
        for full, g, kws in rows:
            f.write(f"{full}\t{g}\t{','.join(kws)}\n")
    print("baris:", len(rows), "lama:", len(old_rows), "hilang dari emoji-test:", missing)
    print("tanpa anotasi id:", no_id, "tanpa anotasi en:", no_en)


main()
