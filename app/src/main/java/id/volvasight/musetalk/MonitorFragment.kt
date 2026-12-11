package id.volvasight.musetalk

import android.app.ActivityManager
import android.content.Context
import android.os.Bundle
import android.os.StatFs
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.webkit.WebViewCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.Locale

/** Monitor tab: RAM, storage, WebView, muse.ai ping, 7-day sessions and quota per account. */
class MonitorFragment : Fragment() {
    private var pingMs: Long? = null
    private var pingErr: String? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_monitor, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        view.findViewById<TextView>(R.id.headerTitle).text = "System Monitor"
        view.findViewById<TextView>(R.id.headerSub).text = "Sesi, RAM, storage & probe muse.ai"
        view.findViewById<View>(R.id.header).clipToOutline = true
        view.findViewById<TextView>(R.id.headerAction).apply { text = "⟳"; setOnClickListener { refresh() } }
    }

    override fun onHiddenChanged(hidden: Boolean) { if (!hidden) refresh() }
    override fun onResume() { super.onResume(); if (!isHidden) refresh() }

    private fun refresh() {
        render()
        val c = requireContext().applicationContext
        lifecycleScope.launch {
            val (ms, err) = withContext(Dispatchers.IO) { ping(Prefs.museUrl(c)) }
            pingMs = ms; pingErr = err
            if (isAdded) render()
        }
    }

    private fun ping(url: String): Pair<Long?, String?> = try {
        val t0 = System.nanoTime()
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "HEAD"; conn.connectTimeout = 8000; conn.readTimeout = 8000
        conn.instanceFollowRedirects = false
        conn.responseCode
        conn.disconnect()
        ((System.nanoTime() - t0) / 1_000_000) to null
    } catch (e: Exception) { null to (e.javaClass.simpleName) }

    private fun render() {
        val v = view ?: return
        val c = requireContext()
        val body = v.findViewById<LinearLayout>(R.id.monitorBody)
        body.removeAllViews()
        val accounts = Store.accounts(c)
        val statuses = accounts.associate { it.id to Store.status(c, it.id) }
        val am = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

        val teal = Ui.attr(c, R.attr.mtAccent)
        val coral = Ui.attr(c, R.attr.mtCoral)
        val yellow = 0xFF8F6A00.toInt()
        val violet = 0xFF4B44C2.toInt()

        val logged = statuses.values.count { it.optBoolean("hasCookie") }
        val running = accounts.count { Isolation.isRunning(c, it) }
        body.addView(Ui.row(c,
            Ui.statCard(c, "Profil", "${accounts.size} Akun", Isolation.modeLabel(Isolation.preferredMode()), teal),
            Ui.statCard(c, "Cookie", "$logged/${accounts.size} Login", "$running sesi aktif", violet)))

        // RAM
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val procs = am.runningAppProcesses?.filter { it.processName.startsWith(c.packageName) } ?: emptyList()
        val pssTotalKb = if (procs.isEmpty()) 0 else am.getProcessMemoryInfo(procs.map { it.pid }.toIntArray()).sumOf { it.totalPss }
        val rt = Runtime.getRuntime()
        val heapMb = (rt.totalMemory() - rt.freeMemory()) / 1048576
        val usedDev = mi.totalMem - mi.availMem
        body.addView(Ui.row(c,
            Ui.statCard(c, "Memori aplikasi", "${pssTotalKb / 1024} MB",
                "${procs.size} proses · heap ${heapMb}/${rt.maxMemory() / 1048576} MB", coral),
            Ui.statCard(c, "RAM HP", String.format(Locale.US, "%.1f/%.1f GB", usedDev / 1e9, mi.totalMem / 1e9),
                "${usedDev * 100 / mi.totalMem.coerceAtLeast(1)}% terpakai" + if (mi.lowMemory) " · RAM menipis" else "", teal)))

        // Storage + WebView + ping
        val stat = StatFs(c.filesDir.absolutePath)
        val pkg = WebViewCompat.getCurrentWebViewPackage(c)
        body.addView(Ui.row(c,
            Ui.statCard(c, "Data profil", Ui.mb(Isolation.totalWebViewBytes(c)), "Bebas ${String.format(Locale.US, "%.1f GB", stat.availableBytes / 1e9)}", teal),
            Ui.statCard(c, "Engine WebView", pkg?.versionName?.substringBefore(' ') ?: "?",
                if (Isolation.multiProfileSupported()) "Multi-Profile didukung" else "Tanpa Multi-Profile", violet)))
        body.addView(Ui.row(c,
            Ui.statCard(c, "Probe muse.ai", pingMs?.let { "$it ms" } ?: (if (pingErr != null) "Gagal" else "…"),
                pingErr ?: "HEAD ${Prefs.museUrl(c)}", yellow)))

        // 7-day chart
        val cal = Calendar.getInstance()
        val dayKeys = (6 downTo 0).map { back ->
            val k = cal.clone() as Calendar
            k.add(Calendar.DAY_OF_YEAR, -back)
            k.get(Calendar.YEAR) * 1000 + k.get(Calendar.DAY_OF_YEAR) to
                arrayOf("Min", "Sen", "Sel", "Rab", "Kam", "Jum", "Sab")[k.get(Calendar.DAY_OF_WEEK) - 1]
        }
        val counts = IntArray(7)
        val perAcc = mutableMapOf<String, Int>()
        statuses.forEach { (id, s) ->
            val arr = s.optJSONArray("opens") ?: return@forEach
            for (i in 0 until arr.length()) {
                val t = Calendar.getInstance().apply { timeInMillis = arr.optLong(i) }
                val key = t.get(Calendar.YEAR) * 1000 + t.get(Calendar.DAY_OF_YEAR)
                val idx = dayKeys.indexOfFirst { it.first == key }
                if (idx >= 0) { counts[idx]++; perAcc[id] = (perAcc[id] ?: 0) + 1 }
            }
        }
        val chartCard = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(c, 16), Ui.dp(c, 14), Ui.dp(c, 16), Ui.dp(c, 14))
            setBackgroundResource(R.drawable.bg_card)
            addView(TextView(c).apply { text = "Aktivitas Sesi 7 Hari · ${counts.sum()} sesi"; textSize = 16f; paint.isFakeBoldText = true; setTextColor(Ui.attr(c, R.attr.mtText)) })
            addView(TextView(c).apply {
                text = accounts.joinToString("   ") { "${it.name} (${perAcc[it.id] ?: 0}x)" }.ifEmpty { "Belum ada sesi" }
                textSize = 12.5f; setTextColor(Ui.attr(c, R.attr.mtTextMuted)); setPadding(0, Ui.dp(c, 4), 0, Ui.dp(c, 8))
            })
            addView(BarChartView(c).apply {
                values = counts.toList(); labels = dayKeys.map { it.second }
                barColor = teal; todayColor = coral; textColor = Ui.attr(c, R.attr.mtText)
            })
        }
        body.addView(chartCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(c, 12) })

        // Per-account details
        accounts.forEach { a ->
            val s = statuses[a.id]
            val q = s?.optJSONObject("quota")
            val pss = Isolation.pssKb(c, a)
            val data = Isolation.dataBytes(c, a)
            val quota = if (q != null && !q.isNull("weekly"))
                "Kuota mingguan ${q.opt("weekly")}%" + (if (!q.isNull("reset")) ", reset ${q.optString("reset")}" else "") +
                    (if (!q.isNull("left")) ", sisa ${q.optString("left")} token" else "") +
                    "\nDibaca dari halaman muse.ai · ${Ui.time(q.optLong("syncedAt"))}"
            else "Kuota belum dibaca"
            val note = listOfNotNull(
                pss?.let { "RAM ${it / 1024} MB" } ?: if (a.mode == "process") "proses tidur" else "RAM bersama proses utama",
                data?.let { "data ${Ui.mb(it)}" },
                "isolasi: ${Isolation.modeLabel(a.mode)}" + if (a.mode == "process") " #${a.slot}" else ""
            ).joinToString(" · ")
            body.addView(Ui.row(c, Ui.statCard(c, a.name, if (Isolation.isRunning(c, a)) "Aktif" else "Tidur", "$note\n$quota", teal)))
        }
        body.addView(TextView(c).apply {
            textSize = 12f
            setTextColor(Ui.attr(c, R.attr.mtTextMuted))
            setPadding(Ui.dp(c, 4), Ui.dp(c, 14), Ui.dp(c, 4), 0)
            text = "Angka kuota dibaca dari teks halaman muse.ai milik akun itu, bukan dari API resmi. Kalau muse.ai mengubah tampilannya, angka bisa kosong."
        })
    }
}
