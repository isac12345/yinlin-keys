//! Kamus dwibahasa ID+EN (termasuk slang) dengan saran kata offline.
use std::collections::HashMap;

pub struct Dictionary {
    /// Terurut menurut kata (huruf kecil).
    words: Vec<(String, u32)>,
    learned: HashMap<String, u32>,
    learn_cap: usize,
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
        Dictionary { words, learned: HashMap::new(), learn_cap: 2000 }
    }

    pub fn builtin() -> Self {
        Self::from_tsv(include_str!("../data/words.tsv"))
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
    }

    pub fn export_learned(&self) -> String {
        let mut v: Vec<_> = self.learned.iter().collect();
        v.sort();
        v.iter().map(|(w, n)| format!("{w}\t{n}\n")).collect()
    }

    pub fn import_learned(&mut self, src: &str) {
        for l in src.lines() {
            let mut it = l.split('\t');
            if let (Some(w), Some(n)) = (it.next(), it.next().and_then(|x| x.parse::<u32>().ok())) {
                if !w.is_empty() && self.learned.len() < self.learn_cap {
                    self.learned.insert(w.to_lowercase(), n);
                }
            }
        }
    }

    /// Maks. entri kamus yang dipindai per permintaan (batas biaya untuk kamus besar).
    pub const MAX_SCAN: usize = 4000;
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
    fn empty_prefix() {
        assert!(Dictionary::builtin().suggest("", 5).is_empty());
    }
}
