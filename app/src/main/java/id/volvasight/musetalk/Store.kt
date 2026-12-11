package id.volvasight.musetalk

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Account(
    val id: String,
    var name: String,
    val mode: String,      // "profile" | "process" | "single"
    val slot: Int,         // 1..8 for process mode, 0 otherwise
    val profile: String,   // WebView profile name for profile mode
    val created: Long,
    var roomMember: String = ""  // member name in the Supabase room, if joined
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("mode", mode).put("slot", slot)
        .put("profile", profile).put("created", created).put("roomMember", roomMember)

    companion object {
        fun from(o: JSONObject) = Account(
            o.getString("id"), o.optString("name"), o.optString("mode", "profile"),
            o.optInt("slot", 0), o.optString("profile"), o.optLong("created"),
            o.optString("roomMember", "")
        )
    }
}

/**
 * accounts.json is written only by the main process.
 * status/<id>.json is written only by that account's own activity/process.
 * results/<job>_<id>.json carries broadcast/compose/quota results back to the main process.
 * Writes are atomic (temp file + rename) so readers in other processes never see half a file.
 */
object Store {
    private fun accountsFile(c: Context) = File(c.filesDir, "accounts.json")
    private fun statusDir(c: Context) = File(c.filesDir, "status").apply { mkdirs() }
    private fun resultDir(c: Context) = File(c.filesDir, "results").apply { mkdirs() }

    fun writeAtomic(f: File, text: String) {
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp" + android.os.Process.myPid())
        tmp.writeText(text)
        if (!tmp.renameTo(f)) { f.writeText(text); tmp.delete() }
    }

    private fun readJson(f: File): JSONObject = try {
        if (f.exists()) JSONObject(f.readText()) else JSONObject()
    } catch (_: Exception) { JSONObject() }

    fun accounts(c: Context): MutableList<Account> {
        val o = readJson(accountsFile(c))
        val arr = o.optJSONArray("accounts") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            try { Account.from(arr.getJSONObject(i)) } catch (_: Exception) { null }
        }.toMutableList()
    }

    fun saveAccounts(c: Context, list: List<Account>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        writeAtomic(accountsFile(c), JSONObject().put("accounts", arr).toString(2))
    }

    fun status(c: Context, id: String): JSONObject = readJson(File(statusDir(c), "$id.json"))

    fun updateStatus(c: Context, id: String, block: (JSONObject) -> Unit) {
        val f = File(statusDir(c), "$id.json")
        val o = readJson(f)
        block(o)
        writeAtomic(f, o.toString())
    }

    fun deleteStatus(c: Context, id: String) { File(statusDir(c), "$id.json").delete() }

    fun writeResult(c: Context, job: String, id: String, ok: Boolean, msg: String) {
        writeAtomic(File(resultDir(c), "${job}_$id.json"),
            JSONObject().put("ok", ok).put("msg", msg).put("at", System.currentTimeMillis()).toString())
    }

    fun readResult(c: Context, job: String, id: String): JSONObject? {
        val f = File(resultDir(c), "${job}_$id.json")
        return if (f.exists()) readJson(f) else null
    }

    fun clearOldResults(c: Context) {
        val cutoff = System.currentTimeMillis() - 24L * 3600_000
        resultDir(c).listFiles()?.forEach { if (it.lastModified() < cutoff) it.delete() }
    }
}
