# Changelog

Semua perubahan penting proyek ini dicatat di berkas ini.
Format mengikuti [Keep a Changelog](https://keepachangelog.com/).

## [Unreleased]

## [0.2.2] - 2026-11-30

### Fixed

- **Streaming Drive masih lag sesudah cache v0.2.1** (laporan owner
  2026-11-30: "mendingan dikit, masih lag"). Dua penyebab tersisa
  diobati: (1) unduhan blok di v0.2.1 tetap serial — kini blok yang
  diminta memicu **prefetch paralel 4 blok berikutnya** (4 sambungan
  Drive bersamaan) dan unduhan tidak lagi memegang kunci cache selama
  mengunduh (penunggu blok sama menunggu satu hasil yang sama);
  (2) sambungan HTTPS ke Drive kini **dipakai ulang** antarblok
  (aliran ditutup, bukan `disconnect()`) sehingga tak ada jabat tangan
  TLS baru per blok. Mode folder lokal tidak berubah.

## [0.2.1] - 2026-11-30

### Fixed

- **Lag parah streaming Google Drive** (laporan uji perangkat owner
  2026-11-30, v0.2.0): penyebabnya setiap potongan kecil bacaan PPSSPP
  menjadi satu perjalanan HTTPS sendiri ke Drive. Kini berkas Drive
  diambil per **blok 1 MiB** ke cache ingatan LRU (plafon ±48 MiB),
  potongan kecil dilayani dari cache, dan **blok berikutnya diunduh
  diam-diam lebih dulu** (prefetch) karena bacaan game kebanyakan
  berurutan. Mode folder lokal tidak berubah.

## [0.2.0] - 2026-11-30

### Added

- Sumber game **Google Drive** (perintah owner 2026-11-30): tombol
  **Login Google Drive** memakai AuthorizationClient Google Play services
  dengan izin baca-saja (`drive.readonly`). Sesudah login, daftar game
  dibaca dari Drive API v3 (folder Drive menjadi folder di daftar PPSSPP;
  nama yang bertabrakan diberi akhiran " (2)"), dan isi berkas diambil
  per-Range dari Drive lalu diteruskan ke PPSSPP sebagai jawaban 206 —
  berkas tidak diunduh utuh. Token hanya disimpan di ingatan (±50 menit)
  dan diperbarui diam-diam; mode folder lokal SAF tetap tersedia dan
  menjadi sumber aktif lagi bila pengguna memilih folder atau keluar Drive.
- Syarat satu kali dari owner (lihat README): proyek Google Cloud dengan
  Drive API aktif + OAuth client Android untuk paket
  `com.tasirin.discserver` dan sidik jari SHA-1 sertifikat rilis —
  tanpa itu Google menolak login.

## [0.1.0] - 2026-11-11

### Added

- Rilis pertama Tasirin Disc Server: server Remote Disc Streaming yang
  kompatibel dengan PPSSPP, berdiri sendiri tanpa PPSSPP di perangkat server.
- Pemilih folder game via SAF (Storage Access Framework); memindai berkas
  `.iso`, `.cso`, `.chd`, `.pbp`, `.ppdmp` termasuk subfolder (maks 4 tingkat).
- Server HTTP peniru protokol PPSSPP: daftar game teks polos di `/`,
  `HEAD` untuk ukuran berkas, dan `GET` dengan `Range` bytes (206) —
  tanpa Range dibalas 418 persis seperti server bawaan PPSSPP.
- Layanan latar depan (foreground service) dengan notifikasi tetap;
  port bawaan 51234 dengan cadangan port berikutnya bila sibuk.
- Pendaftaran otomatis ke server penemuan PPSSPP (report.ppsspp.org) tiap
  ±60 detik agar "Browse games" bisa menemukan server ini; jalur manual
  IP + port tetap tersedia dan didokumentasikan di aplikasi.
- Tema terang biru-putih; dukungan Android 5.0 (API 21) ke atas.
- Build & rilis lewat GitHub Actions; APK rilis ditandatangani keystore
  tetap dari secret repo.
