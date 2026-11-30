package com.tasirin.discserver

import android.content.Context
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import java.util.concurrent.TimeUnit

// Login Google Drive lewat Google Play services (AuthorizationClient).
// Yang diminta hanya izin BACA (drive.readonly): aplikasi tidak bisa
// mengubah / menghapus berkas pengguna di Drive.
// Token akses hanya disimpan di ingatan (tidak ditulis ke penyimpanan):
// umur token Google ±1 jam, sesudah itu diminta lagi secara diam-diam —
// selama izin pengguna masih berlaku, tanpa layar login ulang.
object DriveAuth {

    private const val SKOP_BACA = "https://www.googleapis.com/auth/drive.readonly"

    @Volatile
    var token: String? = null
        private set

    @Volatile
    private var kedaluwarsa: Long = 0

    fun permintaan(): AuthorizationRequest {
        return AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(SKOP_BACA)))
            .build()
    }

    fun tokenMasihBerlaku(): Boolean {
        return token != null &&
            System.currentTimeMillis() < kedaluwarsa - 60_000L
    }

    fun simpan(tokenBaru: String) {
        token = tokenBaru
        // Token Google berlaku ±60 menit; anggap habis 10 menit lebih awal.
        kedaluwarsa = System.currentTimeMillis() + 50 * 60_000L
    }

    fun hapus() {
        token = null
        kedaluwarsa = 0
    }

    // Minta token dari utas latar (memblokir sampai Google menjawab).
    // null = butuh persetujuan interaktif di layar (hasResolution) atau gagal;
    // persetujuan interaktif hanya bisa dijalankan MainActivity.
    fun tokenBlocking(context: Context): String? {
        if (tokenMasihBerlaku()) return token
        return try {
            val hasil = Tasks.await(
                Identity.getAuthorizationClient(context.applicationContext)
                    .authorize(permintaan()),
                30, TimeUnit.SECONDS
            )
            if (hasil.hasResolution()) {
                null
            } else {
                hasil.accessToken?.also { simpan(it) }
            }
        } catch (e: Exception) {
            null
        }
    }
}
