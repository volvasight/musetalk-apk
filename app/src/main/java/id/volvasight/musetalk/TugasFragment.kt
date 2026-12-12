package id.volvasight.musetalk

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ProgressBar
import androidx.fragment.app.Fragment

/**
 * Tugas tab (v1.0.8): the same Muse Talk Bridge web page as the Grup tab, opened in its
 * tasks-only view (?app=1&view=tugas). It lives in the main process's default WebView
 * data, like GrupFragment, so the room login saved by the web page (localStorage) is shared.
 */
class TugasFragment : Fragment() {
    private var web: WebView? = null
    private var loadedUrl = ""

    private fun allowed(uri: Uri): Boolean {
        val h = uri.host?.lowercase() ?: return false
        val room = Uri.parse(Prefs.roomUrl(requireContext())).host?.lowercase()
        return uri.scheme == "https" && (h == room || h.endsWith(".github.io") || h.endsWith(".supabase.co"))
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_tugas, container, false)

    @SuppressLint("SetJavaScriptEnabled")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val progress = view.findViewById<ProgressBar>(R.id.tugasProgress)
        val w = WebView(requireContext())
        web = w
        view.findViewById<FrameLayout>(R.id.tugasWebHolder).addView(w,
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
            override fun onPageFinished(view: WebView, url: String) { progress.visibility = View.GONE }
        }
        w.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, p: Int) { progress.visibility = if (p < 100) View.VISIBLE else View.GONE }
        }
        view.findViewById<View>(R.id.tugasReload).setOnClickListener { w.reload() }
        if (savedInstanceState != null && w.restoreState(savedInstanceState) != null) {
            loadedUrl = Prefs.roomUrl(requireContext())
        } else load()
    }

    private fun load() {
        loadedUrl = Prefs.roomUrl(requireContext())
        web?.loadUrl(Prefs.appRoomUrl(requireContext(), "tugas"))
    }

    fun reloadIfUrlChanged() { if (Prefs.roomUrl(requireContext()) != loadedUrl) load() }

    /** Coming back to the tab: fetch the room now instead of waiting for the next poll. */
    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden) web?.evaluateJavascript("try{if(typeof refresh==='function')refresh(false);}catch(e){}", null)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web?.saveState(outState)
    }

    override fun onDestroyView() {
        web?.let { (it.parent as? ViewGroup)?.removeView(it); it.destroy() }
        web = null
        super.onDestroyView()
    }
}
