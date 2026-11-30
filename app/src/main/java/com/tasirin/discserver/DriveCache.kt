package com.tasirin.discserver

import android.content.Context

// Cache blok untuk berkas Google Drive — obat lag streaming Drive
// (uji perangkat owner 2026-11-30: tanpa cache, lag parah).
//
// Masalahnya: PPSSPP membaca disc dalam potongan-potongan kecil, dan
// tanpa cache SETIAP potongan = satu perjalanan HTTPS ke Drive
// (ratusan milidetik). Padahal bacaan game kebanyakan berurutan.
// Solusinya: Drive diambil per blok 1 MiB; potongan kecil dilayani dari
// blok yang sudah ada di ingatan, dan blok berikutnya diunduh diam-diam
// sebelum diminta (prefetch 1 blok ke depan).
object DriveCache {

    private const val UKURAN_BLOK = 1024 * 1024 // 1 MiB
    private const val MAKS_BLOK = 48 // plafon ±48 MiB di ingatan

    private val kunci = Object()

    // LRU sederhana (accessOrder=true): entri paling lama tak dipakai
    // dibuang lebih dulu saat jumlah blok melewati plafon.
    private val cache = LinkedHashMap<String, ByteArray>(64, 0.75f, true)

    // Baca tepat rentang [awal, akhir] dari berkas Drive. null bila gagal.
    fun baca(
        context: Context,
        driveId: String,
        ukuranFile: Long,
        awal: Long,
        akhir: Long
    ): ByteArray? {
        val panjang = (akhir - awal + 1).toInt()
        val hasil = ByteArray(panjang)
        var posisi = awal
        var tulis = 0
        while (posisi <= akhir) {
            val idx = posisi / UKURAN_BLOK
            val blok = blok(context, driveId, ukuranFile, idx, true) ?: return null
            val offset = (posisi - idx * UKURAN_BLOK).toInt()
            if (offset >= blok.size) return null
            val salin = minOf(blok.size - offset, panjang - tulis)
            System.arraycopy(blok, offset, hasil, tulis, salin)
            tulis += salin
            posisi += salin
        }
        return hasil
    }

    // Satu blok 1 MiB (dari cache bila ada; unduh bila belum).
    // izinkanPrefetch=true pada jalur permintaan asli: sesudah blok ini
    // diambil dari Drive, blok berikutnya diunduh di utas latar.
    private fun blok(
        context: Context,
        driveId: String,
        ukuranFile: Long,
        idx: Long,
        izinkanPrefetch: Boolean
    ): ByteArray? {
        val awalBlok = idx * UKURAN_BLOK
        if (awalBlok >= ukuranFile) return null
        val kunciBlok = "$driveId:$idx"
        synchronized(kunci) {
            cache[kunciBlok]?.let { return it }
        }
        val akhirBlok = minOf(awalBlok + UKURAN_BLOK - 1, ukuranFile - 1)
        // Unduh di dalam kunci: permintaan PPSSPP nyaris selalu serial,
        // dan ini mencegah blok yang sama diunduh dua kali bersamaan.
        val data: ByteArray?
        synchronized(kunci) {
            cache[kunciBlok]?.let { return it }
            data = unduhDenganTokenSegar(context, driveId, awalBlok, akhirBlok)
            if (data != null) {
                cache[kunciBlok] = data
                while (cache.size > MAKS_BLOK) {
                    cache.remove(cache.keys.iterator().next())
                }
            }
        }
        if (data != null && izinkanPrefetch) {
            val berikut = idx + 1
            if (berikut * UKURAN_BLOK < ukuranFile) {
                Thread {
                    try {
                        blok(context, driveId, ukuranFile, berikut, false)
                    } catch (e: Exception) {
                        // Prefetch gagal tidak apa-apa; jalur asli akan mencoba lagi.
                    }
                }.start()
            }
        }
        return data
    }

    // Unduh satu potongan; bila token ditolak (kedaluwarsa), buang token,
    // minta yang segar, lalu coba sekali lagi.
    private fun unduhDenganTokenSegar(
        context: Context,
        driveId: String,
        awal: Long,
        akhir: Long
    ): ByteArray? {
        var token = DriveAuth.tokenBlocking(context)
        var data = token?.let { DriveClient.unduhPotongan(it, driveId, awal, akhir) }
        if (data == null) {
            DriveAuth.hapus()
            token = DriveAuth.tokenBlocking(context)
            data = token?.let { DriveClient.unduhPotongan(it, driveId, awal, akhir) }
        }
        return data
    }
}
