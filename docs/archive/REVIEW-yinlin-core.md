# Review crate yinlin-core

Tanggal: 2026-12-08
Sumber: /sdcard/Download/1DMP/General/yinlin.zip (20 KB, 15 file, 1.238 baris)
Repo tujuan: isac12345/yinlin-keys
Metode: review statis. Tidak build dan tidak menjalankan cargo test di HP.
Jumlah tes dihitung: 28. Eksekusi tidak diulang.

## Putusan

Ini prototipe inti yang bagus, bukan hasil yang siap dipasang. Logika input type,
layout, kamus, dan tema sudah masuk akal dan punya tes. Tetapi ada tiga blocker
yang membuat crate ini belum bisa dipakai IME:

1. Nama paket JNI tidak cocok dengan aplikasi.
2. Proyek Yinlin 100 persen Java, sedangkan jembatannya Kotlin.
3. Profil rilis memakai panic=abort, sehingga satu panic mematikan seluruh IME.

Setelah tiga blocker itu, masih ada bug fungsional dan celah privasi yang harus
diperbaiki sebelum fitur baru ditambah.

## Yang sudah bagus

- Matriks input type sudah mencakup teks, multiline, password, angka, desimal,
  telepon, email, URL, tanggal, waktu, dan datetime.
- Password mematikan saran, belajar kata, dan chip clipboard di lapisan policy.
- Layout memakai format kabel sederhana dan ada tes bentuk wire.
- Ada data landscape dan satu tangan (78 persen, rata kiri atau kanan).
- Kamus mendukung awalan, frekuensi, kata belajar, ekspor, dan impor.
- Pencarian emoji memakai kata Indonesia dan Inggris.
- Undo/redo berbasis operasi dan geser spasi sudah dirancang.
- Tema Terang, Gelap, AMOLED memakai warna rata, tanpa gradasi.
- 28 tes tersebar di semua modul.
- Tanpa dependency berat. Profil rilis memakai LTO, opt-level z, dan strip.

## Blocker

### 1. Paket JNI salah

Fakta:

- Aplikasi memakai `com.yinlin.keys` (lihat `YinlinIME.java:1` dan
  `app/build.gradle`: namespace dan applicationId).
- Crate memakai `id.yinlin.keys` (`android/Native.kt:1`) dan awalan
  `Java_id_yinlin_keys_Native_` (`src/jni_bridge.rs:36`, `:41`, `:58`, `:71`,
  `:83`, `:96`).

Akibat:

- Kalau `Native.kt` disalin apa adanya, pemanggilan pertama gagal dengan
  `UnsatisfiedLinkError`.
- Kalau paket Kotlin diubah ke `com.yinlin.keys` tetapi awalan Rust tidak,
  hasilnya sama.

Perbaikan:

- Ganti paket menjadi `com.yinlin.keys`.
- Ganti semua awalan JNI menjadi `Java_com_yinlin_keys_Native_`.
- Jangan mengganti applicationId aplikasi. Itu membuat aplikasi baru dan
  memutus update dari instalasi lama.
- Tambah tes instrumentasi yang memanggil `nativePolicy` dan `nativeLayout`
  di perangkat.

### 2. Proyek Java, jembatan Kotlin

Fakta:

- `build.gradle` hanya memakai plugin `com.android.application`.
- Tidak ada plugin Kotlin dan tidak ada dependency Kotlin.
- README proyek menyebut "Pure Java, no libraries".
- `android/Native.kt` adalah Kotlin dan belum pernah dikompilasi.

Akibat:

- Menyalin `Native.kt` ke modul app tidak akan menghasilkan apa pun. File itu
  tidak ikut dikompilasi tanpa plugin Kotlin.
- Menambah Kotlin menambah stdlib, mengubah build, dan menghilangkan klaim
  "pure Java".

Perbaikan yang disarankan:

- Port 40 baris itu ke Java: `Native.java`, `KeySpec.java`, `LayoutSpec.java`,
  dan parser layout. Ini menjaga proyek tetap Java dan ukuran tetap kecil.
- Kalau tetap memilih Kotlin, tambahkan plugin Kotlin, stdlib, dan aturan
  ProGuard untuk kelas dengan native method di task terpisah.

### 3. panic=abort

Fakta:

- `Cargo.toml:22` memakai `panic = "abort"` di profil rilis.

Akibat:

- Satu panic di Rust mematikan proses aplikasi. Untuk keyboard, ini berarti
  keyboard hilang di tengah mengetik.
- `catch_unwind` tidak bisa dipakai. Tidak ada kesempatan mengembalikan nilai
  error atau jatuh ke jalur Java.

Perbaikan:

- Hapus `panic = "abort"`.
- Bungkus setiap fungsi JNI dengan `catch_unwind(AssertUnwindSafe(...))`.
- Kalau panic, kembalikan 0 atau string kosong, jangan biarkan unwind melewati
  batas FFI.
- Jalur Kotlin atau Java wajib punya fallback.

## Bug fungsional

### 4. Password angka mendapat layout QWERTY

Fakta:

- `src/input_type.rs:39-45`: kelas angka dengan variasi password (0x10)
  dipetakan ke `FieldKind::Password`.
- `src/layout.rs:101-108`: `Password` masuk ke `Alpha`, bukan `Numpad`.
- Tes hanya memeriksa jenis field, bukan layout.

Akibat:

- Kolom PIN atau password angka menampilkan keyboard huruf penuh.

Perbaikan:

- Tambah `FieldKind::NumberPassword`, atau flag `numeric` di `Policy`.
- Petakan ke `LayoutKind::Numpad`.
- Tes: `Engine::layout(0x2 | 0x10)` harus `Numpad`, bukan `Alpha`.

### 5. Angka bertanda tidak punya tombol minus

Fakta:

- Tidak ada penanganan `TYPE_NUMBER_FLAG_SIGNED` (0x1000).
- Layout Numpad dan Decimal tidak punya tombol minus.

Akibat:

- Kolom suhu, saldo, atau koordinat tidak bisa mengetik angka negatif.

Perbaikan:

- Tambah flag signed di `Policy` atau `FieldKind`.
- Tambah tombol minus di Numpad dan Decimal saat signed aktif.
- Tes untuk angka, desimal, dan gabungan keduanya.

### 6. Kata belajar hilang saat proses mati dan tidak bisa dihapus

Fakta:

- `Dictionary` hanya hidup di memori.
- `export_learned` dan `import_learned` ada (`src/dict.rs:60-78`), tetapi tidak
  diekspos ke JNI.
- `forget_learned` juga tidak diekspos.
- `nativeLearn` hanya menambah kata.

Akibat:

- Klaim "belajar dari ketikan" hanya berlaku sampai proses keyboard dimatikan.
- Janji privasi "hapus semua kata belajar" belum bisa dilakukan dari UI.

Perbaikan:

- Tambah `nativeExportLearned`, `nativeImportLearned`, `nativeForgetLearned`.
- Simpan hasil ekspor di SharedPreferences atau file kecil.
- Muat saat service dibuat, simpan saat service dimatikan atau berkala.
- Tambah tes ekspor-impor dan tes hapus.

### 7. Clipboard guard hanya berbasis waktu

Fakta:

- `src/privacy.rs:4-30` hanya menyimpan timestamp.
- Tidak ada identitas isi clipboard.
- Guard ini juga belum diekspos ke JNI.

Akibat:

- Kalau Kotlin memanggil `should_clear` lalu mengosongkan clipboard, teks yang
  barusan disalin dari aplikasi lain ikut terhapus.
- Kalau guard tidak dipanggil, fitur "pembersih clipboard otomatis" tidak
  berjalan sama sekali.

Perbaikan:

- Simpan fingerprint isi yang disalin keyboard (hash atau teks).
- Kosongkan hanya kalau isi clipboard sekarang masih sama.
- Hanya aktif di kolom privat atau saat pengguna mengaktifkannya.
- Tes: salin A lewat keyboard, salin B dari aplikasi lain, A tidak boleh
  menghapus B.

### 8. Offset undo/redo memakai karakter, Android memakai UTF-16

Fakta:

- `src/edit.rs:2` menyatakan posisi dihitung dalam karakter.
- Android `InputConnection` memakai indeks UTF-16.
- Emoji adalah surrogate pair, jadi satu emoji dihitung satu karakter di Rust
  tetapi dua unit di Android.

Akibat:

- Undo/redo dan geser spasi bisa memotong atau menggeser teks di sekitar emoji.

Perbaikan:

- Tambah helper Kotlin untuk konversi offset UTF-16 ke karakter dan sebaliknya.
- Tes dengan teks "a[emoji]b" di beberapa posisi.
- Alternatif: ubah `Edit` agar memakai satuan UTF-16, tetapi itu lebih rumit di
  Rust karena string disimpan UTF-8.

### 9. Palette dikirim sebagai desimal u32

Fakta:

- `src/theme.rs:28-50` memakai nilai ARGB u32.
- `src/jni_bridge.rs:94-99` mengirimnya sebagai desimal, misalnya 4281282541.
- `android/Native.kt` belum punya parser palette.

Akibat:

- Kalau Kotlin memakai `toInt()`, nilai di atas 2.147.483.647 melempar
  `NumberFormatException`.

Perbaikan:

- Kirim sebagai hex `#AARRGGBB`, atau
- Parse dengan `toLong().toInt()` dan tambah tes parser.

### 10. Parser layout tidak tahan input kosong atau rusak

Fakta:

- `android/Native.kt:30-39` langsung mengakses `lines[0]`, `h[1]`, `h[2]`,
  `h[3]`, dan `f[2]`.
- `src/jni_bridge.rs:22-24` bisa mengembalikan null kalau `new_string` gagal.
- `nativeLayout` dideklarasikan sebagai `String` non-null di Kotlin.

Akibat:

- Layout kosong, null, atau format berubah membuat IME crash saat mulai input.

Perbaikan:

- `nativeLayout` harus nullable.
- `parseLayout` mengembalikan null kalau jumlah baris atau kolom tidak valid.
- View memakai layout Java lama sebagai fallback.
- Tambah tes parser: kosong, hanya header, baris tanpa 3 kolom, dan normal.

### 11. Tidak ada fallback saat library gagal dimuat

Fakta:

- `android/Native.kt:6` memanggil `System.loadLibrary` tanpa penanganan.
- Tidak ada flag `available`.

Akibat:

- File .so hilang, ABI tidak cocok, atau library korup membuat
  `UnsatisfiedLinkError`. Keyboard tidak bisa dipakai.

Perbaikan:

- Bungkus dengan `runCatching`.
- Tambah `available: Boolean`.
- Semua pemanggilan native dicek.
- Fallback ke `Dict` dan `KeyboardView` Java yang sudah ada.
- Tes instrumentasi tanpa library untuk memastikan fallback hidup.

### 12. Saran kata akan melambat dengan kamus 1-2 MB

Fakta:

- `src/dict.rs:80-115` mengumpulkan semua kata berawalan ke HashMap, lalu
  mengurutkan semuanya.
- Dipanggil setiap perubahan awalan.
- Kamus sekarang 242 kata. Kamus nyata bisa puluhan ribu kata.

Akibat:

- Awalan pendek seperti "a" bisa mencocokkan ribuan kata dan membuat UI tersendat,
  apalagi kalau dipanggil di main thread lewat JNI.

Perbaikan:

- Batasi kandidat, misalnya 256 kata pertama, atau pakai heap top-k.
- Muat kamus di background saat service dibuat, bukan pada panggilan pertama.
- Benchmark dengan kamus 50 ribu kata.

### 13. Kontras aksen tema Terang di bawah WCAG AA

Fakta:

- Aksen Terang #2F6FED di latar #F2F3F5 menghasilkan kontras 4.10:1.
- Target teks normal 4.5:1.
- Tes kontras hanya memeriksa teks terhadap key, key special, dan background.
  Aksen tidak diuji.

Akibat:

- Teks atau label berwarna aksen di latar terang sulit dibaca.

Perbaikan:

- Gelapkan aksen Terang, misalnya #1F5FE0 (5.02:1).
- Atau pakai aksen hanya untuk teks besar dan ikon.
- Tambah tes `contrast(accent, background) >= 4.5`.

### 14. Kolom pencarian belajar query pengguna

Fakta:

- `TYPE_TEXT_VARIATION_FILTER` (0xB0) dipetakan ke `FieldKind::Text`.
- `Policy.suggestions` dan `Policy.learn` menjadi true.
- Belum ada opsi belajar opt-in di core.

Akibat:

- Query pencarian pengguna bisa masuk kamus belajar. Ini tidak sesuai dengan
  janji privasi dan bisa membocorkan kebiasaan pengguna di file preferensi.

Perbaikan:

- Matikan `learn` untuk FILTER.
- Jadikan belajar kata opt-in secara global, bukan default.
- Tes policy untuk FILTER, email, URL, dan password.

### 15. Migrasi tema lama tidak aman

Fakta:

- `Prefs.java:8-31` punya 8 tema dan menyimpan indeks 0-7.
- `Theme::from_index` hanya mengenal 0 Terang, 1 Gelap, 2 AMOLED, sisanya
  jatuh ke Terang.

Akibat:

- Pengguna lama dengan tema 0 (Yinlin), 1 (Terang), 2 (Gelap), atau 3-7 akan
  melihat tema berubah setelah update. Tema 3-7 jatuh ke Terang.

Perbaikan:

- Pakai kunci preferensi baru untuk tema baru.
- Atau buat tabel migrasi eksplisit dari 8 tema lama ke 3 tema baru.
- Tes migrasi semua nilai 0-7.

### 16. Alignment 16 KB dan ABI belum dijaga

Fakta:

- Tidak ada linker flag khusus di crate.
- Perintah build hanya arm64-v8a dan armeabi-v7a.
- Emulator CI biasanya x86_64 dan tidak punya .so.
- Android 15 dengan halaman 16 KB membutuhkan .so yang selaras.

Akibat:

- Aplikasi bisa gagal memuat library di perangkat Android 15 tertentu.
- Tes instrumentasi di emulator x86_64 gagal karena tidak ada library.

Perbaikan:

- Pakai NDK r28 atau tambah `-Wl,-z,max-page-size=16384`.
- Build x86_64 khusus untuk emulator tes.
- Kalau hanya arm64, pasang `abiFilters` dan fallback untuk perangkat 32-bit.
- Cek `readelf -l` di CI.

## Temuan kecil

- `src/layout.rs`: tinggi tombol landscape 40dp, di bawah target sentuh 44-48dp.
- `android/Native.kt`: tidak ada `@Keep` atau aturan ProGuard eksplisit. Default
  Android biasanya menjaga native method, tetapi tambahkan aturan eksplisit.
- `src/dict.rs:63-78`: impor kata tidak memvalidasi isi seperti `learn`.
- `src/emoji.rs`: 38 emoji masih terlalu sedikit untuk klaim "cari emoji".
- `Cargo.toml`: belum ada `rust-version`; `OnceLock` butuh Rust 1.70+.
- README: klaim target di bawah 500 KB belum realistis dengan .so 473 KB
  (x86_64) ditambah kamus 1-2 MB. Ukuran APK lama 161 KB akan naik.
- README belum menyebut lisensi dan asal data words.tsv dan emoji.tsv.
- Tidak ada workflow CI untuk cargo test, clippy, cross-compile, dan cek 16 KB.
- Belum ada tes JNI sama sekali. 28 tes hanya host.

## Urutan perbaikan yang disarankan

1. Blocker 1-3: paket, Java/Kotlin, panic.
2. Bug 4-11: layout angka, persistensi, clipboard, offset, palette, parser,
   fallback.
3. Bug 12-16: performa kamus, kontras, privasi filter, migrasi tema, 16 KB.
4. Baru setelah itu pilih fitur berikutnya.

## Jawaban untuk pilihan A-D

- D sudah selesai: ini hasil review-nya.
- Jangan pilih B atau C dulu. B akan membangun view di atas jembatan yang masih
  salah paket dan belum punya fallback. C akan memperbesar kamus di atas
  algoritma saran yang belum dibatasi.
- Setelah blocker dan bug di atas beres, pilih A: ekspos undo/redo, geser spasi,
  dan clipboard. Itu melengkapi cerita privasi dan editing, dan permukaannya
  kecil.
- B dikerjakan setelah A, sebagai tugas terpisah bersama agent APK.
- C dikerjakan terakhir, setelah lisensi data jelas dan performa saran terukur.

## Yang tidak diverifikasi

- Tidak ada build Android, tidak ada cargo test ulang, tidak ada emulator.
- Kode Kotlin belum dikompilasi.
- Ukuran .so arm64 belum diukur.
- Klaim 28 tes lulus diterima dari penulis crate; jumlah tesnya cocok, tetapi
  eksekusinya tidak saya ulangi karena aturan no-build di HP.

## Verifikasi ronde 2

Tanggal: 2026-12-08
Sumber: yinlin.zip versi baru. 15 file, 1.562 baris. Tetap review statis.

### Yang terbukti

- Paket Java dan sembilan awalan JNI sekarang `com.yinlin.keys` dan
  `Java_com_yinlin_keys_Native_`.
- `Native.kt` sudah diganti `android/Native.java`. Ada fallback untuk library
  gagal dimuat, layout rusak, dan palet gagal.
- `panic = "abort"` sudah hilang. Setiap fungsi JNI dibungkus `catch_unwind`,
  dan kegagalan policy mengembalikan bit privat.
- Password angka memakai numpad, dan angka bertanda mendapat tombol minus.
- Ekspor, impor, dan hapus kata belajar sudah diekspos ke JNI.
- Pembersih clipboard membandingkan hash isi, bukan hanya waktu.
- Undo/redo dan geser spasi memakai satuan UTF-16, dengan tes emoji.
- Palet dikirim sebagai `#AARRGGBB`, dan parser Java menolak data rusak.
- Jumlah tes sekarang 36, cocok dengan klaim.

### Yang belum beres dari review lama

- Aksen tema Terang masih `#2F6FED` di latar `#F2F3F5`. Kontras 4.10:1, masih
  di bawah 4.5:1. Tes kontras aksen belum ditambahkan.
- `TYPE_TEXT_VARIATION_FILTER` (0xB0) masih mendapat saran dan belajar kata.
  Privasi kolom pencarian belum diperbaiki.
- Migrasi delapan tema lama ke tiga tema baru belum ada. Pengguna lama bisa
  melihat tema berubah setelah update.
- `suggest` masih memasukkan semua kata berawalan ke HashMap lalu mengurutkan
  semuanya. Ini diketahui penulis dan belum diperbaiki.
- Alignment 16 KB, build arm64/armv7, ukuran `.so`, dan perilaku di perangkat
  belum diuji.
- Penyimpanan kata belajar ke SharedPreferences dan tombol hapusnya di UI masih
  tugas sisi Java.

### Putusan

Pilih A: ekspos undo/redo, geser spasi, dan pembersih clipboard ke JNI beserta
sisi Java-nya. Sebelum atau bersama A, selesaikan tiga perbaikan kecil: kontras
aksen Terang, matikan belajar untuk kolom pencarian, dan tabel migrasi tema.

B bukan pilihan fitur. Build arm64 lewat CI harus jalan paralel dengan A, bukan
dipilih sebagai pengganti. C dikerjakan sebelum kamus diperbesar, bukan sekarang.
D menunggu A dan build CI selesai.

## Verifikasi ronde 3

Tanggal: 2026-12-08
Sumber: yinlin.zip 27.530 byte, 15 file, 1.949 baris. Tetap review statis.
Crate sudah masuk repo di `rust/yinlin-core/`.

### Terbukti di CI

- Workflow: `.github/workflows/rust-core.yml`, commit `4ba64fb`.
- Run `47982838780` sukses.
- 46 tes lulus. `cargo check --features android` dan clippy juga lulus.
- arm64-v8a: 446.688 byte (436 KiB).
- armeabi-v7a: 301.336 byte (294 KiB).
- Semua segmen LOAD arm64 selaras 0x4000, jadi siap untuk halaman 16 KB.
- 19 simbol `Java_com_yinlin_keys_Native_*` ditemukan di `.so` arm64, cocok
  dengan 19 deklarasi native di `Native.java`.
- Artifact `.so` disimpan 14 hari oleh GitHub Actions.

### Yang diverifikasi

- Aksen Terang `#1A56C8`: 5,89:1 di latar, 6,54:1 di tombol, 4,69:1 di latar
  tema Terang lama. Tes aksen minimal 4,5:1 ada untuk tiga tema.
- FILTER: saran tetap tampil, belajar kata dimatikan.
- Saran dibatasi 20 hasil dan 4000 entri per permintaan.
- Undo/redo, geser spasi, clipboard, dan migrasi tema sudah ada di JNI dan Java.
- Password dan PIN tidak dicatat, dan riwayatnya dibersihkan.
- Delapan warna latar tema lama dipetakan dengan benar. Tes untuk kedelapan
  warna ditambahkan di repo:

| Indeks lama | Tema lama | Warna latar | Tema baru |
|---|---|---|---|
| 0 | Yinlin | `#1A1030` | Gelap (1) |
| 1 | Terang | `#D5DBE2` | Terang (0) |
| 2 | Gelap | `#1A2027` | Gelap (1) |
| 3 | Laut | `#0D3846` | Gelap (1) |
| 4 | Hutan | `#1F2E24` | Gelap (1) |
| 5 | Amoled | `#000000` | AMOLED (2) |
| 6 | Sakura | `#F3D9E1` | Terang (0) |
| 7 | Pasir | `#E6DCC8` | Terang (0) |

- Fallback aksen di `Native.java` sudah diperbaiki dari `#2F6FED` ke `#1A56C8`.

### Catatan tahap A

- `recordEdit` hanya mencatat edit yang dilakukan IME. Panggil `resetField` di
  `onStartInput`. Pertimbangkan juga memanggilnya saat seleksi berubah di luar
  IME, supaya undo tidak memakai posisi lama.
- `swipeFeed` mengembalikan jumlah karakter, bukan unit UTF-16. Sisi Java harus
  memakai `offsetByCodePoints` agar emoji tidak terbelah.
- `clipShouldClear` harus dipanggil berkala. Kalau proses keyboard mati,
  clipboard tidak dibersihkan.
- `push` pada `suggest` masih mengalokasikan String per kandidat dan mengurutkan
  top-k setiap sisipan. Aman untuk 4000 entri, tetapi masih bisa dioptimalkan.
- Migrasi tema lebih aman lewat tabel indeks lama, karena `Prefs` sudah menyimpan
  indeks. Pemetaan lewat warna sekarang benar untuk delapan tema, tetapi lebih
  rapuh kalau warna lama berubah.

### Putusan

C selesai. Berikutnya B: tulis view keyboard di Java memakai layout Rust, lalu
sambungkan ke `YinlinIME`. A tidak perlu karena crate sudah masuk repo. D sudah
selesai dengan review ini.

## Ronde 4 - tahap B (view keyboard)

Tanggal: 2026-12-08

### Yang diperiksa

- `Native.java` di zip identik dengan repo (md5 `a76a301a1ed58eb43a0d136ab7dfd1ad`), jadi salinan tahap B tidak menimpa perubahan repo.
- Crate di zip berisi 45 tes; repo punya satu tes tambahan `legacy_eight_backgrounds`, total 46.
- Enam file Java baru, `run-selftest.sh`, dan `SelfTest.java` disalin ke `rust/yinlin-core/android/`.

### Yang diperbaiki

- `run-selftest.sh` tidak bisa jalan sendiri: ia mewajibkan `STUB_DIR` berisi `android.graphics.Color`, tetapi stub itu tidak ada di zip. Ditambahkan `android/test/stub/android/graphics/Color.java` dan script mengompilasinya sendiri.
- `javac -Xlint:all` masih memberi satu peringatan `rawtypes` di `SelfTest.java` (`new Class[]`). Diperbaiki menjadi `new Class<?>[]`.
- Job `java` ditambahkan ke `.github/workflows/rust-core.yml`: build `.so` host, siapkan `android.jar` API 33, kompilasi `-Xlint:all`, jalankan SelfTest.

### Hasil CI

- Run `48043899495` (commit `a73dd04`): job test, java, android arm64-v8a, dan android armeabi-v7a semuanya sukses.
- Log SelfTest: `pass=58 fail=0`.
- Sebelum perbaikan `rawtypes`, `javac` memberi 1 peringatan; run berikutnya memastikan 0 peringatan.

### Temuan untuk wiring

- `KeyboardView` baru bentrok nama dengan `app/src/main/java/com/yinlin/keys/KeyboardView.java` lama (956 baris). `YinlinIME` lama mengimplementasikan `KeyboardView.Listener`, dan `SettingsActivity` memakai `new KeyboardView(this, P)`. Jangan salin buta; ganti nama view baru atau rewrite service lebih dulu.
- IME harus memakai `onStartInputView`; `KeyboardController.onStartInput` sudah menangani `EditorInfo`.
- Belum ada panel emoji, TalkBack, tombol salin, dan label Enter dinamis.
- Pembersih clipboard belum pernah aktif karena UI belum punya tombol salin; fitur ini tidur sampai tombol itu ada.
- Insets/navigation bar dan mode fullscreen landscape belum diatur view baru; wajib dicek di HP.
- `.so` belum masuk APK: `app/build.gradle` belum punya `jniLibs` atau langkah cargo-ndk di `build.yml`.

### Putusan

C selesai dan terverifikasi di CI. Berikutnya wiring ke `YinlinIME` (Fase 1), bukan A/B dulu.

## Ronde 5: wiring ke app

### Yang dikerjakan

- `YinlinIME` sekarang tipis: membuat `CoreKeyboardView` + `CoreKeyboardController` di `onCreateInputView`, meneruskan `onStartInputView`, `onFinishInput`, `onUpdateSelection`, `onConfigurationChanged`, dan `onDestroy`. `onEvaluateFullscreenMode` selalu false.
- `SettingsActivity` memakai mesin yang sama untuk pratinjau: `BaseInputConnection` dengan `getEditable()` diarahkan ke `EditText`, plus override `performContextMenuAction` untuk Pilih semua. Pengaturan langsung berlaku tanpa membuat view kedua.
- Pengaturan yang tidak lagi dipakai mesin baru dihapus supaya tidak menyesatkan: latar foto, ukuran keyboard, tempel otomatis, transparansi/lengkung/jarak tombol, jarak bawah, waktu tahan, kekuatan getar, baris angka, popup tombol, petunjuk tahan, huruf tebal.
- Pengaturan yang tersisa: tema (Terang/Gelap/AMOLED), saran kata, getar, suara klik, satu tangan kiri/kanan, hapus kata belajar, reset.
- Migrasi tema memakai penanda `theme_v2`: indeks lama 0-7 dipetakan sekali lewat `Native.migrateTheme`, jadi tema lama tidak salah dibaca sebagai indeks baru.
- `app/proguard-rules.pro` menjaga kelas `Native` agar nama method JNI tidak diobfuscate.
- `.github/workflows/build.yml` membangun `.so` arm64-v8a + armeabi-v7a sebelum Gradle, lalu APK release memuat `jniLibs`.
- `versionCode` naik ke 2, `versionName` 2.0-uji.

### Verifikasi lokal

- Semua Java app dikompilasi dengan `javac` terhadap `android.jar` API 33 asli (tanpa error).
- Modul Java + `SelfTest` dikompilasi dengan `-Xlint:all` (hanya peringatan `this-escape` dari javac 21 lokal; CI memakai Java 17).
- `build.yml` lolos parse YAML.

### Catatan

- Pratinjau pengaturan memakai `BaseInputConnection`; Pilih semua butuh override karena implementasi dasar mengembalikan false.
- Keyboard lama (`KeyboardView.java`) tetap disimpan tetapi tidak dipakai, menunggu fitur yang belum pindah: latar foto, riwayat clipboard, long-press simbol, popup tombol.

### Hasil CI wiring (commit 7e733bd)

- Run `48049233154` (Build Rust core): semua job sukses; SelfTest `pass=100 fail=0`.
- Run `48049233099` (Build APK): sukses; `cargo ndk` menyalin `.so` ke `jniLibs`, Gradle release sukses.
- APK 499 KB berisi `lib/arm64-v8a/libyinlin_core.so` dan `lib/armeabi-v7a/libyinlin_core.so`; 19 simbol `Java_com_yinlin_keys_Native_*` ada di arm64.
- SHA256 APK uji: `70a8b12ebdc2b8eae2b7755726327d6c7c55abe497318cdf6db8a05c6c68122a`.

## Ronde 6: perbaikan dari uji HP

### Bug yang diperbaiki

- **Redo mati setelah undo.** Aplikasi mengirim update seleksi duplikat setelah undo; controller menganggapnya gerakan dari luar lalu menghapus riwayat. Sekarang update dengan posisi yang sama diabaikan. Tes: `redo survives duplicate update`.
- **Teks lama tidak bisa dihapus di Termux.** Termux memakai `BaseInputConnection` yang mengosongkan editable setelah commit dan tidak mengisi seleksi awal. Backspace di posisi 0 dulu langsung berhenti. Sekarang tetap mengirim `deleteSurroundingText(1, 0)`; Termux menerjemahkannya jadi KEYCODE_DEL. Tes: `backspace works without initial selection`, `backspace keeps working at zero`.
- **Caps lock menyala tanpa diminta.** Auto-caps memakai `shiftState = 1`, sehingga satu ketukan shift naik ke 2 (kunci). Sekarang auto-caps punya flag `autoShift` sendiri: ketukan pertama mematikan, ketukan berikutnya baru sekali/kunci. Layout dan ikon memakai `displayShift()`.
- **Getar dan suara.** Getar memakai `Vibrator` satu kali 4-40 ms (slider "Lama getar"), bukan `performHapticFeedback`. Suara memakai `FX_KEYPRESS_STANDARD`, dengan `ToneGenerator` cadangan bila efek sistem dimatikan; generator dilepas di `onDetachedFromWindow`.
- Label panel alat menjadi Undo/Redo.

### Verifikasi

- CI `Build Rust core` run `48055386650`: sukses semua job; SelfTest `pass=107 fail=0`.
- CI `Build APK` run `48055386728`: sukses.
- APK 500 KB, SHA256 `0f7c3d3627f326810a04608bdc8acf0c8b72512be6747309bf1b9e04290d466a`.
- Terpasang di HP uji sebagai versionCode 2, versionName 2.0-uji; IME tetap default.

### Ukuran performa di HP uji (720x1600, density 280)

- `dumpsys gfxinfo` saat mengetuk pratinjau: 27 frame, 0 janky, p50 9 ms, p90 14 ms, p99 17 ms.
- Buka Pengaturan dari proses mati: 897 ms; saat proses hidup: 0 ms.
- PSS aplikasi + Pengaturan terbuka: sekitar 59,5 MB (bukan khusus keyboard).
- APK 500 KB: `classes.dex` 41 KB, `libyinlin_core.so` arm64 450 KB + armv7 304 KB.

### Ronde 7: getar lebih terasa

- Pemeriksaan `dumpsys vibrator_manager`: motor HP uji tidak punya kontrol amplitudo
  (`mCapabilities=[ON_CALLBACK]`, `mSupportedPrimitives=[]`). Getaran 40 ms sudah
  amplitudo penuh; durasi slider 4-40 ms tidak bisa membuatnya lebih kuat.
- Perbaikan: Android 10+ memakai efek bawaan `VibrationEffect.EFFECT_HEAVY_CLICK`
  (pola pabrik 59 ms, lebih padat daripada getaran datar 40 ms). Android 8-9 tetap
  memakai one-shot dengan durasi dari pengaturan; Android 7 ke bawah memakai
  `vibrate(ms)`.
- Slider "Lama getar" hanya ditampilkan di Android 9 ke bawah karena efek bawaan
  Android 10+ tidak memakai durasi.
- Bukti di HP: `dumpsys vibrator_manager` mencatat
  `Prebaked{effect=HEAVY_CLICK, strength=MEDIUM}` dari `opPkg=com.yinlin.keys`,
  59 ms, status finished.
- CI run `48057725297` (Rust core) dan `48057725061` (APK) sukses.
- APK baru: 500 KB, SHA256 `8ee14f2a9fd3bee34ff95674db0126c1f95544356349cf6cad5d572675803e87`.

### Ronde 8: tema Yinlin dengan gambar asli

- Tema keempat `Theme::Yinlin` (indeks 3): latar `#120A1E`, tombol `#241436`,
  tombol khusus `#35204D`, teks `#F1E7FF`, aksen emas `#E8C15A`. Kontras teks
  terhadap tombol 14,3 dan aksen terhadap latar 11,2; tes batas 7,0 dan 4,5 lulus.
- Gambar latar memakai fan art Yinlin dari Pinterest, disimpan di
  `app/src/main/res/drawable-nodpi/yinlin_bg.jpg` (1080x1920, 340 KB). Aplikasi
  memuatnya lewat `CoreKeyboardView.setWallpaperRes`; modul tidak memakai `R`
  aplikasi. Gambar dipotong selebar papan dengan fokus 28% dari atas, diberi
  lapisan gelap 47% dan gradasi bawah agar teks tetap terbaca. Tombol Yinlin
  dibuat 69% opasitas supaya gambar terlihat di sela dan di bawah tombol.
- Bila gambar gagal dimuat, tema memakai latar gambar kode lama (gradasi ungu,
  benang boneka, kilat) sebagai cadangan.
- Tes Rust baru: `yinlin_is_violet_with_gold`; tes aksen biru dibatasi ke tiga
  tema netral. Semua tes kontras dan migrasi tetap lulus.
- Bukti di HP: tema dipilih, papan tombol menampilkan gambar Yinlin di Termux;
  tangkapan layar diperiksa langsung.
- CI run `48070580414` (Rust core) dan `48070580283` (APK) sukses.

### Ronde 9: spasi di kolom alamat/pencarian browser

- Penyebab: kolom alamat/pencarian browser melaporkan variasi URI, sehingga
  layout memakai baris `FieldKind::Url` yang berisi `/`, `.`, dan `.com` tanpa
  tombol spasi. Pengguna tidak bisa mengetik pencarian beberapa kata.
- Perbaikan: baris URL sekarang berisi `?123`, `/`, spasi (bobot 30), `.`, `.com`,
  dan Enter. Kunci `.com` tetap ada.
- Tes `email_and_url_keys` diubah: layout URL wajib punya `Action::Space`.
- CI run `48206142656`: 48 tes Rust lulus, SelfTest `pass=107 fail=0`.
- CI run `48206169081` (tag v2.0): APK sukses.

### Rilis v2.0

- APK `YinlinKeys-2.0.apk`, 861.175 byte (841 KB), SHA256
  `975647d2a695894f3803aed14dde1a034f4b2ac72a3110859a1891bb013ccbb8`.
- Rilis: https://github.com/isac12345/yinlin-keys/releases/tag/v2.0
- Sumber fan art: Pinterest, nama pembuat tidak diketahui. Kredit dan tautan
  gambar dicantumkan di README. Yinlin dan Wuthering Waves milik Kuro Games.

### Ronde 10: caps lock nyangkut

- Gejala: huruf pertama benar besar, tetapi sisa kata tetap besar walau pengguna
  tidak menekan shift. Beberapa aplikasi terus melaporkan mode caps setelah huruf
  pertama, jadi `applyAutoCaps` menyalakan auto-shift lagi di tengah kata.
- Perbaikan 1: layout dihitung ulang segera setelah auto-shift turun. Sebelumnya
  status shift turun tetapi tombol tetap menampilkan huruf besar.
- Perbaikan 2: mode caps dari aplikasi diabaikan bila huruf tepat sebelum kursor
  masih huruf (atau `'` / `_`). Kursor di awal kata atau setelah spasi tetap
  memakai mode caps dari aplikasi.
- Tes baru di SelfTest: aplikasi palsu yang selalu melapor caps; setelah "Hai"
  shift harus 0 dan baris pertama layout "q". Jumlah pemeriksaan 107 -> 109.
- CI `48212855307`: 48 tes Rust lulus, SelfTest `pass=109 fail=0`.
- CI `48213180952` (tag v2.1): APK sukses.
- Rilis v2.1: `YinlinKeys-2.1.apk`, 861.206 byte, SHA256
  `33b71c76cf95fad13a24ac23e00a75eb019a2382988095e08d7f82cc10b4b9a5`.
  Terpasang di HP uji sebagai versionCode 4, versionName 2.1.
