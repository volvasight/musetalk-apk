package id.volvasight.musetalk

import android.content.Context

/** Settings. Read by the main process; account processes receive values via Intent extras. */
object Prefs {
    private const val FILE = "musetalk_prefs"
    const val DEFAULT_ROOM_URL = "https://volvasight.github.io/musetalk-bridge/"
    const val DEFAULT_MUSE_URL = "https://www.muse.ai/"
    const val DEFAULT_USAGE_URL = "https://www.muse.ai/subscriptions"
    private val OLD_USAGE_URLS = setOf("https://www.muse.ai/settings", "https://muse.ai/settings")

    private fun sp(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun theme(c: Context): String = sp(c).getString("theme", "krem") ?: "krem"
    fun setTheme(c: Context, v: String) = sp(c).edit().putString("theme", v).apply()
    fun themeRes(theme: String): Int =
        if (theme == "amoled") R.style.Theme_MuseTalk_Amoled else R.style.Theme_MuseTalk_Krem

    fun roomUrl(c: Context): String = sp(c).getString("roomUrl", DEFAULT_ROOM_URL) ?: DEFAULT_ROOM_URL
    /** Room URL as the APK loads it: ?app=1 (web hides its own Tugas entries), plus an optional view (e.g. "tugas"). */
    fun appRoomUrl(c: Context, view: String? = null): String {
        val b = android.net.Uri.parse(roomUrl(c)).buildUpon().appendQueryParameter("app", "1")
        if (view != null) b.appendQueryParameter("view", view)
        return b.build().toString()
    }
    /** Last group page opened in the Grup tab (multi-group web, ?group=<id>). */
    fun lastGroupUrl(c: Context): String = sp(c).getString("lastGroupUrl", "") ?: ""
    fun setLastGroupUrl(c: Context, v: String) = sp(c).edit().putString("lastGroupUrl", v).apply()

    fun museUrl(c: Context): String = sp(c).getString("museUrl", DEFAULT_MUSE_URL) ?: DEFAULT_MUSE_URL
    fun usageUrl(c: Context): String {
        val u = sp(c).getString("usageUrl", DEFAULT_USAGE_URL) ?: DEFAULT_USAGE_URL
        return if (u.isBlank() || u.trimEnd('/') in OLD_USAGE_URLS) DEFAULT_USAGE_URL else u
    }
    fun sbUrl(c: Context): String = sp(c).getString("sbUrl", "") ?: ""
    fun sbKey(c: Context): String = sp(c).getString("sbKey", "") ?: ""
    fun inviteEvery(c: Context): Int = sp(c).getInt("inviteEvery", 5)

    /** Profiles that were in use when deleted; removed on the next app start. */
    fun pendingProfileDeletes(c: Context): Set<String> = sp(c).getStringSet("pendingDel", emptySet())?.toSet() ?: emptySet()
    fun setPendingProfileDeletes(c: Context, v: Set<String>) = sp(c).edit().putStringSet("pendingDel", v).commit()

    fun save(c: Context, roomUrl: String, museUrl: String, usageUrl: String, sbUrl: String, sbKey: String, every: Int) {
        sp(c).edit()
            .putString("roomUrl", roomUrl.ifBlank { DEFAULT_ROOM_URL })
            .putString("museUrl", museUrl.ifBlank { DEFAULT_MUSE_URL })
            .putString("usageUrl", usageUrl.ifBlank { DEFAULT_USAGE_URL })
            .putString("sbUrl", sbUrl.trim().trimEnd('/'))
            .putString("sbKey", sbKey.trim())
            .putInt("inviteEvery", every)
            .apply()
    }
}
