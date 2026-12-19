//! Membaca Android InputType dan menentukan kebijakan (privasi, saran, layout).

#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum FieldKind {
    None,
    Text,
    Multiline,
    /// Kolom pencarian/filter (TYPE_TEXT_VARIATION_FILTER): boleh saran, tidak belajar kata.
    Search,
    Password,
    /// Password numerik (PIN): tetap privat tapi memakai numpad.
    NumberPassword,
    Number,
    Decimal,
    Phone,
    Email,
    Url,
    Date,
    Time,
    DateTime,
}

const CLASS_MASK: i32 = 0xF;
const VARIATION_MASK: i32 = 0xFF0;
const TEXT_FLAG_CAP_ANY: i32 = 0x7000; // chars | words | sentences
const TEXT_FLAG_MULTILINE: i32 = 0x20000;
const TEXT_FLAG_NO_SUGGESTIONS: i32 = 0x80000;
const NUMBER_FLAG_DECIMAL: i32 = 0x2000;
const NUMBER_FLAG_SIGNED: i32 = 0x1000;

impl FieldKind {
    pub fn from_android(t: i32) -> Self {
        let var = t & VARIATION_MASK;
        match t & CLASS_MASK {
            1 => match var {
                0x10 => FieldKind::Url,
                0x20 | 0xD0 => FieldKind::Email,
                0x80 | 0x90 | 0xE0 => FieldKind::Password,
                0xB0 => FieldKind::Search,
                _ if t & TEXT_FLAG_MULTILINE != 0 => FieldKind::Multiline,
                _ => FieldKind::Text,
            },
            2 => {
                if var == 0x10 {
                    FieldKind::NumberPassword
                } else if t & NUMBER_FLAG_DECIMAL != 0 {
                    FieldKind::Decimal
                } else {
                    FieldKind::Number
                }
            }
            3 => FieldKind::Phone,
            4 => match var {
                0x10 => FieldKind::Date,
                0x20 => FieldKind::Time,
                _ => FieldKind::DateTime,
            },
            _ => FieldKind::None,
        }
    }
}

/// Kebijakan keyboard untuk satu kolom input.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Policy {
    pub kind: FieldKind,
    /// Mode privat (perisai tampil): tanpa saran, tanpa belajar kata, tanpa clipboard.
    pub private: bool,
    pub suggestions: bool,
    pub learn: bool,
    pub clipboard_chip: bool,
    pub autocap: bool,
    /// Ketik pintar: kapital awal kalimat dan spasi ganda jadi titik (kolom teks biasa, bukan NO_SUGGESTIONS).
    pub smart: bool,
    /// Kolom angka boleh negatif (tombol minus).
    pub signed: bool,
}

impl Policy {
    pub fn from_android(t: i32) -> Self {
        let kind = FieldKind::from_android(t);
        let is_text = matches!(kind, FieldKind::Text | FieldKind::Multiline);
        let no_sugg = t & TEXT_FLAG_NO_SUGGESTIONS != 0 && (t & CLASS_MASK) == 1;
        let private = matches!(kind, FieldKind::Password | FieldKind::NumberPassword);
        let suggestions = (is_text || kind == FieldKind::Search) && !no_sugg;
        Policy {
            kind,
            private,
            suggestions,
            learn: is_text && suggestions,
            clipboard_chip: !private && kind != FieldKind::None,
            autocap: is_text && t & TEXT_FLAG_CAP_ANY != 0,
            smart: is_text && !no_sugg,
            signed: (t & CLASS_MASK) == 2 && t & NUMBER_FLAG_SIGNED != 0,
        }
    }

    /// Bitflag untuk JNI: private=1, suggestions=2, learn=4, clipboard=8, autocap=16, smart=32.
    pub fn bits(&self) -> i32 {
        (self.private as i32)
            | (self.suggestions as i32) << 1
            | (self.learn as i32) << 2
            | (self.clipboard_chip as i32) << 3
            | (self.autocap as i32) << 4
            | (self.smart as i32) << 5
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn matrix() {
        assert_eq!(FieldKind::from_android(0x1), FieldKind::Text);
        assert_eq!(FieldKind::from_android(0x1 | 0x20), FieldKind::Email);
        assert_eq!(FieldKind::from_android(0x1 | 0x10), FieldKind::Url);
        assert_eq!(FieldKind::from_android(0x1 | 0x80), FieldKind::Password);
        assert_eq!(FieldKind::from_android(0x1 | 0x90), FieldKind::Password);
        assert_eq!(FieldKind::from_android(0x1 | 0xE0), FieldKind::Password);
        assert_eq!(FieldKind::from_android(0x1 | 0xB0), FieldKind::Search);
        assert_eq!(FieldKind::from_android(0x1 | 0x20000), FieldKind::Multiline);
        assert_eq!(FieldKind::from_android(0x2), FieldKind::Number);
        assert_eq!(FieldKind::from_android(0x2 | 0x2000), FieldKind::Decimal);
        assert_eq!(FieldKind::from_android(0x2 | 0x10), FieldKind::NumberPassword);
        assert_eq!(FieldKind::from_android(0x3), FieldKind::Phone);
        assert_eq!(FieldKind::from_android(0x4 | 0x10), FieldKind::Date);
        assert_eq!(FieldKind::from_android(0x4 | 0x20), FieldKind::Time);
        assert_eq!(FieldKind::from_android(0x4), FieldKind::DateTime);
        assert_eq!(FieldKind::from_android(0), FieldKind::None);
    }

    #[test]
    fn password_is_private() {
        let p = Policy::from_android(0x1 | 0x80);
        assert!(p.private && !p.suggestions && !p.learn && !p.clipboard_chip);
    }

    #[test]
    fn search_field_suggests_but_never_learns() {
        let p = Policy::from_android(0x1 | 0xB0);
        assert_eq!(p.kind, FieldKind::Search);
        assert!(p.suggestions && !p.learn && !p.private);
        assert!(!Policy::from_android(0x1 | 0xB0 | 0x80000).suggestions);
    }

    #[test]
    fn pin_is_private_and_signed_flag() {
        let p = Policy::from_android(0x2 | 0x10);
        assert!(p.private && !p.suggestions && !p.clipboard_chip);
        assert!(Policy::from_android(0x2 | 0x1000).signed);
        assert!(!Policy::from_android(0x2).signed);
        assert!(!Policy::from_android(0x1 | 0x1000).signed);
    }

    #[test]
    fn smart_typing_only_in_plain_text_fields() {
        assert!(Policy::from_android(0x1).smart);
        assert!(Policy::from_android(0x1 | 0x20000).smart, "multiline");
        assert!(!Policy::from_android(0x1 | 0x80000).smart, "NO_SUGGESTIONS");
        for t in [0x1 | 0x10, 0x1 | 0x20, 0x1 | 0x80, 0x1 | 0xB0, 0x2, 0x2 | 0x2000, 0x3, 0x4, 0] {
            assert!(!Policy::from_android(t).smart, "{t:#x}");
        }
        assert_eq!(Policy::from_android(0x1).bits() & 32, 32);
        assert_eq!(Policy::from_android(0x1 | 0x80).bits() & 32, 0);
        assert_eq!(Policy::from_android(0x1 | 0x4000).bits(), 2 | 4 | 8 | 16 | 32);
    }

    #[test]
    fn text_and_no_suggestions() {
        let p = Policy::from_android(0x1 | 0x4000);
        assert!(p.suggestions && p.learn && p.autocap && p.clipboard_chip && !p.private);
        let q = Policy::from_android(0x1 | 0x80000);
        assert!(!q.suggestions && !q.learn);
    }
}
