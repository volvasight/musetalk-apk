package id.volvasight.musetalk

import org.json.JSONObject
import org.json.JSONTokener

/**
 * Best-effort JavaScript used inside the muse.ai page. muse.ai has no public API for this,
 * so these scripts look for the chat composer and the send button generically.
 * If muse.ai changes its page, they may stop working; every call reports what it found.
 */
object MuseJs {
    private fun q(s: String): String = JSONObject.quote(s)

    private const val FIND_COMPOSER = """
      function mtVis(e){var r=e.getBoundingClientRect();var s=getComputedStyle(e);return r.width>20&&r.height>10&&s.visibility!=='hidden'&&s.display!=='none';}
      function mtComposer(){
        var c=[].slice.call(document.querySelectorAll('textarea,[contenteditable="true"],[contenteditable=""],[role="textbox"]'))
          .filter(function(e){return mtVis(e)&&!e.disabled&&!e.readOnly;});
        if(!c.length) return null;
        c.sort(function(a,b){return a.getBoundingClientRect().bottom-b.getBoundingClientRect().bottom;});
        return c[c.length-1];
      }
      function mtText(el){return el.tagName==='TEXTAREA'||el.tagName==='INPUT'?el.value:(el.innerText||'');}
    """

    /** Puts text into the composer (does not send). Returns JSON {ok, msg}. */
    fun fill(text: String): String = """
    (function(){try{
      $FIND_COMPOSER
      var el=mtComposer();
      if(!el) return JSON.stringify({ok:false,msg:'Kotak ketik muse.ai tidak ditemukan (belum login, atau tampilan muse.ai berubah).'});
      el.focus();
      var t=${q(text)};
      if(el.tagName==='TEXTAREA'||el.tagName==='INPUT'){
        var proto=el.tagName==='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;
        Object.getOwnPropertyDescriptor(proto,'value').set.call(el,t);
        el.dispatchEvent(new Event('input',{bubbles:true}));
        el.dispatchEvent(new Event('change',{bubbles:true}));
      } else {
        var sel=window.getSelection(); var r=document.createRange(); r.selectNodeContents(el); sel.removeAllRanges(); sel.addRange(r);
        if(!document.execCommand('insertText',false,t)){ el.textContent=t; }
        el.dispatchEvent(new InputEvent('input',{bubbles:true,inputType:'insertText',data:t}));
      }
      return JSON.stringify({ok:mtText(el).length>0,msg:mtText(el).length>0?'Teks sudah ditempel.':'Teks tidak masuk ke kotak ketik.'});
    }catch(e){return JSON.stringify({ok:false,msg:'Error: '+e.message});}})();
    """.trimIndent()

    /** Presses the send button (or Enter). Returns JSON {ok, msg}. */
    val send: String = """
    (function(){try{
      $FIND_COMPOSER
      var el=mtComposer();
      if(!el) return JSON.stringify({ok:false,msg:'Kotak ketik hilang sebelum dikirim.'});
      var box=el.getBoundingClientRect();
      var btns=[].slice.call(document.querySelectorAll('button,[role="button"]')).filter(function(b){return mtVis(b)&&!b.disabled&&b.getAttribute('aria-disabled')!=='true';});
      var named=btns.filter(function(b){var l=((b.getAttribute('aria-label')||'')+' '+(b.title||'')+' '+(b.innerText||'')+' '+(b.getAttribute('data-testid')||'')).toLowerCase();return /send|kirim|submit|kirimkan/.test(l);});
      var pick=named.length?named[named.length-1]:null;
      if(!pick){
        var near=btns.filter(function(b){var r=b.getBoundingClientRect();return Math.abs(r.top+r.height/2-(box.top+box.height/2))<box.height/2+40&&r.left>=box.left-10;});
        near.sort(function(a,b){return b.getBoundingClientRect().right-a.getBoundingClientRect().right;});
        pick=near[0]||null;
      }
      if(pick){pick.click();return JSON.stringify({ok:true,msg:'Tombol kirim ditekan.'});}
      var o={key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true,cancelable:true};
      el.dispatchEvent(new KeyboardEvent('keydown',o));el.dispatchEvent(new KeyboardEvent('keypress',o));el.dispatchEvent(new KeyboardEvent('keyup',o));
      return JSON.stringify({ok:true,msg:'Tombol kirim tidak ketemu, dicoba pakai Enter.'});
    }catch(e){return JSON.stringify({ok:false,msg:'Error: '+e.message});}})();
    """.trimIndent()

    /** After sending: an empty composer is a good sign the message went out. */
    val verify: String = """
    (function(){try{
      $FIND_COMPOSER
      var el=mtComposer();
      if(!el) return JSON.stringify({ok:true,msg:'Terkirim (kotak ketik berganti).'});
      var t=mtText(el).trim();
      return JSON.stringify({ok:t.length===0,msg:t.length===0?'Terkirim (kotak ketik kosong lagi).':'Mungkin belum terkirim: teks masih di kotak ketik. Buka akunnya dan ketuk kirim.'});
    }catch(e){return JSON.stringify({ok:false,msg:'Error: '+e.message});}})();
    """.trimIndent()

    /** True when the page looks logged in (composer present and no obvious login form). */
    val loggedIn: String = """
    (function(){try{
      $FIND_COMPOSER
      var pw=document.querySelector('input[type="password"]');
      return JSON.stringify({ok:!!mtComposer()&&!pw});
    }catch(e){return JSON.stringify({ok:false});}})();
    """.trimIndent()

    /**
     * Reads quota numbers from the visible page text, e.g.
     * "Weekly 9% used • Reset ... 13 Des", "Additional ... 0% used ... (sisa 1 M token)".
     */
    val quota: String = """
    (function(){try{
      var t=(document.body&&document.body.innerText)||'';
      var pct=[];var res=[/(\d{1,3}(?:[.,]\d+)?)\s*%\s*(?:used|terpakai|digunakan|dipakai|of\b)/gi,/(?:usage|pemakaian|penggunaan|weekly|mingguan)[^\n%]{0,40}?(\d{1,3}(?:[.,]\d+)?)\s*%/gi];
      for(var k=0;k<res.length&&pct.length===0;k++){var re=res[k];var m;while((m=re.exec(t))&&pct.length<4){pct.push(parseFloat(m[1].replace(',','.')));}}
      var reset=null;var rm=/(?:reset|diatur ulang|direset)[^\n]{0,60}?(\d{1,2}\s+[A-Za-z]{3,9}(?:\s+\d{4})?|[A-Za-z]{3,9}\s+\d{1,2})/i.exec(t);if(rm)reset=rm[1];
      var left=null;var lm=/sisa\s*([\d.,]+\s*[KMB]?)\s*token/i.exec(t)||/([\d.,]+\s*[KMB]?)\s*tokens?\s*(?:left|remaining|tersisa)/i.exec(t);if(lm)left=lm[1];
      var plan=null;var pm=/(paket\s+\w+|free plan|plus plan|pro plan)/i.exec(t);if(pm)plan=pm[1];
      return JSON.stringify({ok:pct.length>0,weekly:pct.length?pct[0]:null,extra:pct.length>1?pct[1]:null,reset:reset,left:left,plan:plan,url:location.href});
    }catch(e){return JSON.stringify({ok:false,msg:e.message});}})();
    """.trimIndent()

    /** evaluateJavascript returns the JS string JSON-encoded; this unwraps it to a JSONObject. */
    fun parse(raw: String?): JSONObject = try {
        val v = JSONTokener(raw ?: "null").nextValue()
        when (v) {
            is String -> JSONObject(v)
            is JSONObject -> v
            else -> JSONObject().put("ok", false).put("msg", "Halaman tidak menjawab.")
        }
    } catch (e: Exception) {
        JSONObject().put("ok", false).put("msg", "Jawaban halaman tidak terbaca.")
    }
}
