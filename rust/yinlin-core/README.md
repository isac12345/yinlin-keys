# yinlin-core

Inti keyboard Yinlin dalam Rust: kecil, tanpa internet, dwibahasa ID+EN.

## Isi

| Modul | Fungsi |
|---|---|
| `input_type` | Baca Android InputType → jenis kolom + kebijakan (privat, saran, belajar, clipboard) |
| `layout` | Huruf, simbol, numpad, desimal, telepon, tanggal/waktu, email, URL; landscape; satu tangan |
| `privacy` | Auto-bersih clipboard (`ClipboardGuard`); password = mode privat |
| `dict` | Saran kata ID+EN+slang, belajar kata, ekspor/impor |
| `emoji` | Cari emoji offline dengan kata Indonesia/Inggris |
| `edit` | Undo/redo berbasis operasi, geser spasi untuk kursor |
| `theme` | Terang, Gelap, AMOLED (tanpa gradasi, tanpa ungu), kontras teruji |
| `jni_bridge` | Fungsi JNI (fitur `android`) |

## Tes
```
cargo test
```
46 tes lulus (matriks input type, PIN/numpad, tombol minus, layout, privasi password, hash clipboard, kamus, emoji, undo/redo UTF-16, kontras tema dan aksen ≥ 4.5:1, palet hex, kolom pencarian, batas pemindaian saran, undo tidak dicatat di kolom privat, migrasi tema).

## Build Android
```
rustup target add aarch64-linux-android armv7-linux-androideabi
cargo install cargo-ndk
cargo ndk -t arm64-v8a -t armeabi-v7a -o app/src/main/jniLibs build --release --features android
```
Salin `android/Native.java` ke `app/src/main/java/com/yinlin/keys/` (proyek Java murni, tanpa Kotlin). **Paket `com.yinlin.keys`** (sesuai app); kalau berubah, ganti
`package` di Java dan awalan `Java_com_yinlin_keys_Native_` di `src/jni_bridge.rs`.

## Pasang ke IME (tugas review agent)
- `onStartInput(info)`: `val p = Native.nativePolicy(info.inputType)`.
  Bit `P_PRIVATE` → tampilkan perisai, sembunyikan strip saran dan chip clipboard.
- Gambar tombol dari `Native.layout(...)` (tidak pernah null; ada fallback QWERTY); `weight` = bobot lebar, `action` = `c:x`, `t:teks`, `shift`, `bksp`, `enter`, `space`, `sym`, `abc`, `emoji`.
- Saran: `nativeSuggest` (otomatis kosong untuk password). Belajar: `nativeLearn` saat kata selesai.
- Undo/redo, geser spasi, dan `ClipboardGuard` ada di Rust (`edit`, `privacy`) tetapi **belum diekspos ke JNI** (tahap berikutnya).
- Kata hasil belajar: `Native.exportLearned()` saat IME ditutup → simpan di SharedPreferences; `Native.importLearned()` saat IME dibuat; `Native.forgetLearned()` untuk tombol hapus (hapus juga salinan di SharedPreferences).
- Posisi undo/redo memakai UTF-16 code unit (sama dengan Android). `ClipboardGuard` mencocokkan hash isi clipboard, bukan hanya waktu.
- Tidak memakai `panic = "abort"`; setiap fungsi JNI dibungkus `catch_unwind`, dan kegagalan native dianggap kolom privat.

## Sudah diverifikasi di mesin saya (host Linux x86_64)
- `cargo test` 46 lulus; `cargo check --features android` lulus.
- `Native.java` dikompilasi dengan javac (stub `android.graphics.Color`) dan dijalankan memanggil `.so` Rust: kebijakan, layout PIN/minus, saran kosong untuk password, ekspor/impor/hapus kata, emoji, palet, parser menolak data rusak, undo/redo (emoji UTF-16, tab di teks), geser, clipboard (TTL dan teks dari app lain), migrasi tema.

## Belum diverifikasi
- Build untuk target Android (arm64-v8a, armeabi-v7a) dan ukuran `.so` per ABI. Target < 500 KB belum terbukti.
- Kompilasi dengan Android SDK asli dan perilaku di perangkat.
- Kamus bawaan cuma ±240 kata sebagai contoh; batas saran sudah ada tapi belum diukur dengan kamus ribuan kata asli di HP.
- Wiring ke IME yang sudah ada.
