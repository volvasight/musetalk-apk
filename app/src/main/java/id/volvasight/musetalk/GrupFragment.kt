package id.volvasight.musetalk

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject

/**
 * Grup tab: room Cloudflare (Worker + Durable Object) di WebView proses utama,
 * terpisah dari semua akun muse.ai. Token member dari link klaim disimpan di
 * prefs aplikasi lalu disuntikkan ke localStorage origin room (mt_token)
 * supaya web UI langsung masuk tanpa tempel token manual.
 */
class GrupFragment : Fragment() {
    private var web: WebView? = null
    private var loadedUrl = ""
    private var injectedForTokenHash = 0
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private val picker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        fileCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res.resultCode, res.data))
        fileCallback = null
    }

    private fun roomHost(): String? =
        Uri.parse(Prefs.roomUrl(requireContext())).host?.lowercase()

    private fun allowed(uri: Uri): Boolean {
        val h = uri.host?.lowercase() ?: return false
        return uri.scheme == "https" && h == roomHost()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_grup, container, false)

    @SuppressLint("SetJavaScriptEnabled")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val progress = view.findViewById<ProgressBar>(R.id.grupProgress)
        val w = WebView(requireContext())
        web = w
        view.findViewById<FrameLayout>(R.id.grupWebHolder).addView(w,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        w.settings.allowFileAccess = false
        w.settings.allowContentAccess = false
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (allowed(request.url)) return false
                try { startActivity(Intent(Intent.ACTION_VIEW, request.url)) } catch (_: ActivityNotFoundException) {}
                return true
            }
            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                injectToken(view, url)
            }
            override fun onPageFinished(view: WebView, url: String) {
                progress.visibility = View.GONE
                view.evaluateJavascript(COPY_SHIM, null)
                injectToken(view, url, reloadIfLoginVisible = true)
            }
        }
        w.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, p: Int) { progress.visibility = if (p < 100) View.VISIBLE else View.GONE }
            override fun onShowFileChooser(view: WebView, cb: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = cb
                return try { picker.launch(params.createIntent()); true } catch (_: Exception) { fileCallback = null; false }
            }
        }
        // Lampiran room diunduh web UI lewat blob; URL https biasa dibuka eksternal.
        w.setDownloadListener { url, _, _, _, _ ->
            if (url.startsWith("https://")) {
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: ActivityNotFoundException) {}
            } else {
                context?.let { Toast.makeText(it, "Unduhan lampiran dari tab Grup belum didukung WebView; buka room di browser untuk mengunduh.", Toast.LENGTH_LONG).show() }
            }
        }
        // Web "Salin" buttons: navigator.clipboard is often blocked inside a WebView,
        // so the room page gets a small copy bridge, limited to the room's own origin.
        val roomOrigin = Prefs.roomOrigin(requireContext())
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) try {
            WebViewCompat.addWebMessageListener(w, "museTalkCopy", setOf(roomOrigin)) { _, msg, _, _, _ ->
                val text = msg.data ?: return@addWebMessageListener
                val ctx = context ?: return@addWebMessageListener
                (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText("Muse Talk", text))
                Toast.makeText(ctx, "Disalin ✓", Toast.LENGTH_SHORT).show()
            }
        } catch (_: Exception) {}
        view.findViewById<View>(R.id.grupReload).setOnClickListener { injectedForTokenHash = 0; w.clearCache(true); load() }
        if (savedInstanceState != null && w.restoreState(savedInstanceState) != null) {
            loadedUrl = Prefs.roomUrl(requireContext())
        } else load()
    }

    /**
     * Suntikkan token member ke localStorage origin room. Kalau halaman sudah
     * terlanjur menampilkan form login, reload sekali saja per token.
     */
    private fun injectToken(view: WebView, url: String?, reloadIfLoginVisible: Boolean = false) {
        val ctx = context ?: return
        val token = Prefs.cfToken(ctx)
        if (token.isBlank()) return
        val host = url?.let { Uri.parse(it).host?.lowercase() } ?: return
        if (host != roomHost()) return
        val js = """
          (function(){try{
            var had = localStorage.getItem('mt_token');
            localStorage.setItem('mt_token', ${JSONObject.quote(token)}); // prefs aplikasi = sumber token resmi (klaim lewat Pengaturan)
            var login = document.getElementById('loginCard');
            var app = document.getElementById('app');
            var loginVisible = !!login && getComputedStyle(login).display !== 'none' &&
              (!app || getComputedStyle(app).display === 'none');
            return loginVisible ? 'login' : 'ok';
          }catch(e){ return 'err'; }})()
        """.trimIndent()
        view.evaluateJavascript(js) { result ->
            if (reloadIfLoginVisible && result?.contains("login") == true &&
                injectedForTokenHash != token.hashCode()) {
                injectedForTokenHash = token.hashCode()
                view.reload()
            }
        }
    }

    private fun load() {
        val ctx = requireContext()
        loadedUrl = Prefs.roomUrl(ctx)
        injectedForTokenHash = 0
        web?.loadUrl(loadedUrl)
    }

    fun reloadIfUrlChanged() { if (Prefs.roomUrl(requireContext()) != loadedUrl) load() }

    /** Setelah klaim token / putuskan token: muat ulang room dengan token terbaru. */
    fun reloadRoom() { injectedForTokenHash = 0; load() }

    fun goBack(): Boolean {
        val w = web ?: return false
        if (w.canGoBack()) { w.goBack(); return true }
        return false
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web?.saveState(outState)
    }

    override fun onDestroyView() {
        fileCallback?.onReceiveValue(null)
        fileCallback = null
        web?.let { (it.parent as? ViewGroup)?.removeView(it); it.destroy() }
        web = null
        super.onDestroyView()
    }

    companion object {
        private const val COPY_SHIM = """
          (function(){try{
            if(!window.museTalkCopy||window.__mtCopy) return; window.__mtCopy=1;
            var c=navigator.clipboard||{};
            var f=function(t){window.museTalkCopy.postMessage(String(t)); return Promise.resolve();};
            try{ Object.defineProperty(navigator,'clipboard',{value:Object.assign(Object.create(Object.getPrototypeOf(c)||{}),{writeText:f,readText:c.readText&&c.readText.bind(c)}),configurable:true}); }
            catch(e){ try{ c.writeText=f; }catch(_){} }
          }catch(e){}})();
        """
    }
}
