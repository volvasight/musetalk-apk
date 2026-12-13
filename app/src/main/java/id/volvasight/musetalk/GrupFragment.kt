package id.volvasight.musetalk

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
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
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject

/**
 * Grup tab: the existing Muse Talk Bridge web room (GitHub Pages), in the main process's
 * default WebView data — separate from every muse.ai account. Kyra enters the Supabase
 * URL/key in the web form itself; the app never injects keys into it.
 */
class GrupFragment : Fragment() {
    private var web: WebView? = null
    private var loadedUrl = ""
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private val picker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        fileCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res.resultCode, res.data))
        fileCallback = null
    }

    private fun allowed(uri: Uri): Boolean {
        val h = uri.host?.lowercase() ?: return false
        val room = Uri.parse(Prefs.roomUrl(requireContext())).host?.lowercase()
        return uri.scheme == "https" && (h == room || h.endsWith(".github.io") || h.endsWith(".supabase.co"))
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
            override fun onPageFinished(view: WebView, url: String) { progress.visibility = View.GONE; rememberGroup(url); view.evaluateJavascript(COPY_SHIM, null); pendingJs?.let { js -> pendingJs = null; view.postDelayed({ view.evaluateJavascript(js, null) }, 1200) } }
        }
        w.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, p: Int) { progress.visibility = if (p < 100) View.VISIBLE else View.GONE }
            override fun onShowFileChooser(view: WebView, cb: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = cb
                return try { picker.launch(params.createIntent()); true } catch (_: Exception) { fileCallback = null; false }
            }
        }
        // Web "Salin" buttons: navigator.clipboard is often blocked inside a WebView,
        // so the room page gets a small copy bridge, limited to the room's own origin.
        val roomOrigin = Uri.parse(Prefs.roomUrl(requireContext())).let { "${it.scheme}://${it.host}" }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) try {
            WebViewCompat.addWebMessageListener(w, "museTalkCopy", setOf(roomOrigin)) { _, msg, _, _, _ ->
                val text = msg.data ?: return@addWebMessageListener
                val ctx = context ?: return@addWebMessageListener
                (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText("Muse Talk", text))
                Toast.makeText(ctx, "Disalin ✓", Toast.LENGTH_SHORT).show()
            }
        } catch (_: Exception) {}
        view.findViewById<View>(R.id.grupReload).setOnClickListener { w.reload() }
        if (savedInstanceState != null && w.restoreState(savedInstanceState) != null) {
            loadedUrl = Prefs.roomUrl(requireContext())
        } else load()
    }

    private var pendingJs: String? = null

    /** Remember which group (?group=<id>) is open so the tab reopens there. */
    private fun rememberGroup(url: String) {
        val ctx = context ?: return
        val room = Uri.parse(Prefs.roomUrl(ctx))
        val u = Uri.parse(url)
        if (u.scheme == room.scheme && u.host == room.host &&
            (u.path ?: "").startsWith(room.path ?: "/")) {
            Prefs.setLastGroupUrl(ctx, url)
        }
    }

    private fun load() {
        val ctx = requireContext()
        loadedUrl = Prefs.roomUrl(ctx)
        val last = Prefs.lastGroupUrl(ctx)
        val room = Uri.parse(loadedUrl)
        val lastUri = if (last.isNotBlank()) Uri.parse(last) else null
        val target = if (lastUri != null && lastUri.scheme == room.scheme &&
            lastUri.host == room.host && (lastUri.path ?: "").startsWith(room.path ?: "/")) {
            // Reopen the last group; make sure ?app=1 is present exactly once.
            val b = lastUri.buildUpon().clearQuery()
            for (name in lastUri.queryParameterNames) {
                if (name != "app") b.appendQueryParameter(name, lastUri.getQueryParameter(name))
            }
            b.appendQueryParameter("app", "1").build().toString()
        } else Prefs.appRoomUrl(ctx)
        web?.loadUrl(target)
    }

    fun reloadIfUrlChanged() { if (Prefs.roomUrl(requireContext()) != loadedUrl) load() }

    fun goBack(): Boolean {
        val w = web ?: return false
        if (w.canGoBack()) { w.goBack(); return true }
        return false
    }

    /** Opens the web app's "Tambah agent" form and pre-fills the name (best effort). */
    fun openAddAgentForm(name: String) {
        val js = """
          (function(){try{
            var b=document.getElementById('add-agent-open')||document.getElementById('menu-add-agent');
            if(b) b.click();
            setTimeout(function(){var i=document.getElementById('agent-name'); if(i){i.value=${JSONObject.quote(name)}; i.dispatchEvent(new Event('input',{bubbles:true}));}},400);
          }catch(e){}})();
        """.trimIndent()
        val w = web ?: return
        if (w.progress >= 100) w.evaluateJavascript(js, null) else pendingJs = js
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
