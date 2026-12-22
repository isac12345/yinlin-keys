//! Clipboard history with pinning. Kept only on the device; private fields are never recorded.

/// Unpinned entries are dropped after one hour.
const TTL_MS: u64 = 60 * 60 * 1000;
const MAX_UNPINNED: usize = 15;
const MAX_PINNED: usize = 15;
const MAX_CHARS: usize = 4000;

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Clip {
    pub text: String,
    pub pinned: bool,
    pub at_ms: u64,
}

/// Pinned entries first, then newest first.
#[derive(Default)]
pub struct ClipHistory {
    items: Vec<Clip>,
}

fn escape(s: &str) -> String {
    s.replace('\\', "\\\\").replace('\n', "\\n").replace('\r', "\\r").replace('\t', "\\t")
}

fn unescape(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    let mut it = s.chars();
    while let Some(c) = it.next() {
        if c != '\\' {
            out.push(c);
            continue;
        }
        match it.next() {
            Some('n') => out.push('\n'),
            Some('r') => out.push('\r'),
            Some('t') => out.push('\t'),
            Some(x) => out.push(x),
            None => {}
        }
    }
    out
}

impl ClipHistory {
    fn sort(&mut self) {
        self.items.sort_by(|a, b| b.pinned.cmp(&a.pinned).then(b.at_ms.cmp(&a.at_ms)));
        let mut unpinned = 0;
        self.items.retain(|c| {
            if c.pinned {
                return true;
            }
            unpinned += 1;
            unpinned <= MAX_UNPINNED
        });
    }

    /// `now_ms` is wall clock time, so it stays valid after a restart.
    pub fn add(&mut self, text: &str, now_ms: u64) {
        if text.trim().is_empty() || text.chars().count() > MAX_CHARS {
            return;
        }
        if let Some(c) = self.items.iter_mut().find(|c| c.text == text) {
            c.at_ms = now_ms;
        } else {
            self.items.push(Clip { text: text.to_string(), pinned: false, at_ms: now_ms });
        }
        self.expire(now_ms);
        self.sort();
    }

    pub fn expire(&mut self, now_ms: u64) {
        self.items.retain(|c| c.pinned || now_ms.saturating_sub(c.at_ms) < TTL_MS);
    }

    pub fn list(&self) -> &[Clip] {
        &self.items
    }

    pub fn toggle_pin(&mut self, index: usize) {
        let pinned = self.items.iter().filter(|c| c.pinned).count();
        if let Some(c) = self.items.get_mut(index) {
            if c.pinned || pinned < MAX_PINNED {
                c.pinned = !c.pinned;
                self.sort();
            }
        }
    }

    pub fn remove(&mut self, index: usize) {
        if index < self.items.len() {
            self.items.remove(index);
        }
    }

    pub fn clear(&mut self) {
        self.items.clear();
    }

    /// One entry per line: pinned(0/1) TAB time TAB escaped text.
    pub fn export(&self) -> String {
        self.items.iter().map(|c| format!("{}\t{}\t{}\n", u8::from(c.pinned), c.at_ms, escape(&c.text))).collect()
    }

    pub fn import(&mut self, src: &str) {
        self.items = src
            .lines()
            .filter_map(|l| {
                let mut it = l.splitn(3, '\t');
                let pinned = it.next()? == "1";
                let at_ms = it.next()?.parse().ok()?;
                Some(Clip { text: unescape(it.next()?), pinned, at_ms })
            })
            .take(MAX_PINNED + MAX_UNPINNED)
            .collect();
        self.sort();
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn newest_first_pinned_on_top_and_old_ones_expire() {
        let mut h = ClipHistory::default();
        h.add("a", 1);
        h.add("b", 2);
        h.toggle_pin(1);
        assert_eq!(h.list()[0].text, "a");
        h.add("c", 3);
        assert_eq!(h.list()[1].text, "c");
        h.expire(3 + TTL_MS);
        assert_eq!(h.list().len(), 1, "only the pinned one stays");
        h.remove(0);
        assert!(h.list().is_empty());
    }

    #[test]
    fn duplicates_move_up_and_limits_hold() {
        let mut h = ClipHistory::default();
        for i in 0..40 {
            h.add(&format!("t{i}"), i);
        }
        assert_eq!(h.list().len(), MAX_UNPINNED);
        h.add("t30", 100);
        assert_eq!(h.list()[0].text, "t30");
        assert_eq!(h.list().len(), MAX_UNPINNED);
        h.add("   ", 101);
        assert_eq!(h.list().len(), MAX_UNPINNED);
    }

    #[test]
    fn export_round_trip_keeps_newlines_and_backslashes() {
        let mut h = ClipHistory::default();
        h.add("line1\nline2\t\\n", 5);
        let mut g = ClipHistory::default();
        g.import(&h.export());
        assert_eq!(g.list(), h.list());
    }
}
