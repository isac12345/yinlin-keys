//! Privasi: pembersihan clipboard otomatis dan status perisai.

/// Hash FNV-1a 64-bit. Hanya untuk membandingkan isi clipboard; teks aslinya tidak disimpan.
pub fn hash_text(s: &str) -> u64 {
    let mut h: u64 = 0xcbf29ce484222325;
    for b in s.as_bytes() {
        h ^= *b as u64;
        h = h.wrapping_mul(0x100000001b3);
    }
    h
}

/// Melacak teks yang disalin lewat keyboard. Hanya membersihkan jika isi clipboard
/// SAAT INI masih sama dengan yang disalin; teks baru dari aplikasi lain tidak disentuh.
pub struct ClipboardGuard {
    ttl_ms: u64,
    copied: Option<(u64, u64)>, // (waktu, hash)
}

impl ClipboardGuard {
    pub fn new(ttl_ms: u64) -> Self {
        ClipboardGuard { ttl_ms, copied: None }
    }

    pub fn note_copy(&mut self, now_ms: u64, text: &str) {
        self.copied = Some((now_ms, hash_text(text)));
    }

    /// True jika sudah lewat TTL dan clipboard masih berisi teks yang sama.
    pub fn should_clear(&self, now_ms: u64, current: &str) -> bool {
        self.copied
            .map_or(false, |(t, h)| now_ms.saturating_sub(t) >= self.ttl_ms && h == hash_text(current))
    }

    /// True jika clipboard sudah berubah oleh pihak lain; pelacakan boleh dilepas.
    pub fn is_stale(&self, current: &str) -> bool {
        self.copied.map_or(false, |(_, h)| h != hash_text(current))
    }

    pub fn mark_cleared(&mut self) {
        self.copied = None;
    }

    pub fn pending(&self) -> bool {
        self.copied.is_some()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn clears_after_ttl_when_same_text() {
        let mut g = ClipboardGuard::new(30_000);
        assert!(!g.should_clear(1_000, "x"));
        g.note_copy(1_000, "rahasia");
        assert!(g.pending());
        assert!(!g.should_clear(30_999, "rahasia"));
        assert!(g.should_clear(31_000, "rahasia"));
        g.mark_cleared();
        assert!(!g.should_clear(99_999, "rahasia"));
    }

    #[test]
    fn does_not_clear_text_copied_elsewhere() {
        let mut g = ClipboardGuard::new(10);
        g.note_copy(0, "dari keyboard");
        assert!(!g.should_clear(1_000, "salinan baru dari app lain"));
        assert!(g.is_stale("salinan baru dari app lain"));
        assert!(!g.is_stale("dari keyboard"));
    }

    #[test]
    fn clock_going_backwards_is_safe() {
        let mut g = ClipboardGuard::new(10);
        g.note_copy(100, "a");
        assert!(!g.should_clear(50, "a"));
    }
}
