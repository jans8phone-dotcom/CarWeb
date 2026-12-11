package com.fcaronte.aabrowser.settings

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.edit
import androidx.core.os.LocaleListCompat
import com.fcaronte.aabrowser.CarService
import com.fcaronte.aabrowser.R
import com.fcaronte.aabrowser.model.FavoritesRepository
import com.fcaronte.aabrowser.smartphone.VirtualSplit
import com.fcaronte.aabrowser.utils.AppLog
import com.fcaronte.aabrowser.input.BtInput
import com.fcaronte.aabrowser.utils.CarShareTarget
import com.fcaronte.aabrowser.input.DrivingState
import com.fcaronte.aabrowser.web.SponsorBlock

enum class ThemeMode {
    LIGHT, DARK, AMOLED
}

enum class FABLocation {
    BOTTOM_RIGHT, BOTTOM_LEFT, TOP_RIGHT, TOP_LEFT
}

enum class FABBehavior {
    OPEN_MENU, JUMP_TO_URL
}

enum class TabBarMode {
    OFF, AUTO_HIDE, ALWAYS_ON
}

enum class SearchEngine(val baseUrlRes: Int, val homeUrlRes: Int) {
    GOOGLE(R.string.google_base_url, R.string.google_home_url),
    DUCKDUCKGO(R.string.duckduckgo_base_url, R.string.duckduckgo_home_url),
    BING(R.string.bing_base_url, R.string.bing_home_url),
    YAHOO(R.string.yahoo_base_url, R.string.yahoo_home_url)
}

object AppSettings {
    private const val PREFS_NAME = "aa_browser_settings"
    /** Auto della modalità diretta (indirizzi Bluetooth): solo di questo telefono, fuori da ogni backup. */
    private const val CARS_PREFS = "direct_cars"

    // Se false segue il sistema, se true forza la modalità manuale (ThemeMode)
    private val _forceTheme = mutableStateOf(false)
    val forceTheme: State<Boolean> = _forceTheme

    private val _themeMode = mutableStateOf(ThemeMode.AMOLED)
    val themeMode: State<ThemeMode> = _themeMode

    private val _dynamicColor = mutableStateOf(true)
    val dynamicColor: State<Boolean> = _dynamicColor

    private val _darkPages = mutableStateOf(false)
    val darkPages: State<Boolean> = _darkPages

    // Autoplay media all'avvio
    private val _autoplayMedia = mutableStateOf(false)
    val autoplayMedia: State<Boolean> = _autoplayMedia

    private val _audioBoostDb = mutableFloatStateOf(0f)
    val audioBoostDb: State<Float> = _audioBoostDb

    private val _forceMaxYouTubeQuality = mutableStateOf(false)
    val forceMaxYouTubeQuality: State<Boolean> = _forceMaxYouTubeQuality

    // SponsorBlock su YouTube (acceso) e quanto saltare (SponsorBlock.LEVEL_…)
    private val _sponsorBlock = mutableStateOf(true)
    val sponsorBlock: State<Boolean> = _sponsorBlock
    private val _sponsorBlockLevel = mutableStateOf(SponsorBlock.LEVEL_DEFAULT)
    val sponsorBlockLevel: State<String> = _sponsorBlockLevel

    // Qualità massima di YouTube con forceMaxYouTubeQuality attiva: livello del player (hd1080, hd1440, ...)
    const val DEFAULT_YOUTUBE_QUALITY = "hd1440"
    private val _youtubeQuality = mutableStateOf(DEFAULT_YOUTUBE_QUALITY)
    val youtubeQuality: State<String> = _youtubeQuality

    // Livelli offerti nelle impostazioni, con l'etichetta mostrata (uguale in tutte le lingue)
    val youtubeQualityOptions = listOf(
        "large" to "480p",
        "hd720" to "720p",
        "hd1080" to "1080p",
        "hd1440" to "1440p",
        "hd2160" to "2160p (4K)"
    )

    // Precaricamento schede preferiti all'avvio
    private val _preloadFavorites = mutableStateOf(false)
    val preloadFavorites: State<Boolean> = _preloadFavorites

    private val _preloadFavoritesCount = mutableIntStateOf(4)
    val preloadFavoritesCount: State<Int> = _preloadFavoritesCount

    /** Video di YouTube che suonava nella Main quando l'auto si è staccata (vuoto = niente da riprendere). */
    private val _mainResumeUrl = mutableStateOf("")
    val mainResumeUrl: State<String> = _mainResumeUrl

    private val _wideReopenLastPage = mutableStateOf(false)
    val wideReopenLastPage: State<Boolean> = _wideReopenLastPage

    // Dimensione del menu fisso della Wide, in percentuale: con schermi piccoli occupa troppo spazio
    val wideSidebarSizes = listOf(60, 70, 80, 90, 100, 115, 130)
    private val _wideSidebarSize = mutableStateOf(100)
    val wideSidebarSize: State<Int> = _wideSidebarSize

    // I tasti della sidebar (Wide, e Main se la vuole): quali e in che ordine; Home c'è sempre (SidebarAction)
    private val _sidebarActions = mutableStateOf(SidebarAction.DEFAULT)
    val sidebarActions: State<List<SidebarAction>> = _sidebarActions

    // Il dock anche nella Main: il tasto rotondo lo apre e lo chiude, al posto del menu a ventaglio (spento di serie)
    private val _mainDock = mutableStateOf(false)
    val mainDock: State<Boolean> = _mainDock

    // Dove l'utente ha lasciato il tasto di navigazione: «larghezza|altezza|angolo|x|y» (vale solo con la stessa misura dello schermo)
    private val _fabPosition = mutableStateOf("")
    val fabPosition: State<String> = _fabPosition
    private val _fabLocation = mutableStateOf(FABLocation.BOTTOM_RIGHT)
    val fabLocation: State<FABLocation> = _fabLocation

    private val _displayScale = mutableFloatStateOf(1.0f)
    val displayScale: State<Float> = _displayScale

    private val _desktopScale = mutableFloatStateOf(1.0f)
    val desktopScale: State<Float> = _desktopScale

    private val _lastUrl = mutableStateOf("")
    val lastUrl: State<String> = _lastUrl

    private val _wideLastWasHome = mutableStateOf(false)
    val wideLastWasHome: State<Boolean> = _wideLastWasHome
    private val _resumeApp = mutableStateOf("")
    val resumeApp: State<String> = _resumeApp
    private val _wideResumeUrl = mutableStateOf("")
    val wideResumeUrl: State<String> = _wideResumeUrl
    private val _wideLastUrl = mutableStateOf("")
    val wideLastUrl: State<String> = _wideLastUrl

    private val _dashboardThreeColumns = mutableStateOf(false)
    val dashboardThreeColumns: State<Boolean> = _dashboardThreeColumns

    private val _openDashboardOnNewTab = mutableStateOf(false)
    val openDashboardOnNewTab: State<Boolean> = _openDashboardOnNewTab

    private val _forceEnglish = mutableStateOf(false)
    val forceEnglish: State<Boolean> = _forceEnglish

    // Se false usa Google di default, se true usa il provider personalizzato scelto in searchEngine
    private val _customSearchEngine = mutableStateOf(false)
    val customSearchEngine: State<Boolean> = _customSearchEngine

    private val _searchEngine = mutableStateOf(SearchEngine.GOOGLE)
    val searchEngine: State<SearchEngine> = _searchEngine

    val effectiveSearchEngine: SearchEngine
        get() = if (_customSearchEngine.value) _searchEngine.value else SearchEngine.GOOGLE

    private val _uiScale = mutableFloatStateOf(1.0f)
    val uiScale: State<Float> = _uiScale

    private val _splitStartApp = mutableStateOf("")
    val splitStartApp: State<String> = _splitStartApp
    // "direct" = solo in modalità diretta, "both" = anche con Android Auto classico (richiesta dell'utente, 29/11/2026:
    // la funzione nasce pensata per la modalità diretta, ma si può volere anche con Android Auto)
    private val _splitStartScope = mutableStateOf("direct")
    val splitStartScope: State<String> = _splitStartScope
    private val _autoOpenFavoriteId = mutableStateOf<String?>(null)
    val autoOpenFavoriteId: State<String?> = _autoOpenFavoriteId

    private val _persistentNavigation = mutableStateOf(false)
    val persistentNavigation: State<Boolean> = _persistentNavigation

    // Navigationstaste unsichtbar: die Stelle bleibt antippbar und oeffnet das Menue
    private val _hideNavButton = mutableStateOf(false)
    val hideNavButton: State<Boolean> = _hideNavButton

    private val _tabBarMode = mutableStateOf(TabBarMode.OFF)
    val tabBarMode: State<TabBarMode> = _tabBarMode

    // I tasti a destra della barra delle schede: quali, in che ordine e quanti se ne vedono insieme (gli altri si scorrono)
    private val _tabBarActions = mutableStateOf(TabBarAction.DEFAULT)
    val tabBarActions: State<List<TabBarAction>> = _tabBarActions
    private val _tabBarVisibleCount = mutableIntStateOf(TabBarAction.MAX_VISIBLE)
    val tabBarVisibleCount: State<Int> = _tabBarVisibleCount

    // App del telefono sullo schermo virtuale (Altre App): schermata di attesa sul telefono
    // Modalità diretta (CarWeb al posto di Android Auto sul telefono, sperimentale): spenta di serie
    private val _directMode = mutableStateOf(false)
    val directMode: State<Boolean> = _directMode
    // Pagina Telefono e messaggi: con questa acceso sullo schermo dell'auto non compare il testo dei messaggi, solo chi scrive
    private val _phoneVoiceConfirm = mutableStateOf(true)
    val phoneVoiceConfirm: State<Boolean> = _phoneVoiceConfirm
    private val _phoneAutoRead = mutableStateOf(false)
    val phoneAutoRead: State<Boolean> = _phoneAutoRead
    private val _phoneHideText = mutableStateOf(false)
    val phoneHideText: State<Boolean> = _phoneHideText
    private val _directWirelessDevice = mutableStateOf("")
    val directWirelessDevice: State<String> = _directWirelessDevice
    private val _directWirelessLearn = mutableStateOf(true)
    val directWirelessLearn: State<Boolean> = _directWirelessLearn
    private val _directKnownCars = mutableStateOf("")
    val directKnownCars: State<String> = _directKnownCars
    private val _directIgnoredCars = mutableStateOf("")
    val directIgnoredCars: State<String> = _directIgnoredCars
    private val _directHandshake = mutableStateOf("auto")
    val directHandshake: State<String> = _directHandshake
    private val _directWirelessReleaseBt = mutableStateOf(false)
    val directWirelessReleaseBt: State<Boolean> = _directWirelessReleaseBt
    private val _directWirelessReleaseBtCar = mutableStateOf("")
    val directWirelessReleaseBtCar: State<String> = _directWirelessReleaseBtCar
    private val _directCertAuto = mutableStateOf(false)
    val directCertAuto: State<Boolean> = _directCertAuto
    private val _directKeepAwake = mutableStateOf(false)
    val directKeepAwake: State<Boolean> = _directKeepAwake
    private val _directCarMic = mutableStateOf(true)
    val directCarMic: State<Boolean> = _directCarMic
    private val _homeClock = mutableStateOf(false)
    val homeClock: State<Boolean> = _homeClock
    private val _directClock = mutableStateOf("top_end")
    val directClock: State<String> = _directClock

    // Risoluzione del video verso l'autoradio: "auto" (quella che preferisce l'autoradio), "highest", "lowest" o "1280x720"
    private val _directCodec = mutableStateOf("h264")
    val directCodec: State<String> = _directCodec
    private val _phoneInAndroidAuto = mutableStateOf(false)
    val phoneInAndroidAuto: State<Boolean> = _phoneInAndroidAuto

    /** Telefono e Messaggi si mostrano con la modalità diretta o, scelta dell'utente, anche con Android Auto (senza popup). */
    fun phoneAvailable(): Boolean = _directMode.value || _phoneInAndroidAuto.value

    private val _directFpsLimit = mutableStateOf("auto")
    val directFpsLimit: State<String> = _directFpsLimit
    private val _directResolution = mutableStateOf("auto")
    val directResolution: State<String> = _directResolution

    // Densità (DPI) del display della modalità diretta, in % di quella che dà l'autoradio: più alta = tutto più grande. Solo diretta
    private val _directDpiPercent = mutableIntStateOf(100)
    val directDpiPercent: State<Int> = _directDpiPercent
    // Volume del telefono mentre l'audio va all'auto senza Shizuku (la condivisione dello schermo non lo zittisce da sola):
    // scende a questa percentuale del volume di prima e torna quando ci si disconnette. 100 = non tocca niente
    private val _directPhoneVolumePercent = mutableIntStateOf(0)
    val directPhoneVolumePercent: State<Int> = _directPhoneVolumePercent
    private val _directAvOffsetMs = mutableIntStateOf(0)
    val directAvOffsetMs: State<Int> = _directAvOffsetMs
    private val _directTestPage = mutableStateOf(false)
    val directTestPage: State<Boolean> = _directTestPage
    private val _directDevServer = mutableStateOf(false)
    val directDevServer: State<Boolean> = _directDevServer
    private val _virtualSystemApps = mutableStateOf(false)

    /** Mostra anche le app di sistema nella pagina Altre App (di serie no: restano quelle installate dall'utente e i preferiti). */
    val virtualSystemApps: State<Boolean> = _virtualSystemApps
    private val _virtualStandby = mutableStateOf(true)
    val virtualStandby: State<Boolean> = _virtualStandby

    // Schermata di attesa tutta nera e alla luminosità minima, senza scritte: il telefono sembra spento
    private val _virtualStandbyDark = mutableStateOf(false)
    val virtualStandbyDark: State<Boolean> = _virtualStandbyDark

    // Altre App (Shizuku) acceso: spento sparisce la pagina, le sue app dai preferiti e i controlli di Shizuku
    private val _virtualAppsEnabled = mutableStateOf(true)
    val virtualAppsEnabled: State<Boolean> = _virtualAppsEnabled

    // La dimensione delle app sullo schermo virtuale in percentuale (la densità del display: più alta = app più grandi)
    private val _virtualAppScaleSplit = mutableIntStateOf(100)
    val virtualAppScaleSplit: State<Int> = _virtualAppScaleSplit
    private val _virtualAppScale = mutableIntStateOf(100)
    val virtualAppScale: State<Int> = _virtualAppScale

    // Schermo diviso: il browser e l'app del telefono uno accanto all'altra (VirtualSplit). Il primo tasto della barra dell'app lo
    // accende e lo spegne; la larghezza dell'app (20-50%, di serie 30) e il lato si scelgono qui, mai trascinando
    private val _virtualSplitEnabled = mutableStateOf(false)
    val virtualSplitEnabled: State<Boolean> = _virtualSplitEnabled
    private val _virtualSplitFraction = mutableIntStateOf(VirtualSplit.DEFAULT_PERCENT)
    val virtualSplitFraction: State<Int> = _virtualSplitFraction
    private val _virtualSplitFractionStacked = mutableIntStateOf(VirtualSplit.STACKED_DEFAULT_PERCENT)
    val virtualSplitFractionStacked: State<Int> = _virtualSplitFractionStacked
    private val _virtualSplitSide = mutableStateOf(VirtualSplit.Side.RIGHT)
    val virtualSplitSide: State<VirtualSplit.Side> = _virtualSplitSide

    // Mouse e tastiera Bluetooth del telefono che comandano gli schermi dell'auto: la velocità del puntatore, in percentuale
    private val _btPointerSpeed = mutableIntStateOf(BtInput.DEFAULT_SPEED)
    val btPointerSpeed: State<Int> = _btPointerSpeed

    private val _weatherWidgetEnabled = mutableStateOf(false)
    val weatherWidgetEnabled: State<Boolean> = _weatherWidgetEnabled

    private val _mediaPlayerEnabled = mutableStateOf(true)
    val mediaPlayerEnabled: State<Boolean> = _mediaPlayerEnabled

    // Tocco sulla scheda del player di Android Auto: apre la Main invece della Wide (WideSession)
    private val _playerCardOpensMain = mutableStateOf(false)
    val playerCardOpensMain: State<Boolean> = _playerCardOpensMain

    // Video singolo di YouTube sul player di Android Auto: false = -10/+10 s, true = video precedente/successivo
    private val _youtubeVideoSkip = mutableStateOf(false)
    val youtubeVideoSkip: State<Boolean> = _youtubeVideoSkip

    // "Condividi su CarWeb": la voce nel menu Condividi del telefono (CarShareTarget), di serie solo con l'auto collegata
    private val _shareToCarWeb = mutableStateOf(true)
    val shareToCarWeb: State<Boolean> = _shareToCarWeb
    private val _shareAlways = mutableStateOf(false)
    val shareAlways: State<Boolean> = _shareAlways

    private val _multiWindow = mutableStateOf(false)
    val multiWindow: State<Boolean> = _multiWindow

    private val _onboardingCompleted = mutableStateOf(false)
    val onboardingCompleted: State<Boolean> = _onboardingCompleted

    // Microfono, posizione e file del telefono a ogni sito senza chiedere (come prima della 2.5); spento: ogni sito
    // chiede e la scelta resta per quel sito (SitePermissions)
    private val _autoSitePermissions = mutableStateOf(false)
    val autoSitePermissions: State<Boolean> = _autoSitePermissions

    // Sullo schermo dell'auto in movimento l'app va solo con questa accesa (se l'auto si muove lo dice Android Auto,
    // DrivingState): pensata per chi viaggia accanto a chi guida
    private val _passengerMode = mutableStateOf(false)
    val passengerMode: State<Boolean> = _passengerMode

    // Tastiera QWERTY dell'app al posto di quella di Android Auto, che in movimento si blocca
    private val _passengerKeyboard = mutableStateOf(false)
    val passengerKeyboard: State<Boolean> = _passengerKeyboard

    fun init(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        _forceTheme.value = prefs.getBoolean("force_theme", false)
        _themeMode.value = ThemeMode.valueOf(
            prefs.getString("theme_mode", ThemeMode.AMOLED.name) ?: ThemeMode.AMOLED.name
        )
        _dynamicColor.value = prefs.getBoolean("dynamic_color", true)
        _darkPages.value = prefs.getBoolean("dark_pages", false)
        _autoplayMedia.value = prefs.getBoolean("autoplay_media", false)
        _audioBoostDb.floatValue = prefs.getFloat("audio_boost_db", 0f).coerceIn(0f, 15f)
        _forceMaxYouTubeQuality.value = prefs.getBoolean("force_max_youtube_quality", false)
        _sponsorBlock.value = prefs.getBoolean("sponsorblock", true)
        _sponsorBlockLevel.value = prefs.getString("sponsorblock_level", null)
            ?.takeIf { it in SponsorBlock.LEVELS } ?: SponsorBlock.LEVEL_DEFAULT
        _youtubeQuality.value = prefs.getString("youtube_quality", DEFAULT_YOUTUBE_QUALITY)
            ?.takeIf { level -> youtubeQualityOptions.any { it.first == level } }
            ?: DEFAULT_YOUTUBE_QUALITY
        _preloadFavorites.value = prefs.getBoolean("preload_favorites", false)
        _preloadFavoritesCount.intValue = prefs.getInt("preload_favorites_count", 4)
        _wideReopenLastPage.value = prefs.getBoolean("reopen_last_page", false)
        _wideSidebarSize.value = prefs.getInt("wide_sidebar_size", 100).takeIf { it in wideSidebarSizes } ?: 100
        _sidebarActions.value = SidebarAction.parse(prefs.getString("sidebar_actions", null))
        // Il tasto «Pagine affiancate» è nuovo: chi aveva già scelto i suoi tasti lo ritrova una volta in fondo (poi lo toglie se non lo vuole)
        if (prefs.getString("sidebar_actions", null) != null && !prefs.getBoolean("sidebar_pair_added", false)) {
            _sidebarActions.value = SidebarAction.with(_sidebarActions.value, SidebarAction.PAIR)
            saveString(context, "sidebar_actions", SidebarAction.serialize(_sidebarActions.value))
            saveBoolean(context, "sidebar_pair_added", true)
        }
        _mainDock.value = prefs.getBoolean("main_dock", false)
        _fabLocation.value = FABLocation.valueOf(
            prefs.getString("fab_location", FABLocation.BOTTOM_RIGHT.name)
                ?: FABLocation.BOTTOM_RIGHT.name
        )
        _displayScale.floatValue = prefs.getFloat("display_scale", 1.0f)
        // 2.8: la modalità desktop generale non c'è più (ogni sito ha la sua scelta, il preferito anche lo zoom). Chi l'aveva
        // accesa la ritrova come scelta dei suoi preferiti: prima valeva per tutti i siti senza una scelta propria
        if (prefs.contains("desktop_mode")) {
            if (prefs.getBoolean("desktop_mode", false)) {
                try {
                    FavoritesRepository(context).keepLegacyDesktopMode()
                } catch (e: Exception) {
                    AppLog.w("AppSettings", "Desktop mode migration failed: ${e.javaClass.simpleName}")
                }
            }
            prefs.edit { remove("desktop_mode") }
        }
        _desktopScale.floatValue = prefs.getFloat("desktop_scale", 1.0f)
        _lastUrl.value = prefs.getString("last_url", "") ?: ""
        _wideLastUrl.value = prefs.getString("wide_last_url", "") ?: ""
        _wideResumeUrl.value = prefs.getString("wide_resume_url", "") ?: ""
        _fabPosition.value = prefs.getString("fab_position", "") ?: ""
        _resumeApp.value = prefs.getString("resume_app", "") ?: ""
        _wideLastWasHome.value = prefs.getBoolean("wide_last_was_home", false)
        _mainResumeUrl.value = prefs.getString("main_resume_url", "") ?: ""
        _dashboardThreeColumns.value = prefs.getBoolean("dashboard_three_columns", false)
        _openDashboardOnNewTab.value = prefs.getBoolean("open_dashboard_on_new_tab", false)
        _forceEnglish.value = prefs.getBoolean("force_english", false)
        _customSearchEngine.value = prefs.getBoolean("custom_search_engine", false)
        _searchEngine.value = SearchEngine.valueOf(
            prefs.getString("search_engine", SearchEngine.GOOGLE.name) ?: SearchEngine.GOOGLE.name
        )
        _uiScale.floatValue = prefs.getFloat("ui_scale", 1.0f)
        _autoOpenFavoriteId.value = prefs.getString("auto_open_favorite_id", null)
        _splitStartApp.value = prefs.getString("split_start_app", "") ?: ""
        _splitStartScope.value = prefs.getString("split_start_scope", "direct") ?: "direct"
        _persistentNavigation.value = prefs.getBoolean("persistent_navigation", false)
        _hideNavButton.value = prefs.getBoolean("hide_nav_button", false)
        _tabBarMode.value = TabBarMode.valueOf(
            prefs.getString("tab_bar_mode", TabBarMode.OFF.name) ?: TabBarMode.OFF.name
        )
        _tabBarActions.value = TabBarAction.parse(prefs.getString("tab_bar_actions", null))
        _tabBarVisibleCount.intValue = prefs.getInt("tab_bar_visible", TabBarAction.MAX_VISIBLE).coerceIn(1, TabBarAction.MAX_VISIBLE)
        _virtualStandby.value = prefs.getBoolean("virtual_standby", true)
        _virtualStandbyDark.value = prefs.getBoolean("virtual_standby_dark", false)
        _virtualSystemApps.value = prefs.getBoolean("virtual_system_apps", false)
        _directMode.value = prefs.getBoolean("direct_mode", false)
        _directDevServer.value = prefs.getBoolean("direct_dev_server", false)
        _directTestPage.value = prefs.getBoolean("direct_test_page", false)
        _directCertAuto.value = prefs.getBoolean("direct_cert_auto", false)
        _directKeepAwake.value = prefs.getBoolean("direct_keep_awake", false)
        _directCarMic.value = prefs.getBoolean("direct_car_mic", true)
        _homeClock.value = prefs.getBoolean("home_clock", false)
        _directClock.value = prefs.getString("direct_clock", "top_end") ?: "top_end"
        _directResolution.value = prefs.getString("direct_resolution", "auto") ?: "auto"
        _directFpsLimit.value = prefs.getString("direct_fps_limit", "auto") ?: "auto"
        _phoneInAndroidAuto.value = prefs.getBoolean("phone_in_android_auto", false)
        _directCodec.value = prefs.getString("direct_codec", "h264") ?: "h264"
        _directDpiPercent.intValue = prefs.getInt("direct_dpi_percent", 100).coerceIn(50, 200)
        _directPhoneVolumePercent.intValue = prefs.getInt("direct_phone_volume_percent", 0).coerceIn(0, 100)
        _directAvOffsetMs.intValue = prefs.getInt("direct_av_offset", 0).coerceIn(-400, 600)
        // Le auto (indirizzi Bluetooth di questo telefono) stanno in un file a parte, fuori da ogni backup; la scelta salvata
        // dalle versioni prima si sposta lì la prima volta
        val cars = context.getSharedPreferences(CARS_PREFS, Context.MODE_PRIVATE)
        _directWirelessDevice.value = cars.getString("device", null) ?: prefs.getString("direct_wireless_device", "") ?: ""
        if (prefs.contains("direct_wireless_device")) {
            cars.edit { putString("device", _directWirelessDevice.value) }
            prefs.edit { remove("direct_wireless_device") }
        }
        _directWirelessLearn.value = prefs.getBoolean("direct_wireless_learn", true)
        _directKnownCars.value = cars.getString("known", "") ?: ""
        _directIgnoredCars.value = cars.getString("ignored", "") ?: ""
        _phoneHideText.value = prefs.getBoolean("phone_hide_text", false)
        _phoneVoiceConfirm.value = prefs.getBoolean("phone_voice_confirm", true)
        _phoneAutoRead.value = prefs.getBoolean("phone_auto_read", false)
        _directHandshake.value = prefs.getString("direct_handshake", "auto") ?: "auto"
        _directWirelessReleaseBt.value = prefs.getBoolean("direct_wireless_release_bt", false)
        _directWirelessReleaseBtCar.value = prefs.getString("direct_wireless_release_bt_car", "") ?: ""
        _virtualAppsEnabled.value = prefs.getBoolean("virtual_apps_enabled", true)
        _virtualAppScale.intValue = prefs.getInt("virtual_app_scale", 100).coerceIn(50, 200)
        _virtualAppScaleSplit.intValue = prefs.getInt("virtual_app_scale_split", 100).coerceIn(50, 200)
        _virtualSplitEnabled.value = prefs.getBoolean("virtual_split_enabled", false)
        _virtualSplitFraction.intValue = VirtualSplit.clampPercent(prefs.getInt("virtual_split_fraction", VirtualSplit.DEFAULT_PERCENT))
        _virtualSplitFractionStacked.intValue = VirtualSplit.clampStackedPercent(prefs.getInt("virtual_split_fraction_stacked", VirtualSplit.STACKED_DEFAULT_PERCENT))
        _virtualSplitSide.value = VirtualSplit.Side.parse(prefs.getString("virtual_split_side", null))
        _btPointerSpeed.intValue = BtInput.clampSpeed(prefs.getInt("bt_pointer_speed", BtInput.DEFAULT_SPEED))
        _weatherWidgetEnabled.value = prefs.getBoolean("weather_widget_enabled", false)
        _mediaPlayerEnabled.value = prefs.getBoolean("media_player_enabled", true)
        _playerCardOpensMain.value = prefs.getBoolean("player_card_opens_main", false)
        _youtubeVideoSkip.value = prefs.getBoolean("youtube_video_skip", false)
        _shareToCarWeb.value = prefs.getBoolean("share_to_carweb", true)
        _shareAlways.value = prefs.getBoolean("share_always", false)
        restoreMainAfterMediaAppTest(context)
        _multiWindow.value = prefs.getBoolean("multi_window", false)
        _onboardingCompleted.value = prefs.getBoolean("onboarding_completed", false)
        _autoSitePermissions.value = prefs.getBoolean("site_permissions_auto", false)
        _passengerMode.value = prefs.getBoolean("passenger_mode", false)
        _passengerKeyboard.value = prefs.getBoolean("passenger_keyboard", false)

        enableWeatherByDefaultIfLocationGranted(context)
        if (_forceEnglish.value) updateLocale()
    }

    fun enableWeatherByDefaultIfLocationGranted(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (
            !prefs.contains("weather_widget_enabled") &&
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        ) {
            _weatherWidgetEnabled.value = true
            saveBoolean(context, "weather_widget_enabled", true)
        }
    }

    fun setOnboardingCompleted(context: Context, completed: Boolean) {
        _onboardingCompleted.value = completed
        saveBoolean(context, "onboarding_completed", completed)
    }

    fun setAutoSitePermissions(context: Context, enabled: Boolean) {
        _autoSitePermissions.value = enabled
        saveBoolean(context, "site_permissions_auto", enabled)
    }

    fun setPassengerMode(context: Context, enabled: Boolean) {
        _passengerMode.value = enabled
        saveBoolean(context, "passenger_mode", enabled)
        DrivingState.notifyChanged()
    }

    fun setPassengerKeyboard(context: Context, enabled: Boolean) {
        _passengerKeyboard.value = enabled
        saveBoolean(context, "passenger_keyboard", enabled)
    }

    fun setWeatherWidgetEnabled(context: Context, enabled: Boolean) {
        if (!_mediaPlayerEnabled.value) {
            return
        }
        _weatherWidgetEnabled.value = enabled
        saveBoolean(context, "weather_widget_enabled", enabled)
    }

    fun setPlayerCardOpensMain(context: Context, enabled: Boolean) {
        _playerCardOpensMain.value = enabled
        saveBoolean(context, "player_card_opens_main", enabled)
    }

    fun setYouTubeVideoSkip(context: Context, enabled: Boolean) {
        _youtubeVideoSkip.value = enabled
        saveBoolean(context, "youtube_video_skip", enabled)
    }

    fun setShareToCarWeb(context: Context, enabled: Boolean) {
        _shareToCarWeb.value = enabled
        saveBoolean(context, "share_to_carweb", enabled)
        CarShareTarget.update(context)
    }

    fun setShareAlways(context: Context, always: Boolean) {
        _shareAlways.value = always
        saveBoolean(context, "share_always", always)
        CarShareTarget.update(context)
    }

    // L'opzione "CarWeb tra le app media di Android Auto" (solo build di prova del 07/11/2026, tolta perché Gemini non
    // manda comunque le richieste) spegneva CarService: lo stato dei componenti resta dopo l'aggiornamento e la Main
    // sparirebbe da Android Auto. Riacceso una volta
    private fun restoreMainAfterMediaAppTest(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.contains("media_app_in_menu")) return
        try {
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context, CarService::class.java),
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                PackageManager.DONT_KILL_APP
            )
            prefs.edit { remove("media_app_in_menu") }
        } catch (e: Exception) {
            AppLog.w("AppSettings", "Main component not restored: ${e.javaClass.simpleName}")
        }
    }

    fun setMediaPlayerEnabled(context: Context, enabled: Boolean) {
        _mediaPlayerEnabled.value = enabled
        saveBoolean(context, "media_player_enabled", enabled)
        if (!enabled) {
            _weatherWidgetEnabled.value = false
            saveBoolean(context, "weather_widget_enabled", false)
        }
    }

    fun setMultiWindow(context: Context, enabled: Boolean) {
        _multiWindow.value = enabled
        saveBoolean(context, "multi_window", enabled)
    }

    fun setForceTheme(context: Context, enabled: Boolean) {
        _forceTheme.value = enabled
        saveBoolean(context, "force_theme", enabled)
    }

    fun setThemeMode(context: Context, mode: ThemeMode) {
        _themeMode.value = mode
        saveString(context, "theme_mode", mode.name)
    }

    fun setAutoplayMedia(context: Context, enabled: Boolean) {
        _autoplayMedia.value = enabled
        saveBoolean(context, "autoplay_media", enabled)
    }

    fun setTabBarActions(context: Context, actions: List<TabBarAction>) {
        val clean = actions.distinct()
        _tabBarActions.value = clean
        saveString(context, "tab_bar_actions", TabBarAction.serialize(clean))
    }

    fun setTabBarVisibleCount(context: Context, count: Int) {
        val value = count.coerceIn(1, TabBarAction.MAX_VISIBLE)
        _tabBarVisibleCount.intValue = value
        saveInt(context, "tab_bar_visible", value)
    }

    fun setVirtualAppsEnabled(context: Context, enabled: Boolean) {
        _virtualAppsEnabled.value = enabled
        saveBoolean(context, "virtual_apps_enabled", enabled)
    }

    fun setDirectMode(context: Context, enabled: Boolean) {
        _directMode.value = enabled
        saveBoolean(context, "direct_mode", enabled)
        com.fcaronte.aabrowser.phone.PhoneMessagesGate.update(context)
    }

    fun setPhoneVoiceConfirm(context: Context, enabled: Boolean) {
        _phoneVoiceConfirm.value = enabled
        saveBoolean(context, "phone_voice_confirm", enabled)
    }

    fun setPhoneAutoRead(context: Context, enabled: Boolean) {
        _phoneAutoRead.value = enabled
        saveBoolean(context, "phone_auto_read", enabled)
    }

    fun setPhoneHideText(context: Context, enabled: Boolean) {
        _phoneHideText.value = enabled
        saveBoolean(context, "phone_hide_text", enabled)
    }

    fun setDirectWirelessDevice(context: Context, address: String) {
        _directWirelessDevice.value = address
        context.getSharedPreferences(CARS_PREFS, Context.MODE_PRIVATE).edit { putString("device", address) }
    }

    fun setDirectWirelessLearn(context: Context, enabled: Boolean) {
        _directWirelessLearn.value = enabled
        saveBoolean(context, "direct_wireless_learn", enabled)
    }

    /** Le auto ricordate («indirizzo<TAB>nome» una per riga) e quelle da non ricordare più (un indirizzo per riga). */
    fun setDirectCars(context: Context, known: String, ignored: String) {
        _directKnownCars.value = known
        _directIgnoredCars.value = ignored
        context.getSharedPreferences(CARS_PREFS, Context.MODE_PRIVATE).edit { putString("known", known); putString("ignored", ignored) }
    }

    fun setDirectHandshake(context: Context, value: String) {
        _directHandshake.value = value
        saveString(context, "direct_handshake", value)
    }

    fun setDirectWirelessReleaseBt(context: Context, enabled: Boolean) {
        _directWirelessReleaseBt.value = enabled
        saveBoolean(context, "direct_wireless_release_bt", enabled)
    }

    fun setDirectWirelessReleaseBtCar(context: Context, address: String) {
        _directWirelessReleaseBtCar.value = address
        saveString(context, "direct_wireless_release_bt_car", address)
    }

    fun setDirectAvOffsetMs(context: Context, value: Int) {
        _directAvOffsetMs.intValue = value.coerceIn(-400, 600)
        saveInt(context, "direct_av_offset", _directAvOffsetMs.intValue)
    }

    fun setDirectDpiPercent(context: Context, value: Int) {
        _directDpiPercent.intValue = value.coerceIn(50, 200)
        saveInt(context, "direct_dpi_percent", _directDpiPercent.intValue)
    }

    fun setDirectPhoneVolumePercent(context: Context, value: Int) {
        _directPhoneVolumePercent.intValue = value.coerceIn(0, 100)
        saveInt(context, "direct_phone_volume_percent", _directPhoneVolumePercent.intValue)
    }

    fun setDirectCodec(context: Context, value: String) {
        _directCodec.value = value
        saveString(context, "direct_codec", value)
    }

    fun setPhoneInAndroidAuto(context: Context, enabled: Boolean) {
        _phoneInAndroidAuto.value = enabled
        saveBoolean(context, "phone_in_android_auto", enabled)
        com.fcaronte.aabrowser.model.FavoritesRepository.notifyExternalChange()
        com.fcaronte.aabrowser.phone.PhoneMessagesGate.update(context)
    }

    fun setDirectFpsLimit(context: Context, value: String) {
        _directFpsLimit.value = value
        saveString(context, "direct_fps_limit", value)
    }

    fun setDirectResolution(context: Context, value: String) {
        _directResolution.value = value
        saveString(context, "direct_resolution", value)
    }

    fun setDirectClock(context: Context, value: String) {
        _directClock.value = value
        saveString(context, "direct_clock", value)
    }

    fun setHomeClock(context: Context, enabled: Boolean) {
        _homeClock.value = enabled
        saveBoolean(context, "home_clock", enabled)
    }

    fun setDirectCarMic(context: Context, enabled: Boolean) {
        _directCarMic.value = enabled
        saveBoolean(context, "direct_car_mic", enabled)
    }

    fun setDirectKeepAwake(context: Context, enabled: Boolean) {
        _directKeepAwake.value = enabled
        saveBoolean(context, "direct_keep_awake", enabled)
    }

    fun setDirectCertAuto(context: Context, enabled: Boolean) {
        _directCertAuto.value = enabled
        saveBoolean(context, "direct_cert_auto", enabled)
    }

    fun setDirectTestPage(context: Context, enabled: Boolean) {
        _directTestPage.value = enabled
        saveBoolean(context, "direct_test_page", enabled)
    }

    fun setDirectDevServer(context: Context, enabled: Boolean) {
        _directDevServer.value = enabled
        saveBoolean(context, "direct_dev_server", enabled)
    }

    fun setVirtualSystemApps(context: Context, enabled: Boolean) {
        _virtualSystemApps.value = enabled
        saveBoolean(context, "virtual_system_apps", enabled)
    }

    fun setVirtualStandby(context: Context, enabled: Boolean) {
        _virtualStandby.value = enabled
        saveBoolean(context, "virtual_standby", enabled)
    }

    fun setVirtualStandbyDark(context: Context, enabled: Boolean) {
        _virtualStandbyDark.value = enabled
        saveBoolean(context, "virtual_standby_dark", enabled)
    }

    fun setVirtualSplitEnabled(context: Context, enabled: Boolean) {
        _virtualSplitEnabled.value = enabled
        saveBoolean(context, "virtual_split_enabled", enabled)
    }

    fun setVirtualSplitFractionStacked(context: Context, percent: Int) {
        val value = VirtualSplit.clampStackedPercent(percent)
        _virtualSplitFractionStacked.intValue = value
        saveInt(context, "virtual_split_fraction_stacked", value)
    }

    fun setVirtualSplitFraction(context: Context, percent: Int) {
        val value = VirtualSplit.clampPercent(percent)
        _virtualSplitFraction.intValue = value
        saveInt(context, "virtual_split_fraction", value)
    }

    fun setVirtualSplitSide(context: Context, side: VirtualSplit.Side) {
        _virtualSplitSide.value = side
        saveString(context, "virtual_split_side", side.name)
    }

    fun setBtPointerSpeed(context: Context, percent: Int) {
        val value = BtInput.clampSpeed(percent)
        _btPointerSpeed.intValue = value
        saveInt(context, "bt_pointer_speed", value)
    }

    fun setVirtualAppScaleSplit(context: Context, percent: Int) {
        val value = percent.coerceIn(50, 200)
        _virtualAppScaleSplit.intValue = value
        saveInt(context, "virtual_app_scale_split", value)
    }

    fun setVirtualAppScale(context: Context, percent: Int) {
        val value = percent.coerceIn(50, 200)
        _virtualAppScale.intValue = value
        saveInt(context, "virtual_app_scale", value)
    }

    fun setAudioBoostDb(context: Context, db: Float) {
        val value = if (db.isFinite()) db.coerceIn(0f, 15f).let { kotlin.math.round(it) } else 0f
        _audioBoostDb.floatValue = value
        saveFloat(context, "audio_boost_db", value)
    }

    fun setForceMaxYouTubeQuality(context: Context, enabled: Boolean) {
        _forceMaxYouTubeQuality.value = enabled
        saveBoolean(context, "force_max_youtube_quality", enabled)
    }

    fun setYouTubeQuality(context: Context, level: String) {
        _youtubeQuality.value = level
        saveString(context, "youtube_quality", level)
    }

    fun setSponsorBlock(context: Context, enabled: Boolean) {
        _sponsorBlock.value = enabled
        saveBoolean(context, "sponsorblock", enabled)
    }

    fun setSponsorBlockLevel(context: Context, level: String) {
        _sponsorBlockLevel.value = level
        saveString(context, "sponsorblock_level", level)
    }

    fun setWideReopenLastPage(context: Context, enabled: Boolean) {
        _wideReopenLastPage.value = enabled
        saveBoolean(context, "reopen_last_page", enabled)
    }

    fun setMainDock(context: Context, enabled: Boolean) {
        _mainDock.value = enabled
        saveBoolean(context, "main_dock", enabled)
    }

    fun setSidebarActions(context: Context, actions: List<SidebarAction>) {
        val clean = SidebarAction.withEssentials(actions.distinct())
        _sidebarActions.value = clean
        saveString(context, "sidebar_actions", SidebarAction.serialize(clean))
    }

    /** La dimensione del dock della Wide in percentuale, una di [wideSidebarSizes] (un altro valore si ignora). */
    fun setWideSidebarSize(context: Context, size: Int) {
        if (size !in wideSidebarSizes) return
        _wideSidebarSize.value = size
        saveInt(context, "wide_sidebar_size", size)
    }

    fun setDarkPages(context: Context, enabled: Boolean) {
        _darkPages.value = enabled
        saveBoolean(context, "dark_pages", enabled)
    }

    fun setPreloadFavorites(context: Context, enabled: Boolean) {
        _preloadFavorites.value = enabled
        saveBoolean(context, "preload_favorites", enabled)
    }

    fun setPreloadFavoritesCount(context: Context, count: Int) {
        _preloadFavoritesCount.intValue = count
        saveInt(context, "preload_favorites_count", count)
    }

    private fun saveInt(context: Context, key: String, value: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putInt(key, value)
        }
    }

    fun setDisplayScale(context: Context, scale: Float) {
        _displayScale.floatValue = scale
        saveFloat(context, "display_scale", scale)
    }

    fun setDesktopScale(context: Context, scale: Float) {
        _desktopScale.floatValue = scale
        saveFloat(context, "desktop_scale", scale)
    }

    fun setLastUrl(context: Context, url: String) {
        _lastUrl.value = url
        saveString(context, "last_url", url)
    }

    // Un solo punto di ripresa alla volta, della Main o della Wide: chi lo scrive o lo cancella toglie anche quello dell'altra, se no
    // la pagina chiusa da una riappariva dall'altra (l'avvio della Main legge il suo e, se vuoto, quello della Wide)
    fun setMainResumeUrl(context: Context, url: String) {
        if (_wideResumeUrl.value.isNotEmpty()) {
            _wideResumeUrl.value = ""
            saveString(context, "wide_resume_url", "")
        }
        if (_mainResumeUrl.value == url) return
        _mainResumeUrl.value = url
        saveString(context, "main_resume_url", url)
    }

    fun setFabPosition(context: Context, value: String) {
        if (_fabPosition.value == value) return
        _fabPosition.value = value
        saveString(context, "fab_position", value)
    }

    fun setWideLastWasHome(context: Context, home: Boolean) {
        if (_wideLastWasHome.value == home) return
        _wideLastWasHome.value = home
        saveBoolean(context, "wide_last_was_home", home)
    }

    fun setResumeApp(context: Context, packageName: String) {
        if (_resumeApp.value == packageName) return
        _resumeApp.value = packageName
        saveString(context, "resume_app", packageName)
    }

    fun setWideResumeUrl(context: Context, url: String) {
        if (_mainResumeUrl.value.isNotEmpty()) {
            _mainResumeUrl.value = ""
            saveString(context, "main_resume_url", "")
        }
        if (_wideResumeUrl.value == url) return
        _wideResumeUrl.value = url
        saveString(context, "wide_resume_url", url)
    }

    fun setWideLastUrl(context: Context, url: String) {
        _wideLastUrl.value = url
        saveString(context, "wide_last_url", url)
    }

    fun setDashboardThreeColumns(context: Context, enabled: Boolean) {
        _dashboardThreeColumns.value = enabled
        saveBoolean(context, "dashboard_three_columns", enabled)
    }

    fun setOpenDashboardOnNewTab(context: Context, enabled: Boolean) {
        _openDashboardOnNewTab.value = enabled
        saveBoolean(context, "open_dashboard_on_new_tab", enabled)
    }

    fun setForceEnglish(context: Context, enabled: Boolean) {
        _forceEnglish.value = enabled
        saveBoolean(context, "force_english", enabled)
        // La pagina delle impostazioni scrive da un thread della WebView: la lingua si cambia sul thread principale
        if (Looper.myLooper() == Looper.getMainLooper()) updateLocale()
        else Handler(Looper.getMainLooper()).post { updateLocale() }
    }

    fun setCustomSearchEngine(context: Context, enabled: Boolean) {
        _customSearchEngine.value = enabled
        saveBoolean(context, "custom_search_engine", enabled)
    }

    fun setSearchEngine(context: Context, engine: SearchEngine) {
        _searchEngine.value = engine
        saveString(context, "search_engine", engine.name)
    }

    fun setUiScale(context: Context, scale: Float) {
        _uiScale.floatValue = scale
        saveFloat(context, "ui_scale", scale)
    }

    /** L'app (indirizzo `app://pacchetto`) che si apre in schermo diviso accanto al browser all'avvio sull'auto; vuoto = nessuna. */
    fun setSplitStartApp(context: Context, value: String) {
        _splitStartApp.value = value
        saveString(context, "split_start_app", value)
    }

    fun setSplitStartScope(context: Context, value: String) {
        _splitStartScope.value = value
        saveString(context, "split_start_scope", value)
    }

    fun setAutoOpenFavoriteId(context: Context, id: String?) {
        _autoOpenFavoriteId.value = id
        saveStringOrNull(context, "auto_open_favorite_id", id)
    }

    fun setPersistentNavigation(context: Context, enabled: Boolean) {
        _persistentNavigation.value = enabled
        saveBoolean(context, "persistent_navigation", enabled)
    }

    fun setHideNavButton(context: Context, enabled: Boolean) {
        _hideNavButton.value = enabled
        saveBoolean(context, "hide_nav_button", enabled)
    }

    fun setTabBarMode(context: Context, mode: TabBarMode) {
        _tabBarMode.value = mode
        saveString(context, "tab_bar_mode", mode.name)
    }

    // Velocità di riproduzione YouTube (globale, persistente tra sessioni)
    fun getYouTubeSpeed(context: Context): Float {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getFloat("youtube_playback_speed", 1.0f)
    }

    fun setYouTubeSpeed(context: Context, speed: Float) {
        // Lo chiama il ponte JavaScript: una pagina qualunque non deve salvare un valore assurdo (NaN, infinito, enorme)
        if (!speed.isFinite()) return
        saveFloat(context, "youtube_playback_speed", speed.coerceIn(0.25f, 16f))
    }

    fun clearCache(context: Context) {
        try {
            // 1. Pulizia standard API WebView: rimuove file HTML/immagini temporanei
            // NON tocca cookie, localStorage o IndexedDB se non diversamente specificato
            val webView = WebView(context)
            webView.clearCache(true)
            webView.destroy()

            // 2. Pulizia manuale sicura delle sole cartelle di cache di Chromium
            val appDir = java.io.File(context.applicationInfo.dataDir)
            val webViewDir = java.io.File(appDir, "app_webview")

            if (webViewDir.exists()) {
                // Elenchiamo solo le cartelle di cache pura, escludendo database e cookie
                val pureCacheDirs = listOf(
                    "Cache", "Code Cache", "GPUCache", "ShaderCache", "GrShaderCache",
                    "Default/Cache", "Default/Code Cache", "Default/GPUCache", "Default/Service Worker/CacheStorage",
                    "blob_storage"
                )

                for (subDir in pureCacheDirs) {
                    val target = java.io.File(webViewDir, subDir)
                    if (target.exists()) {
                        target.deleteRecursively()
                    }
                }
            }

            // 3. Pulisce la cache standard di Android dell'app
            context.cacheDir?.let { cache ->
                if (cache.exists()) {
                    cache.listFiles()?.forEach { it.deleteRecursively() }
                }
            }
            context.externalCacheDir?.let { cache ->
                if (cache.exists()) {
                    cache.listFiles()?.forEach { it.deleteRecursively() }
                }
            }
            context.codeCacheDir?.let { cache ->
                if (cache.exists()) {
                    cache.listFiles()?.forEach { it.deleteRecursively() }
                }
            }
        } catch (e: Exception) {
            AppLog.e("AppSettings", "Error clearing cache", e)
        }
    }
    fun clearCookies() {
        try {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
        } catch (e: Exception) {
            AppLog.e("AppSettings", "Error clearing cookies", e)
        }
    }

    private fun updateLocale() {
        val languageCode = if (_forceEnglish.value) "en" else null
        val localeList = if (languageCode != null) {
            LocaleListCompat.forLanguageTags(languageCode)
        } else {
            LocaleListCompat.getEmptyLocaleList()
        }
        androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(localeList)
    }

    private fun saveString(context: Context, key: String, value: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(key, value)
        }
    }

    private fun saveStringOrNull(context: Context, key: String, value: String?) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(key, value)
        }
    }

    private fun saveBoolean(context: Context, key: String, value: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putBoolean(key, value)
        }
    }

    private fun saveFloat(context: Context, key: String, value: Float) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putFloat(key, value)
        }
    }
}