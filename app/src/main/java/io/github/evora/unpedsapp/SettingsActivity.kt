package io.github.evora.unpedsapp

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.lifecycle.lifecycleScope
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreferenceCompat
import kotlinx.coroutines.launch

class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        setContentView(R.layout.activity_settings)
        findViewById<View>(R.id.root).applySystemInsets()
        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        title = getString(R.string.menu_settings)
        toolbar.setNavigationOnClickListener { finish() }
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.container, SettingsFragment())
                .commit()
        }
    }

    override fun onStop() {
        super.onStop()
        // Se esci dall'app da qui, al ritorno viene chiesto di nuovo lo sblocco.
        if (!isChangingConfigurations && !isFinishing) {
            LockManager.locked = true
            finish()
        }
    }
}

class SettingsFragment : PreferenceFragmentCompat(),
    SharedPreferences.OnSharedPreferenceChangeListener {

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) {
                findPreference<SwitchPreferenceCompat>(Prefs.NOTIFICATIONS)?.isChecked = false
                toast(R.string.notif_permission_denied)
            }
        }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.preferences, rootKey)
        val ctx = requireContext()

        findPreference<SwitchPreferenceCompat>(Prefs.LOCK)?.let {
            if (!LockManager.deviceSecure(ctx)) {
                it.isEnabled = false
                it.summary = getString(R.string.lock_unavailable)
            }
        }
        findPreference<Preference>("new_identity")?.setOnPreferenceClickListener {
            lifecycleScope.launch {
                toast(if (TorManager.newIdentity()) R.string.new_identity_ok else R.string.new_identity_fail)
            }
            true
        }
        findPreference<Preference>("wipe")?.setOnPreferenceClickListener {
            AlertDialog.Builder(ctx)
                .setTitle(R.string.wipe_confirm_title)
                .setMessage(R.string.wipe_confirm_message)
                .setPositiveButton(R.string.wipe) { _, _ ->
                    Privacy.wipeAll(ctx, null)
                    toast(R.string.wipe_done)
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
            true
        }
        findPreference<Preference>("about")?.summary =
            getString(R.string.about_summary, BuildConfig.VERSION_NAME)
        findPreference<Preference>("source")?.setOnPreferenceClickListener {
            val uri = Uri.parse("https://github.com/3V0RA/PedsApp")
            AlertDialog.Builder(ctx)
                .setTitle(R.string.external_title)
                .setMessage(getString(R.string.external_message, uri.toString()))
                .setPositiveButton(R.string.external_open) { _, _ ->
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, uri))
                    } catch (e: ActivityNotFoundException) {
                        toast(R.string.no_app)
                    }
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
            true
        }
    }

    override fun onResume() {
        super.onResume()
        preferenceManager.sharedPreferences?.registerOnSharedPreferenceChangeListener(this)
    }

    override fun onPause() {
        preferenceManager.sharedPreferences?.unregisterOnSharedPreferenceChangeListener(this)
        super.onPause()
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences, key: String?) {
        val ctx = context ?: return
        when (key) {
            Prefs.NOTIFICATIONS -> {
                if (prefs.getBoolean(key, false) && Build.VERSION.SDK_INT >= 33 &&
                    !Notifications.canPost(ctx)
                ) {
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                AlertsScheduler.update(ctx)
            }
            Prefs.NOTIF_INTERVAL -> AlertsScheduler.update(ctx)
            Prefs.APP_ICON -> {
                IconManager.apply(ctx, prefs.getString(key, "default") ?: "default")
                toast(R.string.icon_changed)
            }
        }
    }

    private fun toast(res: Int) {
        context?.let { Toast.makeText(it, res, Toast.LENGTH_SHORT).show() }
    }
}
