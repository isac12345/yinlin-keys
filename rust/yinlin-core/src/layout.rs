//! Layout tombol: huruf, simbol, numpad, desimal, telepon, tanggal/waktu.
use crate::input_type::FieldKind;

#[derive(Clone, Debug, PartialEq, Eq)]
pub enum Action {
    Char(char),
    Text(String),
    Shift,
    Backspace,
    Enter,
    Space,
    ToSymbols,
    ToAlpha,
    Emoji,
}

impl Action {
    pub fn code(&self) -> String {
        match self {
            Action::Char(c) => format!("c:{c}"),
            Action::Text(t) => format!("t:{t}"),
            Action::Shift => "shift".into(),
            Action::Backspace => "bksp".into(),
            Action::Enter => "enter".into(),
            Action::Space => "space".into(),
            Action::ToSymbols => "sym".into(),
            Action::ToAlpha => "abc".into(),
            Action::Emoji => "emoji".into(),
        }
    }
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Key {
    pub label: String,
    pub action: Action,
    pub weight: u8,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum LayoutKind {
    Alpha,
    Symbols,
    Numpad,
    Decimal,
    Phone,
    DateTime,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Hand {
    Off,
    Left,
    Right,
}

#[derive(Clone, Debug)]
pub struct Layout {
    pub kind: LayoutKind,
    pub rows: Vec<Vec<Key>>,
    pub key_height_dp: u16,
    /// Lebar keyboard dalam persen (mode satu tangan menyempit).
    pub width_pct: u8,
    pub align_right: bool,
}

const KEY_SEP: char = '\u{1e}';
const FIELD_SEP: char = '\u{1f}';

impl Layout {
    /// Format kabel untuk Kotlin: baris pertama header (kind, tinggi, lebar, rata-kanan),
    /// lalu satu baris per row; tiap tombol "label\x1faksi\x1fbobot", dipisah \x1e.
    pub fn to_wire(&self) -> String {
        let mut s = format!(
            "{:?}\t{}\t{}\t{}\n",
            self.kind, self.key_height_dp, self.width_pct, self.align_right as u8
        );
        for row in &self.rows {
            let line: Vec<String> = row
                .iter()
                .map(|k| format!("{}{FIELD_SEP}{}{FIELD_SEP}{}", k.label, k.action.code(), k.weight))
                .collect();
            s.push_str(&line.join(&KEY_SEP.to_string()));
            s.push('\n');
        }
        s
    }
}

fn ch(c: char) -> Key {
    Key { label: c.to_string(), action: Action::Char(c), weight: 10 }
}
fn kw(label: &str, action: Action, weight: u8) -> Key {
    Key { label: label.into(), action, weight }
}
fn chars(s: &str) -> Vec<Key> {
    s.chars().map(ch).collect()
}

pub fn default_page(field: FieldKind) -> LayoutKind {
    match field {
        FieldKind::Number | FieldKind::NumberPassword => LayoutKind::Numpad,
        FieldKind::Decimal => LayoutKind::Decimal,
        FieldKind::Phone => LayoutKind::Phone,
        FieldKind::Date | FieldKind::Time | FieldKind::DateTime => LayoutKind::DateTime,
        _ => LayoutKind::Alpha,
    }
}

pub fn build(
    page: LayoutKind,
    field: FieldKind,
    shift: bool,
    landscape: bool,
    hand: Hand,
    signed: bool,
) -> Layout {
    let rows = match page {
        LayoutKind::Alpha => alpha(field, shift),
        LayoutKind::Symbols => symbols(),
        LayoutKind::Numpad => vec![
            chars("123"),
            chars("456"),
            chars("789"),
            if signed {
                vec![ch('-'), kw("⌫", Action::Backspace, 10), ch('0'), kw("⏎", Action::Enter, 10)]
            } else {
                vec![kw("⌫", Action::Backspace, 10), ch('0'), kw("⏎", Action::Enter, 10)]
            },
        ],
        LayoutKind::Decimal => vec![
            chars("123"),
            chars("456"),
            chars("789"),
            vec![ch(','), ch('0'), ch('.')],
            if signed {
                vec![ch('-'), kw("⌫", Action::Backspace, 15), kw("⏎", Action::Enter, 15)]
            } else {
                vec![kw("⌫", Action::Backspace, 15), kw("⏎", Action::Enter, 15)]
            },
        ],
        LayoutKind::Phone => vec![
            chars("123"),
            chars("456"),
            chars("789"),
            chars("*0#"),
            vec![ch('+'), kw("⌫", Action::Backspace, 10), kw("⏎", Action::Enter, 10)],
        ],
        LayoutKind::DateTime => vec![
            chars("123"),
            chars("456"),
            chars("789"),
            vec![ch('/'), ch('0'), ch(':')],
            vec![ch('-'), kw("⌫", Action::Backspace, 10), kw("⏎", Action::Enter, 10)],
        ],
    };
    let (width_pct, align_right) = match hand {
        Hand::Off => (100, false),
        Hand::Left => (78, false),
        Hand::Right => (78, true),
    };
    Layout {
        kind: page,
        rows,
        key_height_dp: if landscape { 40 } else { 52 },
        width_pct,
        align_right,
    }
}

fn letters(s: &str, shift: bool) -> Vec<Key> {
    s.chars()
        .map(|c| ch(if shift { c.to_ascii_uppercase() } else { c }))
        .collect()
}

fn alpha(field: FieldKind, shift: bool) -> Vec<Vec<Key>> {
    let mut r3 = vec![kw("⇧", Action::Shift, 15)];
    r3.extend(letters("zxcvbnm", shift));
    r3.push(kw("⌫", Action::Backspace, 15));
    let bottom = match field {
        FieldKind::Email => vec![
            kw("?123", Action::ToSymbols, 15),
            ch('@'),
            kw("␣", Action::Space, 25),
            ch('.'),
            kw("⏎", Action::Enter, 15),
        ],
        FieldKind::Url => vec![
            kw("?123", Action::ToSymbols, 12),
            ch('/'),
            kw("␣", Action::Space, 30),
            ch('.'),
            kw(".com", Action::Text(".com".into()), 12),
            kw("⏎", Action::Enter, 12),
        ],
        _ => vec![
            kw("?123", Action::ToSymbols, 15),
            kw("☺", Action::Emoji, 10),
            ch(','),
            kw("␣", Action::Space, 35),
            ch('.'),
            kw("⏎", Action::Enter, 15),
        ],
    };
    vec![letters("qwertyuiop", shift), letters("asdfghjkl", shift), r3, bottom]
}

fn symbols() -> Vec<Vec<Key>> {
    vec![
        chars("1234567890"),
        chars("@#$_&-+()/"),
        {
            let mut r = chars("*\"':;!?");
            r.push(kw("⌫", Action::Backspace, 15));
            r
        },
        vec![
            kw("ABC", Action::ToAlpha, 15),
            ch(','),
            kw("␣", Action::Space, 35),
            ch('.'),
            kw("⏎", Action::Enter, 15),
        ],
    ]
}

#[cfg(test)]
mod tests {
    use super::*;

    fn all_chars(l: &Layout) -> String {
        l.rows
            .iter()
            .flatten()
            .filter_map(|k| if let Action::Char(c) = k.action { Some(c) } else { None })
            .collect()
    }

    #[test]
    fn numpad_has_digits_only() {
        let l = build(default_page(FieldKind::Number), FieldKind::Number, false, false, Hand::Off, false);
        assert_eq!(all_chars(&l), "1234567890");
    }

    #[test]
    fn decimal_has_separators() {
        let l = build(default_page(FieldKind::Decimal), FieldKind::Decimal, false, false, Hand::Off, false);
        let s = all_chars(&l);
        assert!(s.contains(',') && s.contains('.'));
    }

    #[test]
    fn phone_has_plus_star_hash() {
        let l = build(LayoutKind::Phone, FieldKind::Phone, false, false, Hand::Off, false);
        let s = all_chars(&l);
        assert!(s.contains('+') && s.contains('*') && s.contains('#'));
    }

    #[test]
    fn email_and_url_keys() {
        let e = build(LayoutKind::Alpha, FieldKind::Email, false, false, Hand::Off, false);
        assert!(all_chars(&e).contains('@'));
        let u = build(LayoutKind::Alpha, FieldKind::Url, false, false, Hand::Off, false);
        assert!(u.rows.iter().flatten().any(|k| k.label == ".com"));
        assert!(u.rows.iter().flatten().any(|k| k.action == Action::Space));
    }

    #[test]
    fn pin_uses_numpad_and_signed_has_minus() {
        assert_eq!(default_page(FieldKind::NumberPassword), LayoutKind::Numpad);
        let l = build(LayoutKind::Numpad, FieldKind::Number, false, false, Hand::Off, true);
        assert!(all_chars(&l).contains('-'));
        let d = build(LayoutKind::Decimal, FieldKind::Decimal, false, false, Hand::Off, true);
        assert!(all_chars(&d).contains('-'));
        let n = build(LayoutKind::Numpad, FieldKind::Number, false, false, Hand::Off, false);
        assert!(!all_chars(&n).contains('-'));
    }

    #[test]
    fn shift_uppercases() {
        let l = build(LayoutKind::Alpha, FieldKind::Text, true, false, Hand::Off, false);
        assert_eq!(l.rows[0][0].label, "Q");
    }

    #[test]
    fn one_hand_and_landscape() {
        let l = build(LayoutKind::Alpha, FieldKind::Text, false, true, Hand::Right, false);
        assert_eq!(l.width_pct, 78);
        assert!(l.align_right);
        assert_eq!(l.key_height_dp, 40);
    }

    #[test]
    fn wire_shape() {
        let l = build(LayoutKind::Alpha, FieldKind::Text, false, false, Hand::Off, false);
        let w = l.to_wire();
        assert_eq!(w.lines().count(), 1 + l.rows.len());
        assert!(w.starts_with("Alpha\t52\t100\t0"));
    }
}
