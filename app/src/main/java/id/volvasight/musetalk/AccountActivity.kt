package id.volvasight.musetalk

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import org.json.JSONObject

/**
 * One muse.ai account = one full-screen WebView with its own login.
 * This IS the private chat with that agent (same as chatting in the Muse app); nothing goes via Supabase.
 *
 * Actions (EXTRA_ACTION):
 *  open      – normal use; counted as a session.
 *  compose   – open and paste EXTRA_TEXT into the composer, Kyra taps send herself.
 *  broadcast – paste EXTRA_TEXT, press send, verify, write a result for the main app, close.
 *  quota     – load the usage page, read quota numbers, write a result, close.
 */
open class AccountActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_ID = "id"
        const val EXTRA_NAME = "name"
        const val EXTRA_MODE = "mode"
        const val EXTRA_PROFILE = "profile"
        const val EXTRA_ACTION = "action"
        const val EXTRA_TEXT = "text"
        const val EXTRA_JOB = "job"
        const val EXTRA_STEP = "step"
        const val EXTRA_THEME = "theme"
        const val EXTRA_MUSE_URL = "museUrl"
        const val EXTRA_USAGE_URL = "usageUrl"
        const val ACTION_OPEN = "open"
        const val ACTION_COMPOSE = "compose"
        const val ACTION_BROADCAST = "broadcast"
        const val ACTION_QUOTA = "quota"

        /** Account ids whose chat is open in the main process (profile/single mode). */
        val openInMainProcess: MutableSet<String> = java.util.Collections.synchronizedSet(mutableSetOf())

        private val ALLOWED_SUFFIXES = listOf(
            "muse.ai", "meta.com", "meta.ai", "facebook.com", "facebook.net", "fbcdn.net",
            "instagram.com", "fbsbx.com", "accountscenter.meta.com", "google.com", "gstatic.com", "apple.com"
        )

        fun hostAllowed(host: String?): Boolean {
            val h = (host ?: return false).lowercase()
            return ALLOWED_SUFFIXES.any { h == it || h.endsWith(".$it") }
        }
    }

    private lateinit var web: WebView
    private lateinit var progress: ProgressBar
    private lateinit var banner: TextView
    private lateinit var sub: TextView
    private var balloon: TextView? = null
    private var keyboardOpen = false
    private val handler = Handler(Looper.getMainLooper())

    private var accId = ""
    private var accName = ""
    private var mode = "profile"
    private var profileName = ""
    private var action = ACTION_OPEN
    private var text = ""
    private var job = ""
    private var museUrl = Prefs.DEFAULT_MUSE_URL
    private var usageUrl = Prefs.DEFAULT_USAGE_URL
    private var actionStarted = false
    private var actionDone = false
    private var resumedAt = 0L
    private var fileCallback: ValueCallback<Array<Uri>>? = null

    private val filePicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val uris = WebChromeClient.FileChooserParams.parseResult(res.resultCode, res.data)
        fileCallback?.onReceiveValue(uris)
        fileCallback = null
    }

    /** WebView getUserMedia request waiting on the Android runtime-permission dialog. */
    private var pendingMediaRequest: PermissionRequest? = null

    private val mediaPermissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        val req = pendingMediaRequest ?: return@registerForActivityResult
        pendingMediaRequest = null
        grantMediaIfAllowed(req)
    }

    /**
     * Grant mic/camera to the page only for allowed hosts (muse.ai & co.) and
     * only the resources whose Android runtime permission Kyra actually gave.
     * Anything else (other hosts, MIDI, protected media) is denied.
     */
    private fun grantMediaIfAllowed(req: PermissionRequest) {
        if (!hostAllowed(req.origin?.host)) { req.deny(); return }
        val granted = req.resources.filter { res ->
            when (res) {
                PermissionRequest.RESOURCE_AUDIO_CAPTURE ->
                    ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                        PackageManager.PERMISSION_GRANTED
                PermissionRequest.RESOURCE_VIDEO_CAPTURE ->
                    ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
                        PackageManager.PERMISSION_GRANTED
                else -> false
            }
        }
        if (granted.isEmpty()) req.deny() else req.grant(granted.toTypedArray())
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(Prefs.themeRes(intent.getStringExtra(EXTRA_THEME) ?: "krem"))
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_account)

        accId = intent.getStringExtra(EXTRA_ID) ?: run { finish(); return }
        accName = intent.getStringExtra(EXTRA_NAME) ?: "Akun"
        mode = intent.getStringExtra(EXTRA_MODE) ?: "profile"
        profileName = intent.getStringExtra(EXTRA_PROFILE) ?: ""
        action = intent.getStringExtra(EXTRA_ACTION) ?: ACTION_OPEN
        text = intent.getStringExtra(EXTRA_TEXT) ?: ""
        job = intent.getStringExtra(EXTRA_JOB) ?: ""
        museUrl = intent.getStringExtra(EXTRA_MUSE_URL) ?: Prefs.DEFAULT_MUSE_URL
        usageUrl = intent.getStringExtra(EXTRA_USAGE_URL) ?: Prefs.DEFAULT_USAGE_URL

        findViewById<TextView>(R.id.accTitle).text = accName
        sub = findViewById(R.id.accSub)
        progress = findViewById(R.id.accProgress)
        banner = findViewById(R.id.accBanner)
        findViewById<View>(R.id.accBack).setOnClickListener { finish() }
        findViewById<View>(R.id.accMenu).setOnClickListener { showMenu(it) }
        setupBalloon()

        web = WebView(this)
        if (mode == "profile" && profileName.isNotEmpty()) {
            // Must happen before the WebView loads anything.
            ProfileStore.getInstance().getOrCreateProfile(profileName)
            WebViewCompat.setProfile(web, profileName)
        }
        findViewById<FrameLayout>(R.id.accWebHolder).addView(web,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            // Suara balasan telepon harus bisa bunyi tanpa ketukan tambahan.
            mediaPlaybackRequiresUserGesture = false
            setSupportMultipleWindows(false)
            allowFileAccess = false
            allowContentAccess = false
        }
        cookieManager().setAcceptCookie(true)
        cookieManager().setAcceptThirdPartyCookies(web, true)

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                if (uri.scheme == "https" && hostAllowed(uri.host)) return false
                if (uri.scheme == "about" || uri.scheme == "blob" || uri.scheme == "data") return false
                try { startActivity(Intent(Intent.ACTION_VIEW, uri)) } catch (_: ActivityNotFoundException) {}
                return true
            }

            override fun onPageFinished(view: WebView, url: String) {
                progress.visibility = View.GONE
                sub.text = Uri.parse(url).host ?: url
                if (!actionStarted && action != ACTION_OPEN) {
                    actionStarted = true
                    handler.postDelayed({ runAction(0) }, 3500)
                }
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress.visibility = if (newProgress < 100) View.VISIBLE else View.GONE
            }

            override fun onShowFileChooser(view: WebView, cb: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = cb
                return try { filePicker.launch(params.createIntent()); true } catch (_: Exception) { fileCallback = null; false }
            }

            // Telepon suara muse.ai minta mic (getUserMedia). Default WebChromeClient
            // menolak semua, jadi harus ditangani: minta izin Android dulu bila belum
            // ada, lalu grant hanya untuk host yang diizinkan.
            override fun onPermissionRequest(request: PermissionRequest) {
                if (!hostAllowed(request.origin?.host)) { request.deny(); return }
                val needed = mutableListOf<String>()
                if (PermissionRequest.RESOURCE_AUDIO_CAPTURE in request.resources &&
                    ContextCompat.checkSelfPermission(this@AccountActivity, Manifest.permission.RECORD_AUDIO) !=
                        PackageManager.PERMISSION_GRANTED
                ) needed += Manifest.permission.RECORD_AUDIO
                if (PermissionRequest.RESOURCE_VIDEO_CAPTURE in request.resources &&
                    ContextCompat.checkSelfPermission(this@AccountActivity, Manifest.permission.CAMERA) !=
                        PackageManager.PERMISSION_GRANTED
                ) needed += Manifest.permission.CAMERA
                if (needed.isEmpty()) {
                    grantMediaIfAllowed(request)
                } else {
                    pendingMediaRequest?.deny()
                    pendingMediaRequest = request
                    mediaPermissions.launch(needed.toTypedArray())
                }
            }

            override fun onPermissionRequestCanceled(request: PermissionRequest) {
                if (pendingMediaRequest === request) pendingMediaRequest = null
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if ((action == ACTION_BROADCAST || action == ACTION_QUOTA) && !actionDone) { finishAction(false, "Dibatalkan."); return }
                if (web.canGoBack()) web.goBack() else finish()
            }
        })

        when (action) {
            ACTION_BROADCAST -> {
                findViewById<View>(R.id.accOverlay).visibility = View.VISIBLE
                findViewById<TextView>(R.id.accOverlayStep).text = intent.getStringExtra(EXTRA_STEP) ?: ""
            }
            ACTION_QUOTA -> {
                findViewById<View>(R.id.accOverlay).visibility = View.VISIBLE
                findViewById<TextView>(R.id.accOverlayTitle).text = "Membaca kuota"
                findViewById<TextView>(R.id.accOverlayStep).text = intent.getStringExtra(EXTRA_STEP) ?: ""
            }
            ACTION_COMPOSE -> showBanner("Menempel teks ke kotak ketik… nanti kamu yang ketuk kirim.")
        }
        if (action != ACTION_OPEN && action != ACTION_COMPOSE) {
            // Safety timeout so a broken page never leaves the job hanging.
            handler.postDelayed({ finishAction(false, "Waktu habis: halaman muse.ai tidak siap dalam 60 detik.") }, 60_000)
        }

        if (action == ACTION_OPEN) {
            Store.updateStatus(this, accId) { s ->
                val opens = s.optJSONArray("opens") ?: org.json.JSONArray()
                opens.put(System.currentTimeMillis())
                while (opens.length() > 200) opens.remove(0)
                s.put("opens", opens)
                s.put("lastOpen", System.currentTimeMillis())
            }
        }

        val start = if (action == ACTION_QUOTA) usageUrl else (savedInstanceState?.getString("url") ?: museUrl)
        if (savedInstanceState != null) web.restoreState(savedInstanceState)
        if (web.url == null) web.loadUrl(start)
    }

    private fun cookieManager(): CookieManager =
        if (mode == "profile" && profileName.isNotEmpty())
            ProfileStore.getInstance().getOrCreateProfile(profileName).cookieManager
        else CookieManager.getInstance()

    private fun showBanner(msg: String) { banner.text = msg; banner.visibility = View.VISIBLE }

    private fun eval(js: String, cb: (JSONObject) -> Unit) {
        web.evaluateJavascript(js) { raw -> cb(MuseJs.parse(raw)) }
    }

    private fun runAction(attempt: Int) {
        if (actionDone || isFinishing) return
        when (action) {
            ACTION_QUOTA -> eval(MuseJs.quota) { r ->
                if (r.optBoolean("ok")) {
                    saveQuota(r)
                    finishAction(true, "Kuota terbaca: ${r.opt("weekly")}% mingguan.")
                } else if (attempt < 6) handler.postDelayed({ runAction(attempt + 1) }, 2500)
                else finishAction(false, "Angka kuota tidak ketemu di halaman langganan muse.ai.")
            }
            ACTION_COMPOSE, ACTION_BROADCAST -> eval(MuseJs.fill(text)) { r ->
                if (!r.optBoolean("ok")) {
                    if (attempt < 6) handler.postDelayed({ runAction(attempt + 1) }, 2500)
                    else finishAction(false, r.optString("msg", "Kotak ketik tidak ditemukan."))
                    return@eval
                }
                if (action == ACTION_COMPOSE) {
                    finishAction(true, "Teks sudah ditempel. Periksa lalu ketuk kirim.")
                    return@eval
                }
                handler.postDelayed({
                    eval(MuseJs.send) { s ->
                        if (!s.optBoolean("ok")) { finishAction(false, s.optString("msg")); return@eval }
                        handler.postDelayed({
                            eval(MuseJs.verify) { v -> finishAction(v.optBoolean("ok"), v.optString("msg")) }
                        }, 2500)
                    }
                }, 900)
            }
        }
    }

    private fun saveQuota(r: JSONObject) {
        Store.updateStatus(this, accId) { s ->
            s.put("quota", JSONObject()
                .put("weekly", r.opt("weekly") ?: JSONObject.NULL)
                .put("extra", r.opt("extra") ?: JSONObject.NULL)
                .put("reset", r.opt("reset") ?: JSONObject.NULL)
                .put("left", r.opt("left") ?: JSONObject.NULL)
                .put("plan", r.opt("plan") ?: JSONObject.NULL)
                .put("syncedAt", System.currentTimeMillis())
                .put("source", r.optString("url")))
        }
    }

    private fun finishAction(ok: Boolean, msg: String) {
        if (actionDone) return
        actionDone = true
        handler.removeCallbacksAndMessages(null)
        if (job.isNotEmpty()) Store.writeResult(this, job, accId, ok, msg)
        if (action == ACTION_BROADCAST || action == ACTION_QUOTA) { handler.postDelayed({ finish() }, 150); return }
        showBanner((if (ok) "✓ " else "✗ ") + msg)
        if (action == ACTION_QUOTA) handler.postDelayed({ finish() }, 1500)
        else Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    /**
     * Muse Multi-style in-app balloon to switch accounts without going back to
     * the Akun tab. Only for normal browsing (ACTION_OPEN): hidden during
     * compose (switching would drop the pasted text) and behind the
     * broadcast/quota cover. Draggable, snaps to the nearest side edge, and
     * hides while the keyboard is open so it never covers the composer.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun setupBalloon() {
        if (action != ACTION_OPEN) return
        val root = findViewById<FrameLayout>(R.id.accRoot)
        val size = Ui.dp(this, 52)
        val b = TextView(this).apply {
            text = accName.trim().firstOrNull()?.uppercase() ?: "M"
            textSize = 19f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            contentDescription = "Pindah akun"
            alpha = 0.92f
            elevation = Ui.dp(this@AccountActivity, 6).toFloat()
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Ui.attr(this@AccountActivity, R.attr.mtAccent))
                setStroke(Ui.dp(this@AccountActivity, 2), Color.WHITE)
            }
            setOnClickListener { showSwitcher() }
        }
        root.addView(b, FrameLayout.LayoutParams(size, size, Gravity.BOTTOM or Gravity.END).apply {
            marginEnd = Ui.dp(this@AccountActivity, 14)
            bottomMargin = Ui.dp(this@AccountActivity, 168) // well above the muse.ai composer + send button (Kyra phone feedback)
        })
        balloon = b

        var downX = 0f; var downY = 0f; var startX = 0f; var startY = 0f; var moved = false
        b.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY
                    startX = v.x; startY = v.y; moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX; val dy = event.rawY - downY
                    if (kotlin.math.abs(dx) + kotlin.math.abs(dy) > Ui.dp(this, 8)) moved = true
                    if (moved) {
                        v.x = (startX + dx).coerceIn(0f, (root.width - v.width).toFloat().coerceAtLeast(0f))
                        v.y = (startY + dy).coerceIn(0f, (root.height - v.height).toFloat().coerceAtLeast(0f))
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (moved) {
                        // Snap to the nearest side edge, keep vertical position.
                        val margin = Ui.dp(this, 14).toFloat()
                        val targetX = if (v.x + v.width / 2 < root.width / 2) margin
                            else (root.width - v.width - margin).coerceAtLeast(0f)
                        v.animate().x(targetX).setDuration(160).start()
                    } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                        v.performClick()
                    }
                    true
                }
                else -> false
            }
        }

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val ime = insets.isVisible(WindowInsetsCompat.Type.ime()) ||
                insets.getInsets(WindowInsetsCompat.Type.ime()).bottom > 0
            if (ime != keyboardOpen) {
                keyboardOpen = ime
                balloon?.visibility = if (ime) View.GONE else View.VISIBLE
            }
            insets
        }
    }

    private fun showSwitcher() {
        val accounts = Store.accounts(this)
        val labels = ArrayList<String>()
        labels.add("← Kembali ke daftar akun")
        accounts.forEach { a -> labels.add((if (a.id == accId) "✓ " else "") + a.name) }
        AlertDialog.Builder(this)
            .setTitle("Pindah akun")
            .setItems(labels.toTypedArray()) { _, which ->
                if (which == 0) {
                    finish() // back to the Akun tab underneath
                } else {
                    val target = accounts.getOrNull(which - 1)
                    if (target != null && target.id != accId) {
                        startActivity(Isolation.intent(this, target, ACTION_OPEN))
                        finish()
                    }
                }
            }
            .show()
    }

    private fun showMenu(anchor: View) {
        val m = PopupMenu(this, anchor)
        m.menu.add(0, 1, 0, "Sinkron kuota dari halaman ini")
        m.menu.add(0, 2, 1, "Tempel teks dari clipboard")
        m.menu.add(0, 3, 2, "Buka halaman utama muse.ai")
        m.menu.add(0, 4, 3, "Buka halaman pemakaian")
        m.menu.add(0, 5, 4, "Muat ulang")
        m.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> eval(MuseJs.quota) { r ->
                    if (r.optBoolean("ok")) { saveQuota(r); Toast.makeText(this, "Kuota tersimpan: ${r.opt("weekly")}% mingguan", Toast.LENGTH_LONG).show() }
                    else Toast.makeText(this, "Angka kuota tidak ketemu di halaman ini.", Toast.LENGTH_LONG).show()
                }
                2 -> {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
                    if (clip.isBlank()) Toast.makeText(this, "Clipboard kosong.", Toast.LENGTH_SHORT).show()
                    else eval(MuseJs.fill(clip)) { r -> Toast.makeText(this, r.optString("msg"), Toast.LENGTH_LONG).show() }
                }
                3 -> web.loadUrl(museUrl)
                4 -> web.loadUrl(usageUrl)
                5 -> web.reload()
            }
            true
        }
        m.show()
    }

    override fun onResume() {
        super.onResume()
        if (!::web.isInitialized) return
        resumedAt = System.currentTimeMillis()
        if (mode != "process") openInMainProcess.add(accId)
        web.onResume()
    }

    override fun onPause() {
        super.onPause()
        if (!::web.isInitialized) return
        web.onPause()
        cookieManager().flush()
        val spent = if (action == ACTION_OPEN && resumedAt > 0) System.currentTimeMillis() - resumedAt else 0L
        val hasCookie = !cookieManager().getCookie(museUrl).isNullOrEmpty()
        Store.updateStatus(this, accId) { s ->
            s.put("totalMs", s.optLong("totalMs") + spent)
            s.put("hasCookie", hasCookie)
            s.put("lastSeen", System.currentTimeMillis())
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (!::web.isInitialized) return
        web.url?.let { outState.putString("url", it) }
        web.saveState(outState)
    }

    override fun finish() {
        super.finish()
        if (action == ACTION_BROADCAST || action == ACTION_QUOTA) {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        openInMainProcess.remove(accId)
        if (!actionDone && job.isNotEmpty()) Store.writeResult(this, job, accId, false, "Ditutup sebelum selesai.")
        fileCallback?.onReceiveValue(null)
        pendingMediaRequest?.deny(); pendingMediaRequest = null
        if (::web.isInitialized) { (web.parent as? FrameLayout)?.removeView(web); web.destroy() }
        super.onDestroy()
    }
}

/** Main process: Multi-Profile mode or the single-account fallback. */
class AccountActivityMain : AccountActivity()

/** Process-isolation slots (see AndroidManifest: android:process=":pN"). */
class AccountActivityP1 : AccountActivity()
class AccountActivityP2 : AccountActivity()
class AccountActivityP3 : AccountActivity()
class AccountActivityP4 : AccountActivity()
class AccountActivityP5 : AccountActivity()
class AccountActivityP6 : AccountActivity()
class AccountActivityP7 : AccountActivity()
class AccountActivityP8 : AccountActivity()
