package io.github.evora.unpedsapp

import android.app.Application
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.io.File

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        File(cacheDir, "uploads").deleteRecursively()
        Notifications.createChannel(this)
        AlertsScheduler.update(this)
    }
}

/** Tiene il contenuto lontano da barra di stato, barra di navigazione e tastiera. */
fun View.applySystemInsets() {
    ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
        val bars = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or
                WindowInsetsCompat.Type.displayCutout() or
                WindowInsetsCompat.Type.ime()
        )
        v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
        WindowInsetsCompat.CONSUMED
    }
}
