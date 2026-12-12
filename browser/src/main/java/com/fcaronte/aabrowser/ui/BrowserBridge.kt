package com.fcaronte.aabrowser.ui
import android.app.Activity
import androidx.lifecycle.LifecycleOwner
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.webkit.JavascriptInterface
import android.webkit.WebView
import com.fcaronte.aabrowser.mediaservice.MediaSessionManager
import com.fcaronte.aabrowser.model.TabManager
import com.fcaronte.aabrowser.utils.AppLog
import com.fcaronte.aabrowser.input.BtInputRouter
import com.fcaronte.aabrowser.player.IptvSources
import com.fcaronte.aabrowser.pages.LocalPlayer
import com.fcaronte.aabrowser.adblock.PopupGuard
import com.fcaronte.aabrowser.web.PageBridge
import com.fcaronte.aabrowser.web.WebViewScriptRouter
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * The `AndroidBridge` that the pages of a Main tab can call (media state, metadata, new tabs and popups, DAZN, SponsorBlock...).
 * Every method is reachable from any page and frame: the checks (recent tap, page host, PopupGuard) stay here. What lives in the
 * composable's state is reached through the small functions passed in; [webView] is the page this bridge belongs to.
 */
internal class BrowserBridge(
    private val webView: WebView,
    private val context: Context,
    private val tabId: String,
    private val activity: Activity?,
    private val lifecycleOwner: LifecycleOwner,
    private val mediaSessionManager: MediaSessionManager?,
    private val fileChooser: WebFileChooser,
    private val pageHost: AtomicReference<String?>,
    private val popupAttempts: PopupGuard.Attempts,
    private val lastTouchAt: AtomicLong,
    private val isTabActive: Boolean,
    private val currentIsTabActive: () -> Boolean,
    private val currentIsGlobalSearchActive: () -> Boolean,
    private val isYouTubeAdBlockEnabled: () -> Boolean,
    private val onOpenMediaLists: (IptvSources.Section) -> Unit,
    private val webViewReference: () -> WebView?,
    private val daznDesktopForced: () -> Boolean,
    private val setDaznDesktopForced: (Boolean) -> Unit,
    private val passengerField: () -> Pair<String, String>?,
    private val suppressInputPopupUntil: () -> Long,
    private val showInputPopup: () -> Unit,
    private val openKeyboard: () -> Unit,
    private val startVoiceInput: () -> Unit,
    private val setPopupUrl: (String?) -> Unit,
    private val setPopupWebView: (WebView?) -> Unit,
) : PageBridge() {
    override val serviceContext: Context get() = context
    override val textContext: Context get() = context
    override fun hostOfPage(): String? = pageHost.get()
    override val guardAttempts: PopupGuard.Attempts get() = popupAttempts

    override val mediaSession: MediaSessionManager? get() = mediaSessionManager
    override val logTag: String get() = "BrowserScreenBridge"
    override fun logDetail(): String = ", tabId=$tabId, isTabActive=${currentIsTabActive()}"
    override fun onViewThread(block: () -> Unit) {
        webView.post(block)
    }

    // Il punto d'ascolto della pagina (per riprendere dopo che l'auto si è spenta)
    override fun rememberPlayback(isPlaying: Boolean, time: Float, minIntervalMs: Long) {
        rememberResumePoint(context, tabId, isPlaying, time, lifecycleOwner.lifecycle.currentState, minIntervalMs)
    }

    // Titolo e icona della pagina sulla sua scheda
    override fun onPageMetadata(title: String, faviconUrl: String, currentUrl: String) {
        webView.post {
            TabManager.updateTabTitle(tabId, title)
            val isInvalidFavicon = faviconUrl.isBlank() ||
                    faviconUrl.contains("google.com", ignoreCase = true) ||
                    currentUrl.contains("accounts.google.com", ignoreCase = true)
            if (!isInvalidFavicon) {
                TabManager.updateTabFavicon(tabId, faviconUrl)
            }
        }
    }

    // Un tocco sulla scritta rossa «Shizuku non è avviato» (pagina Altre App): sul telefono apre l'app di
    // Shizuku per avviarla e dice true; in auto false, e la pagina non fa niente
    @JavascriptInterface
    @Suppress("unused")
    fun openShizukuApp(): Boolean {
        if (activity == null || !LocalPlayer.isPlayerHost(pageHost.get())) return false
        return com.fcaronte.aabrowser.smartphone.ShizukuManager.openApp(context)
    }

    // «Apri le release di Shizuku Next» nella pagina Altre App: sul telefono apre il link e dice true; in auto
    // false, e la pagina mostra il codice QR
    @JavascriptInterface
    @Suppress("unused")
    fun openShizukuReleases(): Boolean {
        if (activity == null || !LocalPlayer.isPlayerHost(pageHost.get())) return false
        return com.fcaronte.aabrowser.pages.AppsApi.openShizukuReleases(context)
    }

    // "Aggiungi una lista" nelle pagine di TV e Radio; false in auto, dove le liste non si
    // aggiungono: la pagina avvisa di farlo dal telefono
    @JavascriptInterface
    @Suppress("unused")
    fun openMediaLists(section: String): Boolean {
        if (activity == null || !LocalPlayer.isPlayerHost(pageHost.get())) return false
        val target = IptvSources.Section.entries
            .firstOrNull { it.name.equals(section, ignoreCase = true) } ?: return false
        webView.post { onOpenMediaLists(target) }
        return true
    }

    @JavascriptInterface
    @Suppress("unused")
    fun onDaznEventClicked(url: String) {
        webView.post {
            val currentWebView = webViewReference()
            if (!daznDesktopForced() && currentWebView != null) {
                setDaznDesktopForced(true)
                setDesktopUserAgent(currentWebView, context)
                AppLog.d("Dazn", "DAZN event click detected; switching to desktop mode and loading: $url")
                if (!url.isNullOrBlank() && url.startsWith("http")) {
                    currentWebView.loadUrl(url)
                } else {
                    currentWebView.reload()
                }
            }
        }
    }

    @JavascriptInterface
    @Suppress("unused")
    fun onStartAdBlock() {
        webView.post {
            AppLog.d("##BrowserScreen", "AdBlock request, YouTube enabled: ${isYouTubeAdBlockEnabled()}")
            val currentUrl = webViewReference()?.url ?: ""
            WebViewScriptRouter.injectYouTubeAdBlockIfNeeded(webViewReference(), currentUrl, isYouTubeAdBlockEnabled(), isTabActive)
        }
    }

    @JavascriptInterface
    @Suppress("unused")
    fun onStartInput() {
        AppLog.d("##BrowserScreen", "onStartInput called, isTabActive: ${currentIsTabActive()}, isGlobalSearch: ${currentIsGlobalSearchActive()}")
        if (currentIsTabActive() && !currentIsGlobalSearchActive()) {
            webView.post {
                // Non sopra la tastiera passeggero, né subito dopo che ha scritto nel campo, né con una
                // tastiera Bluetooth del telefono già pronta a scriverci (BtInputActivity aperta)
                if (passengerField() == null && SystemClock.uptimeMillis() >= suppressInputPopupUntil() &&
                    !BtInputRouter.capturing
                ) {
                    showInputPopup()
                }
            }
        }
    }

    /** Wie onStartInput, aber ohne die Auswahl Tastatur/Mikro: gleich die Tastatur (Felder mit data-aab-keyboard). */
    @JavascriptInterface
    @Suppress("unused")
    fun onStartKeyboard() {
        if (currentIsTabActive() && !currentIsGlobalSearchActive()) {
            webView.post {
                if (passengerField() == null && SystemClock.uptimeMillis() >= suppressInputPopupUntil() &&
                    !BtInputRouter.capturing
                ) {
                    openKeyboard()
                }
            }
        }
    }

    /**
     * Eine Seite (z. B. ein Dashboard mit eigenem Mikrofon-Knopf) startet das Diktat von CarWeb: der erkannte Text kommt in
     * das Feld mit dem Fokus, wie mit dem 🎤 des Popups. Nur direkt nach einem Tipp auf die Seite und nur in der aktiven Scheda.
     */
    @JavascriptInterface
    @Suppress("unused")
    fun startDictation(): Boolean {
        if (!currentIsTabActive() || !recentTapFor("startDictation")) return false
        webView.post { startVoiceInput() }
        return true
    }

    @JavascriptInterface
    @Suppress("unused")
    fun onFolderInputClicked() {
        fileChooser.onFolderInputClicked()
    }

    override fun openTab(url: String) {
        webView.post {
            AppLog.d("##BrowserScreen", "openInNewTab requested for host=${safeUrlForLog(url)}")
            TabManager.openOrSwitchTo(url = url)
        }
    }

    override fun openLinkTab(url: String) {
        webView.post {
            val uri = Uri.parse(url)
            if ((uri.scheme == "http" || uri.scheme == "https") && !uri.host.isNullOrBlank()) {
                AppLog.d("##BrowserScreen", "Long-pressed link opened in new tab: ${safeUrlForLog(url)}")
                TabManager.addTab(url = uri.toString())
            } else {
                AppLog.w("##BrowserScreen", "Ignoring invalid URL for new tab: ${safeUrlForLog(url)}")
            }
        }
    }

    override fun openPopupWindow(url: String) {
        webView.post {
            AppLog.d("##BrowserScreen", "openPopup requested for host=${safeUrlForLog(url)}")
            setPopupUrl(url)
            val popup = createPopupWebView(
                context,
                url,
                webViewReference()?.settings?.userAgentString,
                onPageChanged = { setPopupUrl(it) }
            ) { setPopupWebView(null) }
            setPopupWebView(popup)
        }
    }

    override fun recentTapFor(action: String): Boolean {
        val recent = SystemClock.uptimeMillis() - lastTouchAt.get() <= USER_GESTURE_MS
        if (!recent) AppLog.w("##BrowserScreen", "$action ignored: no recent tap on the page")
        return recent
    }

}
