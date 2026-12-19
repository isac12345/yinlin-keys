//! Aturan ketik pintar yang murni teks: awal kalimat (auto-kapital) dan spasi ganda jadi titik.
//! Java hanya mengirim teks sebelum kursor; keputusan ada di sini supaya bisa dites tanpa Android.

/// Singkatan yang diakhiri titik tetapi bukan akhir kalimat (huruf kecil, tanpa titik).
const ABBREVIATIONS: [&str; 26] = [
    "dr", "drs", "mr", "mrs", "ms", "prof", "ir", "dll", "dsb", "dst", "dkk", "yth", "tsb", "mis", "hlm", "no", "vs",
    "sdr", "bpk", "jl", "jln", "pt", "cv", "tbk", "st", "etc",
];

const CLOSERS: &str = "\"')]}\u{201d}\u{2019}\u{bb}";

fn is_sentence_end(c: char) -> bool {
    matches!(c, '.' | '!' | '?' | '\u{2026}')
}

/// Kata terakhir sebelum posisi `end` (byte) di `s`, huruf kecil.
fn word_before(s: &str, end: usize) -> String {
    let head = &s[..end];
    let start = head
        .char_indices()
        .rev()
        .find(|(_, c)| !c.is_alphanumeric() && *c != '.')
        .map_or(0, |(i, c)| i + c.len_utf8());
    head[start..].to_lowercase()
}

/// True bila karakter berikutnya yang diketik membuka kalimat baru, jadi huruf pertamanya
/// sebaiknya kapital. `before` = teks sebelum kursor (cukup 40 karakter terakhir).
///
/// - Teks kosong, atau baris baru: awal kalimat.
/// - Setelah `.`, `!`, `?` atau elipsis (boleh diikuti tanda kutip/kurung penutup) dan minimal satu spasi.
/// - Tidak setelah singkatan (dr., dll., a.k.a.), huruf tunggal, atau angka (daftar "1. ").
pub fn sentence_start(before: &str) -> bool {
    if before.is_empty() {
        return true;
    }
    let trimmed = before.trim_end_matches([' ', '\u{a0}', '\t']);
    if trimmed.len() == before.len() {
        // Tidak ada spasi di belakang: hanya baris baru yang membuka kalimat.
        return before.ends_with('\n');
    }
    if trimmed.is_empty() || trimmed.ends_with('\n') {
        return true;
    }
    let core = trimmed.trim_end_matches(|c| CLOSERS.contains(c));
    let Some(last) = core.chars().next_back() else { return false };
    if !is_sentence_end(last) {
        return false;
    }
    if last != '.' {
        return true;
    }
    let end = core.len() - 1;
    let w = word_before(core, end);
    if w.is_empty() {
        return true; // titik setelah tanda baca lain, mis. ") . "
    }
    if w.contains('.') || w.chars().count() == 1 || w.chars().all(|c| c.is_ascii_digit()) {
        return false;
    }
    !ABBREVIATIONS.contains(&w.as_str())
}

/// True bila ketukan spasi sekarang harus mengganti spasi terakhir dengan ". ".
/// `before` = teks sebelum kursor. Syaratnya: tepat satu spasi di belakang, didahului huruf, angka,
/// atau penutup (kutip/kurung), bukan tanda baca atau spasi lain.
pub fn double_space_period(before: &str) -> bool {
    let Some(head) = before.strip_suffix(' ') else { return false };
    let Some(prev) = head.chars().next_back() else { return false };
    if prev.is_alphanumeric() {
        return true;
    }
    matches!(prev, ')' | ']' | '}' | '"' | '\'' | '\u{201d}' | '\u{2019}' | '\u{bb}' | '%')
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn empty_and_newline_start_a_sentence() {
        assert!(sentence_start(""));
        assert!(sentence_start("baris satu\n"));
        assert!(sentence_start("baris satu\n  "));
        assert!(sentence_start("   "));
    }

    #[test]
    fn after_terminator_and_space() {
        assert!(sentence_start("Halo. "));
        assert!(sentence_start("Halo dunia!  "));
        assert!(sentence_start("Siapa kamu? "));
        assert!(sentence_start("Entahlah\u{2026} "));
        assert!(sentence_start("Dia bilang \"pergi.\" "));
        assert!(sentence_start("(selesai.) "));
    }

    #[test]
    fn not_mid_word_or_mid_sentence() {
        assert!(!sentence_start("Halo"));
        assert!(!sentence_start("Halo."));
        assert!(!sentence_start("Halo "));
        assert!(!sentence_start("Halo, "));
        assert!(!sentence_start("well-"));
        assert!(!sentence_start("Halo \u{1F600}"));
        assert!(!sentence_start("Halo \u{1F600} "));
        assert!(!sentence_start("ab"));
    }

    #[test]
    fn abbreviations_digits_and_initials_do_not_end_sentences() {
        assert!(!sentence_start("Hubungi dr. "));
        assert!(!sentence_start("Kopi, teh, dll. "));
        assert!(!sentence_start("Prof. "));
        assert!(!sentence_start("1. "));
        assert!(!sentence_start("Pasal 12. "));
        assert!(!sentence_start("a.k.a. "));
        assert!(!sentence_start("Budi A. "));
        assert!(sentence_start("Sudah selesai. "));
        assert!(sentence_start("Aku pulang. "));
    }

    #[test]
    fn double_space_needs_exactly_one_space_after_a_word() {
        assert!(double_space_period("halo "));
        assert!(double_space_period("tahun 2024 "));
        assert!(double_space_period("(sudah) "));
        assert!(double_space_period("katanya \"ya\" "));
        assert!(double_space_period("selesai\u{201d} "));
        assert!(double_space_period("diskon 50% "));
        assert!(!double_space_period("halo"));
        assert!(!double_space_period("halo  "));
        assert!(!double_space_period(" "));
        assert!(!double_space_period(""));
        assert!(!double_space_period("halo. "));
        assert!(!double_space_period("halo, "));
        assert!(!double_space_period("halo! "));
        assert!(!double_space_period("halo? "));
        assert!(!double_space_period("halo: "));
        assert!(!double_space_period("halo\n "));
        assert!(!double_space_period("halo \u{1F600} "));
    }

    #[test]
    fn handles_multibyte_without_panicking() {
        for s in ["\u{1F600}", "\u{1F600} ", "\u{4e2d}\u{6587}. ", "\u{4e2d}\u{6587} ", "\u{a0}", ". ", "\" ", ".\u{201d} "] {
            let _ = sentence_start(s);
            let _ = double_space_period(s);
        }
        assert!(double_space_period("\u{4e2d}\u{6587} "));
        assert!(sentence_start("\u{4e2d}\u{6587}. "));
    }
}
