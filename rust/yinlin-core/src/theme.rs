//! Empat tema: Terang, Gelap, AMOLED, Yinlin. Tiga tema pertama warna rata;
//! Yinlin memakai latar ungu gelap bergambar benang boneka dan kilat di sisi Java.

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Theme {
    Light,
    Dark,
    Amoled,
    Yinlin,
}

/// Warna ARGB.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Palette {
    pub background: u32,
    pub key: u32,
    pub key_special: u32,
    pub text: u32,
    pub accent: u32,
}

impl Theme {
    pub fn from_index(i: i32) -> Theme {
        match i {
            1 => Theme::Dark,
            2 => Theme::Amoled,
            3 => Theme::Yinlin,
            _ => Theme::Light,
        }
    }

    /// Migrasi dari tema lama: pilih tema baru terdekat dari warna latar tema lama (ARGB).
    /// Latar hitam murni -> AMOLED; terang -> Terang; selain itu -> Gelap.
    pub fn from_legacy_background(argb: u32) -> Theme {
        let l = luminance(argb);
        if l < 0.005 {
            Theme::Amoled
        } else if l > 0.4 {
            Theme::Light
        } else {
            Theme::Dark
        }
    }

    pub fn index(self) -> i32 {
        match self {
            Theme::Light => 0,
            Theme::Dark => 1,
            Theme::Amoled => 2,
            Theme::Yinlin => 3,
        }
    }

    pub fn palette(self) -> Palette {
        match self {
            Theme::Light => Palette {
                background: 0xFFF2F3F5,
                key: 0xFFFFFFFF,
                key_special: 0xFFDADDE2,
                text: 0xFF1B1D21,
                accent: 0xFF1A56C8,
            },
            Theme::Dark => Palette {
                background: 0xFF1C1E22,
                key: 0xFF2B2E34,
                key_special: 0xFF3A3E46,
                text: 0xFFEDEEF0,
                accent: 0xFF5B9BFF,
            },
            Theme::Amoled => Palette {
                background: 0xFF000000,
                key: 0xFF121315,
                key_special: 0xFF1E2024,
                text: 0xFFF2F2F2,
                accent: 0xFF4C9AFF,
            },
            Theme::Yinlin => Palette {
                background: 0xFF120A1E,
                key: 0xFF241436,
                key_special: 0xFF35204D,
                text: 0xFFF1E7FF,
                accent: 0xFFE8C15A,
            },
        }
    }
}

impl Palette {
    /// "#AARRGGBB" x5 dipisah koma; langsung bisa dibaca Color.parseColor di Android.
    pub fn to_wire(&self) -> String {
        [self.background, self.key, self.key_special, self.text, self.accent]
            .iter()
            .map(|c| format!("#{:08X}", c))
            .collect::<Vec<_>>()
            .join(",")
    }
}

fn lin(c: u32) -> f64 {
    let v = c as f64 / 255.0;
    if v <= 0.03928 { v / 12.92 } else { ((v + 0.055) / 1.055).powf(2.4) }
}

pub fn luminance(argb: u32) -> f64 {
    0.2126 * lin((argb >> 16) & 0xFF) + 0.7152 * lin((argb >> 8) & 0xFF) + 0.0722 * lin(argb & 0xFF)
}

pub fn contrast(a: u32, b: u32) -> f64 {
    let (la, lb) = (luminance(a), luminance(b));
    let (hi, lo) = if la > lb { (la, lb) } else { (lb, la) };
    (hi + 0.05) / (lo + 0.05)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn text_is_readable_on_keys() {
        for t in [Theme::Light, Theme::Dark, Theme::Amoled, Theme::Yinlin] {
            let p = t.palette();
            assert!(contrast(p.text, p.key) >= 7.0, "{t:?} key");
            assert!(contrast(p.text, p.key_special) >= 4.5, "{t:?} special");
            assert!(contrast(p.text, p.background) >= 7.0, "{t:?} bg");
        }
    }

    #[test]
    fn wire_is_hex_not_decimal() {
        let w = Theme::Amoled.palette().to_wire();
        assert!(w.starts_with("#FF000000,"));
        assert_eq!(w.split(',').count(), 5);
    }

    #[test]
    fn accent_contrast_at_least_4_5() {
        for t in [Theme::Light, Theme::Dark, Theme::Amoled, Theme::Yinlin] {
            let p = t.palette();
            assert!(contrast(p.accent, p.background) >= 4.5, "{t:?} bg");
            assert!(contrast(p.accent, p.key) >= 4.5, "{t:?} key");
        }
    }

    #[test]
    fn legacy_migration_by_background() {
        assert_eq!(Theme::from_legacy_background(0xFF000000), Theme::Amoled);
        assert_eq!(Theme::from_legacy_background(0xFFFFFFFF), Theme::Light);
        assert_eq!(Theme::from_legacy_background(0xFFF2F3F5), Theme::Light);
        assert_eq!(Theme::from_legacy_background(0xFF1C1E22), Theme::Dark);
        assert_eq!(Theme::from_legacy_background(0xFF2A0F3C), Theme::Dark);
        for t in [Theme::Light, Theme::Dark, Theme::Amoled, Theme::Yinlin] {
            assert_eq!(Theme::from_index(t.index()), t);
        }
    }

    #[test]
    fn legacy_eight_backgrounds() {
        // Warna latar dari Prefs.java versi lama, urut indeks 0-7.
        let cases = [
            (0xFF1A1030, Theme::Dark),   // Yinlin
            (0xFFD5DBE2, Theme::Light),  // Terang
            (0xFF1A2027, Theme::Dark),   // Gelap
            (0xFF0D3846, Theme::Dark),   // Laut
            (0xFF1F2E24, Theme::Dark),   // Hutan
            (0xFF000000, Theme::Amoled), // Amoled
            (0xFFF3D9E1, Theme::Light),  // Sakura
            (0xFFE6DCC8, Theme::Light),  // Pasir
        ];
        for (bg, want) in cases {
            assert_eq!(Theme::from_legacy_background(bg), want, "{bg:08X}");
        }
    }

    #[test]
    fn amoled_is_true_black() {
        assert_eq!(Theme::Amoled.palette().background, 0xFF000000);
    }

    #[test]
    fn neutral_accent_is_blue() {
        for t in [Theme::Light, Theme::Dark, Theme::Amoled] {
            let a = t.palette().accent;
            let (r, g, b) = ((a >> 16) & 0xFF, (a >> 8) & 0xFF, a & 0xFF);
            assert!(b > r && b > g && r < g + 60, "{t:?} harus biru, bukan ungu");
        }
    }

    #[test]
    fn yinlin_is_violet_with_gold() {
        let p = Theme::Yinlin.palette();
        let (r, g, b) = ((p.background >> 16) & 0xFF, (p.background >> 8) & 0xFF, p.background & 0xFF);
        assert!(b > r && r > g, "latar Yinlin harus ungu gelap");
        let (r, g, b) = ((p.accent >> 16) & 0xFF, (p.accent >> 8) & 0xFF, p.accent & 0xFF);
        assert!(r > b && g > b, "aksen Yinlin harus emas");
        assert_eq!(Theme::from_index(3), Theme::Yinlin);
        assert_eq!(Theme::Yinlin.index(), 3);
    }
}
