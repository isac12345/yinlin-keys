# yinlin-core

Inti keyboard Yinlin dalam Rust: kecil, tanpa internet, dwibahasa ID+EN.

## Isi

| Modul | Fungsi |
|---|---|
| `input_type` | Baca Android InputType → jenis kolom + kebijakan (privat, saran, belajar, clipboard) |
| `layout` | Huruf, simbol, numpad, desimal, telepon, tanggal/waktu, email, URL; landscape; satu tangan |
| `privacy` | Auto-bersih clipboard (`ClipboardGuard`); password = mode privat |
| `dict` | Saran kata ID+EN+slang, belajar kata, ekspor/impor |
| `emoji` | 1923 emoji (semua yang fully-qualified tanpa varian warna kulit) per kategori, riwayat 24 terakhir, cari offline multi-kata Indonesia/Inggris |
| `edit` | Undo/redo berbasis operasi, geser spasi untuk kursor |
| `theme` | Terang, Gelap, AMOLED (tanpa gradasi, tanpa ungu) dan Yinlin; warna state tekan/aksen/petunjuk diturunkan di sini, kontras teruji untuk tiap state |
| `motion` | Kurva dan state animasi (tekan, percikan, popup, saran, panel emoji, crossfade tema, fling); Java hanya menggambar |
| `smart` | Aturan ketik pintar: awal kalimat dan dua spasi jadi titik |
| `jni_bridge` | Fungsi JNI (fitur `android`) |

## Tes
```
cargo test
```
Semua tes lulus di CI (lihat hasil terakhir di tab Actions): matriks input type, layout (spasi 50% di semua layout, long-press, `.com`), emoji (data lengkap, kategori, riwayat, cari multi-kata), animasi (`motion`), aturan ketik pintar, cache layout, kontras tema di semua state, undo/redo UTF-16, privasi, dan pemeriksaan bahwa semua kode sumber ASCII.

## Build Android
```
rustup target add aarch64-linux-android armv7-linux-androideabi
cargo install cargo-ndk
cargo ndk -t arm64-v8a -t armeabi-v7a -o app/src/main/jniLibs build --release --features android
```
Sumber Java ada di satu tempat saja: `app/src/main/java/com/yinlin/keys/` (proyek Java murni, tanpa Kotlin). **Paket `com.yinlin.keys`**; kalau berubah, ganti
`package` di Java dan awalan `Java_com_yinlin_keys_Native_` di `src/jni_bridge.rs`.

## Tahap B: view keyboard (Java, `app/src/main/java/com/yinlin/keys/`)
Kelas keyboard berawalan `Core`: `CoreKeyboardView`, `CoreKeyboardController`, `CoreKeyboardListener`,
`CoreKeyGeometry`, `CoreCursorMover`, `CoreAndroidEnv`, plus `Native` (jembatan JNI). `KeyboardView.java` lama sudah dihapus.
Folder `android/` hanya berisi `run-selftest.sh` dan `test/` (SelfTest dan stub Color); skrip menyalin Java dari folder app ke folder sementara.

| File | Fungsi |
|---|---|
| `CoreKeyboardView` | View Canvas: tombol dari layout Rust, label Enter (Kirim/Cari/...), strip 4 mode: saran, panel alat (Undo, Redo, Semua, Salin, Potong, Tempel), pencarian emoji, perisai mode privat; panel emoji berupa grid per kategori (tab bisa digeser, gulir dengan fling); popup tekan-lama; animasi dari Rust (tekan, percikan kilat ungu, popup, saran, panel emoji, crossfade tema); latar Yinlin didekode dengan `inSampleSize` di thread lain dan di-cache; multi-sentuh, tahan Backspace, geser spasi, getar efek klik bawaan Android dan suara klik; `onDraw` tidak membuat objek |
| `CoreKeyboardController` | Perekat Native + InputConnection: ketik, hapus (emoji utuh), Enter sesuai aksi IME, shift sekali/kunci, huruf besar otomatis (tidak di tengah kata, setelah tanda hubung atau emoji), dua spasi jadi titik, simbol, saran, undo/redo, salin/potong/tempel, panel dan pencarian emoji, kata belajar, clipboard |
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
Pengaturan: `ctl.setOneHand(0|1|2)`, `ctl.setTheme(0..3)`, `ctl.setAutoCapitalize(boolean)`, `ctl.setDoubleSpacePeriod(boolean)`, `ctl.setAutoClearClipboard(boolean)`, `ctl.forgetLearnedData()`; di view: `setPopupEnabled`, `setLongPressMs`, `setHintsEnabled`, `refreshMotionSetting()` (animasi mati bila skala durasi animasi sistem 0).
Kata belajar otomatis diimpor di konstruktor controller dan disimpan saat `onFinishInput`.

Perilaku:
- **Strip:** saran kata muncul saat mengetik; tombol "..." di kanan membuka panel alat dan otomatis tertutup saat saran muncul. Tombol alat dan toggle disembunyikan jika lebar keyboard < 260dp.
- **Emoji:** tombol emoji di baris bawah membuka panel: grid emoji per kategori (Populer, Wajah, Orang, Hewan/Alam, Makanan, Aktivitas, Perjalanan, Benda, Simbol, Bendera), tab di atas, geser kiri/kanan untuk ganti tab, gulir ke bawah. Ketuk untuk menyisipkan tanpa mengetik; 24 emoji terakhir tampil di awal tab Populer dan tersimpan. Di panel, spasi dan hapus tetap mengedit editor, "ABC" menutup panel. Tombol "Cari" (opsional) membuka pencarian: huruf masuk ke kotak kueri di strip, kueri boleh beberapa kata (id dan en), ketuk hasil untuk menyisipkan; hapus pada kueri kosong kembali ke panel, Enter menutup. Tidak tersedia di kolom privat.
- **Tekan lama:** tahan tombol untuk karakter lain (baris atas = angka 1-0, `,` = `!`, `.` = `?`, simbol punya pilihan sendiri); pada kolom email/URL, tahan titik untuk `.com`, `.co.id`, `.id`, `.net`, `.org` (juga di halaman simbol). Tombol yang punya pilihan mengetik karakter utamanya saat jari diangkat.
- **Ketik pintar** (hanya kolom teks biasa tanpa NO_SUGGESTIONS): dua ketukan spasi (<= 500 ms) setelah kata menjadi ". ", dan huruf pertama kalimat otomatis besar.
- **Salin/Potong/Tempel:** lewat clipboard sistem dan dicatat untuk undo (tempel dibaca lewat `Env.readClipboard`, bukan menu konteks, supaya bisa di-undo). Tidak tersedia di kolom privat. Salin/potong butuh teks terpilih; pakai "Semua" dulu jika perlu.
- **Pilih semua** tidak menghapus riwayat undo.
- **Undo** dikosongkan jika seleksi/teks berubah di luar IME. Update seleksi dari edit IME sendiri dikenali lewat antrean harapan (update antara dan gabungan).
- **Password/PIN:** tanpa saran, tanpa undo, tanpa alat, tanpa emoji, perisai tampil.
- **Clipboard:** hapus otomatis 30 detik MATI secara default (salinan biasa tidak boleh hilang sendiri); aktifkan lewat `setAutoClearClipboard(true)`. Hanya berjalan selama proses keyboard hidup.
- `swipeFeed` menghasilkan karakter; `CoreCursorMover` mengubahnya ke code point.

Tes logika di JVM: `ANDROID_JAR=... android/run-selftest.sh` (218 pemeriksaan: ketik/auto-caps, update seleksi tertunda dan duplikat, ketukan luar, emoji UTF-16, geser spasi, password/PIN, ganti seleksi, saran, Enter dan labelnya, clipboard, salin/potong/tempel, pilih semua, panel dan pencarian emoji, riwayat emoji, spasi 50% dan long-press di semua layout, geometri popup dan panel, dua spasi jadi titik, caps lock, animasi Rust, shift, kata belajar, geometri strip, satu tangan). Skrip menyalin Java dari `app/src/main/java/com/yinlin/keys/` (tanpa `YinlinIME` dan `SettingsActivity` yang butuh `R`) ke folder sementara. Stub `android.graphics.Color` disertakan di `android/test/stub/`.

## Sudah diverifikasi
- CI: tes Rust, `cargo check --features android` dan clippy lulus; build arm64-v8a + armeabi-v7a sukses.
- CI job `java`: `javac -Xlint:all` dan 218 pemeriksaan `SelfTest` lulus (diverifikasi ulang di setiap push).
- `Native.java` dijalankan memanggil `.so` Rust: kebijakan, layout PIN/minus, saran kosong untuk password, ekspor/impor/hapus kata, emoji, palet, parser menolak data rusak, undo/redo (emoji UTF-16, tab di teks), geser, clipboard (TTL dan teks dari app lain), migrasi tema.
- Wiring app: `YinlinIME` memakai `CoreKeyboardView` + `CoreKeyboardController`; pratinjau di `SettingsActivity` memakai controller yang sama dengan `EditText` sebagai editor; `.so` dibangun di CI `build.yml`.

## Belum diverifikasi
- Tampilan dan sentuhan di perangkat: belum dicoba (View digambar manual; ukuran font, haptic, dan kenyamanan ketik perlu dicek di HP).
- Belum ada: TalkBack/aksesibilitas, pembersihan clipboard saat layar mati, label aksesibilitas.
- Belum diuji di HP: kehalusan animasi (target 60 fps) dan getaran, penempatan popup tekan-lama, rendering font emoji di grid, memori/alokasi nyata, latar Yinlin di itel P65, deteksi animasi sistem mati.
- Kamus bawaan baru ±240 kata sebagai contoh; batas saran sudah ada tapi belum diukur dengan kamus ribuan kata asli di HP.
- Fitur versi lama yang belum pindah: 8 tema (sekarang 4), pengaturan ukuran/jarak/lengkung tombol, baris angka, riwayat clipboard 20 item, dan tips TalkBack. Pengaturan yang tidak dipakai sudah dihapus agar tidak menyesatkan.

## Data emoji dan lisensi
`data/emoji.tsv` dibuat oleh `tools/gen_emoji.py` dari Unicode `emoji-test.txt` (hanya status fully-qualified, tanpa varian warna kulit) dan anotasi CLDR (`cldr-annotations-full` dan `-derived-full`, bahasa `id` dan `en`) untuk kata kunci. 122 baris lama tetap di atas (itu yang tampil di Populer).
Data Unicode dan CLDR (c) Unicode, Inc., dipakai di bawah Unicode License v3; teks lengkap di `data/UNICODE-LICENSE.txt`. Sumber: https://unicode.org/Public/emoji/ dan https://github.com/unicode-org/cldr-json.
