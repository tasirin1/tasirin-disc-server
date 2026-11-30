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
