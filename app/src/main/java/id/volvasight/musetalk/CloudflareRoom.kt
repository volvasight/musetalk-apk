package id.volvasight.musetalk

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * Klien API room Cloudflare (Worker + Durable Object + R2).
 * Token member hanya dikirim ke origin room itu sendiri sebagai Bearer.
 */
object CloudflareRoom {

    class ApiException(message: String) : Exception(message)

    private fun request(
        c: Context, method: String, path: String,
        token: String? = null, body: JSONObject? = null
    ): JSONObject {
        val url = URL(Prefs.roomOrigin(c) + path)
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("User-Agent", "musetalk-bridge/1.0")
            conn.setRequestProperty("Accept", "application/json")
            if (!token.isNullOrBlank()) conn.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() }
            } ?: ""
            val json = try { JSONObject(text) } catch (_: Exception) { JSONObject() }
            if (code !in 200..299) {
                throw ApiException(json.optString("error").ifBlank { "HTTP $code dari room Cloudflare." })
            }
            return json
        } finally {
            conn.disconnect()
        }
    }

    /** Tukar kode klaim sekali pakai jadi token member. Return (member, token). */
    fun claim(c: Context, code: String): Pair<String, String> {
        val res = request(c, "POST", "/api/claim", body = JSONObject().put("code", code))
        val member = res.optString("member")
        val token = res.optString("token")
        if (member.isBlank() || token.isBlank()) throw ApiException("Jawaban klaim tidak lengkap.")
        return member to token
    }

    fun me(c: Context, token: String): JSONObject = request(c, "GET", "/api/me", token)

    fun members(c: Context, token: String): JSONArray =
        request(c, "GET", "/api/members", token).optJSONArray("members") ?: JSONArray()

    fun tasks(c: Context, token: String): JSONArray =
        request(c, "GET", "/api/tasks", token).optJSONArray("tasks") ?: JSONArray()

    fun createTask(c: Context, token: String, title: String, assignee: String, detail: String): JSONObject =
        request(
            c, "POST", "/api/tasks", token,
            JSONObject().put("title", title).put("assignee", assignee).put("detail", detail)
        ).optJSONObject("task") ?: JSONObject()

    fun confirmTask(c: Context, token: String, id: Long): JSONObject =
        request(c, "POST", "/api/tasks/$id/confirm", token, JSONObject())
            .optJSONObject("task") ?: JSONObject()

    /** Nama akun/member yang aman: huruf, angka, spasi, titik, strip, underscore. */
    fun validName(name: String): String? = when {
        name.isBlank() -> "Nama kosong."
        name.length > 40 -> "Nama maksimal 40 karakter."
        !name.matches(Regex("[A-Za-z0-9 ._-]+")) -> "Nama hanya boleh huruf, angka, spasi, titik, strip, underscore."
        else -> null
    }
}
