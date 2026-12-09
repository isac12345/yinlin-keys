# yinlin-core

Inti keyboard Yinlin dalam Rust: kecil, tanpa internet, dwibahasa ID+EN.

## Isi

| Modul | Fungsi |
|---|---|
| `input_type` | Baca Android InputType → jenis kolom + kebijakan (privat, saran, belajar, clipboard) |
| `layout` | Huruf, simbol, numpad, desimal, telepon, tanggal/waktu, email, URL; landscape; satu tangan |
| `privacy` | Auto-bersih clipboard (`ClipboardGuard`); password = mode privat |
| `dict` | Saran kata ID+EN+slang, belajar kata, ekspor/impor |
| `emoji` | Cari emoji offline dengan kata Indonesia/Inggris (122 entri) |
| `edit` | Undo/redo berbasis operasi, geser spasi untuk kursor |
| `theme` | Terang, Gelap, AMOLED (tanpa gradasi, tanpa ungu), kontras teruji |
| `jni_bridge` | Fungsi JNI (fitur `android`) |

## Tes
```
cargo test
```
47 tes lulus (matriks input type, PIN/numpad, tombol minus, layout, privasi password, hash clipboard, kamus, emoji termasuk data 122 entri, undo/redo UTF-16, kontras tema dan aksen ≥ 4.5:1, palet hex, kolom pencarian, batas pemindaian saran, undo tidak dicatat di kolom privat, migrasi 8 tema lama).

## Build Android
```
rustup target add aarch64-linux-android armv7-linux-androideabi
cargo install cargo-ndk
cargo ndk -t arm64-v8a -t armeabi-v7a -o app/src/main/jniLibs build --release --features android
```
Salin `android/Native.java` ke `app/src/main/java/com/yinlin/keys/` (proyek Java murni, tanpa Kotlin). **Paket `com.yinlin.keys`** (sesuai app); kalau berubah, ganti
`package` di Java dan awalan `Java_com_yinlin_keys_Native_` di `src/jni_bridge.rs`.

## Tahap B: view keyboard (Java, `android/`)
Semua kelas baru berawalan `Core` supaya tidak menimpa `KeyboardView.java` lama di app:
`CoreKeyboardView`, `CoreKeyboardController`, `CoreKeyboardListener`, `CoreKeyGeometry`,
`CoreCursorMover`, `CoreAndroidEnv`. `Native.java` tetap bernama sama; jangan timpa jika sudah diubah.

| File | Fungsi |
|---|---|
| `CoreKeyboardView` | View Canvas: tombol dari layout Rust, label Enter (Kirim/Cari/...), strip 4 mode: saran, panel alat (Undo, Redo, Semua, Salin, Potong, Tempel), pencarian emoji, perisai mode privat; multi-sentuh, tahan Backspace, geser spasi, getar efek klik bawaan Android dan suara klik |
| `CoreKeyboardController` | Perekat Native + InputConnection: ketik, hapus (emoji utuh), Enter sesuai aksi IME, shift sekali/kunci, auto-caps, simbol, saran, undo/redo, salin/potong/tempel, emoji, kata belajar, clipboard |
| `CoreKeyboardListener` | Antarmuka peristiwa View -> controller |
| `CoreKeyGeometry` | Posisi tombol dan strip tanpa Android (bisa dites JVM) |
| `CoreCursorMover` | Geser kursor per code point (emoji tidak terbelah) |
| `CoreAndroidEnv` | SharedPreferences, Handler, ClipboardManager |

Contoh service (pakai `onStartInputView`, bukan `onStartInput`, karena view baru ada setelah `onCreateInputView`):
```java
public class YinlinIme extends InputMethodService {
    private CoreKeyboardView view; private CoreKeyboardController ctl;
    @Override public View onCreateInputView() {
        view = new CoreKeyboardView(this);
        ctl = new CoreKeyboardController(view, new CoreKeyboardController.Host() {
            public InputConnection inputConnection() { return getCurrentInputConnection(); }
        }, new CoreAndroidEnv(this));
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
Pengaturan: `ctl.setOneHand(0|1|2)`, `ctl.setTheme(0|1|2)`, `ctl.setAutoClearClipboard(boolean)`, `ctl.forgetLearnedData()`.
Kata belajar otomatis diimpor di konstruktor controller dan disimpan saat `onFinishInput`.

Perilaku:
- **Strip:** saran kata muncul saat mengetik; tombol "..." di kanan membuka panel alat dan otomatis tertutup saat saran muncul. Tombol alat dan toggle disembunyikan jika lebar keyboard < 260dp.
- **Emoji:** tombol di kolom bawah membuka mode emoji. Huruf yang diketik masuk kotak kueri di strip (bukan ke editor), hasil pencarian kata Indonesia/Inggris tampil (maks. 6, tanpa kategori/riwayat), ketuk untuk menyisipkan (tetap terbuka). Backspace pada kueri kosong, Enter, atau tombol emoji lagi menutupnya. Tidak tersedia di kolom privat.
- **Salin/Potong/Tempel:** lewat clipboard sistem dan dicatat untuk undo (tempel dibaca lewat `Env.readClipboard`, bukan menu konteks, supaya bisa di-undo). Tidak tersedia di kolom privat. Salin/potong butuh teks terpilih; pakai "Semua" dulu jika perlu.
- **Pilih semua** tidak menghapus riwayat undo.
- **Undo** dikosongkan jika seleksi/teks berubah di luar IME. Update seleksi dari edit IME sendiri dikenali lewat antrean harapan (update antara dan gabungan).
- **Password/PIN:** tanpa saran, tanpa undo, tanpa alat, tanpa emoji, perisai tampil.
- **Clipboard:** hapus otomatis 30 detik MATI secara default (salinan biasa tidak boleh hilang sendiri); aktifkan lewat `setAutoClearClipboard(true)`. Hanya berjalan selama proses keyboard hidup.
- `swipeFeed` menghasilkan karakter; `CoreCursorMover` mengubahnya ke code point.

Tes logika di JVM: `ANDROID_JAR=... android/run-selftest.sh` (109 pemeriksaan: ketik/auto-caps, update seleksi tertunda dan duplikat, ketukan luar, emoji UTF-16, geser spasi, password/PIN, ganti seleksi, saran, Enter dan labelnya, clipboard, salin/potong/tempel, pilih semua, mode emoji, shift, kata belajar, geometri semua mode strip, satu tangan). Stub `android.graphics.Color` disertakan di `android/test/stub/`.

## Sudah diverifikasi
- CI: 47 tes Rust lulus, `cargo check --features android` dan clippy lulus; build arm64-v8a + armeabi-v7a sukses.
- CI job `java`: `javac -Xlint:all` dan 109 pemeriksaan `SelfTest` lulus (diverifikasi ulang di setiap push).
- `Native.java` dijalankan memanggil `.so` Rust: kebijakan, layout PIN/minus, saran kosong untuk password, ekspor/impor/hapus kata, emoji, palet, parser menolak data rusak, undo/redo (emoji UTF-16, tab di teks), geser, clipboard (TTL dan teks dari app lain), migrasi tema.
- Wiring app: `YinlinIME` memakai `CoreKeyboardView` + `CoreKeyboardController`; pratinjau di `SettingsActivity` memakai controller yang sama dengan `EditText` sebagai editor; `.so` dibangun di CI `build.yml`.

## Belum diverifikasi
- Tampilan dan sentuhan di perangkat: belum dicoba (View digambar manual; ukuran font, haptic, dan kenyamanan ketik perlu dicek di HP).
- Belum ada: TalkBack/aksesibilitas, kategori dan riwayat emoji, pembersihan clipboard saat layar mati, label aksesibilitas.
- Kamus bawaan baru ±240 kata sebagai contoh; batas saran sudah ada tapi belum diukur dengan kamus ribuan kata asli di HP.
- Fitur versi lama yang belum pindah: latar gambar, 8 tema (sekarang 3), pengaturan ukuran/jarak/lengkung tombol, baris angka, popup tombol, long-press simbol, riwayat clipboard 20 item, dan tips TalkBack. Pengaturan yang tidak dipakai sudah dihapus agar tidak menyesatkan.
