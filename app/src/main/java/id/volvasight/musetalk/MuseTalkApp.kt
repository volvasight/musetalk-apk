package id.volvasight.musetalk

import android.app.Application
import android.os.Build
import android.webkit.WebView

/**
 * Process-isolation fallback: account slots run in processes ":p1".. ":p8".
 * Each such process gets its own WebView data directory (cookies, localStorage,
 * IndexedDB, cache) via WebView.setDataDirectorySuffix, which must be called
 * before any WebView is created in that process. The main process keeps the
 * default directory (used by the Grup tab and by Multi-Profile mode).
 */
class MuseTalkApp : Application() {
    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 28) {
            val proc = Application.getProcessName() ?: ""
            val suffix = proc.substringAfter(':', "")
            if (suffix.isNotEmpty()) {
                try {
                    WebView.setDataDirectorySuffix(suffix)
                } catch (_: IllegalStateException) {
                    // WebView already initialised in this process; nothing we can do.
                }
            }
        }
    }
}
