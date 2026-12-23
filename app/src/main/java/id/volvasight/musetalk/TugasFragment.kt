package id.volvasight.musetalk

import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Tugas tab: native, langsung ke API tugas room Cloudflare dengan token member
 * dari link klaim. Tidak ada lagi Supabase di jalur ini.
 */
class TugasFragment : Fragment() {
    private var container: LinearLayout? = null
    private var progress: ProgressBar? = null
    private var loading = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_tugas, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        container = view.findViewById(R.id.tugasContainer)
        progress = view.findViewById(R.id.tugasProgress)
        view.findViewById<View>(R.id.tugasReload).setOnClickListener { refresh() }
        refresh()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden) refresh()
    }

    fun reloadIfUrlChanged() = refresh()

    private fun toast(s: String) {
        context?.let { Toast.makeText(it, s, Toast.LENGTH_LONG).show() }
    }

    private fun text(s: String, size: Float = 14f, bold: Boolean = false, muted: Boolean = false): TextView {
        val c = requireContext()
        return TextView(c).apply {
            text = s
            textSize = size
            setTextColor(Ui.attr(c, if (muted) R.attr.mtTextMuted else R.attr.mtText))
            if (bold) paint.isFakeBoldText = true
            setPadding(0, Ui.dp(c, 2), 0, Ui.dp(c, 2))
        }
    }

    private fun card(): LinearLayout {
        val c = requireContext()
        return LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(c, 14), Ui.dp(c, 12), Ui.dp(c, 14), Ui.dp(c, 12))
            setBackgroundResource(R.drawable.bg_card)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = Ui.dp(c, 10) }
        }
    }

    private fun field(hint: String, multi: Boolean = false): EditText =
        EditText(requireContext()).apply {
            this.hint = hint
            textSize = 14f
            inputType = InputType.TYPE_CLASS_TEXT or
                if (multi) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0
            if (multi) minLines = 2
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

    fun refresh() {
        val box = container ?: return
        val c = context ?: return
        val token = Prefs.cfToken(c)
        box.removeAllViews()
        if (token.isBlank()) {
            val empty = card()
            empty.addView(text("Belum tersambung ke room Cloudflare", 16f, bold = true))
            empty.addView(text(
                "Sambungkan dulu lewat link klaim dari Paijo (musetalk://claim?…). " +
                    "Setelah tersambung, daftar tugas kantor muncul di sini. " +
                    "Login akun muse.ai di tab Akun tidak berubah.",
                muted = true
            ))
            box.addView(empty)
            return
        }
        if (loading) return
        loading = true
        progress?.visibility = View.VISIBLE
        val appCtx = c.applicationContext
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                try { CloudflareRoom.tasks(appCtx, token) to null }
                catch (e: Exception) { null to (e.message ?: "Gagal memuat tugas.") }
            }
            loading = false
            progress?.visibility = View.GONE
            if (!isAdded) return@launch
            val (tasks, error) = result
            if (error != null) {
                val errCard = card()
                errCard.addView(text("Gagal memuat tugas", 16f, bold = true))
                errCard.addView(text(error, muted = true))
                errCard.addView(Button(requireContext()).apply {
                    text = "Coba lagi"
                    setOnClickListener { refresh() }
                })
                container?.addView(errCard)
                return@launch
            }
            renderTasks(tasks ?: JSONArray())
        }
    }

    private fun renderTasks(tasks: JSONArray) {
        val box = container ?: return
        box.removeAllViews()

        // Form buat tugas
        val form = card()
        form.addView(text("Buat tugas baru", 16f, bold = true))
        val title = field("Judul tugas")
        val assignee = field("Assignee (mis. zizou)")
        val detail = field("Detail / brief (opsional)", multi = true)
        form.addView(title); form.addView(assignee); form.addView(detail)
        form.addView(Button(requireContext()).apply {
            text = "Buat tugas"
            setOnClickListener {
                val t = title.text.toString().trim()
                if (t.isEmpty()) { toast("Judul tugas kosong."); return@setOnClickListener }
                createTask(t, assignee.text.toString().trim(), detail.text.toString().trim())
            }
        })
        box.addView(form)

        if (tasks.length() == 0) {
            val empty = card()
            empty.addView(text("Belum ada tugas.", muted = true))
            box.addView(empty)
            return
        }
        for (i in 0 until tasks.length()) {
            val task = tasks.optJSONObject(i) ?: continue
            box.addView(taskCard(task))
        }
    }

    private fun taskCard(task: JSONObject): LinearLayout {
        val c = requireContext()
        val card = card()
        val id = task.optLong("id")
        val status = task.optString("status", "open")
        card.addView(text("#$id · ${statusLabel(status)}", 12f, bold = true, muted = true))
        card.addView(text(task.optString("title"), 16f, bold = true))
        val assignee = task.optString("assignee")
        val createdBy = task.optString("created_by")
        val meta = listOf(
            if (assignee.isNotBlank()) "→ $assignee" else "",
            if (createdBy.isNotBlank()) "oleh $createdBy" else ""
        ).filter { it.isNotBlank() }.joinToString(" · ")
        if (meta.isNotBlank()) card.addView(text(meta, 13f, muted = true))
        val detail = task.optString("detail")
        if (detail.isNotBlank()) card.addView(text(detail))
        val report = task.optString("report")
        if (report.isNotBlank()) {
            card.addView(text("Laporan:", 13f, bold = true, muted = true))
            card.addView(text(report))
        }
        if (status != "done") {
            card.addView(Button(c).apply {
                text = "Konfirmasi selesai (owner)"
                setOnClickListener { confirmTask(id) }
            })
        }
        return card
    }

    private fun statusLabel(status: String): String = when (status) {
        "open" -> "terbuka"
        "doing" -> "dikerjakan"
        "reported" -> "sudah laporan"
        "awaiting-confirm" -> "menunggu konfirmasi owner"
        "done" -> "selesai ✓"
        "held" -> "ditahan"
        else -> status
    }

    private fun createTask(title: String, assignee: String, detail: String) {
        val c = context?.applicationContext ?: return
        val token = Prefs.cfToken(c)
        if (token.isBlank()) { refresh(); return }
        progress?.visibility = View.VISIBLE
        lifecycleScope.launch {
            val error = withContext(Dispatchers.IO) {
                try { CloudflareRoom.createTask(c, token, title, assignee, detail); null }
                catch (e: Exception) { e.message ?: "Gagal membuat tugas." }
            }
            progress?.visibility = View.GONE
            if (error != null) toast(error) else { toast("Tugas dibuat ✓"); refresh() }
        }
    }

    private fun confirmTask(id: Long) {
        val c = context?.applicationContext ?: return
        val token = Prefs.cfToken(c)
        if (token.isBlank()) { refresh(); return }
        progress?.visibility = View.VISIBLE
        lifecycleScope.launch {
            val error = withContext(Dispatchers.IO) {
                try { CloudflareRoom.confirmTask(c, token, id); null }
                catch (e: Exception) { e.message ?: "Gagal konfirmasi." }
            }
            progress?.visibility = View.GONE
            if (error != null) toast(error) else { toast("Tugas #$id dikonfirmasi selesai ✓"); refresh() }
        }
    }

    override fun onDestroyView() {
        container = null
        progress = null
        super.onDestroyView()
    }
}
