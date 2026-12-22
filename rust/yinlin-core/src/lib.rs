//! yinlin-core: inti keyboard Yinlin (tanpa internet, dwibahasa ID+EN).

pub mod cliphist;
pub mod dict;
pub mod gesture;
pub mod shortcut;
pub mod edit;
pub mod emoji;
pub mod input_type;
pub mod layout;
pub mod motion;
pub mod privacy;
pub mod smart;
pub mod theme;

#[cfg(feature = "android")]
pub mod jni_bridge;

use cliphist::ClipHistory;
use dict::Dictionary;
use shortcut::Shortcuts;
use edit::{Edit, SwipeCursor, UndoStack};
use privacy::ClipboardGuard;
use emoji::{EmojiIndex, RecentEmoji};
use input_type::{FieldKind, Policy};
use layout::{Hand, Layout, LayoutKind};
use std::collections::HashMap;

/// Halaman yang diminta UI (nilai kabel JNI).
pub const PAGE_ALPHA: i32 = 0;
pub const PAGE_SYMBOLS: i32 = 1;
pub const PAGE_EMOJI: i32 = 2;

/// Kunci cache layout: semua masukan yang memengaruhi hasil `layout::build`.
type LayoutKey = (FieldKind, LayoutKind, bool, bool, Hand, bool);
/// Batas entri cache; kombinasi nyata sangat sedikit, batas ini hanya pagar pengaman memori.
const MAX_LAYOUT_CACHE: usize = 96;

/// Satu pintu untuk lapisan UI/JNI.
pub struct Engine {
    pub dict: Dictionary,
    pub emoji: EmojiIndex,
    pub undo: UndoStack,
    pub clip: ClipboardGuard,
    pub swipe: SwipeCursor,
    pub recent: RecentEmoji,
    pub history: ClipHistory,
    pub shortcuts: Shortcuts,
    layout_cache: HashMap<LayoutKey, String>,
    number_row: bool,
    /// 0 small, 1 normal, 2 tall.
    key_size: u8,
}

/// Teks edit lebih panjang dari ini tidak dicatat (undo dikosongkan) agar memori tetap kecil.
const MAX_EDIT_TEXT_UNITS: usize = 4096;
/// Clipboard hasil salinan keyboard dibersihkan setelah 30 detik.
const CLIPBOARD_TTL_MS: u64 = 30_000;

impl Engine {
    pub fn new() -> Self {
        Engine {
            dict: Dictionary::builtin(),
            emoji: EmojiIndex::builtin(),
            undo: UndoStack::default(),
            clip: ClipboardGuard::new(CLIPBOARD_TTL_MS),
            swipe: SwipeCursor::new(24.0),
            recent: RecentEmoji::default(),
            history: ClipHistory::default(),
            shortcuts: Shortcuts::default(),
            layout_cache: HashMap::new(),
            number_row: false,
            key_size: 1,
        }
    }

    pub fn policy(&self, android_input_type: i32) -> Policy {
        Policy::from_android(android_input_type)
    }

    /// Halaman yang benar-benar dipakai: simbol dan emoji hanya untuk kolom huruf; emoji tidak untuk kolom privat.
    fn resolve_page(p: &Policy, page: i32) -> LayoutKind {
        let default = layout::default_page(p.kind);
        match page {
            PAGE_SYMBOLS if default == LayoutKind::Alpha => LayoutKind::Symbols,
            PAGE_EMOJI if default == LayoutKind::Alpha && !p.private => LayoutKind::Emoji,
            _ => default,
        }
    }

    pub fn layout(&self, android_input_type: i32, symbols: bool, shift: bool, landscape: bool, hand: Hand) -> Layout {
        let page = if symbols { PAGE_SYMBOLS } else { PAGE_ALPHA };
        self.layout_page(android_input_type, page, shift, landscape, hand)
    }

    pub fn layout_page(&self, android_input_type: i32, page: i32, shift: bool, landscape: bool, hand: Hand) -> Layout {
        let p = Policy::from_android(android_input_type);
        let kind = Self::resolve_page(&p, page);
        let mut l = layout::build(kind, p.kind, shift, landscape, hand, p.signed);
        l.apply_options(self.number_row, self.key_size);
        l
    }

    /// Number row above the letters, and key height. Clears the cache when something changed.
    pub fn set_layout_options(&mut self, number_row: bool, key_size: u8) {
        let key_size = key_size.min(2);
        if number_row != self.number_row || key_size != self.key_size {
            self.number_row = number_row;
            self.key_size = key_size;
            self.layout_cache.clear();
        }
    }

    /// Layout dalam format kabel, di-cache per kombinasi state sehingga ganti shift/halaman berulang
    /// tidak membangun ulang. Shift hanya memengaruhi halaman huruf, jadi tidak ikut kunci di halaman lain.
    pub fn layout_wire(&mut self, android_input_type: i32, page: i32, shift: bool, landscape: bool, hand: Hand) -> &str {
        let p = Policy::from_android(android_input_type);
        let kind = Self::resolve_page(&p, page);
        let shift = shift && kind == LayoutKind::Alpha;
        let key: LayoutKey = (p.kind, kind, shift, landscape, hand, p.signed);
        if !self.layout_cache.contains_key(&key) {
            if self.layout_cache.len() >= MAX_LAYOUT_CACHE {
                self.layout_cache.clear();
            }
            let mut l = layout::build(kind, p.kind, shift, landscape, hand, p.signed);
            l.apply_options(self.number_row, self.key_size);
            let wire = l.to_wire();
            self.layout_cache.insert(key, wire);
        }
        self.layout_cache.get(&key).map_or("", String::as_str)
    }

    pub fn layout_cache_len(&self) -> usize {
        self.layout_cache.len()
    }

    /// Saran kata; kosong bila kebijakan kolom melarang (mis. password).
    pub fn suggest(&self, android_input_type: i32, prefix: &str, max: usize) -> Vec<String> {
        if Policy::from_android(android_input_type).suggestions {
            self.dict.suggest(prefix, max)
        } else {
            Vec::new()
        }
    }

    /// Words likely to follow `prev`; empty where suggestions are not allowed.
    pub fn next_words(&self, android_input_type: i32, prev: &str, max: usize) -> Vec<String> {
        if Policy::from_android(android_input_type).suggestions {
            self.dict.next_words(prev, max)
        } else {
            Vec::new()
        }
    }

    pub fn learn_pair(&mut self, android_input_type: i32, prev: &str, word: &str) {
        if Policy::from_android(android_input_type).learn {
            self.dict.learn_pair(prev, word);
        }
    }

    /// Autocorrect: only in ordinary text fields.
    pub fn correct(&self, android_input_type: i32, word: &str) -> Option<String> {
        let p = Policy::from_android(android_input_type);
        (p.suggestions && p.smart).then(|| self.dict.correct(word)).flatten()
    }

    pub fn swipe_words(&self, android_input_type: i32, keys: &gesture::Keys, path: &[gesture::Point], max: usize) -> Vec<String> {
        if Policy::from_android(android_input_type).private {
            return Vec::new();
        }
        gesture::decode(self.dict.entries(), keys, path, max)
    }

    /// Belajar kata; diabaikan bila kebijakan kolom melarang.
    pub fn learn(&mut self, android_input_type: i32, word: &str) {
        if Policy::from_android(android_input_type).learn {
            self.dict.learn(word);
        }
    }
}

impl Engine {
    /// Catat edit untuk undo/redo. Kolom privat tidak pernah dicatat (isi password tidak disimpan).
    pub fn record_edit(&mut self, android_input_type: i32, e: Edit) {
        if Policy::from_android(android_input_type).private {
            self.undo.clear();
            return;
        }
        let len = match &e {
            Edit::Insert { text, .. } | Edit::Delete { text, .. } => text.encode_utf16().count(),
        };
        if len > MAX_EDIT_TEXT_UNITS {
            self.undo.clear();
            return;
        }
        self.undo.record(e);
    }

    /// Panggil saat pindah kolom/aplikasi: kosongkan riwayat edit dan sisa geseran.
    pub fn reset_field(&mut self) {
        self.undo.clear();
        self.swipe.reset();
    }
}

impl Default for Engine {
    fn default() -> Self {
        Self::new()
    }
}

#[cfg(test)]
mod tests {
    /// Aturan proyek: kode sumber hanya ASCII (data seperti emoji.tsv dikecualikan).
    #[test]
    fn source_files_are_ascii() {
        fn walk(dir: &std::path::Path, exts: &[&str], bad: &mut Vec<String>) {
            let Ok(rd) = std::fs::read_dir(dir) else { return };
            for e in rd.flatten() {
                let p = e.path();
                if p.is_dir() {
                    walk(&p, exts, bad);
                } else if p.extension().and_then(|x| x.to_str()).is_some_and(|x| exts.contains(&x)) {
                    let bytes = std::fs::read(&p).unwrap();
                    if let Some(i) = bytes.iter().position(|b| !b.is_ascii()) {
                        let line = bytes[..i].iter().filter(|b| **b == b'\n').count() + 1;
                        bad.push(format!("{}:{}", p.display(), line));
                    }
                }
            }
        }
        let root = std::path::Path::new(env!("CARGO_MANIFEST_DIR"));
        let mut bad = Vec::new();
        walk(&root.join("src"), &["rs"], &mut bad);
        walk(&root.join("tools"), &["py"], &mut bad);
        walk(&root.join("android"), &["java", "sh"], &mut bad);
        walk(&root.join("../../app/src/main/java"), &["java"], &mut bad);
        assert!(bad.is_empty(), "non-ASCII di kode sumber: {bad:?}");
    }

    use super::*;

    const PASSWORD: i32 = 0x1 | 0x80;
    const PIN: i32 = 0x2 | 0x10;
    const TEXT: i32 = 0x1;

    #[test]
    fn password_gets_no_suggestions_and_no_learning() {
        let mut e = Engine::new();
        e.learn(PASSWORD, "rahasiabanget");
        e.learn(TEXT, "rahasiabanget");
        assert!(e.suggest(PASSWORD, "mak", 5).is_empty());
        assert!(!e.suggest(TEXT, "mak", 5).is_empty());
        assert_eq!(e.suggest(TEXT, "rahasiab", 1), vec!["rahasiabanget"]);
        assert!(e.suggest(PASSWORD, "rahasiab", 1).is_empty());
    }

    #[test]
    fn undo_is_not_recorded_in_private_fields() {
        let mut e = Engine::new();
        e.record_edit(PASSWORD, Edit::Insert { pos: 0, text: "rahasia".into() });
        assert!(e.undo.undo().is_none());
        e.record_edit(PIN, Edit::Insert { pos: 0, text: "1234".into() });
        assert!(e.undo.undo().is_none());
        e.record_edit(TEXT, Edit::Insert { pos: 0, text: "halo".into() });
        assert_eq!(e.undo.undo(), Some(Edit::Delete { pos: 0, text: "halo".into() }));
    }

    #[test]
    fn entering_private_field_wipes_history_and_big_edits_dropped() {
        let mut e = Engine::new();
        e.record_edit(TEXT, Edit::Insert { pos: 0, text: "abc".into() });
        e.record_edit(PASSWORD, Edit::Insert { pos: 0, text: "x".into() });
        assert!(!e.undo.can_undo());
        e.record_edit(TEXT, Edit::Insert { pos: 0, text: "abc".into() });
        e.record_edit(TEXT, Edit::Insert { pos: 3, text: "z".repeat(5000) });
        assert!(!e.undo.can_undo());
    }

    #[test]
    fn reset_field_clears() {
        let mut e = Engine::new();
        e.record_edit(TEXT, Edit::Insert { pos: 0, text: "abc".into() });
        e.swipe.feed(10.0);
        e.reset_field();
        assert!(!e.undo.can_undo());
        assert_eq!(e.swipe.feed(20.0), 0);
    }

    #[test]
    fn pin_gets_numpad_not_qwerty() {
        let e = Engine::new();
        assert_eq!(e.layout(PIN, false, false, false, Hand::Off).kind, LayoutKind::Numpad);
        assert!(e.policy(PIN).private);
    }

    #[test]
    fn signed_number_has_minus() {
        let e = Engine::new();
        let l = e.layout(0x2 | 0x1000, false, false, false, Hand::Off);
        assert!(l.rows.iter().flatten().any(|k| k.label == "-"));
    }

    #[test]
    fn layout_wire_is_cached_per_state_and_equals_fresh_build() {
        let mut e = Engine::new();
        let fresh = e.layout(TEXT, false, false, false, Hand::Off).to_wire();
        assert_eq!(e.layout_wire(TEXT, PAGE_ALPHA, false, false, Hand::Off), fresh);
        assert_eq!(e.layout_cache_len(), 1);
        for _ in 0..5 {
            assert_eq!(e.layout_wire(TEXT, PAGE_ALPHA, false, false, Hand::Off), fresh);
        }
        assert_eq!(e.layout_cache_len(), 1, "panggilan ulang tidak menambah entri");
        let up = e.layout_wire(TEXT, PAGE_ALPHA, true, false, Hand::Off).to_string();
        assert_ne!(up, fresh);
        assert_eq!(e.layout_cache_len(), 2);
        // Shift tidak memengaruhi halaman simbol dan emoji: satu entri saja.
        let a = e.layout_wire(TEXT, PAGE_SYMBOLS, false, false, Hand::Off).to_string();
        let b = e.layout_wire(TEXT, PAGE_SYMBOLS, true, false, Hand::Off).to_string();
        assert_eq!(a, b);
        assert_eq!(e.layout_cache_len(), 3);
        e.layout_wire(TEXT, PAGE_EMOJI, true, false, Hand::Off);
        e.layout_wire(TEXT, PAGE_EMOJI, false, false, Hand::Off);
        assert_eq!(e.layout_cache_len(), 4);
        // Landscape dan satu tangan = state berbeda.
        e.layout_wire(TEXT, PAGE_ALPHA, false, true, Hand::Off);
        e.layout_wire(TEXT, PAGE_ALPHA, false, false, Hand::Left);
        assert_eq!(e.layout_cache_len(), 6);
        // Jenis kolom berbeda = entri berbeda walau halamannya sama.
        let url = e.layout_wire(0x1 | 0x10, PAGE_ALPHA, false, false, Hand::Off).to_string();
        assert_ne!(url, fresh);
        assert_eq!(e.layout_cache_len(), 7);
    }

    #[test]
    fn layout_cache_stays_bounded() {
        let mut e = Engine::new();
        let kinds = [0x1, 0x1 | 0x10, 0x1 | 0x20, 0x1 | 0xB0, 0x1 | 0x20000, 0x2, 0x2 | 0x1000, 0x2 | 0x2000, 0x3, 0x4, 0x4 | 0x10];
        for _ in 0..3 {
            for k in kinds {
                for page in [PAGE_ALPHA, PAGE_SYMBOLS, PAGE_EMOJI] {
                    for shift in [false, true] {
                        for land in [false, true] {
                            for hand in [Hand::Off, Hand::Left, Hand::Right] {
                                let w = e.layout_wire(k, page, shift, land, hand).to_string();
                                assert!(!w.is_empty());
                                assert!(e.layout_cache_len() <= MAX_LAYOUT_CACHE);
                            }
                        }
                    }
                }
            }
        }
    }

    #[test]
    fn emoji_page_only_for_non_private_alpha_fields() {
        let e = Engine::new();
        assert_eq!(e.layout_page(TEXT, PAGE_EMOJI, false, false, Hand::Off).kind, LayoutKind::Emoji);
        assert_eq!(e.layout_page(0x1 | 0x10, PAGE_EMOJI, false, false, Hand::Off).kind, LayoutKind::Emoji);
        assert_eq!(e.layout_page(PASSWORD, PAGE_EMOJI, false, false, Hand::Off).kind, LayoutKind::Alpha);
        assert_eq!(e.layout_page(PIN, PAGE_EMOJI, false, false, Hand::Off).kind, LayoutKind::Numpad);
        assert_eq!(e.layout_page(0x2, PAGE_EMOJI, false, false, Hand::Off).kind, LayoutKind::Numpad);
        assert_eq!(e.layout_page(TEXT, 77, false, false, Hand::Off).kind, LayoutKind::Alpha);
        let l = e.layout_page(TEXT, PAGE_EMOJI, false, false, Hand::Off);
        assert_eq!(l.rows.len(), 1);
        let row = &l.rows[0];
        let total: u32 = row.iter().map(|k| u32::from(k.weight)).sum();
        assert_eq!(total, layout::ROW_WEIGHT);
        let space = row.iter().find(|k| k.action == layout::Action::Space).unwrap();
        assert_eq!(u32::from(space.weight) * 2, total);
        assert!(row.iter().any(|k| k.action == layout::Action::ToAlpha));
        assert!(row.iter().any(|k| k.action == layout::Action::EmojiSearch));
        assert!(row.iter().any(|k| k.action == layout::Action::Backspace));
    }

    #[test]
    fn recent_emoji_lives_in_engine() {
        let mut e = Engine::new();
        e.recent.push("\u{1F600}");
        e.recent.push("\u{1F602}");
        let data = e.recent.export();
        let mut e2 = Engine::new();
        e2.recent.import(&data, &e2.emoji);
        assert_eq!(e2.recent.list(), e.recent.list());
    }

    #[test]
    fn symbols_page_only_for_alpha_fields() {
        let e = Engine::new();
        assert_eq!(e.layout(TEXT, true, false, false, Hand::Off).kind, LayoutKind::Symbols);
        assert_eq!(e.layout(0x2, true, false, false, Hand::Off).kind, LayoutKind::Numpad);
    }
}
