//! Jembatan JNI untuk kelas Java `com.yinlin.keys.Native`.
//! Jika paket aplikasi berubah, ganti awalan `Java_com_yinlin_keys_Native_` di bawah.
//! Setiap fungsi dibungkus catch_unwind: panic di Rust tidak boleh mematikan proses keyboard.
use crate::layout::Hand;
use crate::theme::Theme;
use crate::Engine;
use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jint, jstring};
use jni::JNIEnv;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::sync::{Mutex, MutexGuard, OnceLock};

fn engine() -> MutexGuard<'static, Engine> {
    static E: OnceLock<Mutex<Engine>> = OnceLock::new();
    E.get_or_init(|| Mutex::new(Engine::new()))
        .lock()
        .unwrap_or_else(|e| e.into_inner())
}

fn guard<T>(default: T, f: impl FnOnce() -> T) -> T {
    catch_unwind(AssertUnwindSafe(f)).unwrap_or(default)
}

fn read(env: &mut JNIEnv, s: &JString) -> String {
    env.get_string(s).map(Into::into).unwrap_or_default()
}

/// String hasil; null jika gagal (Java harus menangani null).
fn out(env: &mut JNIEnv, s: &str) -> jstring {
    env.new_string(s).map(|j| j.into_raw()).unwrap_or(std::ptr::null_mut())
}

fn hand(i: jint) -> Hand {
    match i {
        1 => Hand::Left,
        2 => Hand::Right,
        _ => Hand::Off,
    }
}

const FAIL_SAFE_POLICY: jint = 1; // jika gagal: anggap privat

/// Bitflag kebijakan: private=1, suggestions=2, learn=4, clipboard=8, autocap=16.
#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativePolicy(_env: JNIEnv, _c: JClass, input_type: jint) -> jint {
    guard(FAIL_SAFE_POLICY, || engine().policy(input_type).bits())
}

/// page: 0 = huruf/jenis kolom, 1 = simbol, 2 = panel emoji (lihat `crate::PAGE_*`). Hasil di-cache di Rust.
#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeLayout(
    mut env: JNIEnv,
    _c: JClass,
    input_type: jint,
    page: jint,
    shift: jboolean,
    landscape: jboolean,
    one_hand: jint,
) -> jstring {
    guard(std::ptr::null_mut(), || {
        let mut e = engine();
        let w = e.layout_wire(input_type, page, shift != 0, landscape != 0, hand(one_hand));
        out(&mut env, w)
    })
}

/// Saran kata, dipisah baris baru. Kosong untuk kolom password.
#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeSuggest(
    mut env: JNIEnv,
    _c: JClass,
    input_type: jint,
    prefix: JString,
    max: jint,
) -> jstring {
    guard(std::ptr::null_mut(), || {
        let p = read(&mut env, &prefix);
        let v = engine().suggest(input_type, &p, max.clamp(0, 20) as usize);
        out(&mut env, &v.join("\n"))
    })
}

#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeLearn(
    mut env: JNIEnv,
    _c: JClass,
    input_type: jint,
    word: JString,
) {
    guard((), || {
        let w = read(&mut env, &word);
        engine().learn(input_type, &w);
    })
}

/// Kata hasil belajar sebagai teks (untuk disimpan Java ke SharedPreferences/file).
#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeExportLearned(mut env: JNIEnv, _c: JClass) -> jstring {
    guard(std::ptr::null_mut(), || {
        let s = engine().dict.export_learned();
        out(&mut env, &s)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeImportLearned(mut env: JNIEnv, _c: JClass, data: JString) {
    guard((), || {
        let s = read(&mut env, &data);
        engine().dict.import_learned(&s);
    })
}

/// Hapus semua kata hasil belajar (untuk tombol "Hapus data belajar" di UI).
#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeForgetLearned(_env: JNIEnv, _c: JClass) {
    guard((), || engine().dict.forget_learned())
}

/// Hasil emoji dipisah baris baru.
#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeEmoji(
    mut env: JNIEnv,
    _c: JClass,
    query: JString,
    max: jint,
) -> jstring {
    guard(std::ptr::null_mut(), || {
        let q = read(&mut env, &query);
        let v = engine().emoji.search(&q, max.clamp(0, 50) as usize);
        out(&mut env, &v.join("\n"))
    })
}

/// Isi satu tab emoji (0 = Populer, 1..9 = kategori), dipisah baris baru.
#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeEmojiCategory(mut env: JNIEnv, _c: JClass, idx: jint) -> jstring {
    guard(std::ptr::null_mut(), || {
        let v = engine().emoji.category(idx.max(0) as usize);
        out(&mut env, &v.join("\n"))
    })
}

/// Catat emoji yang baru disisipkan ke riwayat (terbaru di depan, maks. 24).
#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeEmojiUse(mut env: JNIEnv, _c: JClass, emoji: JString) {
    guard((), || {
        let e = read(&mut env, &emoji);
        engine().recent.push(&e);
    })
}

#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeEmojiRecent(mut env: JNIEnv, _c: JClass) -> jstring {
    guard(std::ptr::null_mut(), || {
        let s = engine().recent.export();
        out(&mut env, &s)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeEmojiRecentImport(mut env: JNIEnv, _c: JClass, data: JString) {
    guard((), || {
        let d = read(&mut env, &data);
        let mut e = engine();
        let Engine { recent, emoji, .. } = &mut *e;
        recent.import(&d, emoji);
    })
}

/// Aturan ketik pintar: True bila huruf berikutnya membuka kalimat (teks sebelum kursor).
#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeSentenceStart(mut env: JNIEnv, _c: JClass, before: JString) -> jboolean {
    guard(0, || crate::smart::sentence_start(&read(&mut env, &before)) as jboolean)
}

/// True bila ketukan spasi sekarang harus menjadi ". " (teks sebelum kursor, berakhir spasi).
#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeDoubleSpace(mut env: JNIEnv, _c: JClass, before: JString) -> jboolean {
    guard(0, || crate::smart::double_space_period(&read(&mut env, &before)) as jboolean)
}

/// Warna turunan state tombol: key_pressed,special_pressed,on_accent,accent_pressed,hint.
#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativePaletteExt(mut env: JNIEnv, _c: JClass, theme: jint) -> jstring {
    guard(std::ptr::null_mut(), || {
        let s = Theme::from_index(theme).palette().derived().to_wire();
        out(&mut env, &s)
    })
}

/// Palet tema: lima warna "#AARRGGBB" dipisah koma (background,key,keySpecial,text,accent).
#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativePalette(mut env: JNIEnv, _c: JClass, theme: jint) -> jstring {
    guard(std::ptr::null_mut(), || {
        let s = Theme::from_index(theme).palette().to_wire();
        out(&mut env, &s)
    })
}

// ---------- Tahap A: undo/redo, geser spasi, clipboard, migrasi tema ----------
use crate::edit::{Edit, SwipeCursor};
use jni::sys::{jfloat, jlong};

/// kind: 0 = sisip, 1 = hapus; pos dalam UTF-16 code unit. Kolom privat tidak dicatat.
#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeRecordEdit(
    mut env: JNIEnv,
    _c: JClass,
    input_type: jint,
    kind: jint,
    pos: jint,
    text: JString,
) {
    guard((), || {
        let t = read(&mut env, &text);
        if let Some(e) = Edit::from_parts(kind, pos, &t) {
            engine().record_edit(input_type, e);
        }
    })
}

fn edit_out(env: &mut JNIEnv, e: Option<Edit>) -> jstring {
    out(env, &e.map(|e| e.to_wire()).unwrap_or_default())
}

/// Edit yang harus diterapkan untuk membatalkan: "I|D\tpos\ttext", atau "" jika tidak ada.
#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeUndo(mut env: JNIEnv, _c: JClass) -> jstring {
    guard(std::ptr::null_mut(), || {
        let e = engine().undo.undo();
        edit_out(&mut env, e)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeRedo(mut env: JNIEnv, _c: JClass) -> jstring {
    guard(std::ptr::null_mut(), || {
        let e = engine().undo.redo();
        edit_out(&mut env, e)
    })
}

/// Panggil di onStartInput / saat pindah kolom.
#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeResetField(_env: JNIEnv, _c: JClass) {
    guard((), || engine().reset_field())
}

#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeSwipeBegin(_env: JNIEnv, _c: JClass, step_px: jfloat) {
    guard((), || engine().swipe = SwipeCursor::new(step_px))
}

/// Jarak geser horizontal (px, kanan positif) -> langkah kursor (karakter, kiri negatif).
#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeSwipeFeed(_env: JNIEnv, _c: JClass, dx: jfloat) -> jint {
    guard(0, || engine().swipe.feed(dx))
}

#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeClipNote(
    mut env: JNIEnv,
    _c: JClass,
    now_ms: jlong,
    text: JString,
) {
    guard((), || {
        let t = read(&mut env, &text);
        engine().clip.note_copy(now_ms.max(0) as u64, &t);
    })
}

/// True jika sudah lewat TTL dan clipboard SAAT INI masih berisi teks yang disalin keyboard.
#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeClipShouldClear(
    mut env: JNIEnv,
    _c: JClass,
    now_ms: jlong,
    current: JString,
) -> jboolean {
    guard(0, || {
        let t = read(&mut env, &current);
        let mut e = engine();
        if e.clip.is_stale(&t) {
            e.clip.mark_cleared(); // clipboard sudah diganti pihak lain: lepas pelacakan
            return 0;
        }
        e.clip.should_clear(now_ms.max(0) as u64, &t) as jboolean
    })
}

#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeClipDone(_env: JNIEnv, _c: JClass) {
    guard((), || engine().clip.mark_cleared())
}

/// Warna latar tema lama (ARGB Int) -> indeks tema baru (0 Terang, 1 Gelap, 2 AMOLED).
#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeMigrateTheme(_env: JNIEnv, _c: JClass, legacy_bg: jint) -> jint {
    guard(0, || Theme::from_legacy_background(legacy_bg as u32).index())
}

// ---------- Animasi (motion.rs): state dan kurva di Rust, Java hanya menggambar ----------
use crate::motion::{Motion, FRAME_LEN};
use jni::objects::JFloatArray;

fn motion() -> MutexGuard<'static, Motion> {
    static M: OnceLock<Mutex<Motion>> = OnceLock::new();
    M.get_or_init(|| Mutex::new(Motion::new()))
        .lock()
        .unwrap_or_else(|e| e.into_inner())
}

fn ms(t: jlong) -> u64 {
    t.max(0) as u64
}

#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeMotionEnabled(_env: JNIEnv, _c: JClass, on: jboolean) {
    guard((), || motion().set_enabled(on != 0))
}

#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeMotionPress(_env: JNIEnv, _c: JClass, slot: jint, now: jlong) {
    guard((), || motion().press(slot.max(0) as usize, ms(now)))
}

#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeMotionRelease(_env: JNIEnv, _c: JClass, slot: jint, now: jlong) {
    guard((), || motion().release(slot.max(0) as usize, ms(now)))
}

#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeMotionPopup(_env: JNIEnv, _c: JClass, open: jboolean, now: jlong) {
    guard((), || motion().popup(open != 0, ms(now)))
}

#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeMotionSuggest(_env: JNIEnv, _c: JClass, now: jlong) {
    guard((), || motion().suggestions_changed(ms(now)))
}

#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeMotionEmoji(_env: JNIEnv, _c: JClass, open: jboolean, now: jlong) {
    guard((), || motion().emoji_panel(open != 0, ms(now)))
}

#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeMotionTheme(_env: JNIEnv, _c: JClass, now: jlong) {
    guard((), || motion().theme_changed(ms(now)))
}

#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeMotionFling(_env: JNIEnv, _c: JClass, velocity: jfloat, now: jlong) {
    guard((), || motion().fling_start(velocity, ms(now)))
}

#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeMotionFlingStop(_env: JNIEnv, _c: JClass) {
    guard((), || motion().fling_stop())
}

/// Mengisi `out` (panjang >= FRAME_LEN) untuk waktu `now`; True bila masih ada animasi berjalan.
#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeMotionFrame(
    env: JNIEnv,
    _c: JClass,
    now: jlong,
    out: JFloatArray,
) -> jboolean {
    guard(0, || {
        let len = env.get_array_length(&out).unwrap_or(0).max(0) as usize;
        if len < FRAME_LEN {
            return 0;
        }
        let mut buf = [0f32; FRAME_LEN];
        let active = motion().frame(ms(now), &mut buf);
        if env.set_float_array_region(&out, 0, &buf).is_err() {
            return 0;
        }
        active as jboolean
    })
}

/// Panjang array frame, supaya Java tidak menebak konstanta Rust.
#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeMotionFrameLen(_env: JNIEnv, _c: JClass) -> jint {
    FRAME_LEN as jint
}

// ---------- v3: layout options, dictionary, swipe typing, clipboard history, shortcuts ----------

macro_rules! jni_string {
    ($name:ident, |$e:ident| $body:expr) => {
        #[no_mangle]
        pub extern "system" fn $name(mut env: JNIEnv, _c: JClass) -> jstring {
            guard(std::ptr::null_mut(), || {
                let $e = engine();
                let s: String = $body;
                out(&mut env, &s)
            })
        }
    };
}

macro_rules! jni_text {
    ($name:ident, |$e:ident, $s:ident| $body:expr) => {
        #[no_mangle]
        pub extern "system" fn $name(mut env: JNIEnv, _c: JClass, text: JString) {
            guard((), || {
                let $s = read(&mut env, &text);
                let mut $e = engine();
                $body;
            })
        }
    };
}

jni_text!(Java_com_yinlin_keys_Native_nativeLoadWords, |e, s| e.dict.extend_tsv(&s));
jni_text!(Java_com_yinlin_keys_Native_nativeClipImport, |e, s| e.history.import(&s));
jni_text!(Java_com_yinlin_keys_Native_nativeShortcutImport, |e, s| e.shortcuts.import(&s));
jni_text!(Java_com_yinlin_keys_Native_nativeShortcutRemove, |e, s| e.shortcuts.remove(&s));
jni_string!(Java_com_yinlin_keys_Native_nativeClipExport, |e| e.history.export());
jni_string!(Java_com_yinlin_keys_Native_nativeShortcutExport, |e| e.shortcuts.export());

#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeSetLayoutOptions(
    _env: JNIEnv,
    _c: JClass,
    number_row: jboolean,
    key_size: jint,
) {
    guard((), || engine().set_layout_options(number_row != 0, key_size.clamp(0, 2) as u8))
}

#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeLearnPair(
    mut env: JNIEnv,
    _c: JClass,
    input_type: jint,
    prev: JString,
    word: JString,
) {
    guard((), || {
        let p = read(&mut env, &prev);
        let w = read(&mut env, &word);
        engine().learn_pair(input_type, &p, &w);
    })
}

#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeNextWords(
    mut env: JNIEnv,
    _c: JClass,
    input_type: jint,
    prev: JString,
    max: jint,
) -> jstring {
    guard(std::ptr::null_mut(), || {
        let p = read(&mut env, &prev);
        let v = engine().next_words(input_type, &p, max.clamp(0, 20) as usize);
        out(&mut env, &v.join("\n"))
    })
}

/// The corrected word, or an empty string.
#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeCorrect(
    mut env: JNIEnv,
    _c: JClass,
    input_type: jint,
    word: JString,
) -> jstring {
    guard(std::ptr::null_mut(), || {
        let w = read(&mut env, &word);
        let r = engine().correct(input_type, &w).unwrap_or_default();
        out(&mut env, &r)
    })
}

/// The expansion for a shortcut trigger, or an empty string.
#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeExpand(mut env: JNIEnv, _c: JClass, word: JString) -> jstring {
    guard(std::ptr::null_mut(), || {
        let w = read(&mut env, &word);
        let r = engine().shortcuts.expand(&w).unwrap_or_default().to_string();
        out(&mut env, &r)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeShortcutSet(
    mut env: JNIEnv,
    _c: JClass,
    trigger: JString,
    expansion: JString,
) -> jboolean {
    guard(0, || {
        let t = read(&mut env, &trigger);
        let x = read(&mut env, &expansion);
        u8::from(engine().shortcuts.set(&t, &x))
    })
}

#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeGesture(
    mut env: JNIEnv,
    _c: JClass,
    input_type: jint,
    keys: JString,
    key_width: jfloat,
    path: JString,
) -> jstring {
    guard(std::ptr::null_mut(), || {
        let k = crate::gesture::Keys::parse(&read(&mut env, &keys), key_width);
        let p = crate::gesture::parse_path(&read(&mut env, &path));
        let v = engine().swipe_words(input_type, &k, &p, 3);
        out(&mut env, &v.join("\n"))
    })
}

#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeClipAdd(mut env: JNIEnv, _c: JClass, text: JString, now_ms: jlong) {
    guard((), || {
        let t = read(&mut env, &text);
        engine().history.add(&t, ms(now_ms));
    })
}

/// op: 0 = expire old entries, 1 = toggle pin, 2 = remove, 3 = clear all.
#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeClipOp(_env: JNIEnv, _c: JClass, op: jint, index: jint, now_ms: jlong) {
    guard((), || {
        let mut e = engine();
        let i = index.max(0) as usize;
        match op {
            0 => e.history.expire(ms(now_ms)),
            1 => e.history.toggle_pin(i),
            2 => e.history.remove(i),
            3 => e.history.clear(),
            _ => {}
        }
    })
}
