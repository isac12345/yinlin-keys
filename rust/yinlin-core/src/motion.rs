//! Kurva dan state animasi keyboard. Java hanya menggambar dari angka yang dihasilkan di sini.
//!
//! Semua waktu dalam milidetik (uptime Android), jadi modul ini deterministik dan bisa dites.
//! Hanya empat besaran yang dianimasikan: transform (skala/geser), alpha, radius, dan campuran warna;
//! tanpa blur dan tanpa partikel.
//!
//! Satu panggilan `frame()` mengisi satu array float (`FRAME_LEN`) yang dipakai ulang oleh Java,
//! jadi menggambar satu frame tidak membuat objek.

/// Jumlah slot sentuhan (id pointer 0..SLOTS-1).
pub const SLOTS: usize = 8;
/// Jumlah float global di awal array frame.
pub const GLOBAL: usize = 8;
/// Jumlah float per slot sentuhan.
pub const PER_SLOT: usize = 6;
pub const FRAME_LEN: usize = GLOBAL + SLOTS * PER_SLOT;

// Indeks bidang global.
pub const G_ACTIVE: usize = 0; // 1.0 bila masih ada animasi berjalan (Java harus meminta frame berikutnya)
pub const G_POPUP_SCALE: usize = 1;
pub const G_POPUP_ALPHA: usize = 2;
pub const G_SUGGEST_ALPHA: usize = 3;
pub const G_EMOJI: usize = 4; // 0 = tersembunyi, 1 = panel penuh
pub const G_THEME: usize = 5; // 0 = tema lama, 1 = tema baru
pub const G_FLING_DY: usize = 6; // geser piksel sejak frame lalu (positif = isi naik)
pub const G_FLING_LIVE: usize = 7;

// Indeks bidang per slot (offset dari GLOBAL + slot * PER_SLOT).
pub const S_SCALE: usize = 0;
pub const S_RIPPLE_R: usize = 1; // 0..1 dari radius maksimum
pub const S_RIPPLE_A: usize = 2;
pub const S_BOLT_A: usize = 3;
pub const S_BOLT_ANGLE: usize = 4; // radian
pub const S_LIVE: usize = 5; // 1.0 bila slot masih tampil

pub const PRESS_IN_MS: u64 = 90;
pub const PRESS_OUT_MS: u64 = 140;
pub const PRESS_SCALE: f32 = 0.94;
pub const RIPPLE_MS: u64 = 260;
pub const BOLT_MS: u64 = 180;
pub const POPUP_MS: u64 = 90;
pub const POPUP_FROM: f32 = 0.85;
pub const SUGGEST_MS: u64 = 120;
pub const SUGGEST_FROM: f32 = 0.35;
pub const EMOJI_IN_MS: u64 = 180;
pub const THEME_MS: u64 = 220;
/// Konstanta waktu peluruhan fling (ms): kecepatan turun ke 1/e tiap segini.
pub const FLING_TAU_MS: f32 = 325.0;
const FLING_STOP_PX_S: f32 = 24.0;

pub fn ease_out_cubic(t: f32) -> f32 {
    let t = t.clamp(0.0, 1.0);
    let u = 1.0 - t;
    1.0 - u * u * u
}

pub fn ease_in_out(t: f32) -> f32 {
    let t = t.clamp(0.0, 1.0);
    t * t * (3.0 - 2.0 * t)
}

fn lerp(a: f32, b: f32, t: f32) -> f32 {
    a + (b - a) * t
}

fn progress(now: u64, start: u64, dur: u64) -> f32 {
    if dur == 0 {
        return 1.0;
    }
    (now.saturating_sub(start) as f32 / dur as f32).clamp(0.0, 1.0)
}

#[derive(Clone, Copy, Default)]
struct Slot {
    used: bool,
    held: bool,
    down_at: u64,
    up_at: u64,
    scale_at_up: f32,
    angle: f32,
}

pub struct Motion {
    enabled: bool,
    slots: [Slot; SLOTS],
    popup_open: bool,
    popup_at: u64,
    suggest_at: Option<u64>,
    emoji_open: bool,
    emoji_at: u64,
    theme_at: Option<u64>,
    fling_v: f32,
    fling_last: u64,
    rng: u32,
}

impl Default for Motion {
    fn default() -> Self {
        Self::new()
    }
}

impl Motion {
    pub fn new() -> Self {
        Motion {
            enabled: true,
            slots: [Slot::default(); SLOTS],
            popup_open: false,
            popup_at: 0,
            suggest_at: None,
            emoji_open: false,
            emoji_at: 0,
            theme_at: None,
            fling_v: 0.0,
            fling_last: 0,
            rng: 0x2545_F491,
        }
    }

    /// Animasi sistem mati: semua besaran langsung ke nilai akhir.
    pub fn set_enabled(&mut self, on: bool) {
        self.enabled = on;
        if !on {
            self.slots = [Slot::default(); SLOTS];
            self.suggest_at = None;
            self.theme_at = None;
            self.fling_v = 0.0;
        }
    }

    pub fn enabled(&self) -> bool {
        self.enabled
    }

    fn next_angle(&mut self) -> f32 {
        // xorshift32: sudut kilat berbeda tiap sentuhan, tetap deterministik.
        let mut x = self.rng;
        x ^= x << 13;
        x ^= x >> 17;
        x ^= x << 5;
        self.rng = x;
        (x % 6283) as f32 / 1000.0
    }

    pub fn press(&mut self, slot: usize, now: u64) {
        if slot >= SLOTS || !self.enabled {
            return;
        }
        let angle = self.next_angle();
        self.slots[slot] = Slot { used: true, held: true, down_at: now, up_at: 0, scale_at_up: 1.0, angle };
    }

    pub fn release(&mut self, slot: usize, now: u64) {
        if slot >= SLOTS || !self.enabled || !self.slots[slot].used || !self.slots[slot].held {
            return;
        }
        let s = self.scale(slot, now);
        let sl = &mut self.slots[slot];
        sl.held = false;
        sl.up_at = now;
        sl.scale_at_up = s;
    }

    pub fn popup(&mut self, open: bool, now: u64) {
        self.popup_open = open;
        self.popup_at = now;
    }

    /// Daftar saran berganti: bar saran memudar masuk.
    pub fn suggestions_changed(&mut self, now: u64) {
        if self.enabled {
            self.suggest_at = Some(now);
        }
    }

    pub fn emoji_panel(&mut self, open: bool, now: u64) {
        self.emoji_open = open;
        self.emoji_at = now;
    }

    pub fn theme_changed(&mut self, now: u64) {
        if self.enabled {
            self.theme_at = Some(now);
        }
    }

    /// Mulai fling dengan kecepatan awal (px/detik, positif = isi naik).
    pub fn fling_start(&mut self, velocity: f32, now: u64) {
        if !self.enabled || velocity.abs() < FLING_STOP_PX_S * 4.0 {
            self.fling_v = 0.0;
            return;
        }
        self.fling_v = velocity.clamp(-12000.0, 12000.0);
        self.fling_last = now;
    }

    pub fn fling_stop(&mut self) {
        self.fling_v = 0.0;
    }

    fn scale(&self, slot: usize, now: u64) -> f32 {
        let s = &self.slots[slot];
        if !self.enabled || !s.used {
            return 1.0;
        }
        if s.held {
            lerp(1.0, PRESS_SCALE, ease_out_cubic(progress(now, s.down_at, PRESS_IN_MS)))
        } else {
            lerp(s.scale_at_up, 1.0, ease_out_cubic(progress(now, s.up_at, PRESS_OUT_MS)))
        }
    }

    /// Isi `out` (panjang >= `FRAME_LEN`) untuk waktu `now`. True bila masih ada yang bergerak.
    pub fn frame(&mut self, now: u64, out: &mut [f32]) -> bool {
        if out.len() < FRAME_LEN {
            return false;
        }
        let mut active = false;
        for i in 0..SLOTS {
            let b = GLOBAL + i * PER_SLOT;
            let s = self.slots[i];
            let mut o = [1.0, 0.0, 0.0, 0.0, s.angle, 0.0];
            if self.enabled && s.used {
                let ripple_t = progress(now, s.down_at, RIPPLE_MS);
                let bolt_t = progress(now, s.down_at, BOLT_MS);
                let visible = ripple_t < 1.0 || bolt_t < 1.0;
                let scale_done = if s.held {
                    now.saturating_sub(s.down_at) >= PRESS_IN_MS
                } else {
                    now.saturating_sub(s.up_at) >= PRESS_OUT_MS
                };
                if !s.held && scale_done && !visible {
                    self.slots[i].used = false; // selesai: slot kembali kosong
                } else {
                    o = [
                        self.scale(i, now),
                        ease_out_cubic(ripple_t),
                        (1.0 - ripple_t) * (1.0 - ripple_t) * 0.9,
                        (1.0 - bolt_t) * (1.0 - bolt_t),
                        s.angle,
                        1.0,
                    ];
                    // Tombol yang masih ditahan tidak butuh frame baru setelah efek masuknya selesai.
                    active |= !s.held || !scale_done || visible;
                }
            }
            out[b..b + PER_SLOT].copy_from_slice(&o);
        }

        let (mut ps, mut pa) = (POPUP_FROM, 0.0);
        if self.popup_open {
            let e = if self.enabled { ease_out_cubic(progress(now, self.popup_at, POPUP_MS)) } else { 1.0 };
            ps = lerp(POPUP_FROM, 1.0, e);
            pa = e;
            active |= e < 1.0;
        }
        out[G_POPUP_SCALE] = ps;
        out[G_POPUP_ALPHA] = pa;

        let mut sa = 1.0;
        if let Some(t0) = self.suggest_at {
            let t = progress(now, t0, SUGGEST_MS);
            sa = lerp(SUGGEST_FROM, 1.0, ease_out_cubic(t));
            if t >= 1.0 {
                self.suggest_at = None;
            } else {
                active = true;
            }
        }
        out[G_SUGGEST_ALPHA] = sa;

        let ep = if !self.emoji_open {
            0.0
        } else if !self.enabled {
            1.0
        } else {
            ease_out_cubic(progress(now, self.emoji_at, EMOJI_IN_MS))
        };
        active |= self.emoji_open && ep < 1.0;
        out[G_EMOJI] = ep;

        let mut tp = 1.0;
        if let Some(t0) = self.theme_at {
            let t = progress(now, t0, THEME_MS);
            tp = ease_in_out(t);
            if t >= 1.0 {
                self.theme_at = None;
            } else {
                active = true;
            }
        }
        out[G_THEME] = tp;

        let mut dy = 0.0;
        if self.fling_v != 0.0 {
            let dt_ms = now.saturating_sub(self.fling_last).min(64) as f32;
            self.fling_last = now;
            dy = self.fling_v * dt_ms / 1000.0;
            self.fling_v *= (-dt_ms / FLING_TAU_MS).exp();
            if self.fling_v.abs() < FLING_STOP_PX_S {
                self.fling_v = 0.0;
            }
        }
        out[G_FLING_DY] = dy;
        out[G_FLING_LIVE] = if self.fling_v != 0.0 { 1.0 } else { 0.0 };
        active |= self.fling_v != 0.0;

        out[G_ACTIVE] = if active { 1.0 } else { 0.0 };
        active
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn frame(m: &mut Motion, now: u64) -> [f32; FRAME_LEN] {
        let mut o = [0.0; FRAME_LEN];
        m.frame(now, &mut o);
        o
    }

    fn slot(o: &[f32; FRAME_LEN], i: usize, field: usize) -> f32 {
        o[GLOBAL + i * PER_SLOT + field]
    }

    fn near(a: f32, b: f32) -> bool {
        (a - b).abs() < 1e-4
    }

    #[test]
    fn curves_are_bounded_and_monotonic() {
        assert!(near(ease_out_cubic(0.0), 0.0) && near(ease_out_cubic(1.0), 1.0));
        assert!(near(ease_in_out(0.0), 0.0) && near(ease_in_out(1.0), 1.0));
        let mut prev = (0.0, 0.0);
        for i in 0..=100 {
            let t = i as f32 / 100.0;
            let (a, b) = (ease_out_cubic(t), ease_in_out(t));
            assert!(a >= prev.0 && b >= prev.1 && (0.0..=1.0).contains(&a) && (0.0..=1.0).contains(&b));
            prev = (a, b);
        }
        assert_eq!(ease_out_cubic(-5.0), 0.0);
        assert_eq!(ease_out_cubic(9.0), 1.0);
    }

    #[test]
    fn press_scales_to_094_in_90ms_and_returns_in_140ms() {
        let mut m = Motion::new();
        assert!(near(slot(&frame(&mut m, 0), 0, S_SCALE), 1.0));
        m.press(0, 1000);
        assert!(near(slot(&frame(&mut m, 1000), 0, S_SCALE), 1.0));
        let mid = slot(&frame(&mut m, 1045), 0, S_SCALE);
        assert!(mid < 1.0 && mid > PRESS_SCALE, "{mid}");
        assert!(near(slot(&frame(&mut m, 1090), 0, S_SCALE), PRESS_SCALE));
        assert!(near(slot(&frame(&mut m, 1500), 0, S_SCALE), PRESS_SCALE)); // ditahan
        m.release(0, 1500);
        assert!(near(slot(&frame(&mut m, 1500), 0, S_SCALE), PRESS_SCALE));
        let back = slot(&frame(&mut m, 1570), 0, S_SCALE);
        assert!(back > PRESS_SCALE && back < 1.0);
        assert!(near(slot(&frame(&mut m, 1640), 0, S_SCALE), 1.0));
    }

    #[test]
    fn quick_tap_releases_from_current_scale_without_jump() {
        let mut m = Motion::new();
        m.press(2, 0);
        let at = slot(&frame(&mut m, 30), 2, S_SCALE);
        m.release(2, 30);
        assert!(near(slot(&frame(&mut m, 30), 2, S_SCALE), at));
        let later = slot(&frame(&mut m, 100), 2, S_SCALE);
        assert!(later > at && later <= 1.0);
        assert!(near(slot(&frame(&mut m, 170), 2, S_SCALE), 1.0));
    }

    #[test]
    fn ripple_and_bolt_start_bright_and_fade_out() {
        let mut m = Motion::new();
        m.press(1, 0);
        let o0 = frame(&mut m, 0);
        assert!(near(slot(&o0, 1, S_RIPPLE_R), 0.0));
        assert!(slot(&o0, 1, S_RIPPLE_A) > 0.8 && near(slot(&o0, 1, S_BOLT_A), 1.0));
        let o1 = frame(&mut m, 100);
        assert!(slot(&o1, 1, S_RIPPLE_R) > 0.5);
        assert!(slot(&o1, 1, S_RIPPLE_A) < slot(&o0, 1, S_RIPPLE_A));
        assert!(slot(&o1, 1, S_BOLT_A) < 0.3);
        let o2 = frame(&mut m, 300);
        assert!(near(slot(&o2, 1, S_RIPPLE_A), 0.0) && near(slot(&o2, 1, S_BOLT_A), 0.0));
        let angle = slot(&o0, 1, S_BOLT_ANGLE);
        assert!((0.0..6.3).contains(&angle));
    }

    #[test]
    fn bolt_angle_varies_between_presses() {
        let mut m = Motion::new();
        let mut angles = std::collections::HashSet::new();
        for i in 0..20 {
            m.press(0, i * 1000);
            angles.insert((slot(&frame(&mut m, i * 1000), 0, S_BOLT_ANGLE) * 100.0) as i32);
            m.release(0, i * 1000 + 50);
        }
        assert!(angles.len() >= 10);
    }

    #[test]
    fn idle_when_everything_settled() {
        let mut m = Motion::new();
        let mut o = [0.0; FRAME_LEN];
        assert!(!m.frame(0, &mut o) && o[G_ACTIVE] == 0.0);
        m.press(0, 0);
        assert!(m.frame(10, &mut o) && o[G_ACTIVE] == 1.0);
        m.release(0, 50);
        assert!(m.frame(100, &mut o));
        assert!(!m.frame(1000, &mut o));
        assert_eq!(slot(&o, 0, S_LIVE), 0.0);
        assert!(near(o[G_SUGGEST_ALPHA], 1.0) && near(o[G_THEME], 1.0) && near(o[G_EMOJI], 0.0));
    }

    #[test]
    fn held_key_stops_requesting_frames_after_effects_finish() {
        let mut m = Motion::new();
        m.press(0, 0);
        let mut o = [0.0; FRAME_LEN];
        assert!(m.frame(50, &mut o));
        assert!(!m.frame(400, &mut o), "tombol ditahan tidak perlu frame terus");
        assert!(near(slot(&o, 0, S_SCALE), PRESS_SCALE));
    }

    #[test]
    fn slots_are_independent_and_out_of_range_is_ignored() {
        let mut m = Motion::new();
        m.press(0, 0);
        m.press(3, 40);
        m.press(99, 0);
        m.release(99, 0);
        let o = frame(&mut m, 60);
        assert!(slot(&o, 0, S_SCALE) < slot(&o, 3, S_SCALE));
        assert!(near(slot(&o, 5, S_SCALE), 1.0));
        m.release(0, 60);
        let o = frame(&mut m, 120);
        assert!(slot(&o, 3, S_SCALE) < 1.0);
    }

    #[test]
    fn popup_scales_and_fades_in_then_closes_instantly() {
        let mut m = Motion::new();
        let o = frame(&mut m, 0);
        assert!(near(o[G_POPUP_ALPHA], 0.0));
        m.popup(true, 100);
        let o = frame(&mut m, 100);
        assert!(near(o[G_POPUP_SCALE], POPUP_FROM) && near(o[G_POPUP_ALPHA], 0.0));
        let o = frame(&mut m, 145);
        assert!(o[G_POPUP_ALPHA] > 0.5 && o[G_POPUP_SCALE] > POPUP_FROM && o[G_POPUP_SCALE] < 1.0);
        let o = frame(&mut m, 190);
        assert!(near(o[G_POPUP_ALPHA], 1.0) && near(o[G_POPUP_SCALE], 1.0));
        m.popup(false, 400);
        assert!(near(frame(&mut m, 400)[G_POPUP_ALPHA], 0.0));
    }

    #[test]
    fn suggestions_fade_in_from_partial_alpha() {
        let mut m = Motion::new();
        m.suggestions_changed(0);
        let o = frame(&mut m, 0);
        assert!(near(o[G_SUGGEST_ALPHA], SUGGEST_FROM) && o[G_ACTIVE] == 1.0);
        let o = frame(&mut m, 60);
        assert!(o[G_SUGGEST_ALPHA] > SUGGEST_FROM && o[G_SUGGEST_ALPHA] < 1.0);
        let o = frame(&mut m, 200);
        assert!(near(o[G_SUGGEST_ALPHA], 1.0) && o[G_ACTIVE] == 0.0);
    }

    #[test]
    fn emoji_panel_slides_up_and_hides_instantly() {
        let mut m = Motion::new();
        assert!(near(frame(&mut m, 0)[G_EMOJI], 0.0));
        m.emoji_panel(true, 1000);
        assert!(near(frame(&mut m, 1000)[G_EMOJI], 0.0));
        let mid = frame(&mut m, 1090)[G_EMOJI];
        assert!(mid > 0.5 && mid < 1.0);
        let o = frame(&mut m, 1200);
        assert!(near(o[G_EMOJI], 1.0) && o[G_ACTIVE] == 0.0);
        m.emoji_panel(false, 2000);
        assert!(near(frame(&mut m, 2000)[G_EMOJI], 0.0));
    }

    #[test]
    fn theme_crossfade_runs_zero_to_one() {
        let mut m = Motion::new();
        assert!(near(frame(&mut m, 0)[G_THEME], 1.0));
        m.theme_changed(500);
        assert!(near(frame(&mut m, 500)[G_THEME], 0.0));
        let mid = frame(&mut m, 610)[G_THEME];
        assert!(near(mid, 0.5));
        assert!(near(frame(&mut m, 800)[G_THEME], 1.0));
    }

    #[test]
    fn fling_decays_and_stops() {
        let mut m = Motion::new();
        m.fling_start(3000.0, 0);
        let mut total = 0.0;
        let mut now = 0;
        let mut steps = 0;
        loop {
            now += 16;
            let o = frame(&mut m, now);
            total += o[G_FLING_DY];
            steps += 1;
            if o[G_FLING_LIVE] == 0.0 || steps > 1000 {
                break;
            }
        }
        assert!(steps < 400, "fling harus berhenti: {steps}");
        // Jarak total mendekati v * tau = 3000 * 0.325 = 975 px.
        assert!(total > 700.0 && total < 1100.0, "{total}");
        assert!(!frame(&mut m, now + 16)[G_ACTIVE].eq(&1.0));
        m.fling_start(-2000.0, 0);
        assert!(frame(&mut m, 16)[G_FLING_DY] < 0.0);
        m.fling_stop();
        assert_eq!(frame(&mut m, 32)[G_FLING_DY], 0.0);
        m.fling_start(10.0, 0); // terlalu pelan: tidak dimulai
        assert_eq!(frame(&mut m, 48)[G_FLING_LIVE], 0.0);
    }

    #[test]
    fn disabled_means_final_values_and_no_frames_requested() {
        let mut m = Motion::new();
        m.set_enabled(false);
        assert!(!m.enabled());
        m.press(0, 0);
        m.suggestions_changed(0);
        m.theme_changed(0);
        m.fling_start(5000.0, 0);
        m.popup(true, 0);
        m.emoji_panel(true, 0);
        let mut o = [0.0; FRAME_LEN];
        assert!(!m.frame(0, &mut o));
        assert!(near(slot(&o, 0, S_SCALE), 1.0) && slot(&o, 0, S_RIPPLE_A) == 0.0 && slot(&o, 0, S_BOLT_A) == 0.0);
        assert!(near(o[G_SUGGEST_ALPHA], 1.0) && near(o[G_THEME], 1.0) && near(o[G_FLING_DY], 0.0));
        assert!(near(o[G_POPUP_ALPHA], 1.0) && near(o[G_POPUP_SCALE], 1.0), "popup tampil langsung");
        assert!(near(o[G_EMOJI], 1.0), "panel emoji tampil langsung");
        m.set_enabled(true);
        m.press(0, 0);
        assert!(m.frame(10, &mut o));
    }

    #[test]
    fn frame_with_short_buffer_is_harmless_and_time_going_backwards_is_safe() {
        let mut m = Motion::new();
        let mut short = [0.0; 4];
        assert!(!m.frame(0, &mut short));
        m.press(0, 1000);
        let o = frame(&mut m, 500); // jam mundur
        assert!(near(slot(&o, 0, S_SCALE), 1.0));
        assert!(o.iter().all(|v| v.is_finite()));
    }
}
