# Document Reader

Aplikasi Android yang sangat ringan untuk **membaca** dokumen. Ukurannya sekitar 150 KB dan bisa dipakai tanpa internet. Aplikasi ini dibuat supaya tetap lancar di HP spesifikasi rendah.

## Cara mengunduh dan memasang

1. Buka halaman rilis: **[github.com/tsdlanm/document_reader/releases/latest](https://github.com/tsdlanm/document_reader/releases/latest)**
2. Di bagian **Assets**, ketuk file **PembacaDokumen-v1.2.apk** (nama versinya mengikuti rilis terbaru) untuk mengunduhnya.
3. Buka file yang sudah diunduh, lalu ketuk **Pasang** (*Install*).
4. Kalau HP menolak dengan pesan *instal dari sumber tidak dikenal*, ketuk **Pengaturan** pada pesan itu dan izinkan untuk browser atau pengelola file yang Anda pakai. Izin ini bisa dicabut lagi setelah selesai.

**Memperbarui dari v1.2 atau yang lebih baru.** Unduh APK versi terbaru dan pasang di atas versi yang sudah ada agar daftar file terbaru tetap tersedia.

**Pergantian kunci.** Jika versi lama memakai kunci pengembangan dan APK baru memakai kunci rilis pribadi, Android akan menolak pembaruan langsung. Menghapus aplikasi lama sebelum memasang APK baru akan menghapus data lokal aplikasi, termasuk daftar file terbaru.

## Membuat APK rilis

Jalankan `./gradlew assembleRelease` (Windows PowerShell memakai `.\gradlew.bat assembleRelease`). Gradle mencari `keystore.properties` di direktori proyek, lalu di `~/.android/document-reader-release/`. File ini berisi `storeFile` (jalur ke keystore), `storePassword`, `keyAlias`, dan `keyPassword`. Simpan cadangan terenkripsi keystore dan konfigurasi di luar Git. Gunakan kembali kunci yang sama untuk pembaruan.

Tanpa konfigurasi kunci, Gradle menghasilkan `app-release-unsigned.apk`. Untuk pengujian tanpa kunci rilis, gunakan `assembleDebug`.

## File yang bisa dibuka

| Jenis | Format |
|---|---|
| PDF | `.pdf` |
| Word | `.docx` (ditampilkan per halaman seperti di Word) |
| Excel | `.xlsx` |
| PowerPoint | `.pptx` (slide ditampilkan berurutan ke bawah) |

Format lama `.doc`, `.xls`, dan `.ppt` belum bisa dibuka. Simpan ulang dulu dari Office sebagai `.docx`, `.xlsx`, atau `.pptx`.

## Kebutuhan

- Android 6.0 atau lebih baru.

## Cara membuka file

- **Dari aplikasi:** ketuk **Buka file**, lalu pilih dokumennya. File yang pernah dibuka akan muncul di daftar terbaru.
- **Dari aplikasi lain** (WhatsApp, Gmail, pengelola file): ketuk file tersebut, lalu pilih **Pembaca Dokumen** (di HP berbahasa Inggris: *Document Reader*) dari daftar aplikasi.

## Cara memakai

**Semua dokumen**
- Geser ke atas atau ke bawah untuk pindah halaman.
- Cubit dengan dua jari untuk memperbesar atau memperkecil.
- Ketuk dua kali untuk zoom cepat.
- Ketuk **Ke halaman** untuk langsung lompat ke nomor halaman tertentu.

**Word dan PowerPoint**
- Tekan lama pada tulisan untuk memblok teks, lalu pilih **Salin**.
- Menu â‹® â†’ **Mode baca**: teks ditampilkan mengalir mengikuti lebar layar, lebih nyaman dibaca di HP. Pilih **Tampilan halaman** untuk kembali.

**Excel**
- Ketuk sebuah sel: isinya muncul di bagian bawah layar.
- Ketuk bagian bawah itu untuk melihat isi lengkapnya. Teksnya bisa diblok, atau ketuk **Salin**.
- Tekan lama pada sel untuk langsung menyalin isinya.
- Pindah sheet lewat tab di bagian paling bawah.
- Tombol **Kembali** menutup tampilan isi sel terlebih dahulu sebelum keluar dari file.

## Catatan

- Saat pertama kali dipakai dengan koneksi internet, aplikasi mengunduh sekali font yang mirip Calibri, Times New Roman, dan Arial lewat layanan font Google. Setelah itu tampilan dokumen lebih mirip aslinya. Tanpa internet, aplikasi tetap bisa dipakai dengan font bawaan HP.
- Aplikasi ini hanya untuk membaca. Dokumen tidak bisa diedit.
- Yang belum ditampilkan: grafik (chart) Excel dan PowerPoint, animasi slide, serta gambar berformat EMF/WMF.
