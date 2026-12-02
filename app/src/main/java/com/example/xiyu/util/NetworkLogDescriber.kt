package com.example.xiyu.util

import com.google.gson.JsonParser

object NetworkLogDescriber {

    fun describeAction(method: String, rawPath: String): String {
        val path = rawPath.substringBefore('?').lowercase()
        val m = method.uppercase()

        return when {
            path.contains("/auth/demo") -> "Mengaktifkan ruang kerja Mode Demo KruzenLab"
            path.contains("/auth/oauth") || path.contains("login/oauth") -> "Menukar kode otorisasi OAuth GitHub menjadi token akses"
            path.contains("/rehydrate") -> "Memulihkan token akun aktif dari database lokal"
            path.contains("/logout") -> "Memutuskan sesi akun GitHub aktif"
            path.contains("vercel") -> "Memicu Deploy Hook Vercel untuk membangun ulang situs"
            path.contains("/git/trees") -> if (m == "POST") "Membuat struktur Git Tree baru untuk commit" else "Membaca struktur pohon berkas (Git Tree)"
            path.contains("/git/blobs") -> "Mengunggah konten berkas (Git Blob Base64) ke repositori"
            path.contains("/git/commits") -> "Membuat objek Git Commit baru pada riwayat repositori"
            path.contains("/git/refs") -> when (m) {
                "POST" -> "Membuat referensi branch baru (Git Ref)"
                "PATCH" -> "Memperbarui pointer branch ke commit terbaru (PATCH Ref)"
                "DELETE" -> "Menghapus referensi branch di GitHub"
                else -> "Membaca pointer SHA branch (Git Ref)"
            }
            path.contains("/contents") -> when (m) {
                "PUT" -> "Membuat atau memperbarui isi berkas repositori"
                "DELETE" -> "Menghapus berkas dari repositori"
                else -> "Membaca daftar direktori atau isi berkas repositori"
            }
            path.contains("/actions/secrets/public-key") -> "Mengambil kunci publik enkripsi SealedBox repositori"
            path.contains("/actions/secrets") -> when (m) {
                "PUT" -> "Menyimpan atau memperbarui secret terenkripsi GitHub Actions"
                "DELETE" -> "Menghapus secret GitHub Actions dari repositori"
                else -> "Mengambil daftar nama secret GitHub Actions"
            }
            path.contains("/actions/workflows") && path.contains("/dispatches") -> "Memicu eksekusi manual workflow GitHub Actions (workflow_dispatch)"
            path.contains("/actions/runs") && path.contains("/jobs") -> "Mengambil daftar job dan tahapan step workflow"
            path.contains("/actions/runs") && path.contains("/artifacts") -> "Mengambil daftar artifak build CI/CD (APK/ZIP)"
            path.contains("/actions/runs") && path.contains("/logs") -> "Mengunduh arsip log build workflow Actions"
            path.contains("/actions/runs") && path.contains("/rerun") -> "Memicu ulang eksekusi workflow GitHub Actions"
            path.contains("/actions/runs") -> "Mengambil daftar riwayat build GitHub Actions"
            path.contains("/actions/jobs") && path.contains("/logs") -> "Mengunduh log mentah eksekusi job Gradle/Actions"
            path.contains("/actions/artifacts") -> "Mengunduh arsip ZIP artifak hasil build Actions"
            path.contains("/zipball") -> "Mengunduh arsip kode sumber lengkap repositori (.zip)"
            path.contains("/compare/") -> "Membandingkan selisih perubahan (diff) antar-branch"
            path.contains("/merges") -> "Menggabungkan (merge) branch head ke branch base"
            path.contains("/releases") -> if (m == "POST") "Mempublikasikan GitHub Release baru" else "Mengambil daftar GitHub Releases"
            path.contains("/branches") -> "Mengambil daftar branch repositori"
            path.contains("/search/code") -> "Mencari potongan kode lintas berkas repositori"
            path.contains("/user/repos") -> if (m == "POST") "Membuat repositori GitHub baru" else "Memuat daftar repositori milik pengguna"
            path.contains("/repos/") && m == "PATCH" -> "Memperbarui konfigurasi repositori (mis. Default Branch)"
            path.contains("/repos/") && m == "DELETE" -> "Menghapus repositori secara permanen"
            path.contains("/rate_limit") -> "Memeriksa sisa kuota permintaan GitHub REST API"
            path == "/user" || path.endsWith("/user") -> "Memverifikasi profil & otorisasi pengguna GitHub"
            else -> "Memanggil endpoint GitHub API ($m)"
        }
    }

    fun httpStatusMeaning(statusCode: Int): String {
        return when (statusCode) {
            0 -> "Koneksi Terputus / Timeout — Gagal menghubungi server"
            in 200..299 -> "HTTP $statusCode OK — Permintaan berhasil diproses"
            302 -> "HTTP 302 Found — Pengalihan ke CDN penyimpanan eksternal"
            304 -> "HTTP 304 Not Modified — Menggunakan data cache terbaru"
            400 -> "HTTP 400 Bad Request — Format permintaan tidak sesuai"
            401 -> "HTTP 401 Unauthorized — Token ditolak atau kedaluwarsa"
            403 -> "HTTP 403 Forbidden — Izin scope kurang atau terkena Rate Limit"
            404 -> "HTTP 404 Not Found — Repositori, branch, atau berkas tidak ada"
            409 -> "HTTP 409 Conflict — Bentrok SHA atau state Git berubah"
            422 -> "HTTP 422 Unprocessable Entity — Parameter atau referensi Git tidak valid"
            429 -> "HTTP 429 Too Many Requests — Terlalu banyak permintaan API"
            in 500..599 -> "HTTP $statusCode Server Error — Gangguan sementara di sisi GitHub"
            else -> "HTTP $statusCode — Respons non-standar dari server"
        }
    }

    fun extractGitHubErrorMessage(bodyText: String): String {
        val trimmed = bodyText.trim()
        if (trimmed.isEmpty()) return ""
        return runCatching {
            val elem = JsonParser.parseString(trimmed)
            if (elem.isJsonObject) {
                val obj = elem.asJsonObject
                val msg = obj.get("message")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                val errorsArr = obj.getAsJsonArray("errors")
                val firstErr = if (errorsArr != null && errorsArr.size() > 0) {
                    val first = errorsArr[0]
                    if (first.isJsonObject) {
                        val eo = first.asJsonObject
                        val errMsg = eo.get("message")?.takeIf { !it.isJsonNull }?.asString
                        val code = eo.get("code")?.takeIf { !it.isJsonNull }?.asString
                        val field = eo.get("field")?.takeIf { !it.isJsonNull }?.asString
                        listOfNotNull(field, code, errMsg).joinToString(": ")
                    } else first.toString()
                } else ""
                listOf(msg, firstErr).filter { it.isNotBlank() }.joinToString(" · ")
            } else {
                trimmed.take(220)
            }
        }.getOrElse {
            trimmed.take(220)
        }
    }
}
