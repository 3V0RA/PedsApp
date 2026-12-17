package io.github.evora.unpedsapp

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Build
import android.view.MenuItem
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import com.google.android.material.bottomnavigation.BottomNavigationView
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.preference.PreferenceManager
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream

class MainActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_URL = "url"
    }

    private lateinit var web: SecureWebView
    private lateinit var swipe: SwipeRefreshLayout
    private lateinit var bottomNav: BottomNavigationView
    private lateinit var root: View
    private var torLabel = R.string.tor_status_connecting
    private var syncingNav = false
    private lateinit var pageProgress: ProgressBar
    private lateinit var torOverlay: View
    private lateinit var torStatus: TextView
    private lateinit var torProgress: ProgressBar
    private lateinit var torHint: TextView
    private lateinit var retry: Button
    private lateinit var lockOverlay: View
    private lateinit var biometric: BiometricPrompt

    private var appliedPort = -1
    private var pendingUrl = Privacy.HOME
    private var hardeningAtDocumentStart = false
    @Volatile private var blockExternal = false
    private var fileCallback: ValueCallback<Array<Uri>>? = null

    private val filePicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { onFilesPicked(it) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Niente screenshot e contenuto nascosto nell'elenco delle app recenti.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        setContentView(R.layout.activity_main)
        root = findViewById(R.id.root)
        bottomNav = findViewById(R.id.bottomNav)
        setupFullScreen()
        setupBottomNav()
        PreferenceManager.getDefaultSharedPreferences(this).getInt(Prefs.BAR_COLOR, 0)
            .takeIf { it != 0 }?.let { applyBarColor(it) }

        web = findViewById(R.id.web)
        swipe = findViewById(R.id.swipe)
        pageProgress = findViewById(R.id.pageProgress)
        torOverlay = findViewById(R.id.torOverlay)
        torStatus = findViewById(R.id.torStatus)
        torProgress = findViewById(R.id.torProgress)
        torHint = findViewById(R.id.torHint)
        retry = findViewById(R.id.retry)
        lockOverlay = findViewById(R.id.lockOverlay)

        biometric = LockManager.createPrompt(this) { lockOverlay.isVisible = false }
        findViewById<Button>(R.id.unlock).setOnClickListener { LockManager.authenticate(this, biometric) }
        retry.setOnClickListener { TorManager.restart() }
        swipe.setColorSchemeColors(ContextCompat.getColor(this, R.color.brand))
        swipe.setOnRefreshListener { if (appliedPort > 0) web.reload() else swipe.isRefreshing = false }

        setupWebView()
        pendingUrl = urlFrom(intent) ?: Privacy.HOME

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (web.canGoBack()) web.goBack() else finish()
            }
        })

        TorManager.acquire(this)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                TorManager.state.collect { render(it) }
            }
        }
        // XenForo aggiorna i contatori senza ricaricare la pagina: li rileggo ogni 30 secondi.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (isActive) {
                    delay(30_000)
                    readForumPage()
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideStatusBar()
    }

    // ---- Schermo intero e barra in basso ----

    private fun setupFullScreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        hideStatusBar()
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val imeVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            // Con la tastiera aperta la barra in basso sparisce per lasciare spazio al testo.
            bottomNav.isVisible = !imeVisible
            v.setPadding(bars.left, bars.top, bars.right, if (imeVisible) ime.bottom else bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    private fun hideStatusBar() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.statusBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun setupBottomNav() {
        bottomNav.setOnItemSelectedListener { item ->
            if (item.itemId == R.id.nav_menu) {
                showMenu()
                return@setOnItemSelectedListener false
            }
            if (!syncingNav) navigate(item.itemId)
            true
        }
        bottomNav.setOnItemReselectedListener { item ->
            if (item.itemId == R.id.nav_menu) showMenu() else navigate(item.itemId)
        }
        updateTorBadge()
    }

    private fun navigate(itemId: Int) {
        when (itemId) {
            R.id.nav_home -> open("")
            R.id.nav_new -> open("whats-new/")
            R.id.nav_alerts -> open("account/alerts")
            R.id.nav_messages -> open("conversations/")
        }
    }

    /** Evidenzia la voce giusta quando ci si sposta cliccando i link del forum. */
    private fun syncNav(url: String?) {
        val path = url?.let { Uri.parse(it).path }?.trimStart('/') ?: return
        val id = when {
            path.isEmpty() || path == "forums/" -> R.id.nav_home
            path.startsWith("whats-new") -> R.id.nav_new
            path.startsWith("account/alerts") -> R.id.nav_alerts
            path.startsWith("conversations") -> R.id.nav_messages
            else -> return
        }
        if (bottomNav.selectedItemId != id) {
            syncingNav = true
            bottomNav.selectedItemId = id
            syncingNav = false
        }
    }

    private fun readForumPage() {
        if (appliedPort < 0 || !Privacy.isForumHost(Uri.parse(web.url ?: return).host)) return
        web.evaluateJavascript(ForumPage.SCRIPT) { result ->
            val info = ForumPage.parse(result) ?: return@evaluateJavascript
            setCount(R.id.nav_alerts, info.alerts)
            setCount(R.id.nav_messages, info.conversations)
            val prefs = PreferenceManager.getDefaultSharedPreferences(this)
            val edit = prefs.edit()
            // Ciò che hai già visto nell'app non genera di nuovo una notifica.
            if (info.alerts >= 0) edit.putInt(Prefs.LAST_ALERTS, info.alerts)
            if (info.conversations >= 0) edit.putInt(Prefs.LAST_CONVS, info.conversations)
            info.barColor?.let {
                edit.putInt(Prefs.BAR_COLOR, it)
                applyBarColor(it)
            }
            edit.apply()
        }
    }

    private fun setCount(itemId: Int, count: Int) {
        if (count > 0) {
            bottomNav.getOrCreateBadge(itemId).apply {
                number = count
                isVisible = true
            }
        } else {
            bottomNav.removeBadge(itemId)
        }
    }

    /** Pallino sul Menu: verde Tor collegato, arancione in connessione, rosso errore. */
    private fun updateTorBadge() {
        val color = when (torLabel) {
            R.string.tor_status_on -> Color.parseColor("#3DDC97")
            R.string.tor_status_connecting -> Color.parseColor("#FFB300")
            else -> Color.parseColor("#E53935")
        }
        bottomNav.getOrCreateBadge(R.id.nav_menu).apply {
            clearNumber()
            backgroundColor = color
            isVisible = true
        }
    }

    private fun applyBarColor(color: Int) {
        val light = ForumPage.isLight(color)
        val on = if (light) Color.BLACK else Color.WHITE
        val muted = Color.argb(150, Color.red(on), Color.green(on), Color.blue(on))
        val tint = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(on, muted)
        )
        bottomNav.setBackgroundColor(color)
        bottomNav.itemIconTintList = tint
        bottomNav.itemTextColor = tint
        root.setBackgroundColor(color)
        WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightNavigationBars = light
    }

    private fun showMenu() {
        val anchor = bottomNav.findViewById<View>(R.id.nav_menu) ?: bottomNav
        PopupMenu(this, anchor).apply {
            menuInflater.inflate(R.menu.main, menu)
            menu.findItem(R.id.action_tor_status)?.title = getString(torLabel)
            setOnMenuItemClickListener { onMenuAction(it) }
            show()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val url = urlFrom(intent) ?: return
        if (appliedPort > 0) web.loadUrl(url) else pendingUrl = url
    }

    override fun onStart() {
        super.onStart()
        blockExternal = PreferenceManager.getDefaultSharedPreferences(this)
            .getBoolean(Prefs.BLOCK_EXTERNAL, false)
        if (LockManager.shouldShowLock(this)) {
            lockOverlay.isVisible = true
            LockManager.authenticate(this, biometric)
        } else {
            lockOverlay.isVisible = false
        }
    }

    override fun onStop() {
        super.onStop()
        if (isChangingConfigurations || LockManager.authInProgress) return
        if (LockManager.suppressNext) LockManager.suppressNext = false else LockManager.locked = true
    }

    override fun onDestroy() {
        if (isFinishing) {
            web.clearCache(true)
            val prefs = PreferenceManager.getDefaultSharedPreferences(this)
            if (prefs.getBoolean(Prefs.CLEAR_ON_EXIT, false)) Privacy.wipeAll(this, web)
            CookieManager.getInstance().flush()
        }
        web.destroy()
        TorManager.release()
        super.onDestroy()
    }

    // ---- Tor ----

    private fun render(state: TorManager.State) {
        when (state) {
            is TorManager.State.Starting -> {
                setTor(R.string.tor_status_connecting)
                if (appliedPort < 0) {
                    showTorOverlay(getString(R.string.tor_connecting, state.progress), state.progress, false)
                }
            }
            is TorManager.State.Ready -> {
                setTor(R.string.tor_status_on)
                if (appliedPort != state.httpPort) applyProxy(state.httpPort)
            }
            is TorManager.State.Error -> {
                setTor(R.string.tor_status_off)
                appliedPort = -1
                showTorOverlay(
                    getString(if (state.timeout) R.string.tor_timeout else R.string.tor_error), 0, true
                )
            }
            TorManager.State.Off -> setTor(R.string.tor_status_off)
        }
    }

    private fun setTor(label: Int) {
        if (torLabel == label) return
        torLabel = label
        updateTorBadge()
    }

    private fun showTorOverlay(text: String, progress: Int, error: Boolean) {
        torOverlay.isVisible = true
        torStatus.text = text
        torProgress.progress = progress
        torProgress.isVisible = !error
        torHint.isVisible = !error
        retry.isVisible = error
    }

    /**
     * Tutto il traffico del WebView passa dal proxy di Tor, senza alternativa diretta:
     * se Tor non funziona le pagine semplicemente non si caricano.
     */
    private fun applyProxy(port: Int) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            showTorOverlay(getString(R.string.webview_too_old), 0, true)
            retry.isVisible = false
            return
        }
        val config = ProxyConfig.Builder().addProxyRule("127.0.0.1:$port").build()
        ProxyController.getInstance().setProxyOverride(config, ContextCompat.getMainExecutor(this)) {
            val first = appliedPort < 0 && web.url == null
            appliedPort = port
            torOverlay.isVisible = false
            if (first) web.loadUrl(pendingUrl) else web.reload()
        }
    }

    // ---- WebView ----

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        WebView.setWebContentsDebuggingEnabled(false)
        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            setGeolocationEnabled(false)
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mediaPlaybackRequiresUserGesture = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
            userAgentString = Privacy.userAgent(userAgentString)
        }
        PreferenceManager.getDefaultSharedPreferences(this).edit()
            .putString(Prefs.USER_AGENT, web.settings.userAgentString).apply()

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, false)
        }
        // Il WebView non deve dire al sito quale app lo sta usando.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(web.settings, emptySet())
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.SAFE_BROWSING_ENABLE)) {
            WebSettingsCompat.setSafeBrowsingEnabled(web.settings, false)
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(web, Privacy.HARDENING_JS, setOf("*"))
            WebViewCompat.addDocumentStartJavaScript(web, Privacy.FORUM_CSS_JS, setOf("*"))
            hardeningAtDocumentStart = true
        }

        web.setDownloadListener { _, _, _, _, _ ->
            Toast.makeText(this, R.string.downloads_disabled, Toast.LENGTH_SHORT).show()
        }
        web.webViewClient = Client()
        web.webChromeClient = Chrome()
    }

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val uri = request.url
            if (Privacy.isForumHost(uri.host)) {
                if (uri.scheme == "https") return false
                if (uri.scheme == "http") {
                    view.loadUrl(uri.buildUpon().scheme("https").build().toString())
                    return true
                }
            }
            confirmExternal(uri)
            return true
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val uri = request.url
            val scheme = uri.scheme
            if (scheme == "data" || scheme == "blob" || scheme == "about") return null
            if (scheme != "https") return blocked()
            if (Privacy.isTracker(uri.host)) return blocked()
            if (blockExternal && !Privacy.isForumHost(uri.host)) return blocked()
            return null
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            if (!hardeningAtDocumentStart) {
                view.evaluateJavascript(Privacy.HARDENING_JS, null)
                view.evaluateJavascript(Privacy.FORUM_CSS_JS, null)
            }
        }

        override fun onPageFinished(view: WebView, url: String?) {
            swipe.isRefreshing = false
            if (!hardeningAtDocumentStart) view.evaluateJavascript(Privacy.FORUM_CSS_JS, null)
            syncNav(url)
            readForumPage()
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) {
                swipe.isRefreshing = false
                Toast.makeText(this@MainActivity, R.string.network_error, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            pageProgress.progress = newProgress
            pageProgress.isVisible = newProgress in 1..99
        }

        override fun onPermissionRequest(request: PermissionRequest) = request.deny()

        override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback) =
            callback.invoke(origin, false, false)

        override fun onShowFileChooser(
            view: WebView,
            callback: ValueCallback<Array<Uri>>,
            params: FileChooserParams
        ): Boolean {
            fileCallback?.onReceiveValue(null)
            fileCallback = callback
            return try {
                LockManager.suppressNext = true
                filePicker.launch(params.createIntent())
                true
            } catch (e: ActivityNotFoundException) {
                LockManager.suppressNext = false
                fileCallback = null
                false
            }
        }
    }

    private fun onFilesPicked(result: ActivityResult) {
        val callback = fileCallback ?: return
        fileCallback = null
        val data = result.data
        if (result.resultCode != RESULT_OK || data == null) {
            callback.onReceiveValue(null)
            return
        }
        val uris = mutableListOf<Uri>()
        val clip = data.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) uris += clip.getItemAt(i).uri
        } else {
            data.data?.let { uris += it }
        }
        lifecycleScope.launch {
            val clean = uris.map { ImageSanitizer.sanitize(this@MainActivity, it) }
            callback.onReceiveValue(if (clean.isEmpty()) null else clean.toTypedArray())
        }
    }

    private fun blocked() = WebResourceResponse(
        "text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0))
    )

    private fun confirmExternal(uri: Uri) {
        val text = uri.toString()
        AlertDialog.Builder(this)
            .setTitle(R.string.external_title)
            .setMessage(getString(R.string.external_message, text))
            .setPositiveButton(R.string.external_open) { _, _ ->
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
                } catch (e: ActivityNotFoundException) {
                    Toast.makeText(this, R.string.no_app, Toast.LENGTH_SHORT).show()
                }
            }
            .setNeutralButton(R.string.external_copy) { _, _ ->
                getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("link", text))
                Toast.makeText(this, R.string.link_copied, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun urlFrom(intent: Intent?): String? =
        Privacy.forumUrlOrNull(intent?.getStringExtra(EXTRA_URL))
            ?: Privacy.forumUrlOrNull(intent?.dataString)

    private fun open(path: String) {
        val url = Privacy.HOME + path
        if (appliedPort > 0) web.loadUrl(url) else pendingUrl = url
    }

    // ---- Menu ----

    private fun onMenuAction(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.action_reload -> if (appliedPort > 0) web.reload()
            R.id.action_new_identity -> lifecycleScope.launch {
                val ok = TorManager.newIdentity()
                Toast.makeText(
                    this@MainActivity,
                    if (ok) R.string.new_identity_ok else R.string.new_identity_fail,
                    Toast.LENGTH_SHORT
                ).show()
            }
            R.id.action_lock -> if (LockManager.isEnabled(this)) {
                LockManager.locked = true
                lockOverlay.isVisible = true
                LockManager.authenticate(this, biometric)
            }
            R.id.action_settings -> {
                LockManager.suppressNext = true
                startActivity(Intent(this, SettingsActivity::class.java))
            }
            R.id.action_wipe_exit -> AlertDialog.Builder(this)
                .setTitle(R.string.wipe_confirm_title)
                .setMessage(R.string.wipe_confirm_message)
                .setPositiveButton(R.string.wipe) { _, _ ->
                    Privacy.wipeAll(this, web)
                    finishAndRemoveTask()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
            else -> return false
        }
        return true
    }
}
