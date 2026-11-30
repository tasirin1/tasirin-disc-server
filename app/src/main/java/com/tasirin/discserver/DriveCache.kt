package com.tasirin.discserver

import android.content.Context
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

// Cache blok untuk berkas Google Drive — obat lag streaming Drive.
//
// Riwayat:
// - v0.2.0 tanpa cache: lag parah (setiap potongan kecil = 1 HTTPS).
// - v0.2.1 cache blok 1 MiB + prefetch 1 blok serial: mendingan dikit,
//   masih lag (laporan owner 2026-11-30) — karena unduhan blok tetap
//   satu per satu: total kecepatan = kecepatan satu sambungan Drive.
// - v0.2.2: unduhan TIDAK lagi memegang kunci selama mengunduh (blok
//   yang sama ditunggu bersama lewat CompletableFuture), dan sesudah
//   blok yang diminta masuk, 4 blok berikutnya diunduh PARALEL di utas
//   latar — bacaan game yang berurutan tiba di cache yang sudah siap.
object DriveCache {

    private const val UKURAN_BLOK = 1024 * 1024 // 1 MiB
    private const val MAKS_BLOK = 48 // plafon ±48 MiB di ingatan
    private const val JENDELA_PREFETCH = 4 // blok sesudah blok yang diminta

    private val kunci = Object()

    // LRU sederhana (accessOrder=true): yang paling lama tak dipakai
    // dibuang lebih dulu saat melewati plafon.
    private val cache = LinkedHashMap<String, ByteArray>(64, 0.75f, true)

    // Blok yang sedang diunduh siapa pun: penunggu lain menunggu hasil
    // yang sama, bukan mengunduh ulang.
    private val sedangDiunduh = HashMap<String, CompletableFuture<ByteArray?>>()

    private val poolPrefetch = Executors.newFixedThreadPool(4)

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

    // Satu blok 1 MiB. Pengunduh mengunduh di utasnya sendiri TANPA
    // memegang kunci; penunggu blok yang sama menunggu futurenya.
    // asli=true (permintaan PPSSPP langsung): sesudah berhasil, jadwalkan
    // prefetch paralel untuk JENDELA_PREFETCH blok berikutnya.
    private fun blok(
        context: Context,
        driveId: String,
        ukuranFile: Long,
        idx: Long,
        asli: Boolean
    ): ByteArray? {
        val awalBlok = idx * UKURAN_BLOK
        if (awalBlok >= ukuranFile) return null
        val kunciBlok = "$driveId:$idx"

        var future: CompletableFuture<ByteArray?>
        var akuPengunduh = false
        synchronized(kunci) {
            cache[kunciBlok]?.let { return it }
            val ada = sedangDiunduh[kunciBlok]
            if (ada != null) {
                future = ada
            } else {
                val baru = CompletableFuture<ByteArray?>()
                sedangDiunduh[kunciBlok] = baru
                future = baru
                akuPengunduh = true
            }
        }

        if (!akuPengunduh) {
            return try {
                future.get(90, TimeUnit.SECONDS)
            } catch (e: Exception) {
                null
            }
        }

        var data: ByteArray? = null
        try {
            val akhirBlok = minOf(awalBlok + UKURAN_BLOK - 1, ukuranFile - 1)
            data = unduhDenganTokenSegar(context, driveId, awalBlok, akhirBlok)
        } catch (e: Exception) {
            data = null
        } finally {
            synchronized(kunci) {
                if (data != null) {
                    cache[kunciBlok] = data
                    while (cache.size > MAKS_BLOK) {
                        cache.remove(cache.keys.iterator().next())
                    }
                }
                sedangDiunduh.remove(kunciBlok)
            }
            future.complete(data)
        }

        if (asli && data != null) {
            for (j in (idx + 1)..(idx + JENDELA_PREFETCH)) {
                if (j * UKURAN_BLOK >= ukuranFile) break
                try {
                    poolPrefetch.execute {
                        try {
                            blok(context, driveId, ukuranFile, j, false)
                        } catch (e: Exception) {
                            // Prefetch gagal tidak apa-apa.
                        }
                    }
                } catch (e: Exception) {
                    // Pool penuh / mati: abaikan prefetch kali ini.
                }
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
