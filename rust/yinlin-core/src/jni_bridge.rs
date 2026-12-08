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

#[no_mangle]
pub extern "system" fn Java_com_yinlin_keys_Native_nativeLayout(
    mut env: JNIEnv,
    _c: JClass,
    input_type: jint,
    symbols: jboolean,
    shift: jboolean,
    landscape: jboolean,
    one_hand: jint,
) -> jstring {
    guard(std::ptr::null_mut(), || {
        let w = engine()
            .layout(input_type, symbols != 0, shift != 0, landscape != 0, hand(one_hand))
            .to_wire();
        out(&mut env, &w)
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
