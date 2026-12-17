package io.github.evora.unpedsapp

import android.graphics.Color
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Legge dalla pagina del forum i contatori di notifiche e messaggi e il colore della
 * barra del sito, senza esporre all'app alcun ponte JavaScript.
 */
object ForumPage {

    data class Info(val alerts: Int, val conversations: Int, val barColor: Int?)

    const val SCRIPT = """
(function(){
  function badge(n){ var e = document.querySelector('.js-badge--' + n);
    return e ? (parseInt(e.getAttribute('data-badge'), 10) || 0) : -1; }
  function bg(sel){ var e = document.querySelector(sel);
    return e ? getComputedStyle(e).backgroundColor : ''; }
  return JSON.stringify({
    a: badge('alerts'), m: badge('conversations'),
    nav: bg('.p-nav'), header: bg('.p-header'), body: bg('body')
  });
})()
"""

    fun parse(result: String?): Info? = runCatching {
        val json = JSONObject(JSONTokener(result).nextValue() as String)
        val color = listOf("nav", "header", "body")
            .firstNotNullOfOrNull { parseColor(json.optString(it)) }
        Info(json.optInt("a", -1), json.optInt("m", -1), color)
    }.getOrNull()

    /** "rgb(r, g, b)" o "rgba(r, g, b, a)"; null se trasparente. */
    private fun parseColor(css: String): Int? {
        val n = Regex("[\\d.]+").findAll(css).map { it.value.toFloat() }.toList()
        if (n.size < 3) return null
        if (n.size >= 4 && n[3] < 0.5f) return null
        return Color.rgb(n[0].toInt(), n[1].toInt(), n[2].toInt())
    }

    fun isLight(color: Int): Boolean {
        val l = 0.2126 * Color.red(color) + 0.7152 * Color.green(color) + 0.0722 * Color.blue(color)
        return l > 150
    }
}
