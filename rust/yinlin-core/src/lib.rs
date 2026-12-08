//! yinlin-core: inti keyboard Yinlin (tanpa internet, dwibahasa ID+EN).

pub mod dict;
pub mod edit;
pub mod emoji;
pub mod input_type;
pub mod layout;
pub mod privacy;
pub mod theme;

#[cfg(feature = "android")]
pub mod jni_bridge;

use dict::Dictionary;
use edit::{Edit, SwipeCursor, UndoStack};
use privacy::ClipboardGuard;
use emoji::EmojiIndex;
use input_type::Policy;
use layout::{Hand, Layout, LayoutKind};

/// Satu pintu untuk lapisan UI/JNI.
pub struct Engine {
    pub dict: Dictionary,
    pub emoji: EmojiIndex,
    pub undo: UndoStack,
    pub clip: ClipboardGuard,
    pub swipe: SwipeCursor,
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
        }
    }

    pub fn policy(&self, android_input_type: i32) -> Policy {
        Policy::from_android(android_input_type)
    }

    pub fn layout(&self, android_input_type: i32, symbols: bool, shift: bool, landscape: bool, hand: Hand) -> Layout {
        let p = Policy::from_android(android_input_type);
        let page = if symbols && layout::default_page(p.kind) == LayoutKind::Alpha {
            LayoutKind::Symbols
        } else {
            layout::default_page(p.kind)
        };
        layout::build(page, p.kind, shift, landscape, hand, p.signed)
    }

    /// Saran kata; kosong bila kebijakan kolom melarang (mis. password).
    pub fn suggest(&self, android_input_type: i32, prefix: &str, max: usize) -> Vec<String> {
        if Policy::from_android(android_input_type).suggestions {
            self.dict.suggest(prefix, max)
        } else {
            Vec::new()
        }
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
    fn symbols_page_only_for_alpha_fields() {
        let e = Engine::new();
        assert_eq!(e.layout(TEXT, true, false, false, Hand::Off).kind, LayoutKind::Symbols);
        assert_eq!(e.layout(0x2, true, false, false, Hand::Off).kind, LayoutKind::Numpad);
    }
}
