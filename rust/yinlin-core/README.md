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
46 tes lulus (matriks input type, PIN/numpad, tombol minus, layout, privasi password, hash clipboard, kamus, emoji, undo/redo UTF-16, kontras tema dan aksen ≥ 4.5:1, palet hex, kolom pencarian, batas pemindaian saran, undo tidak dicatat di kolom privat, migrasi 8 tema lama).

## Build Android
```
rustup target add aarch64-linux-android armv7-linux-androideabi
cargo install cargo-ndk
cargo ndk -t arm64-v8a -t armeabi-v7a -o app/src/main/jniLibs build --release --features android
```
Salin `android/Native.java` ke `app/src/main/java/com/yinlin/keys/` (proyek Java murni, tanpa Kotlin). **Paket `com.yinlin.keys`** (sesuai app); kalau berubah, ganti
`package` di Java dan awalan `Java_com_yinlin_keys_Native_` di `src/jni_bridge.rs`.

## Pasang ke IME
- `onStartInputView(info)`: `ctl.onStartInput(info, restarting)` (bukan `onStartInput`, karena view baru ada setelah `onCreateInputView`).
- Gambar tombol dari `Native.layout(...)` (tidak pernah null; ada fallback QWERTY); `weight` = bobot lebar, `action` = `c:x`, `t:teks`, `shift`, `bksp`, `enter`, `space`, `sym`, `abc`, `emoji`.
- Saran: `Native.suggest` (otomatis kosong untuk password). Belajar: `Native.learn` saat kata selesai.
- Undo/redo, geser spasi, dan clipboard sudah diekspos ke JNI sejak tahap A (`recordEdit`, `undo`, `redo`, `resetField`, `swipeBegin`, `swipeFeed`, `clipNote`, `clipShouldClear`, `clipDone`).
- Kata hasil belajar: `Native.exportLearned()` saat IME ditutup → simpan di SharedPreferences; `Native.importLearned()` saat IME dibuat (sudah dilakukan `KeyboardController`); `Native.forgetLearned()` untuk tombol hapus (hapus juga salinan di SharedPreferences).
- Posisi undo/redo memakai UTF-16 code unit (sama dengan Android). `ClipboardGuard` mencocokkan hash isi clipboard, bukan hanya waktu.
- Tidak memakai `panic = "abort"`; setiap fungsi JNI dibungkus `catch_unwind`, dan kegagalan native dianggap kolom privat.

## Tahap B: view keyboard (Java, `android/`)
File baru (salin ke `com/yinlin/keys/`; jangan menimpa `Native.java` jika sudah kalian ubah).
**Peringatan:** `KeyboardView.java` di sini akan menimpa `KeyboardView.java` lama di app. Jangan salin buta; ganti nama kelas baru atau hapus pemakaian lama dengan sadar.

| File | Fungsi |
|---|---|
| `KeyboardView` | View Canvas: tombol dari layout Rust, strip saran, perisai mode privat, tombol Undo/Redo/Pilih semua, ketuk, tahan Backspace (ulang), geser spasi, multi-sentuh |
| `KeyboardController` | Perekat Native + InputConnection: ketik, hapus (emoji utuh), enter sesuai aksi IME, shift sekali/kunci, auto-caps, simbol, saran, undo/redo, kata belajar, clipboard 30 detik |
| `KeyboardListener` | Antarmuka peristiwa View -> controller |
| `KeyGeometry` | Hitungan posisi tombol/strip tanpa Android (bisa dites JVM) |
| `CursorMover` | Geser kursor per code point (emoji tidak terbelah) |
| `AndroidEnv` | SharedPreferences, Handler, ClipboardManager |

Contoh service:
```java
public class YinlinIme extends InputMethodService {
    private KeyboardView view; private KeyboardController ctl;
    @Override public View onCreateInputView() {
        view = new KeyboardView(this);
        ctl = new KeyboardController(view, new KeyboardController.Host() {
            public InputConnection inputConnection() { return getCurrentInputConnection(); }
            public void onEmojiRequested() { /* buka panel emoji; data: Native.emoji(query, 24) */ }
        }, new AndroidEnv(this));
        view.setListener(ctl);
        return view;
    }
    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting); ctl.onStartInput(info, restarting);
    }
    @Override public void onFinishInput() { super.onFinishInput(); if (ctl != null) ctl.onFinishInput(); }
    @Override public void onUpdateSelection(int os, int oe, int ns, int ne, int cs, int ce) {
        super.onUpdateSelection(os, oe, ns, ne, cs, ce); if (ctl != null) ctl.onUpdateSelection(ns, ne);
    }
    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c); if (ctl != null) ctl.onConfigurationChanged();
    }
}
```
Pengaturan: `ctl.setOneHand(0|1|2)`, `ctl.setTheme(0|1|2)`, `ctl.forgetLearnedData()`.

Catatan perilaku:
- Riwayat undo dikosongkan jika seleksi berubah di luar IME (ketuk, aplikasi mengubah teks). Update seleksi dari edit IME sendiri dikenali lewat antrean harapan, termasuk update antara dan update gabungan.
- Kolom password/PIN: tanpa saran, tanpa undo, tanpa tombol alat, perisai tampil.
- Clipboard hanya dibersihkan selama proses keyboard hidup (pengecekan tiap 5 detik, maks. 5 menit).
- `swipeFeed` menghasilkan karakter; `CursorMover` mengubahnya ke code point.

Tes logika di JVM (58 pemeriksaan: ketik/auto-caps, update seleksi tertunda, ketukan luar, emoji, geser spasi, password/PIN, ganti seleksi, saran, enter, clipboard, shift, kata belajar, geometri, satu tangan):
```
cargo build --release --features android
ANDROID_JAR=$ANDROID_HOME/platforms/android-33/android.jar bash android/run-selftest.sh
```
Stub `android.graphics.Color` disertakan di `android/test/stub/`, jadi script tidak butuh direktori stub eksternal lagi. CI (`job java` di `rust-core.yml`) menjalankan langkah ini.

## Sudah diverifikasi
- CI: 46 tes Rust lulus, `cargo check --features android` dan clippy lulus; build arm64-v8a + armeabi-v7a sukses.
- `Native.java` dikompilasi dengan javac (stub `android.graphics.Color`) dan dijalankan memanggil `.so` Rust: kebijakan, layout PIN/minus, saran kosong untuk password, ekspor/impor/hapus kata, emoji, palet, parser menolak data rusak, undo/redo (emoji UTF-16, tab di teks), geser, clipboard (TTL dan teks dari app lain), migrasi tema.

## Belum diverifikasi
- Kompilasi Java terhadap `android.jar` API 33 (`javac -Xlint:all`) dan 58 pemeriksaan `SelfTest` baru diverifikasi di mesin Claude; CI job `java` mengecek ulang di setiap push.
- Tampilan dan sentuhan di perangkat: belum dicoba (View digambar manual; ukuran font, haptic, dan kenyamanan ketik perlu dicek di HP).
- Belum ada: panel emoji (hanya hook `onEmojiRequested`), dukungan TalkBack/aksesibilitas, tombol salin di UI, label Enter yang mengikuti aksi (Kirim/Cari).
- Kamus bawaan cuma ±240 kata sebagai contoh; batas saran sudah ada tapi belum diukur dengan kamus ribuan kata asli di HP.
- Wiring ke IME yang sudah ada (nama `KeyboardView` bentrok dengan file lama).
