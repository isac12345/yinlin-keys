//! Text shortcuts: typing the trigger and then a space or punctuation inserts the expansion.
use std::collections::BTreeMap;

const MAX_ENTRIES: usize = 100;
const MAX_TRIGGER: usize = 20;
const MAX_EXPANSION: usize = 500;

#[derive(Default)]
pub struct Shortcuts {
    map: BTreeMap<String, String>,
}

impl Shortcuts {
    /// False when the trigger or text is not usable.
    pub fn set(&mut self, trigger: &str, expansion: &str) -> bool {
        let t = trigger.trim().to_lowercase();
        let e: String = expansion.trim().replace(['\n', '\t', '\r'], " ");
        let ok = !t.is_empty()
            && t.chars().count() <= MAX_TRIGGER
            && t.chars().all(|c| c.is_alphabetic() || c == '\'')
            && !e.is_empty()
            && e.chars().count() <= MAX_EXPANSION
            && (self.map.len() < MAX_ENTRIES || self.map.contains_key(&t));
        if ok {
            self.map.insert(t, e);
        }
        ok
    }

    pub fn remove(&mut self, trigger: &str) {
        self.map.remove(&trigger.trim().to_lowercase());
    }

    pub fn expand(&self, word: &str) -> Option<&str> {
        self.map.get(&word.to_lowercase()).map(String::as_str)
    }

    /// One "trigger TAB expansion" per line, sorted by trigger.
    pub fn export(&self) -> String {
        self.map.iter().map(|(t, e)| format!("{t}\t{e}\n")).collect()
    }

    pub fn import(&mut self, src: &str) {
        self.map.clear();
        for l in src.lines() {
            if let Some((t, e)) = l.split_once('\t') {
                self.set(t, e);
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn set_expand_remove_and_round_trip() {
        let mut s = Shortcuts::default();
        assert!(s.set("Omw", "on my way"));
        assert!(!s.set("a b", "x"));
        assert!(!s.set("x", "  "));
        assert_eq!(s.expand("OMW"), Some("on my way"));
        let mut t = Shortcuts::default();
        t.import(&s.export());
        assert_eq!(t.expand("omw"), Some("on my way"));
        t.remove("omw");
        assert_eq!(t.expand("omw"), None);
    }
}
