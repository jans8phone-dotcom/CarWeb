package com.fcaronte.aabrowser.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.fcaronte.aabrowser.web.DesktopSpoofScripts
import com.fcaronte.aabrowser.web.InputScripts
import com.fcaronte.aabrowser.web.MediaCommandScripts
import com.fcaronte.aabrowser.web.SpotifyScripts
import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.speech.SpeechRecognizer
import android.util.Log
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.webkit.WebViewRenderProcess
import androidx.webkit.WebViewRenderProcessClient
import com.fcaronte.aabrowser.CarFrameLayout
import com.fcaronte.aabrowser.CarInputManager
import com.fcaronte.aabrowser.R
import com.fcaronte.aabrowser.mediaservice.MediaFocusManager
import com.fcaronte.aabrowser.mediaservice.MediaSessionManager
import com.fcaronte.aabrowser.model.TabManager
import com.fcaronte.aabrowser.settings.AdBlockSettings
import com.fcaronte.aabrowser.settings.AppSettings
import com.fcaronte.aabrowser.utils.AppLog
import com.fcaronte.aabrowser.web.DesktopModeSites
import com.fcaronte.aabrowser.web.GoogleLoginManager
import com.fcaronte.aabrowser.input.InactivityTracker
import com.fcaronte.aabrowser.player.IptvSources
import com.fcaronte.aabrowser.web.JsDialogRequest
import com.fcaronte.aabrowser.pages.LocalPlayer
import com.fcaronte.aabrowser.web.PendingSitePermission
import com.fcaronte.aabrowser.web.SitePermission
import com.fcaronte.aabrowser.web.SitePermissionChoice
import com.fcaronte.aabrowser.web.PendingSslError
import com.fcaronte.aabrowser.adblock.PopupGuard
import com.fcaronte.aabrowser.web.SitePermissionPrompts
import com.fcaronte.aabrowser.web.SitePermissions
import com.fcaronte.aabrowser.web.SslErrorPrompts
import com.fcaronte.aabrowser.web.UrlUtils
import com.fcaronte.aabrowser.player.MediaVoice
import com.fcaronte.aabrowser.voice.VoiceCommandRouter
import com.fcaronte.aabrowser.voice.VoiceCommands
import com.fcaronte.aabrowser.web.WebLocation
import com.fcaronte.aabrowser.web.WebViewScriptRouter
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

internal fun setDesktopUserAgent(webView: WebView, context: Context): String =
    WebViewScriptRouter.setDesktopUserAgent(webView, context)
internal fun setMobileUserAgent(webView: WebView, context: Context) =
    WebViewScriptRouter.setMobileUserAgent(webView, context)
private fun isDesktopRequired(url: String?): Boolean = WebViewScriptRouter.isDesktopRequired(url)
internal fun safeUrlForLog(url: String?): String =
    AppLog.safeUrlForLog(url)

// Come il blocco popup di Chrome, ma più largo: i login aprono il popup anche qualche secondo dopo il tocco
internal const val USER_GESTURE_MS = 10_000L

// Microfono chiesto ad Android quando un sito lo vuole e l'app non ce l'ha (la posizione usa WebLocation.REQUEST_CODE)
private const val MIC_PERMISSION_REQUEST = 1008

// Due crash del motore delle pagine entro questo tempo: la scheda resta vuota invece di riaprire la pagina all'infinito
internal const val RENDER_CRASH_RETRY_MS = 5000L

// La tastiera passeggero ha scritto nel campo e lo script gli ha ridato il focus: intanto niente popup tastiera/microfono
private const val INPUT_POPUP_SUPPRESS_MS = 1500L

// Il sito del popup di accesso, come la barra degli indirizzi: "http://" resta visibile perché non è protetto
internal fun popupAddress(url: String?): String? {
    val uri = url?.let { Uri.parse(it) } ?: return null
    val host = uri.host ?: return null
    return if (uri.scheme == "https") host else "${uri.scheme}://$host"
}

internal fun createPopupWebView(
    context: Context,
    initialUrl: String? = null,
    userAgent: String?,
    onPageChanged: (String?) -> Unit,
    onPopupDismiss: () -> Unit
): WebView {
    return WebView(context).apply {
        isFocusable = true
        isFocusableInTouchMode = true
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            mediaPlaybackRequiresUserGesture = false
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            // Solo pagine web di accesso: niente file locali, Safe Browsing acceso come nelle schede
            allowContentAccess = false
            allowFileAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            if (!userAgent.isNullOrBlank()) {
                userAgentString = userAgent
            }
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

        if (!userAgent.isNullOrBlank() && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            val chromeVersion = Regex("Chrome/([0-9.]+)")
                .find(userAgent)
                ?.groups?.get(1)?.value
            if (chromeVersion != null) {
                WebViewCompat.addDocumentStartJavaScript(
                    this,
                    DesktopSpoofScripts.getDesktopSpoofScript(chromeVersion),
                    setOf("*")
                )
            }
            WebViewCompat.addDocumentStartJavaScript(
                this,
                GoogleLoginManager.getGoogleOauthFixScript(),
                setOf("*")
            )
            WebViewCompat.addDocumentStartJavaScript(
                this,
                GoogleLoginManager.getPopupInterceptorScript(),
                setOf("*")
            )
        }

        webViewClient = @SuppressLint("MissingOnRenderProcessGone")
        object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                onPageChanged(url)
            }

            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                AppLog.e("PopupWebView", "Error loading popup page: ${error?.description}")
            }

            override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, errorResponse: WebResourceResponse?) {
                AppLog.e("PopupWebView", "Popup HTTP error: ${errorResponse?.statusCode}")
            }

        }
        webChromeClient = object : WebChromeClient() {
            override fun onCloseWindow(window: WebView?) {
                onPopupDismiss()
            }

            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                if (consoleMessage != null) {
                    AppLog.d("PopupConsole", "Console message at line ${consoleMessage.lineNumber()}")
                }
                return super.onConsoleMessage(consoleMessage)
            }
        }
        if (!initialUrl.isNullOrEmpty()) {
            loadUrl(initialUrl)
        }
    }
}

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
fun BrowserScreen(
    tabId: String,
    url: String,
    reloadTrigger: Int = 0,
    backTrigger: Int = 0,
    forwardTrigger: Int = 0,
    carInputManager: CarInputManager? = null,
    desktopModeOverride: Boolean? = null,
    mobileZoomOverride: Float? = null,
    desktopZoomOverride: Float? = null,
    isTabActive: Boolean = true,
    // false con sopra la home, le Impostazioni o l'elenco delle schede (le pagine restano aperte sotto)
    isScreenVisible: Boolean = true,
    isGlobalSearchActive: Boolean = false,
    isAppDarkOverride: Boolean? = null, // <--- Riceve lo stato in tempo reale da MainScreen
    onPageFinished: (String) -> Unit,
    onWebViewCreated: (WebView) -> Unit = {},
    onFullScreenChange: (Boolean) -> Unit = {},
    onInteraction: () -> Unit = {},
    // Messaggio nel riquadro della Main: in auto un Toast compare sul telefono, non sullo schermo dell'auto
    onShowFeedback: (String) -> Unit = {},
    // Aggiungere una lista dalle pagine di TV e Radio (solo sul telefono): le Impostazioni, al punto giusto
    onOpenMediaLists: (IptvSources.Section) -> Unit = {},
    // "Altre App": un'app del telefono scelta nella pagina si apre sul display virtuale, in una scheda
    onOpenVirtualApp: (String) -> Unit = {},
) {
    val globalDisplayScale by AppSettings.displayScale
    val globalDesktopScale by AppSettings.desktopScale
    val autoplayMedia by AppSettings.autoplayMedia
    val forceMaxYouTubeQuality by AppSettings.forceMaxYouTubeQuality
    val youtubeQuality by AppSettings.youtubeQuality
    val darkPages by AppSettings.darkPages
    val multiWindowEnabled by AppSettings.multiWindow

    // Valutazione unificata basata sul MainScreen
    val isAppDark = isAppDarkOverride ?: androidx.compose.foundation.isSystemInDarkTheme()
    val activeDarkPages = isAppDark && darkPages

    // Scelta per sito (icona desktop/mobile) e preferito della scheda: i callback della WebView nascono una volta sola,
    // quindi leggono sempre il valore attuale e non quello della prima composizione
    val currentDesktopOverride by rememberUpdatedState(desktopModeOverride)
    val desktopSitesVersion by DesktopModeSites.version
    var daznDesktopForced by remember(tabId) { mutableStateOf(false) }
    val actualDisplayScale = mobileZoomOverride ?: globalDisplayScale
    val actualDesktopScale = desktopZoomOverride ?: globalDesktopScale
    val isYouTubeAdBlockEnabled by com.fcaronte.aabrowser.settings.AdBlockSettings.isYouTubeEnabled
    val context = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val voicePrompt = stringResource(R.string.voice_prompt)
    // Questa BrowserScreen è quella dell'auto (Main in auto, anche in modalità diretta), non quella del telefono
    val inCarScreen = carInputManager != null || LocalActivity.current == null
    val hiddenHostScreen = inCarScreen && LocalActivity.current == null && !com.fcaronte.aabrowser.direct.DirectState.active.value

    // Ogni scheda ha il suo collegamento al player di Android Auto: lo controlla l'ultima che avvia un media
    val mediaSessionManager = remember(tabId) {
        if (AppSettings.mediaPlayerEnabled.value) {
            MediaSessionManager(context.applicationContext, MediaFocusManager.Source.MAIN_APP).also {
                it.tabKey = tabId
                it.isCarPage = inCarScreen
                // La Main nascosta della ripresa senza Shizuku: sull'auto, senza attività e senza sessione diretta
                it.isHiddenHost = hiddenHostScreen
            }
        } else {
            null
        }
    }

    // I callback della WebView vengono creati una volta sola: da qui leggono sempre il valore attuale
    val currentIsTabActive by rememberUpdatedState(isTabActive)
    val currentIsGlobalSearchActive by rememberUpdatedState(isGlobalSearchActive)
    val currentOpenVirtualApp by rememberUpdatedState(onOpenVirtualApp)

    // Un solo punto (DesktopModeSites.wantsDesktop) per user agent, zoom e icona: sito, poi preferito, altrimenti mobile
    fun needsDesktopForUrl(pageUrl: String?): Boolean =
        DesktopModeSites.wantsDesktop(pageUrl, currentDesktopOverride, daznDesktopForced)

    fun isDaznUrl(pageUrl: String?): Boolean =
        pageUrl?.contains("dazn.com", ignoreCase = true) == true

    fun updateMediaCapabilities(pageUrl: String?) {
        val uri = try {
            pageUrl?.let { Uri.parse(it) }
        } catch (_: Exception) {
            null
        }

        val host = uri?.host?.lowercase() ?: ""
        val isYouTube =
            host == "youtube.com" ||
                    host == "www.youtube.com" ||
                    host.endsWith(".youtube.com")

        // Siti con una coda di brani (anche CarWeb Media, il lettore locale): skip avanti/indietro invece di +/-10 s
        val isTrackSite =
            host == "open.spotify.com" ||
                    host == "spotify.com" ||
                    host.endsWith(".spotify.com") ||
                    host == "music.youtube.com" ||
                    (LocalPlayer.isPlayerUrl(pageUrl) && !LocalPlayer.isPodcastUrl(pageUrl) && !LocalPlayer.isAppsUrl(pageUrl) && !LocalPlayer.isPhoneUrl(pageUrl))

        val isYouTubePlaylist =
            isYouTube &&
                    (
                            !uri?.getQueryParameter("list").isNullOrBlank() ||
                                    uri?.path?.equals("/playlist", ignoreCase = true) == true
                            )

        when {
            isTrackSite -> {
                AppLog.d(
                    "AABrowserPlayback",
                    "Media capabilities: track site (Spotify / YouTube Music / CarWeb Media) -> NEXT/PREVIOUS"
                )
                mediaSessionManager?.setPlaybackCapabilities(
                    canSeek = false,
                    canSkipNext = true,
                    canSkipPrevious = true
                )
            }

            isYouTubePlaylist -> {
                AppLog.d(
                    "AABrowserPlayback",
                    "Media capabilities: YouTube playlist -> NEXT/PREVIOUS"
                )
                mediaSessionManager?.setPlaybackCapabilities(
                    canSeek = false,
                    canSkipNext = true,
                    canSkipPrevious = true
                )
            }

            else -> {
                AppLog.d(
                    "AABrowserPlayback",
                    "Media capabilities: normal player -> SEEK"
                )
                mediaSessionManager?.setPlaybackCapabilities(
                    canSeek = true,
                    canSkipNext = false,
                    canSkipPrevious = false
                )
            }
        }
    }

    val webViewState = remember { mutableStateOf<WebView?>(null) }
    var webViewReference by webViewState

    var showInputPopup by remember { mutableStateOf(value = false) }
    // Tastiera passeggero (in auto, al posto di quella di Android Auto) aperta su un campo: testo e suggerimento
    var passengerField by remember { mutableStateOf<Pair<String, String>?>(null) }
    var suppressInputPopupUntil by remember { mutableLongStateOf(0L) }
    // In modalità diretta non c'è la tastiera di Android Auto né un IME sullo schermo dell'auto: serve quella dell'app
    val passengerKeyboard = AppSettings.passengerKeyboard.value || (carInputManager != null && AppSettings.directMode.value)
    val fieldHint = stringResource(R.string.wide_field_input_hint)
    var isListening by remember { mutableStateOf(value = false) }
    var dictationText by remember { mutableStateOf<String?>(null) }
    var dictation by remember { mutableStateOf<DictationHandle?>(null) }
    // Tastatur fürs Feld mit dem Fokus (Taste ⌨️ des Popups, oder direkt bei Feldern mit data-aab-keyboard)
    val openKeyboardAction: () -> Unit = {
                webViewReference?.let { webView ->
                    if (carInputManager != null && passengerKeyboard) {
                        // Tastiera dell'app: il campo si memorizza prima (come nella Wide), poi Invio scrive lì
                        webView.evaluateJavascript(InputScripts.getCaptureInputTargetScript()) { result ->
                            val field = result?.takeIf { it.startsWith("{") }
                                ?.let { runCatching { JSONObject(it) }.getOrNull() }
                            AppLog.d("##BrowserScreen", "Passenger keyboard: field captured=${field != null}")
                            passengerField = field?.optString("value").orEmpty() to
                                    (field?.optString("hint")?.takeIf { it.isNotBlank() } ?: fieldHint)
                        }
                    } else {
                        webView.post {
                            webView.requestFocus()
                            carInputManager?.startInput(webView)
                        }
                    }
                }
    }
    val openKeyboardLatest by rememberUpdatedState(openKeyboardAction)
    // Qui in alto: lo usa anche il ponte della pagina (AndroidBridge.startDictation), creato prima del popup
    val speechRecognizer = remember { SpeechRecognizer.createSpeechRecognizer(context) }
    DisposableEffect(Unit) { onDispose { speechRecognizer.destroy() } }
    var customView by remember { mutableStateOf<android.view.View?>(null) }
    var customViewCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    var popupWebView by remember { mutableStateOf<WebView?>(null) }
    var popupUrl by remember { mutableStateOf<String?>(null) }

    // alert, confirm e prompt della pagina, mostrati nella scheda visibile
    var jsDialog by remember { mutableStateOf<JsDialogRequest?>(null) }

    // Ultimo tocco sulla pagina (letto dal thread del JavaBridge)
    val lastTouchAt = remember { AtomicLong(0L) }
    // Tocco mandato dall'app (rientro a schermo intero): non conta come tocco dell'utente
    val syntheticTap = remember { AtomicBoolean(false) }

    // Motore delle pagine chiuso (crash, o Android che libera memoria): la WebView morta non si può più usare, se ne
    // crea una nuova che riapre la pagina (la WebView si ricrea cambiando questa chiave)
    var webViewGeneration by remember { mutableIntStateOf(0) }
    val lastRenderCrashAt = remember { AtomicLong(0L) }

    // File e cartelle chiesti dalla pagina (sull'auto la pagina riceve l'ultima scelta fatta sul telefono)
    val fileChooser = rememberWebFileChooser()

    // Certificato non valido (es. server di casa autofirmato): come in Chrome la pagina aspetta la conferma
    var sslPrompt by remember { mutableStateOf<PendingSslError?>(null) }
    val sslPrompts = remember { SslErrorPrompts(context) { sslPrompt = it } }

    // Microfono, posizione e (in auto) file del telefono: il sito chiede, la scelta resta per quel sito.
    // Senza Activity (MainCarActivity) la scheda è sullo schermo dell'auto
    val activity = LocalActivity.current
    var sitePrompt by remember { mutableStateOf<PendingSitePermission?>(null) }
    val sitePrompts = remember { SitePermissionPrompts(context, inCar = activity == null) { sitePrompt = it } }
    // Permesso che il telefono non ha dato all'app: sul telefono lo chiede Android e il sito aspetta la risposta,
    // in auto si avvisa, perché la finestra di Android compare solo sul telefono
    val locationCarMsg = stringResource(R.string.web_location_phone_toast)
    val micPhoneMsg = stringResource(R.string.site_permission_mic_phone)
    sitePrompts.onPhonePermissionMissing = { permission ->
        when {
            activity == null -> {
                onShowFeedback(if (permission == SitePermission.LOCATION) locationCarMsg else micPhoneMsg)
                false
            }
            permission == SitePermission.LOCATION -> WebLocation.requestMissing(activity)
            permission == SitePermission.MICROPHONE -> {
                activity.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), MIC_PERMISSION_REQUEST)
                true
            }
            else -> false
        }
    }
    // Risposta di Android (MainActivity): le richieste dei siti in attesa ripartono
    val phonePermissionAnswers by SitePermissions.phonePermissionAnswers
    LaunchedEffect(phonePermissionAnswers) { sitePrompts.onPhonePermissionsAnswered() }

    var lastInjectedUrl by remember { mutableStateOf("") }
    // Ultimo indirizzo che la WebView ha detto di aver aperto: la scheda lo annota soltanto. Riaprirlo mentre la
    // WebView è già altrove annullerebbe il tasto indietro e cancellerebbe le pagine "avanti" della cronologia
    var lastReportedUrl by remember { mutableStateOf<String?>(null) }
    var lastProcessedBackTrigger by remember { mutableIntStateOf(backTrigger) }
    var lastProcessedForwardTrigger by remember { mutableIntStateOf(forwardTrigger) }
    var lastProcessedReloadTrigger by remember { mutableIntStateOf(reloadTrigger) }

    // Sync triggers when tab becomes active to avoid accidental triggers
    LaunchedEffect(isTabActive) {
        if (isTabActive) {
            lastProcessedBackTrigger = backTrigger
            lastProcessedForwardTrigger = forwardTrigger
            lastProcessedReloadTrigger = reloadTrigger
        }
    }

    LaunchedEffect(customView) {
        onFullScreenChange(customView != null)
    }

    LaunchedEffect(isTabActive) {
        if (isTabActive) {
            // I tasti del player restano quelli della pagina: ogni scheda ha il suo MediaSessionManager
            webViewReference?.let { onWebViewCreated(it) }
        }
    }

    val audioBoostDb by AppSettings.audioBoostDb
    LaunchedEffect(audioBoostDb) {
        webViewReference?.evaluateJavascript("if (typeof window.__aabAudioBoost === 'object' && window.__aabAudioBoost.refresh) { window.__aabAudioBoost.refresh(); }", null)
    }

    // Desktop o mobile cambiato per il sito (icona) o per il preferito: la pagina aperta cambia user
    // agent e si ricarica. Conta lo user agent che la WebView usa davvero (come nella Wide): se coincide già con quello
    // voluto non si tocca niente, quindi pagine locali, siti che restano desktop e altre schede non si ricaricano.
    // Prima la scelta per sito non entrava in questo calcolo: l'icona cambiava e la pagina restava com'era
    LaunchedEffect(desktopSitesVersion, desktopModeOverride) {
        val wv = webViewReference ?: return@LaunchedEffect
        val currentUrl = wv.url
        if (currentUrl.isNullOrBlank() || !UrlUtils.isWebUrl(currentUrl) || LocalPlayer.isPlayerUrl(currentUrl)) {
            return@LaunchedEffect
        }
        val needsDesktop = needsDesktopForUrl(currentUrl)
        if (needsDesktop == WebViewScriptRouter.hasDesktopUserAgent(wv)) return@LaunchedEffect
        if (needsDesktop) {
            setDesktopUserAgent(wv, context)
        } else {
            setMobileUserAgent(wv, context)
        }
        AppLog.d("BrowserScreen", "Desktop mode changed (desktop=$needsDesktop); reloading the page")
        // YouTube: gli script di CarWeb sono fatti per m.youtube.com, che resta la pagina mobile; in desktop si va su www
        val targetUrl = when {
            !WebViewScriptRouter.isYouTubeUrl(currentUrl) -> currentUrl
            needsDesktop -> WebViewScriptRouter.convertYouTubeToDesktopUrl(currentUrl)
            else -> WebViewScriptRouter.convertYouTubeToMobileUrl(currentUrl)
        }
        wv.loadUrl(targetUrl)
    }

    var isFullscreenPending by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    webViewReference?.let {
                        it.onResume()
                        it.invalidate()
                    }
                    // La scheda visibile deve tornare a disegnare, altrimenti la si nasconde e rimostra
                    webViewReference?.takeIf { currentIsTabActive }?.let { PageResumeCheck(it).start() }
                    if (isFullscreenPending) {
                        isFullscreenPending = false
                        // Solo la scheda visibile (una in background resta com'è), e a WebView di nuovo pronta
                        webViewReference?.takeIf { currentIsTabActive }?.let { webView ->
                            FullscreenRestore(webView, syntheticTap) { customView != null }.start()
                        }
                    }
                }
                Lifecycle.Event.ON_PAUSE -> {
                    // A schermo intero in background la riproduzione si fermava: si esce e al ritorno si rientra
                    if (customView != null) {
                        AppLog.d("##BrowserScreen", "App paused, exiting fullscreen and marking as pending")
                        isFullscreenPending = true
                        customViewCallback?.onCustomViewHidden()
                        customView = null
                        customViewCallback = null
                    }
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Effetto separato per la pulizia definitiva quando la scheda viene rimossa dalla composizione
    // La pagina dell'auto di questa scheda esiste finché questa composizione c'è (la pagina del telefono, se c'è, non decide)
    DisposableEffect(tabId) {
        if (inCarScreen) MediaSessionManager.setCarTab(tabId, true)
        onDispose { MediaSessionManager.setCarTab(tabId, false) }
    }

    DisposableEffect(tabId) {
        onDispose {
            // Scheda chiusa dall'utente (non più in TabManager): il video che ricordava non va riaperto al viaggio dopo.
            // Se invece la composizione finisce perché l'auto si è staccata (Activity distrutta) la scheda esiste ancora
            // e il punto di ripresa deve restare
            if (TabManager.tabs.none { it.id == tabId }) forgetResumePoint(context, tabId)
            // Se il player era di questa scheda viene azzerato
            mediaSessionManager?.disconnect()
            sslPrompts.cancelAll()
            sitePrompts.cancelAll()
            jsDialog?.cancel()
            webViewState.value?.let { webView ->
                AppLog.d("##BrowserScreen", "Tab closed, destroying WebView: $tabId")
                webView.stopLoading()
                webView.loadUrl("about:blank")
                webView.destroy()
            }
        }
    }



    LaunchedEffect(Unit) {
        mediaSessionManager?.connect()
    }

    // Comando vocale per CarWeb Media con la pagina già aperta in questa scheda (quella che si apre chiede da sola)
    val mediaVoiceVersion by MediaVoice.version
    LaunchedEffect(isTabActive, mediaVoiceVersion) {
        if (isTabActive && MediaVoice.hasPending() && LocalPlayer.isPlayerUrl(webViewReference?.url)) {
            webViewReference?.evaluateJavascript(MediaVoice.CHECK_SCRIPT, null)
        }
    }

    // Liste di TV e Radio cambiate nelle Impostazioni: la pagina aperta aggiorna il suo menu
    val mediaListsVersion by IptvSources.version
    LaunchedEffect(mediaListsVersion) {
        if (mediaListsVersion > 0 && LocalPlayer.isPlayerUrl(webViewReference?.url)) {
            webViewReference?.evaluateJavascript(LocalPlayer.SOURCES_CHANGED_SCRIPT, null)
        }
    }

    LaunchedEffect(url, isYouTubeAdBlockEnabled) {
        if (url == lastReportedUrl) return@LaunchedEffect
        webViewReference?.let {
            val currentUrl = it.url
            val currentClean = currentUrl?.trimEnd('/') ?: ""
            val targetClean = url.trimEnd('/')
            if (currentClean.isBlank() || currentClean != targetClean) {
                AppLog.d("##BrowserScreen", "Loading host: ${safeUrlForLog(url)}")
                it.loadUrl(url)
            }
        }
    }

    // Per gestire l'AdBlock in modo reattivo su URL già caricati
    LaunchedEffect(isYouTubeAdBlockEnabled, url) {
        webViewReference?.let {
            if (it.url?.contains("youtube.com") == true && isYouTubeAdBlockEnabled && lastInjectedUrl != it.url) {
                AppLog.d("##BrowserScreen", "Injecting AdBlock (Sync)")
                WebViewScriptRouter.injectYouTubeAdBlockIfNeeded(it, it.url ?: "", isYouTubeAdBlockEnabled, isTabActive)
                lastInjectedUrl = it.url ?: ""
            }
        }
    }

    LaunchedEffect(backTrigger) {
        if (isTabActive && backTrigger > lastProcessedBackTrigger) {
            lastProcessedBackTrigger = backTrigger
            if (customView != null) {
                customViewCallback?.onCustomViewHidden()
                customView = null
                customViewCallback = null
                return@LaunchedEffect
            }
            val webView = webViewReference
            if (webView?.canGoBack() == true) {
                webView.goBack()
            }
        } else {
            lastProcessedBackTrigger = backTrigger
        }
    }

    LaunchedEffect(forwardTrigger) {
        if (isTabActive && forwardTrigger > lastProcessedForwardTrigger) {
            lastProcessedForwardTrigger = forwardTrigger
            val webView = webViewReference
            if (webView?.canGoForward() == true) {
                webView.goForward()
            }
        } else {
            lastProcessedForwardTrigger = forwardTrigger
        }
    }

    LaunchedEffect(reloadTrigger) {
        if (isTabActive && reloadTrigger > lastProcessedReloadTrigger) {
            lastProcessedReloadTrigger = reloadTrigger
            webViewReference?.reload()
        } else {
            lastProcessedReloadTrigger = reloadTrigger
        }
    }



    Box(modifier = Modifier.fillMaxSize().background(if (isAppDark) Color.Black else Color.White)) {
        key(webViewGeneration) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    // Sito della pagina principale, letto dal thread del ponte JavaScript (proxy DAZN)
                    val pageHost = AtomicReference(Uri.parse(url).host)
                    // Finestre aperte dagli script di questa scheda: le pubblicità a ogni tocco (PopupGuard)
                    val popupAttempts = PopupGuard.Attempts()
                    val webView = object : WebView(context) {
                        override fun onPause() {
                            // Impedito il blocco forzato
                            return
                        }
                        override fun onWindowVisibilityChanged(visibility: Int) {
                            Log.d(PageResumeCheck.TAG, "Window visibility $visibility")
                            super.onWindowVisibilityChanged(VISIBLE)
                            if (visibility == VISIBLE) {
                                // Forza l'aggiornamento grafico al ritorno in primo piano
                                invalidate()
                            }
                        }
                    }.apply {
                        isFocusable = true
                        isFocusableInTouchMode = true
                        isClickable = true
                        isLongClickable = true
                        // Pagina che non risponde ai tocchi (script bloccato): solo nel registro, anche in rilascio
                        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_VIEW_RENDERER_CLIENT_BASIC_USAGE)) {
                            WebViewCompat.setWebViewRenderProcessClient(this, object : WebViewRenderProcessClient() {
                                private var unresponsive = false
                                override fun onRenderProcessUnresponsive(view: WebView, renderer: WebViewRenderProcess?) {
                                    if (!unresponsive) Log.w(PageResumeCheck.TAG, "Page not responding (visible tab=$currentIsTabActive)")
                                    unresponsive = true
                                }
                                override fun onRenderProcessResponsive(view: WebView, renderer: WebViewRenderProcess?) {
                                    if (unresponsive) Log.d(PageResumeCheck.TAG, "Page responding again")
                                    unresponsive = false
                                }
                            })
                        }
                        // Notifica l'interazione continua durante swipe/scroll senza bloccare la WebView
                        setOnTouchListener { _, _ ->
                            if (!syntheticTap.get()) {
                                lastTouchAt.set(SystemClock.uptimeMillis())
                                onInteraction()
                                InactivityTracker.notifyInteraction(5000L, AppSettings.persistentNavigation.value)
                            }
                            false
                        }

                        configureTabWebView(
                            context = context,
                            requiresUserGesture = !autoplayMedia && !isDaznUrl(url),
                            multiWindow = multiWindowEnabled,
                            isNight = isAppDark,
                            darkPages = darkPages,
                        )

                        val needsDesktop = needsDesktopForUrl(url)
                        if (needsDesktop) {
                            val ua = setDesktopUserAgent(this, context)
                            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                                val chromeVersionRegex = Regex("Chrome/([0-9.]+)")
                                val chromeVersion = chromeVersionRegex.find(ua)?.groups?.get(1)?.value ?: "152.0.0.0"
                                WebViewCompat.addDocumentStartJavaScript(
                                    this,
                                    DesktopSpoofScripts.getDesktopSpoofScript(chromeVersion),
                                    setOf("*")
                                )
                            }
                        } else {
                            setMobileUserAgent(this, context)
                        }

                        // Implementazione robusta per il controllo dei media
                        mediaSessionManager?.apply {
                            onPlay = { evaluateJavascript(MediaCommandScripts.PLAY_SCRIPT.trimIndent(), null); postDelayed({ evaluateJavascript(SpotifyScripts.SPOTIFY_COMMAND_STATE_SCRIPT) { r -> if (r != null && r != "\"none\"" && r != "null") android.util.Log.i("SpotifyCmd", r) } }, 500) }
                            onPause = { evaluateJavascript(MediaCommandScripts.PAUSE_SCRIPT.trimIndent(), null); postDelayed({ evaluateJavascript(SpotifyScripts.SPOTIFY_COMMAND_STATE_SCRIPT) { r -> if (r != null && r != "\"none\"" && r != "null") android.util.Log.i("SpotifyCmd", r) } }, 500) }
                            onStop = { evaluateJavascript(MediaCommandScripts.STOP_SCRIPT.trimIndent(), null) }
                            // Spotify e gli altri siti a brani sono gestiti dentro gli script (Media Session
                            // della pagina o pulsante del brano), così vale anche per la Wide e per le schede
                            // arrivate su Spotify navigando: qui `url` sarebbe quello con cui è nata la scheda
                            onSkipToNext = { evaluateJavascript(MediaCommandScripts.NEXT_SCRIPT.trimIndent(), null) }
                            onSkipToPrevious = { evaluateJavascript(MediaCommandScripts.PREVIOUS_SCRIPT.trimIndent(), null) }
                            onSeekTo = { pos -> evaluateJavascript(MediaCommandScripts.getSeekScript(pos), null) }
                            singleVideoAsTracks = {
                                AppSettings.youtubeVideoSkip.value && VoiceCommands.isYouTubeUrl("https://${pageHost.get()}/")
                            }
                            // Solo la scheda visibile può prendersi il player avviando un media
                            canTakeFocus = { currentIsTabActive }
                        }
                        // Titolo della pagina finché il sito non invia i metadati del media
                        mediaSessionManager?.fallbackTitle = { title }

                        addJavascriptInterface(
                            BrowserBridge(
                                webView = this,
                                context = context,
                                tabId = tabId,
                                activity = activity,
                                lifecycleOwner = lifecycleOwner,
                                mediaSessionManager = mediaSessionManager,
                                fileChooser = fileChooser,
                                pageHost = pageHost,
                                popupAttempts = popupAttempts,
                                lastTouchAt = lastTouchAt,
                                isTabActive = isTabActive,
                                currentIsTabActive = { currentIsTabActive },
                                currentIsGlobalSearchActive = { currentIsGlobalSearchActive },
                                isYouTubeAdBlockEnabled = { isYouTubeAdBlockEnabled },
                                onOpenMediaLists = onOpenMediaLists,
                                webViewReference = { webViewReference },
                                daznDesktopForced = { daznDesktopForced },
                                setDaznDesktopForced = { daznDesktopForced = it },
                                passengerField = { passengerField },
                                suppressInputPopupUntil = { suppressInputPopupUntil },
                                showInputPopup = { showInputPopup = true },
                                openKeyboard = { openKeyboardLatest() },
                                startVoiceInput = {
                                    showInputPopup = false
                                    isListening = true
                                    dictation = startDictation(speechRecognizer, voicePrompt, { webViewReference }, { dictationText = it }) { isListening = it }
                                },
                                setPopupUrl = { popupUrl = it },
                                setPopupWebView = { popupWebView = it },
                            ),
                            "AndroidBridge",
                        )

                        webChromeClient = BrowserChromeClient(
                            tabId = tabId,
                            fileChooser = fileChooser,
                            sitePrompts = sitePrompts,
                            isTabActive = { currentIsTabActive },
                            hasCustomView = { customView != null },
                            setCustomView = { view, callback -> customView = view; customViewCallback = callback },
                            hasJsDialog = { jsDialog != null },
                            showDialog = { jsDialog = it },
                            setPopupUrl = { popupUrl = it },
                            setPopupWebView = { popupWebView = it },
                        )

                        webViewClient = BrowserWebViewClient(
                            context = context,
                            tabId = tabId,
                            pageHost = pageHost,
                            popupAttempts = popupAttempts,
                            mediaSessionManager = mediaSessionManager,
                            sslPrompts = sslPrompts,
                            sitePrompts = sitePrompts,
                            syntheticTap = syntheticTap,
                            lastRenderCrashAt = lastRenderCrashAt,
                            isAppDark = isAppDark,
                            isTabActive = isTabActive,
                            inCar = carInputManager != null || activity == null,
                            actualDisplayScale = actualDisplayScale,
                            actualDesktopScale = actualDesktopScale,
                            currentIsTabActive = { currentIsTabActive },
                            currentOpenVirtualApp = { currentOpenVirtualApp(it) },
                            daznDesktopForced = { daznDesktopForced },
                            setDaznDesktopForced = { daznDesktopForced = it },
                            cancelJsDialog = { jsDialog?.cancel(); jsDialog = null },
                            updateMediaCapabilities = { updateMediaCapabilities(it) },
                            isDaznUrl = { isDaznUrl(it) },
                            needsDesktopForUrl = { needsDesktopForUrl(it) },
                            autoplayMedia = { autoplayMedia },
                            darkPages = { darkPages },
                            isYouTubeAdBlockEnabled = { isYouTubeAdBlockEnabled },
                            forceMaxYouTubeQuality = { forceMaxYouTubeQuality },
                            youtubeQuality = { youtubeQuality },
                            onPageFinished = onPageFinished,
                            setLastReportedUrl = { lastReportedUrl = it },
                            clearWebViewReference = { webViewReference = null },
                            bumpWebViewGeneration = { webViewGeneration++ },
                        )
                        loadUrl(url)
                    }
                    onWebViewCreated(webView)
                    webViewReference = webView
                    if (isTabActive) {
                        updateMediaCapabilities(webView.url ?: url)
                    }
                    CarFrameLayout(context).apply {
                        layoutParams = ViewGroup.LayoutParams(-1, -1)
                        addView(webView, android.widget.FrameLayout.LayoutParams(-1, -1))
                    }
                },
                update = { view ->
                    val webView = view.getChildAt(0) as? WebView
                    if (webViewReference != webView) {
                        webViewReference = webView
                    }
                    webView?.let {
                        // Niente reload() qui: lo fa LaunchedEffect(reloadTrigger), solo per la scheda attiva. Questo
                        // confrontava il tag con reloadTrigger, che per le schede inattive vale 0: aprendo una scheda
                        // nuova quella che stava suonando si ricaricava (video fermo, player di nuovo sul meteo)
                        val needsDesktop = needsDesktopForUrl(it.url)
                        it.settings.mediaPlaybackRequiresUserGesture =
                            !autoplayMedia && !isDaznUrl(it.url) && !LocalPlayer.isPlayerUrl(it.url)
                        if (needsDesktop) {
                            setDesktopUserAgent(it, context)
                        } else {
                            setMobileUserAgent(it, context)
                        }
                        val targetScale = if (needsDesktop) actualDesktopScale else actualDisplayScale
                        // La scala dell'interfaccia (Impostazioni) vale anche per le pagine dell'app (Media, TV, Radio, Podcast,
                        // Telefono, Messaggi, Altre App): sono WebView, la densità di Compose non le tocca. Non per i siti.
                        if (LocalPlayer.isPlayerUrl(it.url)) com.fcaronte.aabrowser.pages.UiScale.apply(it, AppSettings.uiScale.value)
                        it.setInitialScale(if (targetScale == 1.0f) 0 else (targetScale * 100).toInt())

                        it.setBackgroundColor(if (isAppDark) android.graphics.Color.BLACK else android.graphics.Color.WHITE)

                        // Aggiornamento reattivo al cambio di tema (tasto N o spunta darkPages)
                        if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
                            val forceMode = if (isAppDark) WebSettingsCompat.FORCE_DARK_ON else WebSettingsCompat.FORCE_DARK_OFF
                            WebSettingsCompat.setForceDark(it.settings, forceMode)
                        }

                        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
                            WebSettingsCompat.setAlgorithmicDarkeningAllowed(it.settings, activeDarkPages)
                        }
                    }
                },
            )
        }

        // Una vista nuova a ogni schermo intero: senza key, se la WebView ne passava un'altra prima che la vecchia
        // uscisse dalla composizione (rientro dal background), restava attaccata la vecchia e la pagina si fermava
        customView?.let { view ->
            key(view) {
                AndroidView(
                    factory = {
                        (view.parent as? ViewGroup)?.removeView(view)
                        view
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                )
            }
        }

        popupWebView?.let { popup ->
            BrowserPopupWindow(popup, popupUrl) { popupWebView = null }
        }

        if (isListening) {
            VoiceListeningPopup(
                onDismiss = {
                    // Tipp = fertig: was schon erkannt wurde, geht gleich an die Seite
                    isListening = false
                    val running = dictation
                    if (running != null) {
                        running.finish()
                    } else {
                        try {
                            speechRecognizer.stopListening()
                        } catch (_: Exception) {
                        }
                    }
                    dictation = null
                },
                text = dictationText,
            )
        }

        if (showInputPopup) {
            InputSelectionPopup(
                onKeyboardSelected = {
                    showInputPopup = false
                    openKeyboardAction()
                },
                onMicSelected = {
                    showInputPopup = false
                    isListening = true
                    dictation = startDictation(speechRecognizer, voicePrompt, { webViewReference }, { dictationText = it }) { isListening = it }
                },
                onDismiss = { showInputPopup = false },
            )
        }

        passengerField?.takeIf { isTabActive }?.let { (initialText, hint) ->
            PassengerKeyboardPanel(
                initialText = initialText,
                hint = hint,
                onDone = { text ->
                    passengerField = null
                    suppressInputPopupUntil = SystemClock.uptimeMillis() + INPUT_POPUP_SUPPRESS_MS
                    // Il risultato dice come è stato scritto (typed:exec, typed:paste, no-target, ...): solo nei log
                    webViewReference?.evaluateJavascript(InputScripts.getSetInputTextScript(text)) { written ->
                        AppLog.d("##BrowserScreen", "Passenger keyboard text written: $written")
                    }
                },
                onClose = { passengerField = null },
            )
        }

        WebFileChooserDialog(fileChooser)

        // Le schede in background restano in attesa: l'avviso compare quando le apri
        sslPrompt?.takeIf { isTabActive }?.let { prompt ->
            SslWarningPopup(
                host = prompt.host,
                onProceed = { sslPrompts.answer(prompt, proceed = true) },
                onCancel = { sslPrompts.answer(prompt, proceed = false) },
            )
        }

        sitePrompt?.takeIf { isTabActive && sslPrompt == null }?.let { prompt ->
            SitePermissionPopup(prompt = prompt, onChoice = { sitePrompts.answer(prompt, it) })
        }

        jsDialog?.takeIf { isTabActive }?.let { request ->
            JsDialogPopup(request) { if (jsDialog === request) jsDialog = null }
        }

        // Indietro del telefono: chiude quello che sta sopra la pagina, come il tocco fuori (prima il più in alto)
        val closeOnBack: (() -> Unit)? = when {
            jsDialog != null -> ({
                jsDialog?.dismiss()
                jsDialog = null
            })
            sslPrompt != null -> ({ sslPrompt?.let { sslPrompts.answer(it, proceed = false) } })
            sitePrompt != null -> ({ sitePrompt?.let { sitePrompts.answer(it, SitePermissionChoice.DISMISS) } })
            popupWebView != null -> ({ popupWebView = null })
            else -> null
        }
        PhoneBackHandler(enabled = isTabActive && isScreenVisible && closeOnBack != null) { closeOnBack?.invoke() }
    }
}

/**
 * Con "Riproduzione automatica media" acceso la Main ricorda il video di YouTube che suona (con il punto raggiunto)
 * per riprenderlo alla riapertura. Una pausa con la schermata davanti vuol dire che l'utente ha smesso: si dimentica;
 * una pausa arrivata mentre la Main va dietro o si chiude (auto staccata) no. La scheda chiusa si dimentica sempre:
 * uscire dalla pagina prima di scendere dall'auto non deve riaprirla al viaggio dopo.
 */
private var lastResumeSaveAt = 0L
internal val liveTabUrls = java.util.concurrent.ConcurrentHashMap<String, String>()
private val resumeSavedByTab = java.util.concurrent.ConcurrentHashMap<String, String>()

internal fun rememberResumePoint(
    context: Context,
    tabId: String,
    isPlaying: Boolean,
    time: Float,
    state: androidx.lifecycle.Lifecycle.State,
    minIntervalMs: Long = 0L
) {
    if (!AppSettings.autoplayMedia.value) return
    val now = android.os.SystemClock.uptimeMillis()
    if (minIntervalMs > 0 && now - lastResumeSaveAt < minIntervalMs) return
    val pageUrl = liveTabUrls[tabId] ?: TabManager.tabs.firstOrNull { it.id == tabId }?.url ?: return
    // Gli altri siti si ricordano solo se la pagina ha preso davvero il player (una riproduzione vera, non un'anteprima muta)
    val realPlayback = com.fcaronte.aabrowser.mediaservice.MediaFocusManager.getActiveSource() != null
    if (!VoiceCommandRouter.isResumable(pageUrl) && !(realPlayback && VoiceCommandRouter.isResumableSite(pageUrl))) {
        AppLog.d("ResumePoint", "not resumable: playing=$isPlaying, host=${android.net.Uri.parse(pageUrl).host}, watch=${pageUrl.contains("/watch")}")
        return
    }
    AppLog.d("ResumePoint", if (isPlaying) "saved at ${time.toInt()} s" else "pause, state=$state: " + if (state.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) "forgotten" else "kept")
    if (isPlaying) {
        lastResumeSaveAt = now
        val section = VoiceCommands.mediaSectionOf(pageUrl)
        val saved = if (section != null) {
            // CarWeb Media: la pagina sa da sola cosa stava suonando (stazione, canale, episodio, brano): si ricorda solo quale
            VoiceCommands.mediaSectionUrl(section)
        } else if (VoiceCommands.isYouTubeUrl(pageUrl)) {
            val base = pageUrl.replace(Regex("([?&])t=[^&]*"), "$1").trimEnd('&', '?')
            val joiner = if (base.contains('?')) "&" else "?"
            "$base${joiner}t=${time.toInt()}s"
        } else {
            pageUrl
        }
        resumeSavedByTab[tabId] = saved
        AppSettings.setMainResumeUrl(context, saved)
        // Un solo punto di ripresa alla volta: l'ultimo che ha suonato (una pagina, non più un'app del telefono)
        com.fcaronte.aabrowser.smartphone.VirtualAppResume.forget(context)
    } else if (state.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) &&
        !com.fcaronte.aabrowser.direct.DirectState.endedRecently()
    ) {
        // (una pausa arrivata subito dopo la fine del collegamento diretto è la finestra che sparisce, non l'utente)
        resumeSavedByTab.remove(tabId)
        AppSettings.setMainResumeUrl(context, "")
    }
}

/**
 * La ripresa sta sostituendo la scheda vecchia con una nuova dello stesso sito: la chiusura non è dell'utente
 * e non deve dimenticare la pagina.
 */
internal fun detachResumePoint(tabId: String) {
    resumeSavedByTab.remove(tabId)
    // Anche l'indirizzo: senza, la chiusura risultava dell'utente (stessa pagina del punto) e il punto si cancellava
    liveTabUrls.remove(tabId)
}

/** Scheda chiusa dall'utente: se era lei a suonare, il viaggio dopo non la riapre. */
private fun forgetResumePoint(context: Context, tabId: String) {
    val closedUrl = liveTabUrls.remove(tabId)
    val saved = resumeSavedByTab.remove(tabId)
    if (saved == null) {
        // La scheda non aveva scritto il punto in questa esecuzione (l'ha riaperta la ripresa, o è di un viaggio prima) ma è la
        // pagina che il punto ricorda: chiuderla vuol dire non volerla più (log del 29/11/2026: YouTube si riapriva a ogni avvio
        // anche chiudendo tutte le schede, perché il punto salvato restava)
        val remembered = AppSettings.mainResumeUrl.value.ifEmpty { AppSettings.wideResumeUrl.value }
        if (closedUrl != null && remembered.isNotEmpty() && sameResumeTarget(closedUrl, remembered)) {
            android.util.Log.i("ResumePoint", "tab of the remembered page closed: forgotten")
            AppSettings.setMainResumeUrl(context, "")
        }
        return
    }
    // Un'altra scheda ha già scritto un punto più nuovo: quello resta
    if (AppSettings.mainResumeUrl.value != saved) return
    android.util.Log.i("ResumePoint", "tab closed: forgotten")
    AppSettings.setMainResumeUrl(context, "")
}

/** Stessa pagina del punto di ripresa: lo stesso video di YouTube (parametro v) o, per gli altri, lo stesso sito (senza m./www.). */
private fun sameResumeTarget(pageUrl: String, resumeUrl: String): Boolean = try {
    val a = android.net.Uri.parse(pageUrl)
    val b = android.net.Uri.parse(resumeUrl)
    val siteA = com.fcaronte.aabrowser.web.DesktopModeSites.siteKey(a.host).orEmpty()
    val siteB = com.fcaronte.aabrowser.web.DesktopModeSites.siteKey(b.host).orEmpty()
    if (siteA.isEmpty() || siteA != siteB) false
    else if (VoiceCommands.isYouTubeUrl(pageUrl) && VoiceCommands.isYouTubeUrl(resumeUrl)) {
        val va = a.getQueryParameter("v")
        val vb = b.getQueryParameter("v")
        // Senza il video nell'indirizzo (home o ricerca di YouTube) basta lo stesso sito: il punto era di un video di quel sito
        va == null || vb == null || va == vb
    } else true
} catch (_: Exception) {
    false
}
