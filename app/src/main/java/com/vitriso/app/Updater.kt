package com.vitriso.app

import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Kiểm tra và tải bản cập nhật từ GitHub Releases. */
object Updater {
    private const val REPO = "trinhconghau22111999-arch/vitridonhang"

    /** Link cố định: luôn trỏ tới ViTriSo.apk của bản phát hành mới nhất. */
    const val APK_URL = "https://github.com/$REPO/releases/latest/download/ViTriSo.apk"
    private const val API_LATEST = "https://api.github.com/repos/$REPO/releases/latest"

    data class Latest(val version: Int, val tag: String)

    /** "1.0.12" hoặc "v1.0.12" -> 12 */
    fun parseVersion(s: String): Int? = s.substringAfterLast('.').toIntOrNull()

    /** Bản phát hành mới nhất trên GitHub; null nếu lỗi hoặc mất mạng. */
    fun fetchLatest(): Latest? {
        return try {
            val c = URL(API_LATEST).openConnection() as HttpURLConnection
            c.connectTimeout = 10000
            c.readTimeout = 15000
            c.setRequestProperty("User-Agent", "ViTriSo/1.0")
            c.setRequestProperty("Accept", "application/vnd.github+json")
            try {
                if (c.responseCode != 200) return null
                val body = c.inputStream.bufferedReader().use { it.readText() }
                val tag = JSONObject(body).getString("tag_name")
                val v = parseVersion(tag) ?: return null
                Latest(v, tag)
            } finally {
                c.disconnect()
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Tải ViTriSo.apk về file out; onProgress nhận phần trăm. Trả về true nếu tải xong. */
    fun download(out: File, onProgress: (Int) -> Unit): Boolean {
        return try {
            val c = URL(APK_URL).openConnection() as HttpURLConnection
            c.connectTimeout = 15000
            c.readTimeout = 30000
            c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", "ViTriSo/1.0")
            try {
                if (c.responseCode != 200) { out.delete(); return false }
                val total = c.contentLengthLong
                var done = 0L
                var last = -1
                c.inputStream.use { input ->
                    out.outputStream().use { o ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            o.write(buf, 0, n)
                            done += n
                            if (total > 0) {
                                val pct = (done * 100 / total).toInt()
                                if (pct != last) {
                                    last = pct
                                    onProgress(pct)
                                }
                            }
                        }
                    }
                }
                if (total > 0) done == total && out.length() == total else out.length() > 0
            } finally {
                c.disconnect()
            }
        } catch (e: Exception) {
            out.delete()
            false
        }
    }
}
