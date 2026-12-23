package id.volvasight.musetalk

import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {
    private val tags = listOf("akun", "grup", "tugas", "monitor")
    private var current = "akun"

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(Prefs.themeRes(Prefs.theme(this)))
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        Store.clearOldResults(this)
        try { Isolation.finishPendingDeletes(this) } catch (_: Throwable) {}

        current = savedInstanceState?.getString("tab") ?: "akun"
        val fm = supportFragmentManager
        if (fm.findFragmentByTag("akun") == null) {
            fm.beginTransaction()
                .add(R.id.content, AkunFragment(), "akun")
                .add(R.id.content, GrupFragment(), "grup")
                .add(R.id.content, TugasFragment(), "tugas")
                .add(R.id.content, MonitorFragment(), "monitor")
                .commitNow()
        } else if (fm.findFragmentByTag("tugas") == null) {
            // Restored from a pre-1.0.8 state that had no Tugas tab.
            fm.beginTransaction().add(R.id.content, TugasFragment(), "tugas").commitNow()
        }
        findViewById<View>(R.id.navAkun).setOnClickListener { show("akun") }
        findViewById<View>(R.id.navGrup).setOnClickListener { show("grup") }
        findViewById<View>(R.id.navTugas).setOnClickListener { show("tugas") }
        findViewById<View>(R.id.navMonitor).setOnClickListener { show("monitor") }
        show(current)
        handleClaimIntent(intent)
        hideNavBarWhenKeyboardOpen()
        if (savedInstanceState == null) Updater.autoCheck(this, lifecycleScope)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val g = fm.findFragmentByTag("grup") as? GrupFragment
                when {
                    current == "grup" && g?.goBack() == true -> Unit
                    current != "akun" -> show("akun")
                    else -> { isEnabled = false; onBackPressedDispatcher.onBackPressed() }
                }
            }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleClaimIntent(intent)
    }

    /**
     * Link klaim sekali pakai: musetalk://claim?code=...
     * Kode ditukar ke token member room Cloudflare lalu disimpan di prefs privat.
     * Login akun muse.ai di tab Akun tidak disentuh sama sekali.
     */
    private fun handleClaimIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme != "musetalk" || data.host != "claim") return
        val code = data.getQueryParameter("code")?.trim().orEmpty()
        // Jangan proses ulang kode yang sama saat activity dibuat ulang.
        intent.data = null
        if (code.length < 20) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Link klaim tidak valid")
                .setMessage("Kode klaim kosong atau terlalu pendek. Minta link klaim baru ke Paijo.")
                .setPositiveButton("Oke", null).show()
            return
        }
        Toast.makeText(this, "Menyambungkan ke room Cloudflare…", Toast.LENGTH_LONG).show()
        val appCtx = applicationContext
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val (member, token) = CloudflareRoom.claim(appCtx, code)
                    Prefs.setCfToken(appCtx, token, member)
                    member to null
                } catch (e: Exception) {
                    null to (e.message ?: "Gagal menukar kode klaim.")
                }
            }
            val (member, error) = result
            if (error != null) {
                MaterialAlertDialogBuilder(this@MainActivity)
                    .setTitle("Klaim gagal")
                    .setMessage("$error\n\nLink klaim hanya berlaku sekali dan 15 menit. Minta link baru ke Paijo kalau sudah kedaluwarsa.")
                    .setPositiveButton("Oke", null).show()
            } else {
                grup()?.reloadRoom()
                tugas()?.refresh()
                show("grup")
                MaterialAlertDialogBuilder(this@MainActivity)
                    .setTitle("Tersambung ✓")
                    .setMessage("Muse Talk tersambung ke room Cloudflare sebagai $member. Tab Grup dan Tugas sekarang memakai Cloudflare; login akun muse.ai tetap seperti sebelumnya.")
                    .setPositiveButton("Buka Grup", null).show()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("tab", current)
    }

    fun show(tag: String) {
        current = tag
        val fm = supportFragmentManager
        val tx = fm.beginTransaction()
        tags.forEach { t -> fm.findFragmentByTag(t)?.let { f: Fragment -> if (t == tag) tx.show(f) else tx.hide(f) } }
        tx.commitAllowingStateLoss()
        val ids = mapOf("akun" to R.id.navAkun, "grup" to R.id.navGrup, "tugas" to R.id.navTugas, "monitor" to R.id.navMonitor)
        ids.forEach { (t, id) ->
            val v = findViewById<TextView>(id)
            val sel = t == tag
            v.setBackgroundResource(if (sel) R.drawable.bg_nav_selected else 0)
            v.setTextColor(Ui.attr(this, if (sel) R.attr.mtNavTextSelected else R.attr.mtNavText))
        }
    }

    private var keyboardOpen = false

    /**
     * adjustResize shrinks the window when the keyboard opens, which used to
     * leave the bottom navbar floating right above the keyboard. While the
     * keyboard is open, hide the navbar and drop the content's bottom margin
     * so the composer sits directly above the keyboard; restore both after.
     * Applies to every tab (Akun/Grup/Tugas/Monitor).
     *
     * Detection must not rely on the IME inset alone: this window is not
     * edge-to-edge, so with adjustResize the window itself shrinks and the
     * IME inset bottom often stays 0 at the root listener (that is why
     * v1.0.9 still floated on Kyra's phone). Combine every signal on ALL
     * API levels; any one true means the keyboard is open:
     *  (a) IME inset visible / bottom > 0 (API 30+),
     *  (b) root height shrunk vs the tallest height seen (adjustResize),
     *  (c) visible display frame shrunk / its bottom lifted vs tallest seen.
     */
    private fun hideNavBarWhenKeyboardOpen() {
        val root = findViewById<View>(R.id.root)
        val navBar = findViewById<View>(R.id.navBar)
        val content = findViewById<View>(R.id.content)
        val navSpace = Ui.dp(this, 92)
        // A keyboard is far taller than status/nav bars, so this much
        // shrink cannot be system bars appearing/disappearing. Capped at
        // 15% of the display height so landscape keyboards still count.
        val shrinkThreshold = minOf(
            Ui.dp(this, 160),
            maxOf(Ui.dp(this, 100), (resources.displayMetrics.heightPixels * 0.15).toInt())
        )
        var imeInsetOpen = false
        // Seed with the full display height so even a first layout that is
        // already shrunk (keyboard open at start) counts as shrunk; the
        // status bar accounts for well under the threshold.
        var maxRootHeight = resources.displayMetrics.heightPixels
        var maxVisibleHeight = 0
        var maxVisibleBottom = 0
        fun apply(open: Boolean) {
            if (open == keyboardOpen) return
            keyboardOpen = open
            val lp = content.layoutParams as ViewGroup.MarginLayoutParams
            lp.bottomMargin = if (open) 0 else navSpace
            content.layoutParams = lp
            if (open) {
                navBar.animate().cancel()
                navBar.animate().alpha(0f).translationY(Ui.dp(this, 24).toFloat())
                    .setDuration(150)
                    .withEndAction { if (keyboardOpen) navBar.visibility = View.GONE }
                    .start()
            } else {
                navBar.animate().cancel()
                navBar.visibility = View.VISIBLE
                navBar.alpha = 0f
                navBar.translationY = Ui.dp(this, 24).toFloat()
                navBar.animate().alpha(1f).translationY(0f).setDuration(150).start()
            }
        }
        fun evaluate() {
            val rootHeight = root.height
            if (rootHeight > maxRootHeight) maxRootHeight = rootHeight
            val rect = Rect()
            root.getWindowVisibleDisplayFrame(rect)
            if (rect.height() > maxVisibleHeight) maxVisibleHeight = rect.height()
            if (rect.bottom > maxVisibleBottom) maxVisibleBottom = rect.bottom
            val rootShrunk = rootHeight > 0 &&
                maxRootHeight - rootHeight > shrinkThreshold &&
                maxRootHeight - rootHeight > maxRootHeight * 0.15
            val frameShrunk = rect.height() > 0 &&
                ((maxVisibleHeight - rect.height() > shrinkThreshold &&
                    maxVisibleHeight - rect.height() > maxVisibleHeight * 0.15) ||
                    maxVisibleBottom - rect.bottom > shrinkThreshold)
            apply(imeInsetOpen || rootShrunk || frameShrunk)
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                imeInsetOpen = insets.isVisible(WindowInsetsCompat.Type.ime()) ||
                    insets.getInsets(WindowInsetsCompat.Type.ime()).bottom > 0
            }
            evaluate()
            insets
        }
        // Runs on every API level: adjustResize changes the root height and
        // the visible frame whenever the keyboard opens or closes, even
        // when no IME inset is ever delivered.
        root.viewTreeObserver.addOnGlobalLayoutListener { evaluate() }
        root.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) evaluate()
        }
    }

    fun grup(): GrupFragment? = supportFragmentManager.findFragmentByTag("grup") as? GrupFragment
    fun tugas(): TugasFragment? = supportFragmentManager.findFragmentByTag("tugas") as? TugasFragment

    fun openSettings() {
        val pad = Ui.dp(this, 20)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, Ui.dp(this@MainActivity, 8), pad, 0) }
        fun label(t: String) = TextView(this).apply { text = t; textSize = 13f; setPadding(0, Ui.dp(this@MainActivity, 12), 0, 2) }
        fun field(v: String, hint: String, secret: Boolean = false) = EditText(this).apply {
            setText(v); this.hint = hint; textSize = 14f
            inputType = if (secret) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                        else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        val themeGroup = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val rKrem = RadioButton(this).apply { text = "Senja"; id = View.generateViewId() }
        val rAmoled = RadioButton(this).apply { text = "AMOLED"; id = View.generateViewId() }
        themeGroup.addView(rKrem); themeGroup.addView(rAmoled)
        themeGroup.check(if (Prefs.theme(this) == "amoled") rAmoled.id else rKrem.id)
        val room = field(Prefs.roomUrl(this), Prefs.DEFAULT_ROOM_URL)
        val usage = field(Prefs.usageUrl(this), Prefs.DEFAULT_USAGE_URL)
        val cfMember = Prefs.cfMember(this)
        val cfStatus = TextView(this).apply {
            textSize = 13f
            text = if (Prefs.cfToken(this@MainActivity).isNotBlank())
                "Room Cloudflare: tersambung sebagai ${cfMember.ifBlank { "member" }} ✓"
            else
                "Room Cloudflare: belum tersambung. Buka link klaim dari Paijo untuk menyambungkan tab Grup/Tugas."
            setPadding(0, Ui.dp(this@MainActivity, 4), 0, Ui.dp(this@MainActivity, 4))
        }
        val disconnect = Button(this).apply {
            text = "Putuskan token Cloudflare"
            isEnabled = Prefs.cfToken(this@MainActivity).isNotBlank()
            setOnClickListener {
                Prefs.clearCfToken(this@MainActivity)
                grup()?.reloadRoom()
                tugas()?.refresh()
                cfStatus.text = "Room Cloudflare: token diputus dari HP ini. Sambungkan lagi lewat link klaim baru dari Paijo."
                isEnabled = false
                Toast.makeText(this@MainActivity, "Token Cloudflare diputus.", Toast.LENGTH_LONG).show()
            }
        }

        val claimField = field("", "Kode klaim dari Paijo", secret = true)
        val connect = Button(this).apply {
            text = "Sambungkan pakai kode klaim"
            setOnClickListener {
                val code = claimField.text.toString().trim()
                if (code.length < 20) {
                    Toast.makeText(this@MainActivity, "Kode klaim kosong/terlalu pendek.", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                Toast.makeText(this@MainActivity, "Menyambungkan ke room Cloudflare…", Toast.LENGTH_LONG).show()
                val appCtx = applicationContext
                lifecycleScope.launch {
                    val result = withContext(Dispatchers.IO) {
                        try {
                            val (member, token) = CloudflareRoom.claim(appCtx, code)
                            Prefs.setCfToken(appCtx, token, member)
                            member to null
                        } catch (e: Exception) { null to (e.message ?: "Gagal menukar kode klaim.") }
                    }
                    val (member, error) = result
                    if (error != null) {
                        MaterialAlertDialogBuilder(this@MainActivity)
                            .setTitle("Klaim gagal").setMessage(error)
                            .setPositiveButton("Oke", null).show()
                    } else {
                        cfStatus.text = "Room Cloudflare: tersambung sebagai $member ✓"
                        disconnect.isEnabled = true
                        grup()?.reloadRoom(); tugas()?.refresh(); show("grup")
                        Toast.makeText(this@MainActivity, "Tersambung sebagai $member ✓", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
        box.addView(label("Tema")); box.addView(themeGroup)
        box.addView(label("Alamat room Cloudflare (tab Grup/Tugas)")); box.addView(room)
        box.addView(cfStatus); box.addView(disconnect)
        box.addView(label("Kode klaim sekali pakai (dari Paijo)")); box.addView(claimField); box.addView(connect)
        box.addView(label("Halaman pemakaian/kuota muse.ai")); box.addView(usage)
        box.addView(label("Versi aplikasi: ${BuildConfig.VERSION_NAME}"))
        box.addView(TextView(this).apply {
            textSize = 12f
            text = "Room lama Supabase sudah tidak dipakai. Token Cloudflare hanya disimpan di HP ini; jangan bagikan link klaim ke siapa pun."
            setPadding(0, Ui.dp(this@MainActivity, 10), 0, 0)
        })
        val scroll = androidx.core.widget.NestedScrollView(this).apply { addView(box) }

        MaterialAlertDialogBuilder(this)
            .setTitle("Pengaturan")
            .setView(scroll)
            .setNegativeButton("Batal", null)
            .setNeutralButton("Cek update") { _, _ -> Updater.check(this, lifecycleScope, manual = true) }
            .setPositiveButton("Simpan") { _, _ ->
                Prefs.save(this, room.text.toString().trim(), usage.text.toString().trim())
                val newTheme = if (themeGroup.checkedRadioButtonId == rAmoled.id) "amoled" else "krem"
                if (newTheme != Prefs.theme(this)) { Prefs.setTheme(this, newTheme); recreate() }
                else { grup()?.reloadRoom(); tugas()?.refresh() }
            }
            .show()
    }
}
