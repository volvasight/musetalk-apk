package id.volvasight.musetalk

import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder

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
     * IME is visible, hide the navbar and drop the content's bottom margin so
     * the composer sits directly above the keyboard; restore both after.
     * Applies to every tab (Akun/Grup/Tugas/Monitor).
     */
    private fun hideNavBarWhenKeyboardOpen() {
        val root = findViewById<View>(R.id.root)
        val navBar = findViewById<View>(R.id.navBar)
        val content = findViewById<View>(R.id.content)
        val navSpace = Ui.dp(this, 92)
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
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                apply(insets.isVisible(WindowInsetsCompat.Type.ime()) ||
                    insets.getInsets(WindowInsetsCompat.Type.ime()).bottom > 0)
            }
            insets
        }
        if (Build.VERSION.SDK_INT < 30) {
            // Pre-API-30 has no IME inset type: infer from the visible frame.
            root.viewTreeObserver.addOnGlobalLayoutListener {
                val rect = Rect()
                root.getWindowVisibleDisplayFrame(rect)
                val hidden = root.rootView.height - rect.bottom
                apply(hidden > root.rootView.height * 0.15)
            }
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
        val sbUrl = field(Prefs.sbUrl(this), "https://xxxx.supabase.co")
        val sbKey = field(Prefs.sbKey(this), "sb_publishable_…", secret = true)
        val usage = field(Prefs.usageUrl(this), Prefs.DEFAULT_USAGE_URL)
        val every = field(Prefs.inviteEvery(this).toString(), "5").apply { inputType = InputType.TYPE_CLASS_NUMBER }

        box.addView(label("Tema")); box.addView(themeGroup)
        box.addView(label("Alamat web grup")); box.addView(room)
        box.addView(label("Supabase URL (untuk tombol Gabungkan ke grup)")); box.addView(sbUrl)
        box.addView(label("Supabase publishable key, cuma disimpan di HP ini")); box.addView(sbKey)
        box.addView(label("Halaman pemakaian/kuota muse.ai")); box.addView(usage)
        box.addView(label("Interval cek ruangan di undangan (menit: 1/5/15/30/60)")); box.addView(every)
        box.addView(label("Versi aplikasi: ${BuildConfig.VERSION_NAME}"))
        box.addView(TextView(this).apply {
            textSize = 12f
            text = "Kunci Supabase jangan pakai service_role/secret. Siapa pun yang pegang kunci ini bisa baca semua pesan ruangan."
            setPadding(0, Ui.dp(this@MainActivity, 10), 0, 0)
        })
        val scroll = androidx.core.widget.NestedScrollView(this).apply { addView(box) }

        MaterialAlertDialogBuilder(this)
            .setTitle("Pengaturan")
            .setView(scroll)
            .setNegativeButton("Batal", null)
            .setNeutralButton("Cek update") { _, _ -> Updater.check(this, lifecycleScope, manual = true) }
            .setPositiveButton("Simpan") { _, _ ->
                val key = sbKey.text.toString()
                if (key.startsWith("sb_secret_") || key.contains("service_role")) {
                    MaterialAlertDialogBuilder(this).setMessage("Itu kunci rahasia (secret/service_role). Pakai publishable/anon key aja.").setPositiveButton("Oke", null).show()
                    return@setPositiveButton
                }
                Prefs.save(this, room.text.toString().trim(), Prefs.museUrl(this), usage.text.toString().trim(),
                    sbUrl.text.toString(), key, every.text.toString().toIntOrNull() ?: 5)
                val newTheme = if (themeGroup.checkedRadioButtonId == rAmoled.id) "amoled" else "krem"
                if (newTheme != Prefs.theme(this)) { Prefs.setTheme(this, newTheme); recreate() }
                else { grup()?.reloadIfUrlChanged(); tugas()?.reloadIfUrlChanged() }
            }
            .show()
    }
}
