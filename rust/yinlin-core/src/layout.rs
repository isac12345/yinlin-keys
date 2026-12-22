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
    /// Dari panel emoji ke pencarian emoji.
    EmojiSearch,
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
            Action::EmojiSearch => "esearch".into(),
        }
    }
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Key {
    pub label: String,
    pub action: Action,
    pub weight: u8,
    /// Pilihan long-press (popup); yang pertama dipakai bila popup hanya dibuka lalu dilepas.
    pub alts: Vec<String>,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum LayoutKind {
    Alpha,
    Symbols,
    /// Panel emoji: hanya baris bawah; grid emoji digambar oleh view di atasnya.
    Emoji,
    Numpad,
    Decimal,
    Phone,
    DateTime,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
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
const ALT_SEP: char = '\u{1d}';

/// Label tombol khusus (ditulis dengan escape agar sumber tetap ASCII).
const L_SHIFT: &str = "\u{21e7}";
const L_BKSP: &str = "\u{232b}";
const L_ENTER: &str = "\u{23ce}";
const L_SPACE: &str = "\u{2423}";
const L_EMOJI: &str = "\u{263a}";

/// Pilihan long-press untuk tombol titik di kolom URL/email.
const DOMAIN_ALTS: [&str; 5] = [".com", ".co.id", ".id", ".net", ".org"];

impl Layout {
    /// User settings on top of the base layout: an optional number row and three key heights.
    pub fn apply_options(&mut self, number_row: bool, key_size: u8) {
        if number_row && matches!(self.kind, LayoutKind::Alpha) {
            self.rows.insert(0, chars("1234567890"));
        }
        self.key_height_dp = match key_size {
            0 => self.key_height_dp - 6,
            2 => self.key_height_dp + 6,
            _ => self.key_height_dp,
        };
    }

    /// Format kabel untuk Java: baris pertama header (kind, tinggi, lebar, rata-kanan),
    /// lalu satu baris per row; tiap tombol "label\x1faksi\x1fbobot[\x1falt1\x1dalt2...]", dipisah \x1e.
    pub fn to_wire(&self) -> String {
        let mut s = format!(
            "{:?}\t{}\t{}\t{}\n",
            self.kind, self.key_height_dp, self.width_pct, self.align_right as u8
        );
        for row in &self.rows {
            let line: Vec<String> = row
                .iter()
                .map(|k| {
                    let mut t = format!("{}{FIELD_SEP}{}{FIELD_SEP}{}", k.label, k.action.code(), k.weight);
                    if !k.alts.is_empty() {
                        t.push(FIELD_SEP);
                        t.push_str(&k.alts.join(&ALT_SEP.to_string()));
                    }
                    t
                })
                .collect();
            s.push_str(&line.join(&KEY_SEP.to_string()));
            s.push('\n');
        }
        s
    }
}

fn ch(c: char) -> Key {
    Key { label: c.to_string(), action: Action::Char(c), weight: 10, alts: Vec::new() }
}
fn kw(label: &str, action: Action, weight: u8) -> Key {
    Key { label: label.into(), action, weight, alts: Vec::new() }
}
fn chars(s: &str) -> Vec<Key> {
    s.chars().map(ch).collect()
}
/// Tombol karakter dengan pilihan long-press.
fn cha(c: char, alts: &[&str]) -> Key {
    Key { alts: alts.iter().map(|a| a.to_string()).collect(), ..ch(c) }
}

/// Baris bawah dengan spasi tepat 50% lebar: bobot spasi = jumlah bobot semua tombol lain.
fn with_space(mut keys: Vec<Key>, space_at: usize) -> Vec<Key> {
    let others: u32 = keys.iter().map(|k| u32::from(k.weight)).sum();
    keys.insert(space_at, kw(L_SPACE, Action::Space, others.min(255) as u8));
    keys
}

/// Pasangkan satu karakter long-press ke tiap tombol huruf, berurutan.
fn letters_alts(s: &str, shift: bool, alts: &str) -> Vec<Key> {
    s.chars()
        .zip(alts.chars())
        .map(|(c, a)| cha(if shift { c.to_ascii_uppercase() } else { c }, &[&a.to_string()]))
        .collect()
}

/// Tabel long-press halaman simbol: (karakter, pilihan).
const SYMBOL_ALTS: [(char, &[&str]); 14] = [
    ('0', &["\u{b0}"]),
    ('#', &["%"]),
    ('$', &["Rp", "\u{20ac}", "\u{a3}", "\u{a5}"]),
    ('_', &["~", "^"]),
    ('&', &["\u{a7}"]),
    ('-', &["\u{2013}", "\u{2014}", "\u{2022}"]),
    ('+', &["=", "\u{b1}"]),
    ('(', &["[", "{", "<"]),
    (')', &["]", "}", ">"]),
    ('/', &["\\", "|"]),
    ('*', &["\u{2022}"]),
    ('"', &["\u{201c}", "\u{201d}", "\u{ab}", "\u{bb}"]),
    ('\'', &["\u{2018}", "\u{2019}", "`"]),
    ('!', &["\u{a1}"]),
];

fn with_symbol_alts(mut keys: Vec<Key>) -> Vec<Key> {
    for k in keys.iter_mut() {
        if let Action::Char(c) = k.action {
            if let Some((_, alts)) = SYMBOL_ALTS.iter().find(|(x, _)| *x == c) {
                k.alts = alts.iter().map(|a| a.to_string()).collect();
            } else if c == '?' {
                k.alts = vec!["\u{bf}".to_string()];
            }
        }
    }
    keys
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
    let bksp = |w: u8| kw(L_BKSP, Action::Backspace, w);
    let enter = |w: u8| kw(L_ENTER, Action::Enter, w);
    let rows = match page {
        LayoutKind::Alpha => alpha(field, shift),
        LayoutKind::Symbols => symbols(),
        LayoutKind::Emoji => emoji_panel(),
        LayoutKind::Numpad => vec![
            chars("123"),
            chars("456"),
            chars("789"),
            if signed {
                vec![ch('-'), bksp(10), ch('0'), enter(10)]
            } else {
                vec![bksp(10), ch('0'), enter(10)]
            },
        ],
        LayoutKind::Decimal => vec![
            chars("123"),
            chars("456"),
            chars("789"),
            vec![ch(','), ch('0'), ch('.')],
            if signed { vec![ch('-'), bksp(15), enter(15)] } else { vec![bksp(15), enter(15)] },
        ],
        LayoutKind::Phone => vec![
            chars("123"),
            chars("456"),
            chars("789"),
            chars("*0#"),
            vec![ch('+'), bksp(10), enter(10)],
        ],
        LayoutKind::DateTime => vec![
            chars("123"),
            chars("456"),
            chars("789"),
            vec![ch('/'), ch('0'), ch(':')],
            vec![ch('-'), bksp(10), enter(10)],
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

/// Jumlah bobot tiap baris huruf (10 tombol x 10). Baris bawah memakai total yang sama.
pub const ROW_WEIGHT: u32 = 100;

fn alpha(field: FieldKind, shift: bool) -> Vec<Vec<Key>> {
    let mut r3 = vec![kw(L_SHIFT, Action::Shift, 15)];
    r3.extend(letters("zxcvbnm", shift));
    r3.push(kw(L_BKSP, Action::Backspace, 15));
    // Bobot tombol selain spasi berjumlah 50; spasi diberi bobot yang sama, jadi tepat 50% lebar.
    let bottom = match field {
        FieldKind::Email => with_space(
            vec![
                kw("?123", Action::ToSymbols, 12),
                Key { weight: 12, ..cha('@', &["_", "-"]) },
                Key { weight: 12, ..cha('.', &DOMAIN_ALTS) },
                kw(L_ENTER, Action::Enter, 14),
            ],
            2,
        ),
        FieldKind::Url => with_space(
            vec![
                kw("?123", Action::ToSymbols, 14),
                Key { weight: 10, ..cha('/', &[":", "?", "&", "=", "#"]) },
                Key { weight: 12, ..cha('.', &DOMAIN_ALTS) },
                kw(L_ENTER, Action::Enter, 14),
            ],
            2,
        ),
        _ => with_space(
            vec![
                kw("?123", Action::ToSymbols, 12),
                kw(L_EMOJI, Action::Emoji, 8),
                Key { weight: 8, ..cha(',', &["!"]) },
                Key { weight: 8, ..cha('.', &["?"]) },
                kw(L_ENTER, Action::Enter, 14),
            ],
            3,
        ),
    };
    let r1 = letters_alts("qwertyuiop", shift, "1234567890");
    vec![r1, letters("asdfghjkl", shift), r3, bottom]
}

/// Panel emoji: baris bawah saja (ABC, Cari, spasi 50%, hapus). Grid emoji ada di view.
fn emoji_panel() -> Vec<Vec<Key>> {
    vec![with_space(
        vec![kw("ABC", Action::ToAlpha, 14), kw("Search", Action::EmojiSearch, 16), kw(L_BKSP, Action::Backspace, 20)],
        2,
    )]
}

fn symbols() -> Vec<Vec<Key>> {
    let mut r3 = with_symbol_alts(chars("*\"':;!?="));
    for k in r3.iter_mut() {
        k.weight = 10;
    }
    r3.push(kw(L_BKSP, Action::Backspace, 20));
    let mut dot = cha('.', &DOMAIN_ALTS);
    dot.alts.push("\u{2026}".to_string());
    dot.weight = 12;
    let mut comma = ch(',');
    comma.weight = 10;
    vec![
        with_symbol_alts(chars("1234567890")),
        with_symbol_alts(chars("@#$_&-+()/")),
        r3,
        with_space(
            vec![kw("ABC", Action::ToAlpha, 14), comma, dot, kw(L_ENTER, Action::Enter, 14)],
            2,
        ),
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
        assert!(u.rows.iter().flatten().any(|k| k.action == Action::Space));
        assert!(all_chars(&u).contains('/'));
    }

    const TEXT_KINDS: [FieldKind; 6] = [
        FieldKind::Text,
        FieldKind::Multiline,
        FieldKind::Search,
        FieldKind::Email,
        FieldKind::Url,
        FieldKind::None,
    ];

    fn space_of(row: &[Key]) -> Option<&Key> {
        row.iter().find(|k| k.action == Action::Space)
    }

    #[test]
    fn space_is_half_of_bottom_row_in_every_text_layout() {
        for kind in TEXT_KINDS {
            for page in [LayoutKind::Alpha, LayoutKind::Symbols] {
                for shift in [false, true] {
                    let l = build(page, kind, shift, false, Hand::Off, false);
                    let bottom = l.rows.last().unwrap();
                    let space = space_of(bottom).unwrap_or_else(|| panic!("tanpa spasi: {kind:?} {page:?}"));
                    let total: u32 = bottom.iter().map(|k| u32::from(k.weight)).sum();
                    assert_eq!(total, ROW_WEIGHT, "{kind:?} {page:?}");
                    assert_eq!(u32::from(space.weight) * 2, total, "{kind:?} {page:?}");
                    // Tepat satu spasi di seluruh layout.
                    assert_eq!(l.rows.iter().flatten().filter(|k| k.action == Action::Space).count(), 1);
                }
            }
        }
    }

    #[test]
    fn symbols_page_of_url_field_has_space_and_way_back() {
        let l = build(LayoutKind::Symbols, FieldKind::Url, false, false, Hand::Off, false);
        let bottom = l.rows.last().unwrap();
        assert!(space_of(bottom).is_some());
        assert!(bottom.iter().any(|k| k.action == Action::ToAlpha));
        assert!(bottom.iter().any(|k| k.action == Action::Enter));
    }

    #[test]
    fn no_key_is_labelled_dot_com_and_dot_long_press_has_it() {
        for kind in TEXT_KINDS {
            for page in [LayoutKind::Alpha, LayoutKind::Symbols] {
                let l = build(page, kind, false, false, Hand::Off, false);
                assert!(l.rows.iter().flatten().all(|k| k.label != ".com"));
            }
        }
        for (kind, page) in [
            (FieldKind::Url, LayoutKind::Alpha),
            (FieldKind::Email, LayoutKind::Alpha),
            (FieldKind::Url, LayoutKind::Symbols),
            (FieldKind::Text, LayoutKind::Symbols),
        ] {
            let l = build(page, kind, false, false, Hand::Off, false);
            let dot = l.rows.iter().flatten().find(|k| k.action == Action::Char('.')).unwrap();
            assert_eq!(dot.alts.first().map(String::as_str), Some(".com"), "{kind:?} {page:?}");
            assert!(dot.alts.iter().any(|a| a == ".co.id"));
        }
    }

    #[test]
    fn symbol_page_has_long_press_symbols() {
        let l = build(LayoutKind::Symbols, FieldKind::Text, false, false, Hand::Off, false);
        let alts = |c: char| {
            l.rows
                .iter()
                .flatten()
                .find(|k| k.action == Action::Char(c))
                .map(|k| k.alts.clone())
                .unwrap_or_default()
        };
        assert!(alts('$').contains(&"Rp".to_string()));
        assert!(alts('-').contains(&"\u{2013}".to_string()));
        assert!(alts('(').contains(&"[".to_string()));
        assert!(alts('?').contains(&"\u{bf}".to_string()));
        assert!(alts('0').contains(&"\u{b0}".to_string()));
        // Tiap tombol: pilihan tidak kosong, tidak ganda, tidak sama dengan tombolnya.
        for k in l.rows.iter().flatten() {
            let mut seen = std::collections::HashSet::new();
            for a in &k.alts {
                assert!(!a.is_empty() && seen.insert(a.clone()), "{:?}", k.label);
                assert_ne!(a, &k.label);
            }
        }
    }

    #[test]
    fn top_row_letters_long_press_digits() {
        let l = build(LayoutKind::Alpha, FieldKind::Text, true, false, Hand::Off, false);
        assert_eq!(l.rows[0][0].label, "Q");
        assert_eq!(l.rows[0][0].alts, vec!["1".to_string()]);
        assert_eq!(l.rows[0][9].alts, vec!["0".to_string()]);
    }

    #[test]
    fn alts_travel_in_wire_as_fourth_field() {
        let l = build(LayoutKind::Alpha, FieldKind::Url, false, false, Hand::Off, false);
        let w = l.to_wire();
        let bottom = w.lines().last().unwrap();
        let dot = bottom.split(KEY_SEP).find(|t| t.starts_with(".\u{1f}c:.")).unwrap();
        let f: Vec<&str> = dot.split(FIELD_SEP).collect();
        assert_eq!(f.len(), 4);
        assert!(f[3].split(ALT_SEP).any(|a| a == ".com"));
        // Tombol tanpa pilihan tetap tiga kolom.
        let sp = bottom.split(KEY_SEP).find(|t| t.contains("space")).unwrap();
        assert_eq!(sp.split(FIELD_SEP).count(), 3);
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
