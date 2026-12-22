//! Kamus dwibahasa ID+EN (termasuk slang) dengan saran kata offline.
use std::collections::HashMap;

pub struct Dictionary {
    /// Terurut menurut kata (huruf kecil).
    words: Vec<(String, u32)>,
    learned: HashMap<String, u32>,
    learn_cap: usize,
    /// previous word -> (next word -> count), learned from the user's own typing.
    pairs: HashMap<String, HashMap<String, u32>>,
}

/// Limits that keep the learned next-word table small.
const MAX_PAIR_KEYS: usize = 1500;
const MAX_PAIR_NEXT: usize = 12;
/// A correction target must be at least this common (see tools/gen_words.py).
const MIN_CORRECTION_SCORE: u32 = 90;

/// Common Indonesian and English pairs, so next-word works before anything is learned.
const SEED_PAIRS: &str = "saya:mau,sudah,tidak,juga;aku:mau,juga,udah,gak;kamu:di,sudah,mau,lagi;\
terima:kasih;selamat:pagi,siang,malam,tidur;apa:kabar,yang,itu;sudah:makan,selesai,bisa;\
tidak:bisa,ada,apa,usah;mau:ke,makan,tanya;lagi:apa,di,dimana;di:mana,rumah,sini;ke:mana,rumah,sana;\
i:am,will,have,think;you:are,can,have;thank:you;how:are,much,about;good:morning,night,luck;\
see:you;let:me;to:be,the,do;of:the;in:the;it:is,was";

fn is_word(w: &str) -> bool {
    w.chars().count() >= 2 && w.chars().all(|c| c.is_alphabetic() || c == '\'' || c == '-')
}

/// Give `out` the capitalisation of `like`.
pub fn match_case(like: &str, out: &str) -> String {
    let first_up = like.chars().next().is_some_and(char::is_uppercase);
    if like.chars().count() > 1 && like.chars().all(|c| !c.is_lowercase()) {
        out.to_uppercase()
    } else if first_up {
        let mut c = out.chars();
        c.next().map_or(String::new(), |f| f.to_uppercase().collect::<String>() + c.as_str())
    } else {
        out.to_string()
    }
}

/// True when `b` is one typing slip away from `a`: one letter changed, added, dropped or swapped.
fn one_edit(a: &[u8], b: &[u8]) -> bool {
    let (n, m) = (a.len(), b.len());
    if n.abs_diff(m) > 1 || a == b {
        return false;
    }
    let p = a.iter().zip(b).take_while(|(x, y)| x == y).count();
    let max_s = n.min(m) - p;
    let s = a.iter().rev().zip(b.iter().rev()).take(max_s).take_while(|(x, y)| x == y).count();
    let (ra, rb) = (n - p - s, m - p - s);
    (ra <= 1 && rb <= 1) || (ra == 2 && rb == 2 && a[p] == b[p + 1] && a[p + 1] == b[p])
}

impl Dictionary {
    pub fn from_tsv(src: &str) -> Self {
        let mut words: Vec<(String, u32)> = src
            .lines()
            .filter_map(|l| {
                let mut it = l.split('\t');
                let w = it.next()?.trim().to_lowercase();
                if w.is_empty() {
                    return None;
                }
                let f = it.next().and_then(|x| x.trim().parse().ok()).unwrap_or(1);
                Some((w, f))
            })
            .collect();
        words.sort_by(|a, b| a.0.cmp(&b.0).then(b.1.cmp(&a.1)));
        words.dedup_by(|a, b| a.0 == b.0);
        Dictionary { words, learned: HashMap::new(), learn_cap: 2000, pairs: HashMap::new() }
    }

    pub fn builtin() -> Self {
        Self::from_tsv(include_str!("../data/words.tsv"))
    }

    /// Add a large word list. Words already present keep their (hand tuned) score.
    pub fn extend_tsv(&mut self, src: &str) {
        let extra = Dictionary::from_tsv(src);
        let have: std::collections::HashSet<&str> = self.words.iter().map(|e| e.0.as_str()).collect();
        let fresh: Vec<(String, u32)> = extra.words.into_iter().filter(|e| !have.contains(e.0.as_str())).collect();
        drop(have);
        self.words.extend(fresh);
        self.words.sort_by(|a, b| a.0.cmp(&b.0));
    }

    /// All dictionary and learned words with their scores.
    pub fn entries(&self) -> impl Iterator<Item = (&str, u32)> {
        self.words
            .iter()
            .map(|(w, f)| (w.as_str(), *f))
            .chain(self.learned.iter().map(|(w, n)| (w.as_str(), 200 + n.saturating_mul(50))))
    }

    pub fn known(&self, word: &str) -> bool {
        let w = word.to_lowercase();
        self.learned.contains_key(&w) || self.base_freq(&w).is_some()
    }

    /// A correction for a mistyped word, or None. Conservative on purpose: only words that are not
    /// known, at least three plain letters, one slip away from a common word with the same first letter
    /// (or the first two letters swapped).
    pub fn correct(&self, word: &str) -> Option<String> {
        let w = word.to_lowercase();
        let b = w.as_bytes();
        if b.len() < 3 || !b.iter().all(u8::is_ascii_lowercase) || self.known(&w) {
            return None;
        }
        // ALL CAPS is usually an acronym.
        if word.chars().all(|c| c.is_uppercase()) {
            return None;
        }
        let mut best: Option<(&str, u32)> = None;
        for (c, f) in &self.words {
            let cb = c.as_bytes();
            if *f < MIN_CORRECTION_SCORE || !one_edit(b, cb) {
                continue;
            }
            let swapped_start = cb.len() > 1 && cb[0] == b[1] && cb[1] == b[0];
            if cb[0] != b[0] && !swapped_start {
                continue;
            }
            if best.is_none_or(|x| *f > x.1) {
                best = Some((c, *f));
            }
        }
        best.map(|(c, _)| match_case(word, c))
    }

    /// Remember that `word` followed `prev`. Only call when the field allows learning.
    pub fn learn_pair(&mut self, prev: &str, word: &str) {
        let (p, w) = (prev.trim().to_lowercase(), word.trim().to_lowercase());
        if !is_word(&p) || !is_word(&w) || (self.pairs.len() >= MAX_PAIR_KEYS && !self.pairs.contains_key(&p)) {
            return;
        }
        let next = self.pairs.entry(p).or_default();
        *next.entry(w.clone()).or_insert(0) += 1;
        if next.len() > MAX_PAIR_NEXT {
            let drop = next.iter().filter(|(k, _)| **k != w).min_by_key(|(k, n)| (**n, (*k).clone())).map(|(k, _)| k.clone());
            if let Some(k) = drop {
                next.remove(&k);
            }
        }
    }

    /// Likely words after `prev`: learned ones first, then the built in pairs.
    pub fn next_words(&self, prev: &str, max: usize) -> Vec<String> {
        let p = prev.trim().to_lowercase();
        if p.is_empty() {
            return Vec::new();
        }
        let mut out: Vec<String> = Vec::new();
        if let Some(n) = self.pairs.get(&p) {
            let mut v: Vec<_> = n.iter().collect();
            v.sort_by(|a, b| b.1.cmp(a.1).then(a.0.cmp(b.0)));
            out.extend(v.into_iter().map(|(w, _)| w.clone()));
        }
        for group in SEED_PAIRS.split(';') {
            if let Some((k, v)) = group.split_once(':') {
                if k == p {
                    out.extend(v.split(',').map(String::from).filter(|w| !out.contains(w)).collect::<Vec<_>>());
                }
            }
        }
        out.truncate(max);
        out
    }

    pub fn len(&self) -> usize {
        self.words.len()
    }

    pub fn is_empty(&self) -> bool {
        self.words.is_empty()
    }

    /// Catat kata yang diketik pengguna. Panggil hanya jika Policy.learn true.
    pub fn learn(&mut self, word: &str) {
        let w = word.trim().to_lowercase();
        if w.chars().count() < 2 || !w.chars().all(|c| c.is_alphabetic() || c == '\'' || c == '-') {
            return;
        }
        if self.learned.len() >= self.learn_cap && !self.learned.contains_key(&w) {
            return;
        }
        *self.learned.entry(w).or_insert(0) += 1;
    }

    pub fn forget_learned(&mut self) {
        self.learned.clear();
        self.pairs.clear();
    }

    pub fn export_learned(&self) -> String {
        let mut v: Vec<_> = self.learned.iter().collect();
        v.sort();
        let mut out: String = v.iter().map(|(w, n)| format!("{w}\t{n}\n")).collect();
        let mut pairs: Vec<_> =
            self.pairs.iter().flat_map(|(p, m)| m.iter().map(move |(w, n)| format!("{p} {w}\t{n}\n"))).collect();
        pairs.sort();
        out.extend(pairs);
        out
    }

    pub fn import_learned(&mut self, src: &str) {
        for l in src.lines() {
            let mut it = l.split('\t');
            if let (Some(w), Some(n)) = (it.next(), it.next().and_then(|x| x.parse::<u32>().ok())) {
                if let Some((p, q)) = w.split_once(' ') {
                    if self.pairs.len() < MAX_PAIR_KEYS || self.pairs.contains_key(p) {
                        self.pairs.entry(p.to_lowercase()).or_default().insert(q.to_lowercase(), n);
                    }
                } else if !w.is_empty() && self.learned.len() < self.learn_cap {
                    self.learned.insert(w.to_lowercase(), n);
                }
            }
        }
    }

    /// Maks. entri kamus yang dipindai per permintaan (batas biaya untuk kamus besar).
    pub const MAX_SCAN: usize = 8000;
    /// Maks. saran yang boleh diminta.
    pub const MAX_RESULTS: usize = 20;

    fn base_freq(&self, w: &str) -> Option<u32> {
        self.words.binary_search_by(|e| e.0.as_str().cmp(w)).ok().map(|i| self.words[i].1)
    }

    pub fn suggest(&self, prefix: &str, max: usize) -> Vec<String> {
        let p = prefix.to_lowercase();
        let max = max.min(Self::MAX_RESULTS);
        if p.is_empty() || max == 0 {
            return Vec::new();
        }
        let bonus = |n: u32| 200 + n as u64 * 50;
        // Top-k dengan penyisipan; memori O(k), pemindaian dibatasi MAX_SCAN.
        let mut top: Vec<(String, u64)> = Vec::with_capacity(max + 1);
        let push = |top: &mut Vec<(String, u64)>, w: &str, score: u64| {
            if let Some(e) = top.iter_mut().find(|e| e.0 == w) {
                if score > e.1 {
                    e.1 = score;
                }
            } else {
                top.push((w.to_string(), score));
            }
            top.sort_by(|a, b| b.1.cmp(&a.1).then(a.0.cmp(&b.0)));
            top.truncate(max);
        };
        let start = self.words.partition_point(|e| e.0.as_str() < p.as_str());
        for (w, f) in self.words[start..]
            .iter()
            .take(Self::MAX_SCAN)
            .take_while(|e| e.0.starts_with(&p))
        {
            let b = self.learned.get(w).map_or(0, |n| bonus(*n));
            let score = *f as u64 + b;
            if top.len() < max || score > top[top.len() - 1].1 {
                push(&mut top, w, score);
            }
        }
        for (w, n) in self.learned.iter().filter(|(w, _)| w.starts_with(&p)) {
            let base = self.base_freq(w).unwrap_or(0) as u64;
            push(&mut top, w, base + bonus(*n));
        }
        let first_up = prefix.chars().next().map_or(false, |c| c.is_uppercase());
        let all_up = prefix.chars().count() > 1 && prefix.chars().all(|c| !c.is_lowercase());
        top.into_iter()
            .map(|(w, _)| {
                if all_up {
                    w.to_uppercase()
                } else if first_up {
                    let mut c = w.chars();
                    c.next().map_or(String::new(), |f| f.to_uppercase().collect::<String>() + c.as_str())
                } else {
                    w
                }
            })
            .collect()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn builtin_is_bilingual_with_slang() {
        let d = Dictionary::builtin();
        assert!(d.len() > 200);
        assert!(d.suggest("mak", 5).contains(&"makan".to_string()));
        assert!(d.suggest("mak", 5).contains(&"makasih".to_string()));
        assert!(d.suggest("tom", 5).contains(&"tomorrow".to_string()));
        assert!(d.suggest("mag", 5).contains(&"mager".to_string()));
    }

    #[test]
    fn ranking_and_limit() {
        let d = Dictionary::from_tsv("apel\t5\napa\t100\napakah\t10\n");
        assert_eq!(d.suggest("ap", 2), vec!["apa", "apakah"]);
    }

    #[test]
    fn case_follows_prefix() {
        let d = Dictionary::builtin();
        assert!(d.suggest("Sel", 3).contains(&"Selamat".to_string()));
        assert!(d.suggest("SEL", 3).contains(&"SELAMAT".to_string()));
    }

    #[test]
    fn learning_boosts_and_validates() {
        let mut d = Dictionary::from_tsv("apel\t5\n");
        d.learn("apalah");
        d.learn("apalah");
        d.learn("1234");
        d.learn("a");
        assert_eq!(d.suggest("ap", 3)[0], "apalah");
        assert!(d.suggest("12", 3).is_empty());
        let dump = d.export_learned();
        let mut e = Dictionary::from_tsv("");
        e.import_learned(&dump);
        assert_eq!(e.suggest("apa", 1), vec!["apalah"]);
        e.forget_learned();
        assert!(e.suggest("apa", 1).is_empty());
    }

    #[test]
    fn scan_and_result_are_bounded() {
        let mut big = String::new();
        for i in 0..20000 {
            big.push_str(&format!("a{:05}\t{}\n", i, 1 + (i % 7)));
        }
        let d = Dictionary::from_tsv(&big);
        assert_eq!(d.suggest("a", 100).len(), Dictionary::MAX_RESULTS);
        assert_eq!(d.suggest("a0", 5).len(), 5);
    }

    #[test]
    fn learned_word_also_in_dictionary_is_not_duplicated() {
        let mut d = Dictionary::from_tsv("apel\t5\napa\t3\n");
        d.learn("apel");
        let v = d.suggest("ap", 5);
        assert_eq!(v, vec!["apel", "apa"]);
    }

    #[test]
    fn extend_keeps_curated_scores() {
        let mut d = Dictionary::from_tsv("apa\t900\n");
        d.extend_tsv("apa\t1\napel\t50\n");
        assert_eq!(d.len(), 2);
        assert_eq!(d.suggest("ap", 2), vec!["apa", "apel"]);
    }

    #[test]
    fn corrects_only_unknown_words_one_slip_away() {
        let d = Dictionary::from_tsv("the\t290\nsaya\t900\nsayur\t200\nrare\t10\n");
        assert_eq!(d.correct("teh").as_deref(), Some("the"));
        assert_eq!(d.correct("Sayaa").as_deref(), Some("Saya"));
        assert_eq!(d.correct("asya").as_deref(), Some("saya"));
        assert_eq!(d.correct("saya"), None, "known");
        assert_eq!(d.correct("rarr"), None, "target too rare");
        assert_eq!(d.correct("SAYQ"), None, "acronym");
        assert_eq!(d.correct("zzzz"), None);
        assert_eq!(d.correct("sa"), None, "too short");
    }

    #[test]
    fn next_word_learns_and_persists() {
        let mut d = Dictionary::from_tsv("");
        assert_eq!(d.next_words("Terima", 3), vec!["kasih"]);
        d.learn_pair("yinlin", "keys");
        d.learn_pair("yinlin", "keys");
        d.learn_pair("yinlin", "cantik");
        assert_eq!(d.next_words("yinlin", 3), vec!["keys", "cantik"]);
        let mut e = Dictionary::from_tsv("");
        e.import_learned(&d.export_learned());
        assert_eq!(e.next_words("yinlin", 1), vec!["keys"]);
        e.forget_learned();
        assert!(e.next_words("yinlin", 3).is_empty());
    }

    #[test]
    fn empty_prefix() {
        assert!(Dictionary::builtin().suggest("", 5).is_empty());
    }
}
