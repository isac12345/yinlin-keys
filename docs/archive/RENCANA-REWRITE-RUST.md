# Laporan Rencana Perombakan Yinlin Keys ke Rust

Tanggal: 2026-12-08
Repo: isac12345/yinlin-keys
Status: tahap A (undo/redo, geser spasi, clipboard) dan tahap B (view keyboard) selesai. YinlinIME dan pratinjau pengaturan sudah memakai mesin baru; build APK lewat CI menyertakan .so Rust. Uji di HP menyusul.

## 0. Status rilis

Status: v2 inti selesai dan dirilis sebagai `v2.0` pada 2026-12-09; perbaikan caps lock dirilis sebagai `v2.1`.

- APK terbaru: `YinlinKeys-2.1.apk`, 841 KB (861.206 byte), SHA256
  `33b71c76cf95fad13a24ac23e00a75eb019a2382988095e08d7f82cc10b4b9a5`.
- Rilis GitHub: https://github.com/isac12345/yinlin-keys/releases/tag/v2.1
- Rilis sebelumnya: https://github.com/isac12345/yinlin-keys/releases/tag/v2.0
- Sudah ada: saran kata, panel alat (undo/redo/salin/potong/tempel), emoji,
  tema Terang/Gelap/AMOLED/Yinlin (latar fan art Yinlin), getar dan suara,
  satu tangan, mode privat, label Enter, geser spasi, spasi di kolom
  alamat/pencarian browser, migrasi tema lama.
- Belum ada dan sengaja ditunda: latar dari foto galeri, 8 tema lama,
  pengaturan ukuran/jarak tombol, baris angka, simbol tahan, popup tombol,
  riwayat clipboard 20 item, TalkBack.
- Verifikasi: 109 pemeriksaan logika lulus, 48 tes Rust lulus, CI build APK
  sukses, terpasang dan diuji di satu perangkat (720x1600, Android 14).
  Belum diuji di 3 perangkat seperti kriteria rencana.
- Catatan: definisi selesai v1 di bagian 15 belum terpenuhi untuk instrumented
  test, screenshot test, dan uji 3 perangkat. Rilis 2.0 dan 2.1 sudah publik, tetapi
  verifikasinya belum seluas yang direncanakan.

## 1. Ringkasan keputusan

- Bahasa: hybrid. Kotlin tipis untuk InputMethodService dan InputConnection, Rust untuk kamus, prediksi, pembelajaran kata, dan text shortcut.
- Alasan: Android mewajibkan keyboard berupa InputMethodService, yang hanya tersedia di Java/Kotlin. Rust tidak bisa menggantikannya langsung. Full Rust berarti render sendiri lewat SurfaceView plus JNI, risikonya tinggi untuk versi pertama.
- Rendering tetap di Android View/Canvas. Rust tidak dipanggil per frame, supaya latency ketikan tetap rendah.
- minSdk 21, targetSdk 35.
- ABI pertama: arm64-v8a. armeabi-v7a menyusul kalau masih dibutuhkan.
- Tema: 3 tema netral (Terang, Gelap, AMOLED) plus dynamic color opsional.
- Kamus: AOSP Indonesia + Inggris. Ukuran APK naik wajar, target di bawah 500 KB.
- Gesture typing, cloud sync, dan AI tidak masuk versi pertama.

## 2. Audit kondisi sekarang

Fakta dari repo:

- 2.016 baris Java di 5 file: YinlinIME, KeyboardView, SettingsActivity, Prefs, Dict.
- Keyboard digambar langsung di satu View, tanpa XML layout. Pendekatan ini sudah hemat dan dipertahankan.
- APK 161 KB menurut README. minSdk 21, targetSdk 34, versionName 1.0.
- 8 tema. Default ungu: latar #1A1030, aksen #B061FF.
- Input angka hanya berpindah ke halaman simbol (M_SYM). Belum ada numpad khusus.
- Password: saran kata disembunyikan. Clipboard belum dipastikan ikut disembunyikan.
- Landscape: hanya tinggi tombol dikali 0.8. Belum ada layout khusus, belum atur insets, belum atur extract mode.
- Tes: hanya DictTest. Belum ada tes IME, rotasi, tema, atau input type.
- CI sudah menjalankan unit test. Belum ada cek ukuran APK, lint, atau tes emulator.
- Privasi dasar sudah bagus: tanpa izin INTERNET, allowBackup false.
- Clipboard menyimpan 20 item di memori selama keyboard hidup.

## 3. Tanya jawab dan keputusan

T: Kenapa tidak full Rust?
J: InputMethodService adalah API Android Java/Kotlin. Rust bisa menjadi mesin di belakangnya, tetapi tidak bisa menjadi service itu sendiri. Hybrid adalah jalur yang paling kecil risikonya.

T: Apakah tetap ringan dan smooth?
J: Ya, kalau Rust hanya menangani kamus dan prediksi, dan rendering tetap di Canvas. Target: cold start di bawah 150 ms, latency tombol di bawah 16 ms, memori di bawah 40 MB.

T: Temanya jangan AI slop.
J: Default ungu dihapus. Ganti dengan 3 tema netral, satu aksen, tanpa gradasi, tanpa blur, tanpa kaca. Kontras minimal WCAG AA.

T: Landscape dan portrait belum diatur.
J: Ditambahkan onConfigurationChanged, onComputeInsets, WindowInsets, layout landscape 3 baris, dan mode satu tangan.

T: Keyboard angka belum menyesuaikan aplikasi.
J: Dibuat matriks input type: angka bulat, desimal, bertanda, telepon, tanggal/waktu, email, URL, dan password.

T: Fitur apa yang bikin orang mau pakai?
J: Lihat bagian 5. Posisi produk: keyboard kecil, tanpa internet, dwibahasa Indonesia-Inggris, dan enak dipakai satu tangan.

T: Laporan ditaruh di mana?
J: File ini, di repo yinlin-keys.

## 4. Arsitektur hybrid

Bagian Kotlin/Java:

- InputMethodService dan lifecycle: onCreate, onStartInput, onStartInputView, onFinishInput, onFinishInputView.
- InputConnection: commitText, setComposingText, deleteSurroundingText, sendKeyEvent fallback.
- EditorInfo: inputType, imeOptions, aksi Enter.
- ClipboardManager, Vibrator, AudioManager.
- SettingsActivity dan penyimpanan preferensi.
- Jembatan JNI ke Rust.

Bagian Rust:

- Kamus kata Indonesia dan Inggris.
- Trie atau struktur cepat untuk pencarian awalan.
- Prediksi kata berikutnya (bigram) dan frekuensi.
- Pembelajaran kata lokal, opt-in, bisa dihapus.
- Text shortcut dan ekspansi.
- Peringkat saran.

Aturan integrasi:

- Satu panggilan JNI per kata atau per perubahan konteks, bukan per frame.
- JNI memakai crate jni atau UniFFI. API dijaga kecil dan stabil.
- panic=abort, LTO, opt-level=z, strip.
- Build native lewat cargo-ndk di GitHub Actions. Tidak build di HP.
- .so harus selaras 16 KB untuk Android 15.
- Target ukuran APK v1: di bawah 500 KB.

Kalau nanti ingin UI Rust penuh, itu eksperimen terpisah. Bukan jalur v1.

## 5. Fitur pembeda

Posisi produk: keyboard terkecil yang benar-benar privat, dwibahasa, dan nyaman satu tangan.

P0, wajib untuk versi pertama:

1. Mode privat yang terlihat.
   - Indikator perisai saat field password atau mode privat.
   - Tanpa saran, tanpa clipboard, tanpa pembelajaran saat password.
   - Clipboard otomatis dibersihkan saat layar mati atau mode privat aktif.
   - Pembelajaran kata lokal bisa dimatikan dan dihapus semua.

2. Numpad dan input type yang benar.
   - Angka bulat, desimal, minus, telepon, tanggal/waktu.
   - Layout email dan URL dengan tombol @, titik, dan garis miring.
   - Tombol Enter mengikuti aksi aplikasi: Go, Search, Send, Next, Done.

3. Satu tangan dan landscape rapi.
   - Mode satu tangan kiri/kanan, lebar 85 persen.
   - Landscape 3 baris, tinggi maksimal 45 persen layar.
   - Insets untuk gesture navigation dan layar berlubang.
   - Extract mode dimatikan kecuali terpaksa.

4. Dwibahasa Indonesia-Inggris otomatis.
   - Saran kata dan bigram dari dua bahasa tanpa tombol ganti.
   - Kamus slang umum Indonesia: gw, gak, udah, banget, dll.
   - Tombol bahasa tetap ada sebagai cadangan.

5. Tema minimal.
   - Terang, Gelap, AMOLED. Ikut mode sistem.
   - Dynamic color Android 12+ sebagai opsi.
   - Satu aksen netral, radius 8dp, target sentuh minimal 44dp.
   - Pemeriksaan kontras untuk background foto.

6. Alat edit teks.
   - Geser spasi untuk pindah kursor.
   - Mode seleksi dan select all.
   - Undo/redo beberapa langkah.
   - Copy, cut, paste, dan hapus kata.

7. Emoji search offline.
   - Cari emoji dengan kata Indonesia dan Inggris.
   - Emoji terakhir dipakai, tanpa internet.

P1, setelah v1 stabil:

- Text shortcut: ketik @mail menjadi alamat email. Import/export lokal.
- Clipboard pin, cari, dan masa kedaluwarsa.
- Layout coding: Ctrl, Tab, panah, dan simbol cepat. Opsional.
- Kaomoji.
- Statistik ketikan lokal, opsional.

P2, jangan dulu:

- Gesture typing.
- Floating keyboard.
- Sinkronisasi cloud.
- AI, terjemahan, atau prediksi berbasis server.
- Toko tema.

## 6. Matriks input type

- TYPE_CLASS_TEXT, variasi normal: layout QWERTY, saran aktif.
- TYPE_TEXT_VARIATION_EMAIL_ADDRESS: tombol @ dan titik, saran nonaktif.
- TYPE_TEXT_VARIATION_URI: tombol garis miring, titik, dan .com.
- Password, visible password, web password: mode privat penuh.
- TYPE_CLASS_NUMBER: numpad, tanpa saran.
- TYPE_NUMBER_FLAG_DECIMAL: tombol koma atau titik sesuai locale.
- TYPE_NUMBER_FLAG_SIGNED: tombol minus.
- TYPE_NUMBER_VARIATION_PASSWORD: numpad privat.
- TYPE_CLASS_PHONE: tombol +, *, #.
- TYPE_CLASS_DATETIME: tanggal dan waktu, tombol pemisah.
- IME_ACTION_*: label Enter sesuai aksi.
- IME_FLAG_NO_EXTRACT_UI dan NO_ENTER_ACTION: dihormati.

## 7. Orientasi dan insets

- onConfigurationChanged menghitung ulang layout tanpa membuat ulang service.
- onComputeInsets melaporkan area sentuh dengan benar.
- Portrait: bar saran 32dp, 4 baris tombol.
- Landscape: bar saran 24dp, 3 baris, padding samping, tinggi maksimal 45 persen.
- Mode satu tangan: geser kiri atau kanan, lebar 85 persen.
- Layar lipat dan multi-window: layout dihitung dari ukuran window, bukan ukuran layar.

## 8. Desain

Token warna:

- Terang: bg #F6F6F3, key #FFFFFF, text #1B1C1E, accent #3B6EF5.
- Gelap: bg #111214, key #1D1F23, text #ECEDEF, accent #7AA2FF.
- AMOLED: bg #000000, key #121212, text #F2F2F2, accent #9DB8FF.

Aturan:

- Tanpa gradasi, blur, kaca, atau ungu neon.
- Radius 8dp. Label tombol 18sp. Saran 14sp.
- Kontras teks minimal 4.5:1.
- Animasi tekan singkat, tanpa efek berlebihan.
- Tema adat dikurangi dari 8 menjadi 3 preset. Background foto tetap ada sebagai opsi lanjutan dengan pemeriksaan kontras.

## 9. Privasi

- Tetap tanpa izin INTERNET.
- allowBackup false.
- Password: tanpa saran, tanpa clipboard, tanpa pembelajaran.
- Clipboard history opt-in, maksimal 20 item, dibersihkan saat layar mati.
- Pembelajaran kata lokal: opt-in, bisa diekspor dan dihapus.
- Tidak ada log teks yang diketik. Log crash hanya lokal.
- Background foto diambil lewat SAF, diperkecil saat decode, tanpa izin storage.

## 10. Performa dan ukuran

Target v1:

- Cold start di bawah 150 ms.
- Latency tombol di bawah 16 ms.
- Memori di bawah 40 MB.
- APK di bawah 500 KB.
- Tidak ada alokasi baru di jalur draw.

Cara:

- Preload kamus di background setelah service hidup.
- Hindari JNI per frame.
- Baseline profile untuk start dan input.
- Ukur dengan Macrobenchmark dan log internal.
- Cek ukuran APK dan alignment 16 KB di CI.

## 11. Tes dan CI

- Unit test JVM: kamus, state machine input, shortcut, migrasi preferensi.
- Instrumentation test: lifecycle IME, semua input type, rotasi, password, clipboard.
- Screenshot test: 3 tema x 2 orientasi x input type utama.
- Matriks API: 21, 26, 33, 35.
- Emulator di CI untuk instrumented test.
- Rust: cargo test, clippy, fmt, cross-compile arm64.
- Pemeriksaan ukuran APK dan 16 KB.
- Lint dan release signing guard yang sudah ada dipertahankan.
- Smoke test manual di minimal 3 perangkat sebelum rilis.

## 12. Rencana fase

Fase 0, keputusan dan desain:

- Bekukan scope v1.
- Finalkan token warna dan layout.
- Finalkan pilihan kamus dan lisensi.
- Kriteria lulus: dokumen ini disetujui.

Fase 1, shell dan input:

- Refactor service Kotlin.
- Matriks input type dan numpad.
- Orientasi, insets, satu tangan.
- Mode privat dan clipboard.
- Kriteria lulus: semua input type dan rotasi lolos tes manual.

Fase 2, mesin Rust:

- Kamus ID+EN, trie, bigram.
- Pembelajaran lokal opt-in.
- Text shortcut.
- JNI dan build CI.
- Kriteria lulus: saran dan prediksi lebih baik dari versi Java, tanpa crash.

Fase 3, tampilan dan fitur:

- 3 tema, dynamic color.
- Alat edit teks.
- Emoji search.
- Kriteria lulus: screenshot test lolos, kontras lolos.

Fase 4, rilis:

- Performance, ukuran, tes perangkat.
- Migrasi preferensi dari versi Java.
- Rilis dengan keystore yang sama.
- Kriteria lulus: APK di bawah 500 KB, tanpa crash di 3 perangkat.

## 13. Risiko

- Bug JNI bisa mematikan IME. Wajib ada fallback ke jalur Kotlin dan penanganan exception.
- Ukuran APK naik karena .so. Harus diukur sejak fase 2.
- Lisensi kamus AOSP harus dicantumkan.
- Fragmentasi Android 5 sampai 15. Tes matriks API wajib.
- Scope creep: gesture typing dan fitur AI ditunda.
- Kehilangan preferensi lama saat migrasi. Baca SharedPreferences "yk" dan petakan.
- Update harus memakai keystore yang sama supaya bisa menimpa instalasi lama.

## 14. Pertanyaan terbuka

- minSdk tetap 21 atau naik ke 26?
- Perlu armeabi-v7a atau arm64 saja?
- Kamus AOSP ID+EN diterima, walau APK naik 1-2 MB?
- Mode satu tangan cukup, atau perlu split keyboard?
- Layout coding perlu di v1 atau nanti?
- Rilis juga ke F-Droid atau GitHub saja?

## 15. Definisi selesai v1

- Semua input type di bagian 6 berfungsi.
- Rotasi dan satu tangan berfungsi tanpa layout rusak.
- Mode privat tidak menampilkan saran atau clipboard.
- 3 tema lolos pemeriksaan kontras.
- Unit test, instrumented test, dan screenshot test lolos.
- APK di bawah 500 KB.
- Tidak ada crash di 3 perangkat.
- README dan RELEASE_NOTES diperbarui.

## 16. Catatan starshore

Starshore masuk fase berikutnya setelah keyboard stabil. Pola yang sama: audit dulu, tentukan batas Rust vs Kotlin, baru rencanakan. Laporan ini tidak mencakup starshore.
