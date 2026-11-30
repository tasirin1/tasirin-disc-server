package com.tasirin.discserver

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

// Klien Drive REST API v3 polos (HttpURLConnection, tanpa pustaka HTTP):
// - daftarSemua: semua folder + berkas game milik pengguna (berhalaman).
// - bukaRange: unduh satu potongan berkas (alt=media + header Range) —
//   inilah yang diteruskan server ke PPSSPP sebagai jawaban Range.
object DriveClient {

    class BerkasDrive(
        val id: String,
        val nama: String,
        val mime: String,
        val ukuran: Long,
        val induk: List<String>
    ) {
        val folder: Boolean
            get() = mime == "application/vnd.google-apps.folder"
    }

    private const val DASAR = "https://www.googleapis.com/drive/v3/files"

    private fun encode(s: String): String {
        return URLEncoder.encode(s, StandardCharsets.UTF_8.name())
    }

    // Semua berkas tidak-terhapus milik pengguna. null bila gagal / token mati.
    fun daftarSemua(token: String): List<BerkasDrive>? {
        val hasil = ArrayList<BerkasDrive>()
        var pageToken: String? = null
        try {
            do {
                val sb = StringBuilder(DASAR)
                sb.append("?pageSize=1000")
                sb.append("&fields=").append(
                    encode("nextPageToken,files(id,name,mimeType,parents,size)")
                )
                sb.append("&orderBy=").append(encode("name"))
                sb.append("&q=").append(encode("trashed = false"))
                if (pageToken != null) {
                    sb.append("&pageToken=").append(encode(pageToken))
                }
                val conn = URL(sb.toString()).openConnection() as HttpURLConnection
                conn.setRequestProperty("Authorization", "Bearer $token")
                conn.connectTimeout = 20000
                conn.readTimeout = 30000
                if (conn.responseCode != 200) {
                    conn.disconnect()
                    return null
                }
                val teks = conn.inputStream.bufferedReader(StandardCharsets.UTF_8)
                    .use { it.readText() }
                conn.disconnect()
                val json = JSONObject(teks)
                val files = json.optJSONArray("files")
                if (files != null) {
                    for (i in 0 until files.length()) {
                        val f = files.getJSONObject(i)
                        val induk = ArrayList<String>()
                        val parents = f.optJSONArray("parents")
                        if (parents != null) {
                            for (j in 0 until parents.length()) {
                                induk.add(parents.getString(j))
                            }
                        }
                        hasil.add(
                            BerkasDrive(
                                id = f.getString("id"),
                                nama = f.optString("name"),
                                mime = f.optString("mimeType"),
                                ukuran = f.optString("size", "0").toLongOrNull() ?: 0L,
                                induk = induk
                            )
                        )
                    }
                }
                pageToken = if (json.has("nextPageToken")) {
                    json.getString("nextPageToken")
                } else {
                    null
                }
            } while (pageToken != null)
        } catch (e: Exception) {
            return null
        }
        return hasil
    }

    // Unduh satu potongan berkas sampai habis ke ingatan.
    // null bila gagal / Drive menolak.
    fun unduhPotongan(
        token: String,
        fileId: String,
        awal: Long,
        akhir: Long
    ): ByteArray? {
        val conn = bukaRange(token, fileId, awal, akhir) ?: return null
        var masuk: java.io.InputStream? = null
        try {
            val panjang = (akhir - awal + 1).toInt()
            masuk = conn.inputStream
            val buf = ByteArray(16 * 1024)
            // Drive kadang menjawab 200 (berkas utuh) alih-alih 206:
            // lewati dulu byte sebelum awal.
            if (conn.responseCode == 200) {
                var lewati = awal
                while (lewati > 0) {
                    val baca = masuk!!.read(buf, 0, minOf(buf.size.toLong(), lewati).toInt())
                    if (baca < 0) return null
                    lewati -= baca
                }
            }
            val keluar = java.io.ByteArrayOutputStream(panjang)
            var sisa = panjang
            while (sisa > 0) {
                val baca = masuk!!.read(buf, 0, minOf(buf.size, sisa))
                if (baca < 0) break
                keluar.write(buf, 0, baca)
                sisa -= baca
            }
            val data = keluar.toByteArray()
            return if (data.isEmpty()) null else data
        } catch (e: Exception) {
            return null
        } finally {
            // JANGAN disconnect(): aliran yang dibaca habis + ditutup
            // membuat sambungan HTTPS dikembalikan ke kumpulan dan bisa
            // dipakai ulang blok berikutnya (hemat jabat tangan TLS —
            // ikut menyumbang lag di v0.2.0/v0.2.1).
            try {
                masuk?.close()
            } catch (e: Exception) {
                // Abaikan.
            }
        }
    }

    // Buka sambungan unduh Range. Penganggil wajib menutup (disconnect)
    // sesudah selesai membaca inputStream-nya.
    // null bila Drive menolak (kode selain 200/206).
    fun bukaRange(
        token: String,
        fileId: String,
        awal: Long,
        akhir: Long
    ): HttpURLConnection? {
        return try {
            val url = URL("$DASAR/${encode(fileId)}?alt=media")
            val conn = url.openConnection() as HttpURLConnection
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Range", "bytes=$awal-$akhir")
            conn.connectTimeout = 20000
            conn.readTimeout = 60000
            val kode = conn.responseCode
            if (kode == 200 || kode == 206) {
                conn
            } else {
                conn.disconnect()
                null
            }
        } catch (e: Exception) {
            null
        }
    }
}
