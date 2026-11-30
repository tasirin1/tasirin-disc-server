package com.tasirin.discserver

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile

// Peta folder game yang dipilih pengguna (SAF), siap disajikan server HTTP.
// Modelnya pohon simpul: tiap simpul adalah folder atau berkas game.
class GameLibrary private constructor(
    val rootName: String,
    private val root: Node
) {
    class Node(
        var name: String,
        val file: DocumentFile?,
        val isDir: Boolean,
        val children: MutableMap<String, Node> = mutableMapOf(),
        // Sumber Google Drive (bila berkas bukan dari folder lokal SAF):
        // id berkas Drive + ukurannya; isinya diambil per-Range lewat Drive API.
        val driveId: String? = null,
        val driveSize: Long = 0L
    ) {
        // Ukuran berkas dari sumber mana pun (lokal / Drive).
        fun ukuran(): Long {
            return file?.length() ?: driveSize
        }
    }

    // Semua jalur game (relatif terhadap folder akar), terurut — untuk tampilan UI.
    fun gameNames(): List<String> {
        val hasil = ArrayList<String>()
        kumpulkan(root, "", hasil)
        return hasil.sorted()
    }

    private fun kumpulkan(node: Node, awalan: String, hasil: MutableList<String>) {
        for (anak in node.children.values) {
            val jalur = if (awalan.isEmpty()) anak.name else "$awalan/${anak.name}"
            if (anak.isDir) kumpulkan(anak, jalur, hasil) else hasil.add(jalur)
        }
    }

    // Simpul pada jalur relatif (segmen sudah di-decode). null = tidak ada.
    fun resolve(segments: List<String>): Node? {
        var kini = root
        for (seg in segments) {
            if (seg.isEmpty() || seg == ".") continue
            kini = kini.children[seg] ?: return null
        }
        return kini
    }

    companion object {
        // Sama seperti RemoteISOFileSupported di PPSSPP.
        private val EKSTENSI = setOf("iso", "cso", "chd", "pbp", "ppdmp")
        private const val KEDALAMAN_MAKS = 4

        fun didukung(nama: String): Boolean {
            val titik = nama.lastIndexOf('.')
            if (titik < 0 || titik == nama.length - 1) return false
            return nama.substring(titik + 1).lowercase() in EKSTENSI
        }

        // Pindai pohon SAF. null bila folder tidak terbaca.
        fun scan(context: Context, treeUri: Uri): GameLibrary? {
            val akar = try {
                DocumentFile.fromTreeUri(context, treeUri)
            } catch (e: Exception) {
                null
            } ?: return null
            if (!akar.isDirectory) return null
            val root = Node(akar.name ?: "game", null, true)
            isi(root, akar, 0)
            return GameLibrary(akar.name ?: "Folder game", root)
        }

        // Bangun pohon pustaka dari daftar berkas Google Drive.
        // Folder Drive menjadi simpul folder; berkas game menempel ke
        // folder induknya (atau ke akar bila induknya tak dikenal).
        fun dariDrive(daftar: List<DriveClient.BerkasDrive>): GameLibrary {
            val root = Node("Google Drive", null, true)
            val folderNode = HashMap<String, Node>()
            val folderBerkas = HashMap<String, DriveClient.BerkasDrive>()
            for (f in daftar) {
                if (f.folder) {
                    folderNode[f.id] = Node(f.nama, null, true)
                    folderBerkas[f.id] = f
                }
            }
            // Tempel folder ke induknya (akar bila induk bukan folder dikenal).
            for ((id, node) in folderNode) {
                val indukId = folderBerkas[id]?.induk
                    ?.firstOrNull { it != id && folderNode.containsKey(it) }
                val induk = indukId?.let { folderNode[it] } ?: root
                node.name = namaUnik(induk, node.name)
                induk.children[node.name] = node
            }
            // Tempel berkas game ke folder induknya.
            for (f in daftar) {
                if (f.folder || !didukung(f.nama)) continue
                val indukId = f.induk.firstOrNull { folderNode.containsKey(it) }
                val induk = indukId?.let { folderNode[it] } ?: root
                val node = Node(f.nama, null, false, driveId = f.id, driveSize = f.ukuran)
                node.name = namaUnik(induk, node.name)
                induk.children[node.name] = node
            }
            return GameLibrary("Google Drive", root)
        }

        // Nama tampil unik di dalam satu folder: tabrakan diberi akhiran
        // " (2)", " (3)", ... sebelum ekstensi berkas.
        private fun namaUnik(induk: Node, nama: String): String {
            if (!induk.children.containsKey(nama)) return nama
            val titik = nama.lastIndexOf('.')
            val dasar = if (titik > 0) nama.substring(0, titik) else nama
            val ext = if (titik > 0) nama.substring(titik) else ""
            var i = 2
            while (true) {
                val calon = "$dasar ($i)$ext"
                if (!induk.children.containsKey(calon)) return calon
                i++
            }
        }

        private fun isi(node: Node, dir: DocumentFile, kedalaman: Int) {
            if (kedalaman > KEDALAMAN_MAKS) return
            val anak = try {
                dir.listFiles()
            } catch (e: Exception) {
                return
            }
            for (f in anak) {
                val nama = f.name ?: continue
                if (f.isDirectory) {
                    val sub = Node(nama, null, true)
                    node.children[nama] = sub
                    isi(sub, f, kedalaman + 1)
                } else if (f.isFile && didukung(nama)) {
                    node.children[nama] = Node(nama, f, false)
                }
            }
        }
    }
}
