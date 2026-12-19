//! Emoji offline: kategori untuk panel grid, pencarian multi-kata (ID + EN), dan riwayat terakhir.
//!
//! Data: `data/emoji.tsv`, dibuat `tools/gen_emoji.py` dari emoji-test.txt dan CLDR annotations
//! (c) Unicode, Inc., Unicode License v3. Satu emoji per baris: `emoji TAB kategori TAB kata kunci`.
//! Kategori satu huruf; tanda `+` di belakangnya berarti emoji itu juga tampil di tab Populer.

/// Nama tab panel emoji, urut sama dengan indeks kategori yang dipakai `category()`.
pub const CATEGORIES: [&str; 10] = [
    "Populer", "Wajah", "Orang", "Hewan/Alam", "Makanan", "Aktivitas", "Perjalanan", "Benda", "Simbol", "Bendera",
];

/// Jumlah emoji terakhir yang disimpan.
pub const RECENT_CAP: usize = 24;

/// Batas panjang satu entri riwayat saat impor (urutan ZWJ terpanjang < 40 byte).
const MAX_EMOJI_BYTES: usize = 48;

#[derive(Clone, Copy)]
struct Item {
    emoji: &'static str,
    kws: &'static str,
    cat: u8,
    popular: bool,
}

pub struct EmojiIndex {
    items: Vec<Item>,
}

fn cat_of(code: &str) -> (u8, bool) {
    let popular = code.ends_with('+');
    let c = match code.trim_end_matches('+') {
        "w" => 1,
        "o" => 2,
        "h" => 3,
        "m" => 4,
        "a" => 5,
        "t" => 6,
        "b" => 7,
        "s" => 8,
        "g" => 9,
        _ => 7,
    };
    (c, popular)
}

/// Skor satu token terhadap satu kata kunci (makin kecil makin cocok); None bila tidak cocok.
fn score_kw(k: &str, t: &str) -> Option<u8> {
    if k == t {
        Some(0)
    } else if k.starts_with(t) {
        Some(1)
    } else if k.split(' ').any(|w| w.starts_with(t)) {
        Some(2)
    } else if k.contains(t) {
        Some(3)
    } else {
        None
    }
}

impl EmojiIndex {
    pub fn builtin() -> Self {
        Self::from_tsv(include_str!("../data/emoji.tsv"))
    }

    /// Baris tanpa TAB (komentar) dilewati. Format lama dua kolom dianggap Populer.
    pub fn from_tsv(src: &'static str) -> Self {
        let mut items = Vec::with_capacity(src.len() / 100);
        for line in src.lines() {
            let mut p = line.split('\t');
            let (Some(e), Some(b)) = (p.next(), p.next()) else { continue };
            let item = match p.next() {
                Some(k) => {
                    let (cat, popular) = cat_of(b);
                    Item { emoji: e, kws: k, cat, popular }
                }
                None => Item { emoji: e, kws: b, cat: 7, popular: true },
            };
            if !item.emoji.is_empty() {
                items.push(item);
            }
        }
        EmojiIndex { items }
    }

    pub fn len(&self) -> usize {
        self.items.len()
    }

    pub fn is_empty(&self) -> bool {
        self.items.is_empty()
    }

    pub fn contains(&self, emoji: &str) -> bool {
        self.items.iter().any(|i| i.emoji == emoji)
    }

    /// Isi satu tab. 0 = Populer (urutan data), 1..=9 = kategori; di luar itu kosong.
    pub fn category(&self, idx: usize) -> Vec<&'static str> {
        match idx {
            0 => self.items.iter().filter(|i| i.popular).map(|i| i.emoji).collect(),
            1..=9 => self.items.iter().filter(|i| usize::from(i.cat) == idx).map(|i| i.emoji).collect(),
            _ => Vec::new(),
        }
    }

    /// Cari emoji. Setiap kata di kueri harus cocok (urutan bebas); hasil diurut dari yang paling cocok,
    /// lalu emoji Populer, lalu urutan data. Kueri kosong = emoji Populer teratas.
    pub fn search(&self, query: &str, max: usize) -> Vec<&'static str> {
        let q = query.trim().to_lowercase();
        if q.is_empty() {
            return self.items.iter().filter(|i| i.popular).take(max).map(|i| i.emoji).collect();
        }
        let tokens: Vec<&str> = q.split_whitespace().collect();
        let phrase = tokens.join(" ");
        let mut hits: Vec<(u32, bool, usize)> = Vec::new();
        for (idx, it) in self.items.iter().enumerate() {
            let mut sum: u32 = 0;
            let mut ok = true;
            for t in &tokens {
                match it.kws.split(',').filter_map(|k| score_kw(k, t)).min() {
                    Some(s) => sum += u32::from(s),
                    None => {
                        ok = false;
                        break;
                    }
                }
            }
            if !ok {
                continue;
            }
            // Frasa utuh yang persis sama dengan satu kata kunci mengalahkan kecocokan per kata.
            if tokens.len() > 1 {
                if let Some(s) = it.kws.split(',').filter_map(|k| score_kw(k, &phrase)).min() {
                    sum = sum.min(u32::from(s));
                }
            }
            hits.push((sum, !it.popular, idx));
        }
        hits.sort_unstable();
        hits.into_iter().take(max).map(|h| self.items[h.2].emoji).collect()
    }
}

/// Riwayat emoji terakhir (terbaru di depan, tanpa duplikat, maksimal `RECENT_CAP`).
#[derive(Default)]
pub struct RecentEmoji {
    items: Vec<String>,
}

impl RecentEmoji {
    pub fn push(&mut self, emoji: &str) {
        if emoji.is_empty() || emoji.len() > MAX_EMOJI_BYTES || emoji.contains('\n') {
            return;
        }
        self.items.retain(|e| e != emoji);
        self.items.insert(0, emoji.to_string());
        self.items.truncate(RECENT_CAP);
    }

    pub fn list(&self) -> &[String] {
        &self.items
    }

    pub fn clear(&mut self) {
        self.items.clear();
    }

    /// Satu emoji per baris, terbaru dulu.
    pub fn export(&self) -> String {
        self.items.join("\n")
    }

    /// Mengganti isi dengan data tersimpan. Hanya emoji yang ada di indeks yang diterima.
    pub fn import(&mut self, data: &str, index: &EmojiIndex) {
        self.items.clear();
        for l in data.lines() {
            let l = l.trim();
            if l.is_empty() || l.len() > MAX_EMOJI_BYTES || self.items.iter().any(|e| e == l) || !index.contains(l) {
                continue;
            }
            self.items.push(l.to_string());
            if self.items.len() == RECENT_CAP {
                break;
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const SAMPLE: &str = "# komentar\n\
        \u{1F600}\tw+\tsenyum,smile,grinning face\n\
        \u{1F62D}\tw+\tnangis,menangis,cry,loudly crying face\n\
        \u{1F622}\tw\tsedih,nangis,crying face\n\
        \u{2615}\tm+\tkopi,coffee,hot beverage\n\
        \u{1F9CB}\tm\tboba,bubble tea\n\
        \u{1F1EE}\u{1F1E9}\tg\tbendera,bendera: indonesia,indonesia,flag\n";

    fn sample() -> EmojiIndex {
        EmojiIndex::from_tsv(SAMPLE)
    }

    #[test]
    fn data_file_is_wellformed() {
        let x = EmojiIndex::builtin();
        assert!(x.len() >= 1900, "{}", x.len());
        let src = include_str!("../data/emoji.tsv");
        let mut seen = std::collections::HashSet::new();
        let mut rows = 0;
        for l in src.lines() {
            let p: Vec<&str> = l.split('\t').collect();
            if p.len() == 1 {
                assert!(l.starts_with('#'), "baris tanpa TAB harus komentar: {l:?}");
                continue;
            }
            assert_eq!(p.len(), 3, "{l:?}");
            assert!(!p[0].is_empty() && !p[2].is_empty(), "{l:?}");
            assert!(seen.insert(p[0]), "ganda: {l:?}");
            assert!(matches!(p[1].trim_end_matches('+'), "w" | "o" | "h" | "m" | "a" | "t" | "b" | "s" | "g"), "{l:?}");
            assert!(p[2] == p[2].to_lowercase(), "kata kunci harus huruf kecil: {l:?}");
            assert!(!p[0].chars().any(|c| ('\u{1F3FB}'..='\u{1F3FF}').contains(&c)), "ada warna kulit: {l:?}");
            rows += 1;
        }
        assert_eq!(rows, x.len());
    }

    #[test]
    fn old_rows_stay_on_top_in_original_order() {
        let x = EmojiIndex::builtin();
        let pop = x.category(0);
        assert_eq!(pop.len(), 122);
        assert_eq!(&pop[..3], &["\u{1F600}", "\u{1F602}", "\u{1F923}"]);
        assert_eq!(x.search("", 3), vec!["\u{1F600}", "\u{1F602}", "\u{1F923}"]);
        // Populer menempati 122 baris pertama berkas, sisanya mengikuti emoji-test.txt.
        let src = include_str!("../data/emoji.tsv");
        let rows: Vec<&str> = src.lines().filter(|l| l.contains('\t')).collect();
        assert!(rows[..122].iter().all(|l| l.split('\t').nth(1).unwrap().ends_with('+')));
        assert!(rows[122..].iter().all(|l| !l.split('\t').nth(1).unwrap().ends_with('+')));
    }

    #[test]
    fn every_category_has_emoji_and_covers_everything() {
        let x = EmojiIndex::builtin();
        let mut total = 0;
        for (i, name) in CATEGORIES.iter().enumerate().skip(1) {
            let c = x.category(i);
            assert!(c.len() >= 50, "{} cuma {}", name, c.len());
            total += c.len();
        }
        assert_eq!(total, x.len());
        assert!(x.category(10).is_empty());
        // Bendera Indonesia (baris lama) di depan, lalu urutan emoji-test.txt: bendera kotak-kotak dulu.
        assert_eq!(x.category(9)[..2], ["\u{1F1EE}\u{1F1E9}", "\u{1F3C1}"]);
        assert!(x.category(9).contains(&"\u{1F1E6}\u{1F1E8}"));
    }

    #[test]
    fn well_known_emoji_present() {
        let x = EmojiIndex::builtin();
        for e in ["\u{1F9CB}", "\u{1F1EE}\u{1F1E9}", "\u{2764}\u{FE0F}", "\u{1F468}\u{200D}\u{1F469}\u{200D}\u{1F467}", "\u{1FAE0}", "#\u{FE0F}\u{20E3}"] {
            assert!(x.contains(e), "{e:?}");
        }
    }

    #[test]
    fn search_ranks_exact_then_prefix() {
        let x = sample();
        assert_eq!(x.search("boba", 1), vec!["\u{1F9CB}"]);
        assert_eq!(x.search("indonesia", 1), vec!["\u{1F1EE}\u{1F1E9}"]);
        assert_eq!(x.search("coffee", 3), vec!["\u{2615}"]);
        assert!(x.search("kop", 3).contains(&"\u{2615}"));
        assert_eq!(x.search("nangis", 3)[0], "\u{1F62D}"); // populer lebih dulu
        assert!(x.search("zzzz", 3).is_empty());
    }

    #[test]
    fn multi_word_requires_every_word_in_any_order() {
        let x = sample();
        // Frasa persis sama dengan satu kata kunci (\u{1F622}) menang atas kecocokan per kata (\u{1F62D}).
        assert_eq!(x.search("crying face", 5), vec!["\u{1F622}", "\u{1F62D}"]);
        assert_eq!(x.search("face loudly", 5), vec!["\u{1F62D}"]);
        assert_eq!(x.search("  bubble   tea ", 5), vec!["\u{1F9CB}"]);
        assert!(x.search("bubble coffee", 5).is_empty());
        assert_eq!(x.search("BENDERA indonesia", 2), vec!["\u{1F1EE}\u{1F1E9}"]);
    }

    #[test]
    fn multi_word_works_on_real_data() {
        let x = EmojiIndex::builtin();
        assert!(x.search("wajah gembira", 10).contains(&"\u{1F600}"));
        assert!(x.search("crying face", 10).contains(&"\u{1F622}"));
        assert_eq!(x.search("boba", 1), vec!["\u{1F9CB}"]);
        assert_eq!(x.search("indonesia", 1), vec!["\u{1F1EE}\u{1F1E9}"]);
        assert_eq!(x.search("nangis", 3)[0], "\u{1F62D}");
        assert_eq!(x.search("coffee", 3)[0], "\u{2615}");
        assert!(x.search("kucing", 5).contains(&"\u{1F431}"));
        assert!(x.search("bendera jepang", 3).contains(&"\u{1F1EF}\u{1F1F5}"));
        assert!(x.search("hati merah", 10).contains(&"\u{2764}\u{FE0F}"));
    }

    #[test]
    fn search_respects_max() {
        let x = EmojiIndex::builtin();
        assert_eq!(x.search("wajah", 5).len(), 5);
        assert_eq!(x.search("wajah", 0).len(), 0);
    }

    #[test]
    fn recent_is_capped_deduped_and_newest_first() {
        let mut r = RecentEmoji::default();
        for i in 0..30u32 {
            r.push(&char::from_u32(0x1F600 + i).unwrap().to_string());
        }
        assert_eq!(r.list().len(), RECENT_CAP);
        assert_eq!(r.list()[0], char::from_u32(0x1F600 + 29).unwrap().to_string());
        r.push("\u{1F61D}"); // sudah ada di tengah: pindah ke depan, tidak menggandakan
        assert_eq!(r.list()[0], "\u{1F61D}");
        assert_eq!(r.list().iter().filter(|e| *e == "\u{1F61D}").count(), 1);
        assert_eq!(r.list().len(), RECENT_CAP);
        r.push("");
        r.push("a\nb");
        assert_eq!(r.list().len(), RECENT_CAP);
    }

    #[test]
    fn recent_roundtrip_and_import_validation() {
        let x = EmojiIndex::builtin();
        let mut r = RecentEmoji::default();
        r.push("\u{1F600}");
        r.push("\u{1F1EE}\u{1F1E9}");
        r.push("\u{1F9CB}");
        let data = r.export();
        let mut r2 = RecentEmoji::default();
        r2.import(&data, &x);
        assert_eq!(r2.list(), r.list());
        r2.import("\u{1F600}\nbukan emoji\n\u{1F600}\n\n<script>", &x);
        assert_eq!(r2.list(), ["\u{1F600}".to_string()]);
        let many: String = (0..40u32).map(|i| format!("{}\n", char::from_u32(0x1F600 + i).unwrap())).collect();
        r2.import(&many, &x);
        assert!(r2.list().len() <= RECENT_CAP);
        r2.clear();
        assert!(r2.list().is_empty());
    }
}
