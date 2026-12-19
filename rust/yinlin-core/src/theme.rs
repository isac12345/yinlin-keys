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

/// Opasitas lapisan sentuhan pada tombol yang ditekan (warna teks di atas warna tombol).
pub const PRESS_ALPHA: u32 = 0x33;
/// Opasitas teks sekunder (petunjuk long-press, label spasi, placeholder).
pub const HINT_ALPHA: u32 = 0xD8;
/// Opasitas tombol di atas wallpaper Yinlin (wallpaper tetap terlihat di sela tombol).
pub const WALL_KEY_ALPHA: u32 = 0xB0;
/// Lapisan gelap di atas gambar Yinlin (harus sama dengan Java: 0x780A0512).
pub const WALL_OVERLAY: u32 = 0x0A0512;
pub const WALL_OVERLAY_ALPHA: u32 = 0x78;
/// Scrim tambahan di atas strip (saran/teks mode privat) pada tema Yinlin, warna sama dengan `WALL_OVERLAY`.
/// Teks strip tidak punya latar tombol, jadi kontrasnya dijamin lewat scrim ini.
pub const STRIP_SCRIM_ALPHA: u32 = 0xB0;

/// Campur `top` di atas `bottom` dengan opasitas `alpha` (0..255); hasil opak.
pub fn blend(top: u32, bottom: u32, alpha: u32) -> u32 {
    let mix = |sh: u32| {
        let t = (top >> sh) & 0xFF;
        let b = (bottom >> sh) & 0xFF;
        (t * alpha + b * (255 - alpha) + 127) / 255
    };
    0xFF00_0000 | (mix(16) << 16) | (mix(8) << 8) | mix(0)
}

/// Hitam atau putih, mana yang lebih kontras terhadap `bg` (sama dengan `onColor` di Java).
pub fn on_color(bg: u32) -> u32 {
    if contrast(0xFFFF_FFFF, bg) >= contrast(0xFF00_0000, bg) { 0xFFFF_FFFF } else { 0xFF00_0000 }
}

/// Piksel gambar Yinlin paling terang yang mungkin berada di belakang tombol: putih murni setelah lapisan gelap.
pub fn worst_wallpaper() -> u32 {
    blend(0xFF00_0000 | WALL_OVERLAY, 0xFFFF_FFFF, WALL_OVERLAY_ALPHA)
}

/// Latar paling terang yang mungkin berada di belakang teks strip pada tema Yinlin.
pub fn worst_strip_background() -> u32 {
    blend(0xFF00_0000 | WALL_OVERLAY, worst_wallpaper(), STRIP_SCRIM_ALPHA)
}

/// Warna turunan untuk state tombol; dihitung di sini agar kontrasnya teruji untuk tiap tema.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Derived {
    pub key_pressed: u32,
    pub special_pressed: u32,
    pub on_accent: u32,
    pub accent_pressed: u32,
    pub hint: u32,
}

impl Palette {
    pub fn derived(&self) -> Derived {
        let on_accent = on_color(self.accent);
        // Tombol aksen ditekan bergeser menjauhi warna labelnya (gelap bila label putih, terang bila label hitam),
        // sehingga kontras label justru naik, tidak turun.
        let away = if on_accent == 0xFFFF_FFFF { 0xFF00_0000 } else { 0xFFFF_FFFF };
        Derived {
            key_pressed: blend(self.text, self.key, PRESS_ALPHA),
            special_pressed: blend(self.text, self.key_special, PRESS_ALPHA),
            on_accent,
            accent_pressed: blend(away, self.accent, PRESS_ALPHA),
            hint: blend(self.text, self.key, HINT_ALPHA),
        }
    }
}

impl Derived {
    pub fn to_wire(&self) -> String {
        [self.key_pressed, self.special_pressed, self.on_accent, self.accent_pressed, self.hint]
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

    const ALL: [Theme; 4] = [Theme::Light, Theme::Dark, Theme::Amoled, Theme::Yinlin];

    #[test]
    fn blend_and_on_color_basics() {
        assert_eq!(blend(0xFF000000, 0xFFFFFFFF, 0), 0xFFFFFFFF);
        assert_eq!(blend(0xFF000000, 0xFFFFFFFF, 255), 0xFF000000);
        assert_eq!(blend(0xFFFF0000, 0xFF0000FF, 128) >> 24, 0xFF);
        assert_eq!(on_color(0xFF000000), 0xFFFFFFFF);
        assert_eq!(on_color(0xFFFFFFFF), 0xFF000000);
    }

    #[test]
    fn pressed_states_keep_text_readable() {
        for t in ALL {
            let p = t.palette();
            let d = p.derived();
            assert!(contrast(p.text, d.key_pressed) >= 4.5, "{t:?} key ditekan {:.2}", contrast(p.text, d.key_pressed));
            assert!(contrast(p.text, d.special_pressed) >= 4.5, "{t:?} tombol khusus ditekan");
        }
    }

    #[test]
    fn accent_states_keep_label_readable() {
        for t in ALL {
            let p = t.palette();
            let d = p.derived();
            assert!(contrast(d.on_accent, p.accent) >= 4.5, "{t:?} aksen {:.2}", contrast(d.on_accent, p.accent));
            assert!(contrast(d.on_accent, d.accent_pressed) >= 4.5, "{t:?} aksen ditekan");
            // Garis aksen pada tombol Shift (tombol khusus) dan tombol biasa: komponen non-teks, minimal 3:1.
            assert!(contrast(p.accent, p.key_special) >= 3.0, "{t:?} garis di tombol khusus");
            assert!(contrast(p.accent, p.key) >= 3.0, "{t:?} garis di tombol");
        }
    }

    #[test]
    fn secondary_text_readable_on_every_surface() {
        for t in ALL {
            let p = t.palette();
            let d = p.derived();
            for (name, surface) in [("tombol", p.key), ("tombol khusus", p.key_special), ("latar", p.background)] {
                assert!(contrast(d.hint, surface) >= 4.5, "{t:?} petunjuk di {name}: {:.2}", contrast(d.hint, surface));
            }
            assert!(contrast(d.hint, d.key_pressed) >= 4.5, "{t:?} petunjuk di tombol ditekan");
        }
    }

    #[test]
    fn yinlin_keys_readable_over_brightest_possible_wallpaper() {
        let p = Theme::Yinlin.palette();
        let d = p.derived();
        let wall = worst_wallpaper();
        let key = blend(p.key, wall, WALL_KEY_ALPHA);
        let special = blend(p.key_special, wall, WALL_KEY_ALPHA);
        assert!(contrast(p.text, key) >= 7.0, "key di atas wallpaper {:.2}", contrast(p.text, key));
        assert!(contrast(p.text, special) >= 4.5, "tombol khusus di atas wallpaper {:.2}", contrast(p.text, special));
        assert!(contrast(p.text, blend(p.text, key, PRESS_ALPHA)) >= 4.5, "ditekan di atas wallpaper");
        assert!(contrast(d.hint, key) >= 4.5, "petunjuk di atas wallpaper {:.2}", contrast(d.hint, key));
        assert!(contrast(d.hint, special) >= 4.5, "petunjuk khusus di atas wallpaper {:.2}", contrast(d.hint, special));
        // Teks strip/mode privat tidak punya latar tombol: dijamin oleh scrim strip.
        let strip = worst_strip_background();
        assert!(contrast(p.text, strip) >= 7.0, "teks strip {:.2}", contrast(p.text, strip));
        assert!(contrast(d.hint, strip) >= 4.5, "petunjuk strip {:.2}", contrast(d.hint, strip));
        assert!(contrast(p.accent, strip) >= 4.5, "aksen di strip {:.2}", contrast(p.accent, strip));
    }

    #[test]
    fn derived_wire_has_five_hex_colors() {
        for t in ALL {
            let w = t.palette().derived().to_wire();
            assert_eq!(w.split(',').count(), 5);
            assert!(w.split(',').all(|c| c.len() == 9 && c.starts_with("#FF")));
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
