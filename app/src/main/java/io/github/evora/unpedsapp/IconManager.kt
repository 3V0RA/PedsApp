package io.github.evora.unpedsapp

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/** Cambia l'icona (e per quella discreta anche il nome) mostrata nel launcher. */
object IconManager {
    private val ALIASES = mapOf(
        "default" to "IconDefault",
        "dark" to "IconDark",
        "minimal" to "IconMinimal",
        "notes" to "IconNotes"
    )

    fun apply(context: Context, key: String) {
        val chosen = ALIASES[key] ?: ALIASES.getValue("default")
        val pm = context.packageManager
        // Prima si attiva la nuova icona, poi si spengono le altre: il launcher ne ha sempre una.
        setState(context, pm, chosen, true)
        ALIASES.values.filter { it != chosen }.forEach { setState(context, pm, it, false) }
    }

    private fun setState(context: Context, pm: PackageManager, alias: String, enabled: Boolean) {
        val component = ComponentName(context.packageName, "io.github.evora.unpedsapp.$alias")
        val state = if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        pm.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
    }
}
