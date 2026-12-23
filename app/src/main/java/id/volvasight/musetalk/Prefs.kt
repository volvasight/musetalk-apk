package id.volvasight.musetalk

import android.content.Context

/** Settings. Read by the main process; account processes receive values via Intent extras. */
object Prefs {
    private const val FILE = "musetalk_prefs"
    const val DEFAULT_ROOM_URL = "https://musetalk-room.untolds.workers.dev/"
    const val DEFAULT_MUSE_URL = "https://www.muse.ai/"
    const val DEFAULT_USAGE_URL = "https://www.muse.ai/subscriptions"
    private val OLD_USAGE_URLS = setOf("https://www.muse.ai/settings", "https://muse.ai/settings")

    // Room lama (GitHub Pages + Supabase) sudah mati; pref lama otomatis
    // dimigrasikan ke room Cloudflare. Login akun tab Akun tidak disentuh.
    private fun isLegacyRoomUrl(u: String): Boolean {
        val s = u.trim().lowercase()
        return s.isBlank() || s.contains("volvasight.github.io/musetalk-bridge") ||
            s.contains(".supabase.co")
    }

    private fun sp(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun theme(c: Context): String = sp(c).getString("theme", "krem") ?: "krem"
    fun setTheme(c: Context, v: String) = sp(c).edit().putString("theme", v).apply()
    fun themeRes(theme: String): Int =
        if (theme == "amoled") R.style.Theme_MuseTalk_Amoled else R.style.Theme_MuseTalk_Krem

    fun roomUrl(c: Context): String {
        val stored = sp(c).getString("roomUrl", DEFAULT_ROOM_URL) ?: DEFAULT_ROOM_URL
        if (isLegacyRoomUrl(stored)) {
            sp(c).edit().putString("roomUrl", DEFAULT_ROOM_URL).remove("lastGroupUrl").apply()
            return DEFAULT_ROOM_URL
        }
        return stored
    }

    /** Origin room Cloudflare (tanpa path/query) untuk panggilan API. */
    fun roomOrigin(c: Context): String {
        val u = android.net.Uri.parse(roomUrl(c))
        return "${u.scheme}://${u.host}" + if (u.port > 0) ":${u.port}" else ""
    }

    fun lastGroupUrl(c: Context): String = sp(c).getString("lastGroupUrl", "") ?: ""
    fun setLastGroupUrl(c: Context, v: String) = sp(c).edit().putString("lastGroupUrl", v).apply()

    // Token member room Cloudflare (hasil link klaim sekali pakai).
    // Hanya di penyimpanan privat aplikasi; tidak pernah dilog/dikirim ke mana pun
    // selain room Cloudflare itu sendiri.
    fun cfToken(c: Context): String = sp(c).getString("cfToken", "") ?: ""
    fun cfMember(c: Context): String = sp(c).getString("cfMember", "") ?: ""
    fun setCfToken(c: Context, token: String, member: String) =
        sp(c).edit().putString("cfToken", token).putString("cfMember", member).apply()
    fun clearCfToken(c: Context) =
        sp(c).edit().remove("cfToken").remove("cfMember").apply()

    fun museUrl(c: Context): String = sp(c).getString("museUrl", DEFAULT_MUSE_URL) ?: DEFAULT_MUSE_URL
    fun usageUrl(c: Context): String {
        val u = sp(c).getString("usageUrl", DEFAULT_USAGE_URL) ?: DEFAULT_USAGE_URL
        return if (u.isBlank() || u.trimEnd('/') in OLD_USAGE_URLS) DEFAULT_USAGE_URL else u
    }
    fun inviteEvery(c: Context): Int = sp(c).getInt("inviteEvery", 5)

    /** Profiles that were in use when deleted; removed on the next app start. */
    fun pendingProfileDeletes(c: Context): Set<String> = sp(c).getStringSet("pendingDel", emptySet())?.toSet() ?: emptySet()
    fun setPendingProfileDeletes(c: Context, v: Set<String>) = sp(c).edit().putStringSet("pendingDel", v).commit()

    fun save(c: Context, roomUrl: String, usageUrl: String) {
        sp(c).edit()
            .putString("roomUrl", if (isLegacyRoomUrl(roomUrl)) DEFAULT_ROOM_URL else roomUrl.trim())
            .putString("usageUrl", usageUrl.ifBlank { DEFAULT_USAGE_URL })
            .apply()
    }
}
