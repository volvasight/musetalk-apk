package id.volvasight.musetalk

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

class AkunFragment : Fragment() {
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() { if (isAdded && !isHidden) render(); handler.postDelayed(this, 5000) }
    }
    private var busy = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_akun, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        compactHeader(view)
        view.findViewById<View>(R.id.headerAction).setOnClickListener { (activity as? MainActivity)?.openSettings() }
        view.findViewById<View>(R.id.fabAdd).setOnClickListener { addAccount() }
        view.findViewById<View>(R.id.btnBroadcast).setOnClickListener { broadcastDialog() }
    }

    /** Akun tab: slim one-line header bar (~48dp): title + small settings button, no subtitle. */
    private fun compactHeader(view: View) {
        val c = ctx()
        val h = view.findViewById<LinearLayout>(R.id.header)
        h.clipToOutline = true
        h.minimumHeight = 0
        // The big header background has a 150dp motif layer that forces its height; use the slim one.
        h.setBackgroundResource(R.drawable.bg_header_slim)
        h.setPadding(Ui.dp(c, 16), 0, Ui.dp(c, 8), 0)
        (h.layoutParams as? ViewGroup.MarginLayoutParams)?.let {
            it.height = Ui.dp(c, 48)
            it.setMargins(Ui.dp(c, 12), Ui.dp(c, 8), Ui.dp(c, 12), Ui.dp(c, 6)); h.layoutParams = it
        }
        view.findViewById<TextView>(R.id.headerTitle).apply { text = "Muse Talk"; textSize = 17f }
        view.findViewById<TextView>(R.id.headerSub).visibility = View.GONE
        view.findViewById<TextView>(R.id.headerAction).apply {
            textSize = 14f
            layoutParams = layoutParams.apply { width = Ui.dp(c, 32); height = Ui.dp(c, 32) }
        }
    }

    /** Quota each agent reports to the room (from its own Muse subscription status). */
    private var roomStatus: Map<String, org.json.JSONObject> = emptyMap()
    private var roomFetchedAt = 0L
    private var roomFetching = false

    private fun refreshRoomStatus() {
        val c = ctx().applicationContext
        val url = Prefs.sbUrl(c); val key = Prefs.sbKey(c)
        if (url.isBlank() || key.isBlank() || roomFetching) return
        if (System.currentTimeMillis() - roomFetchedAt < 60_000) return
        roomFetching = true
        lifecycleScope.launch {
            val map = withContext(Dispatchers.IO) {
                try {
                    val doc = SupabaseRoom(url, key).fetchDoc()
                    val arr = doc?.optJSONArray("members")
                    val m = HashMap<String, org.json.JSONObject>()
                    if (arr != null) for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val st = o.optJSONObject("status") ?: continue
                        m[o.optString("name").trim().lowercase(Locale.ROOT)] = st
                    }
                    m
                } catch (_: Exception) { null }
            }
            roomFetching = false
            roomFetchedAt = System.currentTimeMillis()
            if (map != null) { roomStatus = map; if (isAdded && !isHidden) render() }
        }
    }

    override fun onResume() { super.onResume(); roomFetchedAt = 0; handler.post(tick) }
    override fun onPause() { super.onPause(); handler.removeCallbacks(tick) }
    override fun onHiddenChanged(hidden: Boolean) { if (!hidden) render() }

    private fun ctx(): Context = requireContext()

    fun render() {
        val v = view ?: return
        val c = ctx()
        val list = Store.accounts(c)
        refreshRoomStatus()
        val holder = v.findViewById<LinearLayout>(R.id.accountList)
        holder.removeAllViews()
        v.findViewById<View>(R.id.emptyText).visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        v.findViewById<TextView>(R.id.modeInfo).text =
            "${list.size} akun · isolasi: ${Isolation.modeLabel(Isolation.preferredMode())}"
        val inf = LayoutInflater.from(c)
        list.forEach { a -> holder.addView(card(inf, holder, a)) }
    }

    private fun card(inf: LayoutInflater, parent: ViewGroup, a: Account): View {
        val c = ctx()
        val v = inf.inflate(R.layout.item_account, parent, false)
        val st = Store.status(c, a.id)
        v.findViewById<TextView>(R.id.avatar).text = a.name.take(1).uppercase(Locale.ROOT)
        v.findViewById<TextView>(R.id.name).text = a.name

        val chips = v.findViewById<LinearLayout>(R.id.chips)
        val accent = Ui.attr(c, R.attr.mtAccent)
        val chipBg = Ui.attr(c, R.attr.mtChipBg)
        val running = Isolation.isRunning(c, a)
        fun add(t: String, fg: Int, bg: Int) = chips.addView(Ui.chip(c, t, fg, bg).apply {
            textSize = 10f; setPadding(Ui.dp(c, 7), Ui.dp(c, 2), Ui.dp(c, 7), Ui.dp(c, 2))
            (layoutParams as LinearLayout.LayoutParams).marginEnd = Ui.dp(c, 4)
        })
        add(if (running) "● Aktif" else "○ Tidur", accent, chipBg)
        if (st.optBoolean("hasCookie")) add("Login ✓", 0xFF4B44C2.toInt(), 0x224B44C2)
        else add("Belum login", Ui.attr(c, R.attr.mtCoral), 0x22D64F6E)
        val pss = Isolation.pssKb(c, a)
        if (pss != null) add("${pss / 1024} MB", accent, chipBg)
        if (a.roomMember.isNotEmpty() || roomStatus.containsKey(a.name.trim().lowercase(Locale.ROOT))) add("Di grup", 0xFFB4532F.toInt(), 0x33FF9A76)

        val quotaText = v.findViewById<TextView>(R.id.quota)
        val bar = v.findViewById<ProgressBar>(R.id.quotaBar)
        val rs = roomStatus[(a.roomMember.ifEmpty { a.name }).trim().lowercase(Locale.ROOT)]
            ?: roomStatus[a.name.trim().lowercase(Locale.ROOT)]
        val q = st.optJSONObject("quota")
        val reportedAt = rs?.optString("reportedAt").orEmpty()
        val pageAt = q?.optLong("syncedAt") ?: 0L
        val roomMs = try { java.time.Instant.parse(reportedAt).toEpochMilli() } catch (_: Exception) { 0L }
        if (rs != null && rs.has("quotaWeeklyPct") && roomMs >= pageAt) {
            val w = rs.optDouble("quotaWeeklyPct", 0.0)
            var t = "Kuota ${fmt(w)}% terpakai"
            val r = rs.optString("quotaResetDate")
            if (r.isNotEmpty()) t += " · reset ${r.takeLast(5).split("-").reversed().joinToString("/")}"
            quotaText.text = t
            bar.progress = w.toInt().coerceIn(0, 100)
        } else if (q != null && !q.isNull("weekly")) {
            val w = q.optDouble("weekly", 0.0)
            var t = "Kuota ${fmt(w)}% terpakai"
            if (!q.isNull("reset")) t += " · reset ${q.optString("reset")}"
            quotaText.text = t
            bar.progress = w.toInt().coerceIn(0, 100)
        } else {
            quotaText.text = "Kuota belum dilaporkan"
            bar.progress = 0
        }

        val opens = st.optJSONArray("opens")?.length() ?: 0
        v.findViewById<TextView>(R.id.stats).text = "${opens}x · ${Ui.duration(st.optLong("totalMs"))}"
        v.findViewById<View>(R.id.btnOpen).setOnClickListener {
            startActivity(Isolation.intent(c, a, AccountActivity.ACTION_OPEN))
        }
        v.findViewById<View>(R.id.more).setOnClickListener { anchor -> accountMenu(anchor, a) }
        return v
    }

    private fun fmt(d: Double) = if (d % 1.0 == 0.0) d.toInt().toString() else String.format(Locale.US, "%.1f", d)

    private fun accountMenu(anchor: View, a: Account) {
        val m = PopupMenu(ctx(), anchor)
        m.menu.add(0, 1, 0, "Gabungkan ke grup")
        m.menu.add(0, 2, 1, "Tempel teks dari clipboard ke chat")
        m.menu.add(0, 3, 2, "Sinkron kuota")
        m.menu.add(0, 4, 3, "Ganti nama")
        m.menu.add(0, 5, 4, "Hapus akun & login")
        m.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> joinGroup(a)
                2 -> {
                    val cm = ctx().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(ctx())?.toString().orEmpty()
                    if (clip.isBlank()) toast("Clipboard kosong.")
                    else startActivity(Isolation.intent(ctx(), a, AccountActivity.ACTION_COMPOSE, clip))
                }
                3 -> syncQuota(a)
                4 -> rename(a)
                5 -> delete(a)
            }
            true
        }
        m.show()
    }

    private fun toast(s: String) = Toast.makeText(ctx(), s, Toast.LENGTH_LONG).show()

    private fun input(title: String, hint: String, initial: String = "", onOk: (String) -> Unit) {
        val e = EditText(ctx()).apply { this.hint = hint; setText(initial); inputType = InputType.TYPE_CLASS_TEXT }
        val box = LinearLayout(ctx()).apply { setPadding(Ui.dp(ctx(), 20), Ui.dp(ctx(), 8), Ui.dp(ctx(), 20), 0); addView(e, LinearLayout.LayoutParams(-1, -2)) }
        MaterialAlertDialogBuilder(ctx()).setTitle(title).setView(box)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Oke") { _, _ -> onOk(e.text.toString().trim().replace(Regex("\\s+"), " ")) }
            .show()
    }

    private fun addAccount() {
        val c = ctx()
        val list = Store.accounts(c)
        val mode = Isolation.preferredMode()
        Isolation.canAdd(list, mode)?.let { toast(it); return }
        input("Tambah akun muse.ai", "Nama akun, misal paijo") { name ->
            SupabaseRoom.validName(name)?.let { toast(it); return@input }
            if (list.any { it.name.equals(name, true) }) { toast("Akun $name sudah ada."); return@input }
            val id = UUID.randomUUID().toString().take(8)
            val slot = if (mode == "process") Isolation.freeSlot(list) else 0
            val a = Account(id, name, mode, slot, "acc_$id", System.currentTimeMillis())
            list.add(a)
            Store.saveAccounts(c, list)
            render()
            toast("Login ke muse.ai untuk $name. Habis login, balik ke sini lalu ⋮ → Gabungkan ke grup.")
            startActivity(Isolation.intent(c, a, AccountActivity.ACTION_OPEN))
        }
    }

    private fun rename(a: Account) {
        input("Ganti nama", "Nama baru", a.name) { name ->
            SupabaseRoom.validName(name)?.let { toast(it); return@input }
            val list = Store.accounts(ctx())
            list.firstOrNull { it.id == a.id }?.name = name
            Store.saveAccounts(ctx(), list)
            render()
        }
    }

    private fun delete(a: Account) {
        MaterialAlertDialogBuilder(ctx())
            .setTitle("Hapus ${a.name}?")
            .setMessage("Login, cookie, dan data muse.ai akun ini di HP akan dihapus. Akun Muse-nya sendiri tidak terhapus." +
                (if (a.roomMember.isNotEmpty()) "\n\nAnggota \"${a.roomMember}\" di grup tidak ikut terhapus; hapus lewat tab Grup kalau perlu." else ""))
            .setNegativeButton("Batal", null)
            .setPositiveButton("Hapus") { _, _ ->
                val err = Isolation.wipe(ctx(), a)
                if (err != null) { toast(err); return@setPositiveButton }
                val list = Store.accounts(ctx()).filterNot { it.id == a.id }
                Store.saveAccounts(ctx(), list)
                Store.deleteStatus(ctx(), a.id)
                render()
                toast("${a.name} dihapus.")
            }
            .show()
    }

    private fun syncQuota(a: Account) {
        val job = "q" + System.currentTimeMillis()
        startActivity(Isolation.intent(ctx(), a, AccountActivity.ACTION_QUOTA, job = job))
        lifecycleScope.launch {
            val r = waitResult(job, a.id, 75_000)
            toast("${a.name}: " + (r?.optString("msg") ?: "tidak ada jawaban"))
            render()
        }
    }

    private suspend fun waitResult(job: String, id: String, timeoutMs: Long): org.json.JSONObject? {
        val c = ctx().applicationContext
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            val r = withContext(Dispatchers.IO) { Store.readResult(c, job, id) }
            if (r != null) return r
            delay(700)
        }
        return null
    }

    // ---------- Gabungkan ke grup ----------
    private fun joinGroup(a: Account) {
        val c = ctx()
        val url = Prefs.sbUrl(c)
        val key = Prefs.sbKey(c)
        if (url.isBlank() || key.isBlank()) {
            MaterialAlertDialogBuilder(c)
                .setTitle("Gabungkan ${a.name} ke grup")
                .setMessage("Isi Supabase URL + publishable key di Pengaturan supaya aplikasi bisa menambahkan agent sendiri.\n\nAtau pakai form Tambah agent di tab Grup, lalu salin undangannya dan tempel ke chat ${a.name} lewat menu ⋮.")
                .setNegativeButton("Lewat form web") { _, _ ->
                    (activity as? MainActivity)?.let { it.show("grup"); it.grup()?.openAddAgentForm(a.name) }
                }
                .setPositiveButton("Pengaturan") { _, _ -> (activity as? MainActivity)?.openSettings() }
                .show()
            return
        }
        input("Nama ${a.name} di grup", "Nama anggota", a.name.replaceFirstChar { it.titlecase(Locale.ROOT) }) { memberName ->
            SupabaseRoom.validName(memberName)?.let { toast(it); return@input }
            if (busy) return@input
            busy = true
            toast("Menambahkan $memberName ke grup…")
            lifecycleScope.launch {
                try {
                    val token = SupabaseRoom.newToken()
                    val room = SupabaseRoom(url, key)
                    val (doc, invite) = withContext(Dispatchers.IO) {
                        val d = room.addMember(memberName, token)
                        d to room.invitation(d, memberName, token, Prefs.inviteEvery(c), Prefs.roomUrl(c))
                    }
                    val list = Store.accounts(c)
                    list.firstOrNull { it.id == a.id }?.roomMember = memberName
                    Store.saveAccounts(c, list)
                    render()
                    showInvite(a, memberName, invite)
                    doc.length()
                } catch (e: Exception) {
                    toast("Gagal: ${e.message}")
                } finally { busy = false }
            }
        }
    }

    private fun showInvite(a: Account, member: String, invite: String) {
        val c = ctx()
        copy(invite)
        val tv = TextView(c).apply { text = invite; textSize = 12f; setTextIsSelectable(true); setPadding(Ui.dp(c, 20), Ui.dp(c, 8), Ui.dp(c, 20), 0) }
        val dlg = MaterialAlertDialogBuilder(c)
            .setTitle("$member masuk grup ✓")
            .setMessage("Undangan sudah otomatis disalin (tanpa kunci Supabase). Ketuk Salin kalau perlu lagi, lalu tempel ke chat ${a.name}. Habis itu ${a.name} akan minta kamu mengisi kunci di kartu aman Muse.")
            .setView(androidx.core.widget.NestedScrollView(c).apply { addView(tv) })
            .setNeutralButton("Salin", null)
            .setNegativeButton("Tutup", null)
            .setPositiveButton("Tempel ke chat") { _, _ ->
                startActivity(Isolation.intent(c, a, AccountActivity.ACTION_COMPOSE, invite))
            }
            .create()
        dlg.setOnShowListener {
            // Keep the dialog open when copying.
            dlg.getButton(android.app.AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener { copy(invite); toast("Undangan disalin ✓") }
        }
        dlg.show()
    }

    private fun copy(text: String) {
        val cm = ctx().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Undangan Muse Talk", text))
    }

    // ---------- Broadcast (private to every account) ----------
    private fun broadcastDialog() {
        val c = ctx()
        val list = Store.accounts(c)
        if (list.isEmpty()) { toast("Belum ada akun."); return }
        val pad = Ui.dp(c, 20)
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, Ui.dp(c, 8), pad, 0) }
        val msg = EditText(c).apply { hint = "Pesan untuk semua agent"; minLines = 3; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE }
        box.addView(msg)
        val checks = list.map { a -> CheckBox(c).apply { text = a.name; isChecked = true }.also { box.addView(it) } }
        box.addView(TextView(c).apply {
            textSize = 12f
            setPadding(0, Ui.dp(c, 8), 0, 0)
            text = "Dikirim sebagai chat pribadi ke tiap akun lewat muse.ai-nya (bukan lewat grup). Prosesnya jalan di belakang layar; kamu cukup lihat bar progres. Akun yang gagal akan ditampilkan di akhir."
        })
        MaterialAlertDialogBuilder(c)
            .setTitle("Broadcast pribadi")
            .setView(box)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Kirim") { _, _ ->
                val text = msg.text.toString().trim()
                val targets = list.filterIndexed { i, _ -> checks[i].isChecked }
                if (text.isEmpty() || targets.isEmpty()) { toast("Pesan atau penerima kosong."); return@setPositiveButton }
                runBroadcast(text, targets)
            }
            .show()
    }

    private fun runBroadcast(text: String, targets: List<Account>) {
        val c = ctx()
        val job = "b" + System.currentTimeMillis()
        val pad = Ui.dp(c, 24)
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, Ui.dp(c, 12), pad, 0) }
        val bar = com.google.android.material.progressindicator.LinearProgressIndicator(c).apply { isIndeterminate = true }
        val step = TextView(c).apply { textSize = 13f; setPadding(0, Ui.dp(c, 10), 0, 0) }
        box.addView(bar); box.addView(step)
        val dlg = MaterialAlertDialogBuilder(c).setTitle("Sending broadcast").setView(box)
            .setCancelable(false).show()
        val failed = mutableListOf<String>()
        var sent = 0
        lifecycleScope.launch {
            targets.forEachIndexed { i, a ->
                val label = "${i + 1}/${targets.size} · ${a.name}"
                step.text = label
                startActivity(Isolation.intent(c, a, AccountActivity.ACTION_BROADCAST, text, job)
                    .putExtra(AccountActivity.EXTRA_STEP, label))
                val r = waitResult(job, a.id, 70_000)
                if (r != null && r.optBoolean("ok")) sent++
                else failed += "${a.name}: ${r?.optString("msg")?.ifBlank { null } ?: "tidak ada jawaban"}"
                delay(300)
            }
            dlg.dismiss()
            render()
            if (failed.isEmpty()) toast("Broadcast terkirim ke $sent agent ✓")
            else MaterialAlertDialogBuilder(c)
                .setTitle("Terkirim $sent dari ${targets.size}")
                .setMessage("Gagal:\n" + failed.joinToString("\n") { "✗ $it" })
                .setPositiveButton("OK", null).show()
        }
    }
}
