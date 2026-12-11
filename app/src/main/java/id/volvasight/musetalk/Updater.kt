package id.volvasight.musetalk

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import androidx.lifecycle.LifecycleCoroutineScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * In-app updates from the public GitHub releases of volvasight/musetalk-apk.
 * Every release APK is named MuseTalk-<run>.apk and its versionCode is that same run
 * number, so "newer" = asset run number > BuildConfig.VERSION_CODE.
 * Android always asks the user to confirm the install; the phone itself rejects an
 * APK signed with a different key.
 */
object Updater {
    private const val LATEST = "https://api.github.com/repos/volvasight/musetalk-apk/releases/latest"
    private const val PREFS = "updater"
    private const val CHECK_EVERY_MS = 6L * 60 * 60 * 1000
    private val ASSET_RE = Regex("""^MuseTalk-(\d+)\.apk$""")

    data class Release(val tag: String, val code: Int, val url: String, val notes: String, val size: Long)

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 20000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "MuseTalk-Android")
        try {
            if (c.responseCode != 200) throw RuntimeException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    private fun latest(): Release? {
        val j = JSONObject(get(LATEST))
        val assets = j.optJSONArray("assets") ?: return null
        var best: Release? = null
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            val m = ASSET_RE.matchEntire(a.optString("name")) ?: continue
            val code = m.groupValues[1].toInt()
            val url = a.optString("browser_download_url")
            if (!url.startsWith("https://github.com/volvasight/musetalk-apk/releases/download/")) continue
            if (best == null || code > best.code)
                best = Release(j.optString("tag_name"), code, url, j.optString("body"), a.optLong("size"))
        }
        return best
    }

    private fun openFollow(start: String): HttpURLConnection {
        var url = URL(start)
        repeat(6) {
            val c = url.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15000; c.readTimeout = 30000
            c.setRequestProperty("User-Agent", "MuseTalk-Android")
            val code = c.responseCode
            if (code in 300..399) {
                val next = URL(url, c.getHeaderField("Location")); c.disconnect()
                if (next.protocol != "https") throw RuntimeException("redirect non-https")
                url = next
            } else if (code == 200) {
                return c
            } else { c.disconnect(); throw RuntimeException("HTTP $code") }
        }
        throw RuntimeException("terlalu banyak redirect")
    }

    /** Automatic check on app start, at most every 6 hours, silent when up to date or offline. */
    fun autoCheck(act: Activity, scope: LifecycleCoroutineScope) {
        val p = act.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - p.getLong("last", 0) < CHECK_EVERY_MS) return
        p.edit().putLong("last", now).apply()
        check(act, scope, manual = false)
    }

    fun check(act: Activity, scope: LifecycleCoroutineScope, manual: Boolean) {
        if (manual) Toast.makeText(act, "Cek update…", Toast.LENGTH_SHORT).show()
        scope.launch {
            val r = try { withContext(Dispatchers.IO) { latest() } } catch (e: Exception) {
                if (manual) Toast.makeText(act, "Gagal cek update: ${e.message}", Toast.LENGTH_LONG).show()
                return@launch
            }
            if (act.isFinishing) return@launch
            if (r == null || r.code <= BuildConfig.VERSION_CODE) {
                if (manual) Toast.makeText(act, "Sudah versi terbaru (${BuildConfig.VERSION_NAME}) ✓", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val skipped = act.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("skip", 0)
            if (!manual && skipped == r.code) return@launch
            val mb = String.format("%.1f MB", r.size / 1048576.0)
            MaterialAlertDialogBuilder(act)
                .setTitle("Update tersedia: ${r.tag}")
                .setMessage("Versi kamu: ${BuildConfig.VERSION_NAME}\nUkuran: $mb\n\n${r.notes.take(600)}")
                .setNegativeButton("Nanti") { _, _ ->
                    act.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("skip", r.code).apply()
                }
                .setPositiveButton("Update") { _, _ -> download(act, scope, r) }
                .show()
        }
    }

    private fun download(act: Activity, scope: LifecycleCoroutineScope, r: Release) {
        if (Build.VERSION.SDK_INT >= 26 && !act.packageManager.canRequestPackageInstalls()) {
            MaterialAlertDialogBuilder(act)
                .setTitle("Izinkan pasang update")
                .setMessage("Nyalakan \"Izinkan dari sumber ini\" untuk Muse Talk, lalu kembali dan ketuk Update lagi.")
                .setPositiveButton("Buka pengaturan") { _, _ ->
                    act.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${act.packageName}")))
                }
                .setNegativeButton("Batal", null).show()
            return
        }
        val dlg: AlertDialog = MaterialAlertDialogBuilder(act)
            .setTitle("Mengunduh ${r.tag}…").setMessage("0%").setCancelable(false).show()
        scope.launch {
            val f = File(File(act.cacheDir, "updates").apply { mkdirs() }, "MuseTalk-update.apk")
            val ok = try {
                withContext(Dispatchers.IO) {
                    f.delete()
                    val c = openFollow(r.url)
                    val total = c.contentLengthLong.takeIf { it > 0 } ?: r.size
                    c.inputStream.use { inp -> f.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024); var done = 0L; var last = -1
                        while (true) {
                            val n = inp.read(buf); if (n < 0) break
                            out.write(buf, 0, n); done += n
                            val pct = if (total > 0) (done * 100 / total).toInt() else 0
                            if (pct != last) { last = pct; withContext(Dispatchers.Main) { dlg.setMessage("$pct%") } }
                        }
                    } }
                    c.disconnect()
                    f.length() > 100_000
                }
            } catch (e: Exception) {
                dlg.dismiss()
                Toast.makeText(act, "Unduhan gagal: ${e.message}", Toast.LENGTH_LONG).show()
                return@launch
            }
            dlg.dismiss()
            if (!ok) { Toast.makeText(act, "File update rusak, coba lagi.", Toast.LENGTH_LONG).show(); return@launch }
            val uri = FileProvider.getUriForFile(act, "${act.packageName}.updates", f)
            val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            try { act.startActivity(i) } catch (e: Exception) {
                Toast.makeText(act, "Tidak bisa membuka pemasang: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }
}
