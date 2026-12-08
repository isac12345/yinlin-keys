//! Pencarian emoji offline dengan kata kunci Indonesia dan Inggris.

pub struct EmojiIndex {
    items: Vec<(String, Vec<String>)>,
}

impl EmojiIndex {
    pub fn builtin() -> Self {
        Self::from_tsv(include_str!("../data/emoji.tsv"))
    }

    pub fn from_tsv(src: &str) -> Self {
        let items = src
            .lines()
            .filter_map(|l| {
                let (e, k) = l.split_once('\t')?;
                Some((e.to_string(), k.split(',').map(|s| s.trim().to_lowercase()).collect()))
            })
            .collect();
        EmojiIndex { items }
    }

    pub fn search(&self, query: &str, max: usize) -> Vec<String> {
        let q = query.trim().to_lowercase();
        if q.is_empty() {
            // Tanpa kata kunci: emoji populer (urutan di data/emoji.tsv).
            return self.items.iter().take(max).map(|i| i.0.clone()).collect();
        }
        let mut hits: Vec<(u8, usize, &str)> = Vec::new();
        for (i, (e, kws)) in self.items.iter().enumerate() {
            let best = kws
                .iter()
                .map(|k| if *k == q { 0 } else if k.starts_with(&q) { 1 } else if k.contains(&q) { 2 } else { 9 })
                .min()
                .unwrap_or(9);
            if best < 9 {
                hits.push((best, i, e.as_str()));
            }
        }
        hits.sort();
        hits.into_iter().take(max).map(|h| h.2.to_string()).collect()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn data_file_is_wellformed() {
        let x = EmojiIndex::builtin();
        assert!(x.items.len() >= 100);
        for (e, kws) in &x.items {
            assert!(!e.is_empty() && !kws.is_empty() && kws.iter().all(|k| !k.is_empty()), "{e}");
        }
        assert_eq!(x.search("boba", 1), vec!["🧋"]);
        assert_eq!(x.search("indonesia", 1), vec!["🇮🇩"]);
    }

    #[test]
    fn indonesian_and_english() {
        let x = EmojiIndex::builtin();
        assert_eq!(x.search("nangis", 3)[0], "😭");
        assert_eq!(x.search("coffee", 3)[0], "☕");
        assert!(x.search("kop", 3).contains(&"☕".to_string()));
        assert!(x.search("zzzz", 3).is_empty());
        assert_eq!(x.search("", 3), vec!["😀", "😂", "🤣"]);
        assert_eq!(x.search("  ", 2).len(), 2);
    }
}
