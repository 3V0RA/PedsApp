package io.github.evora.unpedsapp

import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewDatabase
import androidx.preference.PreferenceManager
import java.io.File

object Prefs {
    const val LOCK = "lock_enabled"
    const val CLEAR_ON_EXIT = "clear_on_exit"
    const val BLOCK_EXTERNAL = "block_external"
    const val NOTIFICATIONS = "notifications"
    const val NOTIF_INTERVAL = "notif_interval"
    const val APP_ICON = "app_icon"
    const val USER_AGENT = "user_agent"
    const val LAST_ALERTS = "last_alerts"
    const val LAST_CONVS = "last_convs"
    const val BAR_COLOR = "bar_color"
}

object Privacy {
    const val HOME = "https://peds.to/"

    fun isForumHost(host: String?): Boolean {
        val h = host?.lowercase() ?: return false
        return h == "peds.to" || h.endsWith(".peds.to")
    }

    /** Accetta solo indirizzi https del forum (per link aperti da altre app o dalle notifiche). */
    fun forumUrlOrNull(raw: String?): String? {
        val uri = raw?.let { runCatching { Uri.parse(it) }.getOrNull() } ?: return null
        return if (uri.scheme == "https" && isForumHost(uri.host)) uri.toString() else null
    }

    private val TRACKERS = listOf(
        "google-analytics.com", "googletagmanager.com", "googlesyndication.com",
        "googleadservices.com", "doubleclick.net", "adservice.google.com",
        "facebook.net", "facebook.com", "fbcdn.net", "hotjar.com", "hotjar.io",
        "clarity.ms", "cloudflareinsights.com", "plausible.io", "mixpanel.com",
        "segment.io", "segment.com", "amplitude.com", "newrelic.com", "nr-data.net",
        "sentry.io", "mc.yandex.ru", "yandex.ru", "bat.bing.com", "analytics.tiktok.com",
        "quantserve.com", "scorecardresearch.com", "criteo.com", "criteo.net",
        "taboola.com", "outbrain.com", "onesignal.com", "pushwoosh.com",
        "ads-twitter.com", "analytics.twitter.com", "matomo.cloud", "statcounter.com",
        "histats.com", "addthis.com", "sharethis.com", "disqus.com", "intercom.io"
    )

    fun isTracker(host: String?): Boolean {
        val h = host?.lowercase() ?: return false
        return TRACKERS.any { h == it || h.endsWith(".$it") }
    }

    /**
     * User-Agent generico, senza modello del telefono, build di Android
     * e senza il marcatore "wv" del WebView.
     */
    fun userAgent(default: String): String {
        val chrome = Regex("Chrome/(\\d+)").find(default)?.groupValues?.get(1) ?: "130"
        return "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/$chrome.0.0.0 Mobile Safari/537.36"
    }

    /**
     * Eseguito prima di ogni pagina: disattiva WebRTC (potrebbe rivelare l'IP reale
     * fuori da Tor) e altre API usate per riconoscere il dispositivo.
     */
    const val HARDENING_JS = """
(function(){
  function kill(obj, name){
    try { Object.defineProperty(obj, name, {value: undefined, writable: false, configurable: false}); } catch(e) {}
  }
  ['RTCPeerConnection','webkitRTCPeerConnection','RTCDataChannel','RTCSessionDescription',
   'RTCIceCandidate','RTCRtpSender','RTCRtpReceiver','RTCRtpTransceiver'].forEach(function(n){ kill(window, n); });
  try { if (window.Navigator) {
    kill(Navigator.prototype, 'mediaDevices');
    kill(Navigator.prototype, 'getBattery');
    kill(Navigator.prototype, 'getUserMedia');
    kill(Navigator.prototype, 'webkitGetUserMedia');
  } } catch(e) {}
})();
"""

    /**
     * Stile aggiunto alle pagine del forum: nasconde le icone di notifiche e messaggi
     * dell'intestazione, già presenti nella barra in basso dell'app.
     */
    const val FORUM_CSS_JS = """
(function(){
  if (!/(^|\.)peds\.to$/.test(location.hostname)) return;
  var id = 'unpeds-style';
  function add(){
    if (document.getElementById(id)) return;
    var s = document.createElement('style');
    s.id = id;
    s.textContent = '.p-navgroup-link--alerts, .p-navgroup-link--conversations { display: none !important; }';
    (document.head || document.documentElement).appendChild(s);
  }
  add();
  document.addEventListener('DOMContentLoaded', add);
})();
"""

    /** Cancella sessione, cookie, cache, cronologia e file temporanei. Da chiamare sul thread principale. */
    fun wipeAll(context: Context, web: WebView?) {
        CookieManager.getInstance().apply {
            removeAllCookies(null)
            flush()
        }
        WebStorage.getInstance().deleteAllData()
        val view = web ?: WebView(context)
        view.clearCache(true)
        view.clearHistory()
        view.clearFormData()
        if (web == null) view.destroy()
        runCatching { WebViewDatabase.getInstance(context).clearHttpAuthUsernamePassword() }
        File(context.cacheDir, "uploads").deleteRecursively()
        PreferenceManager.getDefaultSharedPreferences(context).edit()
            .remove(Prefs.LAST_ALERTS)
            .remove(Prefs.LAST_CONVS)
            .apply()
    }
}
