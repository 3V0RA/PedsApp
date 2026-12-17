package io.github.evora.unpedsapp

import android.content.Context
import android.webkit.CookieManager
import androidx.preference.PreferenceManager
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

/**
 * Controlla in background, sempre tramite Tor, se ci sono notifiche o messaggi non letti.
 * Legge i contatori mostrati da XenForo nella barra del forum, senza aprire la pagina
 * delle notifiche (che le segnerebbe come lette).
 */
class AlertsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val prefs = PreferenceManager.getDefaultSharedPreferences(ctx)
        if (!prefs.getBoolean(Prefs.NOTIFICATIONS, false)) return Result.success()

        val cookies = withContext(Dispatchers.Main) {
            runCatching { CookieManager.getInstance().getCookie(Privacy.HOME) }.getOrNull()
        }
        if (cookies.isNullOrBlank() || !cookies.contains("xf_")) return Result.success()
        val ua = prefs.getString(Prefs.USER_AGENT, null) ?: Privacy.userAgent("")

        withContext(Dispatchers.Main) { TorManager.acquire(ctx) }
        try {
            val tor = TorManager.awaitReady(150_000) ?: return Result.retry()
            val html = withContext(Dispatchers.IO) { fetch(tor.httpPort, cookies, ua) }
                ?: return Result.retry()

            val alerts = badge(html, "alerts")
            val conversations = badge(html, "conversations")
            if (alerts < 0 && conversations < 0) return Result.success() // sessione scaduta

            val lastAlerts = prefs.getInt(Prefs.LAST_ALERTS, 0)
            val lastConvs = prefs.getInt(Prefs.LAST_CONVS, 0)
            val a = alerts.coerceAtLeast(0)
            val c = conversations.coerceAtLeast(0)
            if ((a > lastAlerts || c > lastConvs) && (a + c) > 0) {
                Notifications.show(ctx, a, c)
            }
            prefs.edit().putInt(Prefs.LAST_ALERTS, a).putInt(Prefs.LAST_CONVS, c).apply()
            return Result.success()
        } catch (e: Exception) {
            return Result.retry()
        } finally {
            withContext(Dispatchers.Main) { TorManager.release() }
        }
    }

    private fun fetch(port: Int, cookies: String, ua: String): String? {
        // Proxy HTTP di Tor: il nome del sito viene risolto dentro Tor, mai dal telefono.
        val client = OkHttpClient.Builder()
            .proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", port)))
            .connectTimeout(60, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder()
            .url(Privacy.HOME + "help/")
            .header("User-Agent", ua)
            .header("Cookie", cookies)
            .header("Accept", "text/html")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            return response.body?.string()
        }
    }

    /** -1 se il contatore non c'è (utente non collegato). */
    private fun badge(html: String, name: String): Int {
        val tag = Regex("<a\\b[^>]*js-badge--$name[^>]*>").find(html)?.value ?: return -1
        return Regex("data-badge=\"(\\d+)\"").find(tag)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    }
}
