package id.volvasight.musetalk

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature
import java.io.File

/**
 * How each account's muse.ai login is kept separate.
 *
 *  1. "profile"  – androidx.webkit Multi-Profile (WebView 128+ with feature MULTI_PROFILE).
 *                  Each account = its own named Profile (own cookies, storage, cache) in the main process.
 *  2. "process"  – fallback for Android 9+ without Multi-Profile: each account gets a slot 1..8 and its
 *                  chat activity runs in process ":pN" whose WebView data directory has suffix "pN".
 *  3. "single"   – Android 8.x without Multi-Profile: only one account, sharing the default WebView data
 *                  with the Grup tab (documented limitation).
 *
 * The mode is stored per account when it is created, so a later WebView update never moves logins.
 */
object Isolation {
    const val MAX_SLOTS = 8

    fun multiProfileSupported(): Boolean = try {
        WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
    } catch (_: Throwable) { false }

    fun preferredMode(): String = when {
        multiProfileSupported() -> "profile"
        Build.VERSION.SDK_INT >= 28 -> "process"
        else -> "single"
    }

    fun modeLabel(mode: String) = when (mode) {
        "profile" -> "Profil WebView terisolasi"
        "process" -> "Proses terpisah per akun"
        else -> "Tunggal (Android 8)"
    }

    /** Returns an error message, or null if a new account may be added. */
    fun canAdd(existing: List<Account>, mode: String): String? = when (mode) {
        "single" -> if (existing.isNotEmpty()) "HP ini (Android 8, WebView lama) cuma bisa 1 akun terisolasi. Update Android System WebView dari Play Store biar bisa banyak akun." else null
        "process" -> if (freeSlot(existing) == 0) "Maksimal $MAX_SLOTS akun." else null
        else -> null // profile mode: no app-imposed cap (like Muse Multi); RAM is the limit
    }

    fun freeSlot(existing: List<Account>): Int {
        val used = existing.filter { it.mode == "process" }.map { it.slot }.toSet()
        return (1..MAX_SLOTS).firstOrNull { it !in used } ?: 0
    }

    fun activityClass(a: Account): Class<*> = if (a.mode == "process") when (a.slot) {
        1 -> AccountActivityP1::class.java
        2 -> AccountActivityP2::class.java
        3 -> AccountActivityP3::class.java
        4 -> AccountActivityP4::class.java
        5 -> AccountActivityP5::class.java
        6 -> AccountActivityP6::class.java
        7 -> AccountActivityP7::class.java
        else -> AccountActivityP8::class.java
    } else AccountActivityMain::class.java

    fun intent(c: Context, a: Account, action: String, text: String = "", job: String = ""): Intent =
        Intent(c, activityClass(a)).apply {
            putExtra(AccountActivity.EXTRA_ID, a.id)
            putExtra(AccountActivity.EXTRA_NAME, a.name)
            putExtra(AccountActivity.EXTRA_MODE, a.mode)
            putExtra(AccountActivity.EXTRA_PROFILE, a.profile)
            putExtra(AccountActivity.EXTRA_ACTION, action)
            putExtra(AccountActivity.EXTRA_TEXT, text)
            putExtra(AccountActivity.EXTRA_JOB, job)
            putExtra(AccountActivity.EXTRA_THEME, Prefs.theme(c))
            putExtra(AccountActivity.EXTRA_MUSE_URL, Prefs.museUrl(c))
            putExtra(AccountActivity.EXTRA_USAGE_URL, Prefs.usageUrl(c))
            if (action != AccountActivity.ACTION_OPEN) addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        }

    fun processName(c: Context, a: Account) = "${c.packageName}:p${a.slot}"

    fun pidOf(c: Context, a: Account): Int? {
        if (a.mode != "process") return null
        val am = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return am.runningAppProcesses?.firstOrNull { it.processName == processName(c, a) }?.pid
    }

    /** PSS in KB of the account's own process (process mode only). */
    fun pssKb(c: Context, a: Account): Int? {
        val pid = pidOf(c, a) ?: return null
        val am = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return am.getProcessMemoryInfo(intArrayOf(pid)).firstOrNull()?.totalPss
    }

    fun isRunning(c: Context, a: Account): Boolean =
        if (a.mode == "process") pidOf(c, a) != null else AccountActivity.openInMainProcess.contains(a.id)

    fun dirSize(f: File): Long = if (!f.exists()) 0L else if (f.isFile) f.length()
        else (f.listFiles() ?: emptyArray()).sumOf { dirSize(it) }

    /** Disk used by this account's WebView data, when it can be told apart. */
    fun dataBytes(c: Context, a: Account): Long? {
        if (a.mode != "process") return null
        val sfx = "_p${a.slot}"
        val dirs = (c.dataDir.listFiles() ?: emptyArray()) + (c.cacheDir.listFiles() ?: emptyArray())
        return dirs.filter { it.name.endsWith(sfx) }.sumOf { dirSize(it) }
    }

    fun totalWebViewBytes(c: Context): Long {
        val dirs = (c.dataDir.listFiles() ?: emptyArray()).filter { it.name.startsWith("app_webview") } +
            (c.cacheDir.listFiles() ?: emptyArray()).filter { it.name.startsWith("WebView") }
        return dirs.sumOf { dirSize(it) }
    }

    /** Finishes profile deletions postponed by [wipe]. Call before any WebView is created. */
    fun finishPendingDeletes(c: Context) {
        val pending = Prefs.pendingProfileDeletes(c)
        if (pending.isEmpty() || !multiProfileSupported()) return
        val left = pending.filterNot { name ->
            try { ProfileStore.getInstance().deleteProfile(name); true }
            catch (e: IllegalArgumentException) { true } // already gone
            catch (_: Exception) { false }
        }.toSet()
        Prefs.setPendingProfileDeletes(c, left)
    }

    /** Wipes the login and data of one account. Returns an error message or null. */
    fun wipe(c: Context, a: Account): String? {
        when (a.mode) {
            "profile" -> {
                return try {
                    ProfileStore.getInstance().deleteProfile(a.profile); null
                } catch (e: Exception) {
                    // A profile that was opened since the app started can't be deleted until restart.
                    // Clear its login now and finish the delete on the next start.
                    try {
                        ProfileStore.getInstance().getProfile(a.profile)?.let { p ->
                            p.cookieManager.removeAllCookies(null)
                            p.cookieManager.flush()
                            p.webStorage.deleteAllData()
                        }
                    } catch (_: Exception) {}
                    Prefs.setPendingProfileDeletes(c, Prefs.pendingProfileDeletes(c) + a.profile)
                    null
                }
            }
            "process" -> {
                pidOf(c, a)?.let { android.os.Process.killProcess(it) }
                Thread.sleep(400)
                val sfx = "_p${a.slot}"
                ((c.dataDir.listFiles() ?: emptyArray()) + (c.cacheDir.listFiles() ?: emptyArray()))
                    .filter { it.name.endsWith(sfx) }.forEach { it.deleteRecursively() }
                return null
            }
            else -> {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
                WebStorage.getInstance().deleteAllData()
                return null
            }
        }
    }
}
