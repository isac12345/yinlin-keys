//! Alat edit teks: undo/redo berbasis operasi dan geser spasi untuk kursor.
//! Posisi dihitung dalam UTF-16 code unit, sama dengan Android (String.length / InputConnection).
//! Emoji di luar BMP bernilai 2 unit.

#[derive(Clone, Debug, PartialEq, Eq)]
pub enum Edit {
    Insert { pos: usize, text: String },
    Delete { pos: usize, text: String },
}

impl Edit {
    /// "I\tpos\ttext" atau "D\tpos\ttext" (teks boleh berisi tab/baris baru).
    pub fn to_wire(&self) -> String {
        match self {
            Edit::Insert { pos, text } => format!("I\t{pos}\t{text}"),
            Edit::Delete { pos, text } => format!("D\t{pos}\t{text}"),
        }
    }

    /// kind: 0 = sisip, 1 = hapus. Posisi negatif dianggap 0.
    pub fn from_parts(kind: i32, pos: i32, text: &str) -> Option<Edit> {
        let pos = pos.max(0) as usize;
        match kind {
            0 => Some(Edit::Insert { pos, text: text.to_string() }),
            1 => Some(Edit::Delete { pos, text: text.to_string() }),
            _ => None,
        }
    }

    pub fn inverse(&self) -> Edit {
        match self {
            Edit::Insert { pos, text } => Edit::Delete { pos: *pos, text: text.clone() },
            Edit::Delete { pos, text } => Edit::Insert { pos: *pos, text: text.clone() },
        }
    }
}

pub struct UndoStack {
    undo: Vec<Edit>,
    redo: Vec<Edit>,
    cap: usize,
}

impl Default for UndoStack {
    fn default() -> Self {
        Self::new(200)
    }
}

impl UndoStack {
    pub fn new(cap: usize) -> Self {
        UndoStack { undo: Vec::new(), redo: Vec::new(), cap: cap.max(1) }
    }

    /// Catat edit yang baru dilakukan. Ketikan huruf berurutan digabung agar undo per kata.
    pub fn record(&mut self, e: Edit) {
        self.redo.clear();
        if let (Some(Edit::Insert { pos: p, text: t }), Edit::Insert { pos: q, text: u }) =
            (self.undo.last_mut(), &e)
        {
            let single = u.chars().count() == 1 && !u.chars().all(char::is_whitespace);
            let ends_ws = t.chars().last().map_or(true, char::is_whitespace);
            if single && !ends_ws && *q == *p + t.encode_utf16().count() {
                t.push_str(u);
                return;
            }
        }
        self.undo.push(e);
        if self.undo.len() > self.cap {
            self.undo.remove(0);
        }
    }

    /// Mengembalikan edit yang harus diterapkan untuk membatalkan.
    pub fn undo(&mut self) -> Option<Edit> {
        let e = self.undo.pop()?;
        let inv = e.inverse();
        self.redo.push(e);
        Some(inv)
    }

    /// Mengembalikan edit yang harus diterapkan ulang.
    pub fn redo(&mut self) -> Option<Edit> {
        let e = self.redo.pop()?;
        self.undo.push(e.clone());
        Some(e)
    }

    pub fn clear(&mut self) {
        self.undo.clear();
        self.redo.clear();
    }

    pub fn can_undo(&self) -> bool {
        !self.undo.is_empty()
    }

    pub fn can_redo(&self) -> bool {
        !self.redo.is_empty()
    }
}

/// Geser pada spasi: ubah jarak geser (px) jadi langkah kursor (karakter).
pub struct SwipeCursor {
    step_px: f32,
    carry: f32,
}

impl SwipeCursor {
    pub fn new(step_px: f32) -> Self {
        SwipeCursor { step_px: step_px.max(1.0), carry: 0.0 }
    }

    pub fn feed(&mut self, dx: f32) -> i32 {
        self.carry += dx;
        let n = (self.carry / self.step_px).trunc() as i32;
        self.carry -= n as f32 * self.step_px;
        n
    }

    pub fn reset(&mut self) {
        self.carry = 0.0;
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn ins(pos: usize, t: &str) -> Edit {
        Edit::Insert { pos, text: t.into() }
    }

    #[test]
    fn typing_coalesces_into_words() {
        let mut u = UndoStack::default();
        for (i, c) in "halo".chars().enumerate() {
            u.record(ins(i, &c.to_string()));
        }
        u.record(ins(4, " "));
        u.record(ins(5, "d"));
        assert_eq!(u.undo(), Some(Edit::Delete { pos: 5, text: "d".into() }));
        assert_eq!(u.undo(), Some(Edit::Delete { pos: 4, text: " ".into() }));
        assert_eq!(u.undo(), Some(Edit::Delete { pos: 0, text: "halo".into() }));
        assert_eq!(u.undo(), None);
    }

    #[test]
    fn redo_and_clear_on_new_edit() {
        let mut u = UndoStack::default();
        u.record(ins(0, "abc"));
        assert!(u.undo().is_some());
        assert!(u.can_redo());
        assert_eq!(u.redo(), Some(ins(0, "abc")));
        assert!(u.undo().is_some());
        u.record(ins(0, "x"));
        assert!(!u.can_redo());
    }

    #[test]
    fn wire_and_parts() {
        let e = Edit::from_parts(0, 3, "a\tb\nc").unwrap();
        assert_eq!(e.to_wire(), "I\t3\ta\tb\nc");
        assert_eq!(Edit::from_parts(1, -5, "x").unwrap(), Edit::Delete { pos: 0, text: "x".into() });
        assert!(Edit::from_parts(7, 0, "x").is_none());
    }

    #[test]
    fn positions_are_utf16_units() {
        let mut u = UndoStack::default();
        u.record(ins(0, "\u{1F600}")); // 2 unit UTF-16
        u.record(ins(2, "a")); // lanjutan tepat setelah emoji -> digabung
        u.record(ins(3, " "));
        u.record(ins(4, "b"));
        assert_eq!(u.undo(), Some(Edit::Delete { pos: 4, text: "b".into() }));
        assert_eq!(u.undo(), Some(Edit::Delete { pos: 3, text: " ".into() }));
        assert_eq!(u.undo(), Some(Edit::Delete { pos: 0, text: "\u{1F600}a".into() }));
    }

    #[test]
    fn no_coalesce_when_position_gap_in_char_count() {
        // Jika pos dihitung per karakter (salah) maka 1 != 2 dan tidak akan gabung;
        // di UTF-16 pos benar = 2 sehingga gabung. Posisi 1 sengaja tidak digabung.
        let mut u = UndoStack::default();
        u.record(ins(0, "\u{1F600}"));
        u.record(ins(1, "a"));
        assert_eq!(u.undo(), Some(Edit::Delete { pos: 1, text: "a".into() }));
    }

    #[test]
    fn delete_inverse() {
        let mut u = UndoStack::default();
        u.record(Edit::Delete { pos: 3, text: "ku".into() });
        assert_eq!(u.undo(), Some(ins(3, "ku")));
    }

    #[test]
    fn cap_respected() {
        let mut u = UndoStack::new(2);
        for i in 0..5 {
            u.record(ins(i * 10, "  "));
        }
        let mut n = 0;
        while u.undo().is_some() {
            n += 1;
        }
        assert_eq!(n, 2);
    }

    #[test]
    fn swipe_steps_with_carry() {
        let mut s = SwipeCursor::new(10.0);
        assert_eq!(s.feed(4.0), 0);
        assert_eq!(s.feed(7.0), 1);
        assert_eq!(s.feed(-25.0), -2);
        assert_eq!(s.feed(-7.0), -1);
    }
}
