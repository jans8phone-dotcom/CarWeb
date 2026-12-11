package com.fcaronte.aabrowser.pages

import com.fcaronte.aabrowser.R
import com.fcaronte.aabrowser.settings.SearchEngine
import com.fcaronte.aabrowser.settings.TabBarAction
import com.fcaronte.aabrowser.settings.ThemeMode
import com.fcaronte.aabrowser.smartphone.VirtualSplit
import com.fcaronte.aabrowser.input.BtInput

/**
 * Le impostazioni come dati: sezioni, schede e righe, ognuna con l'id del suo testo e la chiave del suo valore. Le legge
 * [SettingsApi] per la pagina (https://player.local/settings, la stessa nella Main e nella Wide), che non conosce nessuna
 * voce: disegna quello che riceve. Qui non c'è niente che dipenda da Android a parte gli id delle stringhe, così si
 * controlla con i test (SettingsSchemaTest): ogni chiave ha chi la scrive, ogni testo c'è in tutte le lingue.
 *
 * I valori (SettingsApi.values) sono stringhe: "1" / "0" per gli interruttori. Una riga con [Row.showIf] compare solo se tutte
 * le sue condizioni valgono, e la pagina le ricontrolla da sola a ogni cambio: niente giro con l'app per far comparire la
 * scelta del tema dopo aver acceso "forza il tema".
 */
internal object SettingsSchema {

    /** La riga si mostra se il valore di [key] è [eq] (o non è [ne]). */
    class Cond(val key: String, val eq: String? = null, val ne: String? = null)

    /** Avviso da accettare prima di accendere (la Modalità passeggero). */
    class Confirm(val title: Int, val message: Int, val ok: Int, val cancel: Int)

    /** Una scelta: il valore e il testo, da una stringa o scritto così com'è (nomi propri, sigle). */
    class Option(val value: String, val label: Int = 0, val text: String? = null)

    /**
     * Un pulsante. [act]: l'azione che esegue l'app (SettingsApi.act); [nat]: quella che solo il telefono può fare (selettori
     * di file, finestre per indirizzi e password, riavvio: AndroidBridge.run); [link]: un indirizzo, che il telefono apre e
     * l'auto mostra come codice QR. [notPhone]: dove non c'è il telefono il pulsante dice questo invece di sparire.
     */
    class Btn(
        val text: Int,
        val act: String? = null,
        val nat: String? = null,
        val link: String? = null,
        val outline: Boolean = false,
        val confirmTap: Boolean = false,
        val notPhone: Int = 0,
    )

    /** Se si sceglie [value] e [unlessKey] non vale "1", la scelta passa da una finestra del telefono invece di salvarsi. */
    class Ask(val value: String, val unlessKey: String, val nat: String, val notPhone: Int)

    sealed class Row {
        abstract val showIf: List<Cond>
    }

    /** Un interruttore. [descOn] / [descOff]: il testo cambia con il valore. [blockedIf]: finché vale, tocca solo dare l'avviso. */
    class Switch(
        val key: String,
        val label: Int,
        val desc: Int = 0,
        val descOn: Int = 0,
        val descOff: Int = 0,
        val confirm: Confirm? = null,
        val blockedIf: Cond? = null,
        val blockedDesc: Int = 0,
        override val showIf: List<Cond> = emptyList(),
    ) : Row()

    /** Una scelta tra valori: a pulsanti affiancati ([buttons]) o in un elenco che si apre. [optionsData]: le voci vengono dall'app. */
    class Choice(
        val key: String,
        val label: Int,
        val desc: Int = 0,
        val options: List<Option> = emptyList(),
        val optionsData: String? = null,
        val buttons: Boolean = false,
        val ask: Ask? = null,
        override val showIf: List<Cond> = emptyList(),
    ) : Row()

    /**
     * Un numero con − e +, al posto del cursore (nella Wide non si può trascinare). [format]: il testo con il numero
     * ("%d dB"); senza, il numero con [unit]. [maxKey]: il massimo lo dà l'app.
     */
    class Stepper(
        val key: String,
        val min: Int,
        val max: Int,
        val step: Int,
        val label: Int = 0,
        val desc: Int = 0,
        val format: Int = 0,
        val unit: String = "",
        val maxKey: String? = null,
        override val showIf: List<Cond> = emptyList(),
    ) : Row()

    /** Righe con pulsanti: il testo ([desc] o il valore di [descKey]) e uno o più pulsanti. */
    class Buttons(
        val buttons: List<Btn>,
        val label: Int = 0,
        val desc: Int = 0,
        val descKey: String? = null,
        val phoneNote: Int = 0,
        val hideWithoutPhone: Boolean = false,
        override val showIf: List<Cond> = emptyList(),
    ) : Row()

    /** Titolo e testo di una scheda. */
    class Heading(val label: Int, val desc: Int = 0, override val showIf: List<Cond> = emptyList()) : Row()

    /** Un gruppo che si apre e si chiude; chiuso mostra [summary] con il numero di [summaryKey]. */
    class Group(
        val id: String,
        val label: Int,
        val desc: Int,
        val summary: Int,
        val summaryKey: String,
        val rows: List<Row>,
        override val showIf: List<Cond> = emptyList(),
    ) : Row()

    /** L'elenco dei tasti (barra delle schede, sidebar): quali mostrare e in che ordine. I dati sono in `data[key]`. */
    class Actions(val key: String, override val showIf: List<Cond> = emptyList()) : Row()

    /**
     * Un elenco dall'app (`data[data]`) con un tasto per togliere ogni voce ([act], con [scope] davanti all'id). Con
     * [listLabel] (un testo con il numero delle voci) l'elenco si apre e si chiude, e ogni voce ha le sue scelte da togliere
     * una per una (i siti con un permesso); [empty] è il testo quando non c'è niente.
     */
    class Items(
        val data: String,
        val act: String,
        val scope: String? = null,
        val empty: Int = 0,
        val listLabel: Int = 0,
        override val showIf: List<Cond> = emptyList(),
    ) : Row()

    /** Caselle da spuntare ([data]) e un pulsante che esegue [act] su quelle scelte. */
    class Checks(
        val data: String,
        val act: String,
        val label: Int,
        val desc: Int,
        val button: Int,
        val refresh: Int,
        override val showIf: List<Cond> = emptyList(),
    ) : Row()

    class Card(val rows: List<Row>, val id: String? = null, val showIf: List<Cond> = emptyList())

    /** [plain]: niente intestazione che si chiude, le schede stanno in fondo come sono. */
    class Section(val id: String, val title: Int, val cards: List<Card>, val plain: Boolean = false)

    private fun on(key: String) = Cond(key, eq = "1")
    private fun off(key: String) = Cond(key, eq = "0")
    private fun eq(key: String, value: String) = Cond(key, eq = value)

    /** Le impostazioni, nell'ordine in cui si mostrano. [debug]: la build di prova ha anche la scelta per provare gli aggiornamenti. */
    fun sections(debug: Boolean): List<Section> = listOf(app(), mirroring(), wide(), passenger(), phone(), direct(debug), media(), web(), more(debug))

    // Tutta la funzione Altre App (le app del telefono sullo schermo dell'auto, con Shizuku o in mirioring senza) in
    // una sezione a parte invece che dentro "Estetica App" (troppo piena, richiesta dell'utente, 29/11/2026): prima
    // l'interruttore e le impostazioni di Shizuku e dello schermo diviso, poi i permessi facoltativi del mirroring
    private fun mirroring() = Section(
        "mirroring", R.string.settings_category_mirroring,
        listOf(
            // Spenta, le altre schede della sezione si nascondono
            Card(listOf(Switch("virtual_apps_enabled", R.string.vapp_enabled_label, R.string.vapp_enabled_desc))),
            // Solo con Shizuku: l'elenco app, lo schermo di attesa, la dimensione delle app, l'app all'avvio in schermo diviso
            Card(
                listOf(
                    Heading(R.string.vapp_shizuku_heading),
                    Switch("virtual_system_apps", R.string.vapp_system_label, R.string.vapp_system_desc),
                    Switch("virtual_standby", R.string.vapp_standby_label, R.string.vapp_standby_desc),
                    Switch("virtual_standby_dark", R.string.vapp_standby_dark_label, R.string.vapp_standby_dark_desc, showIf = listOf(on("virtual_standby"))),
                    Choice(
                        "virtual_app_scale", R.string.vapp_scale_label, R.string.vapp_scale_desc,
                        options = listOf(70, 85, 100, 125, 150).map { Option(it.toString(), text = "$it%") },
                        buttons = true
                    ),
                    // Dimensione a parte per l'app nello schermo diviso (il pannello è stretto: più piccola = più spazio per l'app)
                    Choice(
                        "virtual_app_scale_split", R.string.vapp_scale_split_label, R.string.vapp_scale_split_desc,
                        options = listOf(50, 60, 70, 85, 100).map { Option(it.toString(), text = "$it%") },
                        buttons = true
                    ),
                    // Un'app che si apre da sola in schermo diviso all'avvio sull'auto (per esempio il navigatore)
                    Switch("split_start_enabled", R.string.split_start_label, R.string.split_start_desc, showIf = listOf(on("split_start_has_options"))),
                    Choice(
                        "split_start_app", R.string.split_start_app_label,
                        optionsData = "split_start_options", showIf = listOf(on("split_start_enabled"), on("split_start_has_options"))
                    ),
                    // Nata pensata per la modalità diretta; con Android Auto classico è una scelta a parte (richiesta
                    // dell'utente, 29/11/2026)
                    Choice(
                        "split_start_scope", R.string.split_start_scope_label,
                        options = listOf(
                            Option("direct", R.string.split_start_scope_direct),
                            Option("both", R.string.split_start_scope_both),
                        ),
                        buttons = true, showIf = listOf(on("split_start_enabled"), on("split_start_has_options"))
                    ),
                ),
                showIf = listOf(on("virtual_apps_enabled"))
            ),
            // Con Shizuku o con il mirroring: lo schermo diviso con il browser e pagine affiancate
            Card(
                listOf(
                    Heading(R.string.vapp_split_heading),
                    Switch("virtual_split_enabled", R.string.vapp_split, R.string.vapp_split_desc),
                    Stepper(
                        "virtual_split_fraction", VirtualSplit.MIN_PERCENT, VirtualSplit.MAX_PERCENT, VirtualSplit.STEP_PERCENT,
                        format = R.string.virtual_split_fraction
                    ),
                    // Schermo verticale (Android Auto con il layout alto): i due pannelli uno sopra l'altro, 50/50 di serie
                    Stepper(
                        "virtual_split_fraction_stacked", VirtualSplit.STACKED_MIN_PERCENT, VirtualSplit.STACKED_MAX_PERCENT, VirtualSplit.STEP_PERCENT,
                        format = R.string.virtual_split_fraction_stacked
                    ),
                    Choice(
                        "virtual_split_side", R.string.virtual_split_side,
                        options = listOf(
                            Option(VirtualSplit.Side.RIGHT.name, R.string.virtual_split_side_right),
                            Option(VirtualSplit.Side.LEFT.name, R.string.virtual_split_side_left)
                        ),
                        buttons = true
                    ),
                ),
                showIf = listOf(on("virtual_apps_enabled"))
            ),
            // Permessi facoltativi del mirroring senza Shizuku
            Card(
                listOf(
                    Buttons(
                        label = R.string.vapp_mirror_a11y_label, descKey = "vapp_mirror_a11y_info",
                        buttons = listOf(Btn(R.string.vapp_mirror_a11y_open, nat = "accessibility_settings", notPhone = R.string.not_available_in_car)),
                    ),
                ),
                showIf = listOf(on("virtual_apps_enabled")),
            ),
            Card(
                listOf(
                    Buttons(
                        label = R.string.vapp_mirror_sys_label, descKey = "vapp_mirror_sys_info",
                        buttons = listOf(Btn(R.string.vapp_mirror_sys_open, nat = "write_settings_permission", notPhone = R.string.not_available_in_car)),
                    ),
                ),
                showIf = listOf(on("virtual_apps_enabled")),
            ),
            Card(
                listOf(
                    Buttons(
                        label = R.string.vapp_mirror_overlay_label, descKey = "vapp_mirror_overlay_info",
                        buttons = listOf(Btn(R.string.vapp_mirror_overlay_open, nat = "overlay_permission", notPhone = R.string.not_available_in_car)),
                    ),
                ),
                showIf = listOf(on("virtual_apps_enabled")),
            ),
        )
    )

    private fun app() = Section(
        "app", R.string.settings_category_app,
        listOf(
            Card(
                listOf(
                    Switch("force_theme", R.string.theme_force_label, descOn = R.string.theme_force_desc_on, descOff = R.string.theme_force_desc_off),
                    Choice(
                        "theme_mode", R.string.theme_selection_label,
                        options = ThemeMode.entries.map { Option(it.name, text = it.name) },
                        buttons = true, showIf = listOf(on("force_theme"))
                    ),
                )
            ),
            Card(listOf(Switch("home_clock", R.string.home_clock_label, R.string.home_clock_desc))),
            Card(listOf(Switch("dashboard_three_columns", R.string.dashboard_columns_label, R.string.dashboard_columns_desc))),
            Card(listOf(Switch("open_dashboard_on_new_tab", R.string.open_dashboard_on_new_tab_label, R.string.open_dashboard_on_new_tab_desc))),
            Card(
                listOf(
                    Switch("auto_open_enabled", R.string.auto_open_favorite_label, R.string.auto_open_favorite_desc),
                    Choice(
                        "auto_open_favorite", R.string.selected_favorite_label,
                        optionsData = "auto_open_options", showIf = listOf(on("auto_open_enabled"), on("auto_open_has_options"))
                    ),
                )
            ),
            Card(listOf(Stepper("audio_boost", 0, 15, 1, label = R.string.audio_boost_label, desc = R.string.audio_boost_desc, format = R.string.audio_boost_value))),
            Card(listOf(Switch("autoplay", R.string.autoplay_label, R.string.autoplay_desc))),
            // Il widget del meteo vale solo con il player media acceso (sostituisce la sua scheda sul lettore):
            // nella stessa scheda dello schema, non lontano, perché le due cose sono legate (richiesta dell'utente, 29/11/2026)
            Card(
                listOf(
                    Switch("media_player", R.string.media_player_label, R.string.media_player_desc),
                    Switch(
                        "weather_widget", R.string.weather_widget_label, R.string.weather_widget_desc,
                        blockedIf = off("media_player"), blockedDesc = R.string.media_player_disabled_hint
                    ),
                    Switch("player_card_opens_main", R.string.player_card_main_label, R.string.player_card_main_desc, showIf = listOf(on("media_player"))),
                    Choice(
                        "youtube_video_skip", R.string.player_single_video_title,
                        options = listOf(
                            Option("seek", R.string.player_single_video_seek),
                            Option("skip", R.string.player_single_video_skip)
                        ),
                        showIf = listOf(on("media_player"))
                    ),
                )
            ),
            Card(
                listOf(
                    Switch("share_to_carweb", R.string.share_carweb_label, R.string.share_carweb_desc),
                    Choice(
                        "share_always", R.string.share_carweb_when,
                        options = listOf(
                            Option("car", R.string.share_carweb_car_only),
                            Option("always", R.string.share_carweb_always)
                        ),
                        showIf = listOf(on("share_to_carweb"))
                    ),
                )
            ),
            Card(
                listOf(
                    Switch("preload_favorites", R.string.preload_favorites_label, R.string.preload_favorites_desc),
                    Stepper("preload_favorites_count", 1, 8, 1, format = R.string.preload_favorites_count_label, showIf = listOf(on("preload_favorites"))),
                )
            ),
            Card(
                listOf(
                    Buttons(
                        label = R.string.reset_favorites_label, desc = R.string.add_missing_favorites_desc,
                        buttons = listOf(
                            Btn(R.string.reset_button, act = "favorites_reset", confirmTap = true),
                            Btn(R.string.add_button, act = "favorites_add_defaults", outline = true),
                        )
                    )
                )
            ),
            // Il selettore dei file si apre solo sul telefono: in auto la scheda non c'è
            Card(
                listOf(
                    Buttons(
                        label = R.string.export_settings_label, desc = R.string.export_settings_desc, hideWithoutPhone = true,
                        buttons = listOf(
                            Btn(R.string.export_button, nat = "backup_export"),
                            Btn(R.string.import_button, nat = "backup_import", outline = true, confirmTap = true),
                        )
                    )
                )
            ),
            Card(listOf(Switch("persistent_navigation", R.string.persistent_nav_label, R.string.persistent_nav_desc))),
            Card(listOf(Switch("hide_nav_button", R.string.hide_nav_label, R.string.hide_nav_desc))),
            Card(
                listOf(
                    Switch("tab_bar_enabled", R.string.tab_bar_enable_label, R.string.tab_bar_enable_desc),
                    Choice(
                        "tab_bar_mode", R.string.tab_bar_mode_label,
                        options = listOf(
                            Option("AUTO_HIDE", R.string.tab_bar_mode_auto),
                            Option("ALWAYS_ON", R.string.tab_bar_mode_always)
                        ),
                        buttons = true, showIf = listOf(on("tab_bar_enabled"))
                    ),
                )
            ),
            // Quali pulsanti a destra della barra delle schede, in che ordine e quanti se ne vedono insieme
            Card(
                listOf(
                    Group(
                        "tab_bar_actions", R.string.tab_bar_actions_label, R.string.tab_bar_actions_desc,
                        R.string.tab_bar_actions_visible, "tab_bar_visible",
                        listOf(
                            Actions("tab_bar_actions"),
                            Stepper(
                                "tab_bar_visible", 1, TabBarAction.MAX_VISIBLE, 1,
                                format = R.string.tab_bar_actions_visible, maxKey = "tab_bar_shown_count",
                                showIf = listOf(on("tab_bar_has_choice"))
                            ),
                        )
                    )
                ),
                showIf = listOf(on("tab_bar_enabled"))
            ),
            // La sidebar (il dock della Wide) anche nella Main, e i suoi tasti
            Card(
                listOf(
                    Switch("main_dock", R.string.main_dock_label, R.string.main_dock_desc),
                    Group(
                        "sidebar_actions", R.string.sidebar_actions_label, R.string.sidebar_actions_desc,
                        R.string.sidebar_actions_count, "sidebar_actions_count",
                        listOf(Actions("sidebar_actions"))
                    ),
                )
            ),
            // Mouse e tastiera Bluetooth collegati al telefono che comandano lo schermo dell'auto: la schermata si apre dal telefono
            Card(
                listOf(
                    Buttons(
                        label = R.string.bt_input_label, desc = R.string.bt_input_desc,
                        buttons = listOf(Btn(R.string.bt_input_open, nat = "bt_input", notPhone = R.string.not_available_in_car))
                    ),
                    Stepper(
                        "bt_pointer_speed", BtInput.MIN_SPEED, BtInput.MAX_SPEED, BtInput.SPEED_STEP,
                        format = R.string.bt_pointer_speed
                    ),
                )
            ),
            Card(listOf(Switch("force_english", R.string.force_english_label, R.string.force_english_desc))),
            Card(listOf(Stepper("ui_scale", 50, 150, 5, label = R.string.ui_scale_label, desc = R.string.ui_scale_desc, unit = "%"))),
            Card(
                listOf(
                    Switch(
                        "custom_search_engine", R.string.search_engine_label,
                        descOn = R.string.search_engine_custom_on, descOff = R.string.search_engine_custom_off
                    ),
                    // Un elenco che si apre (chiuso di serie): a pulsanti affiancati i nomi non si leggevano
                    Choice(
                        "search_engine", R.string.search_engine_selection_label,
                        options = SearchEngine.entries.map { Option(it.name, text = searchEngineName(it)) },
                        showIf = listOf(on("custom_search_engine"))
                    ),
                )
            ),
            Card(
                listOf(
                    Buttons(
                        label = R.string.change_language, desc = R.string.change_language_desc,
                        buttons = listOf(Btn(R.string.change_button, nat = "change_language", notPhone = R.string.not_available_in_car))
                    )
                )
            ),
        )
    )

    // Quello che prima stava nella home della Wide: la dimensione della sidebar e il video a schermo intero
    private fun wide() = Section(
        "wide", R.string.wide_app_name,
        listOf(
            Card(
                listOf(
                    Switch("wide_reopen_last_page", R.string.wide_reopen_last_page),
                    Choice("wide_sidebar_size", R.string.wide_sidebar_size, optionsData = "wide_sidebar_size_options", buttons = true),
                )
            )
        )
    )

    // In movimento l'app va solo con la modalità passeggero, e la tastiera dell'app sostituisce quella di Android Auto: si
    // accendono dopo l'avviso (anche in auto, da fermi)
    private fun passenger(): Section {
        val disclaimer = Confirm(
            R.string.passenger_disclaimer_title, R.string.passenger_disclaimer_message,
            R.string.passenger_disclaimer_accept, R.string.ssl_warning_cancel
        )
        return Section(
            "passenger", R.string.settings_category_passenger,
            listOf(
                Card(
                    listOf(
                        Switch("passenger_mode", R.string.passenger_mode_label, R.string.passenger_mode_desc, confirm = disclaimer),
                        Switch("passenger_keyboard", R.string.passenger_keyboard_label, R.string.passenger_keyboard_desc, confirm = disclaimer),
                    )
                )
            )
        )
    }

    // Telefono e messaggi: l'accesso alle notifiche (lo dà l'utente da Android) e la privacy del testo sullo schermo dell'auto
    private fun phone() = Section(
        "phone", R.string.settings_category_phone,
        listOf(
            Card(listOf(Switch("phone_in_android_auto", R.string.phone_in_aa_label, R.string.phone_in_aa_desc))),
            Card(
                listOf(
                    Heading(R.string.phone_title, R.string.phone_settings_intro),
                    Buttons(
                        descKey = "phone_access_info",
                        buttons = listOf(Btn(R.string.phone_access_open, nat = "phone_notification_access", notPhone = R.string.not_available_in_car)),
                    ),
                    Buttons(
                        descKey = "phone_calls_info",
                        buttons = listOf(Btn(R.string.phone_calls_permissions, nat = "phone_calls_permissions", notPhone = R.string.not_available_in_car)),
                    ),
                    Switch("phone_voice_confirm", R.string.phone_voice_confirm_label, R.string.phone_voice_confirm_desc),
                    // La lettura automatica è solo della modalità diretta; con Android Auto si legge a mano col tasto dell'app
                    Switch("phone_auto_read", R.string.phone_auto_read_label, R.string.phone_auto_read_desc, showIf = listOf(on("direct_mode"))),
                    Switch("phone_hide_text", R.string.phone_hide_text_label, R.string.phone_hide_text_desc),
                ),
                // Telefono e messaggi: con la modalità diretta o con l'interruttore «anche con Android Auto»
                showIf = listOf(on("phone_available"))
            )
        )
    )

    // Modalità diretta (CarWeb al posto di Android Auto sul telefono): sperimentale, spenta di serie.
    // [debug]: solo nella build di prova la scheda del server di sviluppo di Android Auto (punto 7, mai in release).
    private fun direct(debug: Boolean) = Section(
        "direct", R.string.settings_category_direct,
        buildList {
            add(
                Card(
                    listOf(
                        Heading(R.string.direct_title, R.string.direct_intro),
                        Switch("direct_mode", R.string.direct_mode_label, R.string.direct_mode_desc),
                        // Una volta configurata, i tasti per i permessi e per collegarsi subito (richiesta dell'utente,
                        // 05/12/2026: "una volta configurata non serve scorrere tutto il menu per cercare il tasto
                        // connetti"; poi: "vicino al collega ora c'era un tasto permessi... andava portato anche lui
                        // vicino al connetti") stanno qui, appena dopo l'interruttore di accensione, non in fondo
                        // alla scheda Wireless
                        Buttons(
                            descKey = "direct_audio_info",
                            buttons = listOf(
                                Btn(R.string.direct_wireless_permissions, nat = "direct_wireless_permissions", outline = true, notPhone = R.string.not_available_in_car),
                                Btn(R.string.direct_wireless_connect, act = "direct_wireless_connect"),
                            ),
                            showIf = listOf(on("direct_mode")),
                        ),
                        Switch("direct_dev_server", R.string.direct_dev_label, R.string.direct_dev_desc, showIf = listOf(on("direct_mode"))),
                        Switch("direct_test_page", R.string.direct_test_label, R.string.direct_test_desc, showIf = listOf(on("direct_mode"))),
                    )
                )
            )
            // Prova sperimentale (29/11/2026): si collega al server di sviluppo di Android Auto VERO sulla
            // porta di loopback del telefono (127.0.0.1:5277, quella che il PC raggiunge con adb forward),
            // mai attraverso adb: solo per sapere se un'app normale può parlare con lui. Solo build di prova
            // (05/12/2026): non è una funzione finita da mostrare a chi installa la release.
            if (debug) {
                add(
                    Card(
                        listOf(
                            Heading(R.string.headunit_probe_title, R.string.headunit_probe_desc),
                            Buttons(
                                label = R.string.headunit_cert_label, desc = R.string.headunit_cert_desc,
                                buttons = listOf(Btn(R.string.headunit_cert_download, act = "headunit_cert_download", outline = true)),
                            ),
                            Buttons(buttons = listOf(Btn(R.string.headunit_probe_button, act = "headunit_probe", outline = true))),
                            Buttons(
                                label = R.string.headunit_session_label, desc = R.string.headunit_session_desc,
                                buttons = listOf(Btn(R.string.headunit_session_button, act = "headunit_session", outline = true)),
                            ),
                        )
                    )
                )
            }
            // Prova senza messaggi e chiamate vere: finti, per vedere le schede sull'auto (sullo schermo dell'auto o nel DHU)
            add(
                Card(
                    listOf(
                        Heading(R.string.phone_test_title, R.string.phone_test_intro),
                        Buttons(
                            buttons = listOf(
                                Btn(R.string.phone_test_message, act = "phone_test_message", outline = true),
                                Btn(R.string.phone_test_voice, act = "phone_test_voice", outline = true),
                            )
                        ),
                        Buttons(
                            buttons = listOf(
                                Btn(R.string.phone_test_ringing, act = "phone_test_ringing", outline = true),
                                Btn(R.string.phone_test_call, act = "phone_test_call", outline = true),
                                Btn(R.string.phone_test_end, act = "phone_test_end", outline = true),
                                Btn(R.string.phone_test_confirm, act = "phone_test_confirm", outline = true),
                            )
                        ),
                    ),
                    showIf = listOf(on("direct_mode"))
                )
            )
            // Il certificato che il telefono presenta all'autoradio (le auto di serie vogliono quello di Android Auto)
            add(Card(
                listOf(
                    Buttons(
                        label = R.string.direct_cert_title, descKey = "direct_cert_info",
                        buttons = listOf(
                            Btn(R.string.direct_cert_download, act = "direct_cert_download", confirmTap = true),
                            Btn(R.string.direct_cert_import, nat = "direct_cert_import", outline = true, notPhone = R.string.not_available_in_car),
                            Btn(R.string.direct_cert_delete, act = "direct_cert_delete", outline = true, confirmTap = true),
                        ),
                    ),
                    Switch("direct_cert_auto", R.string.direct_cert_auto_label, R.string.direct_cert_auto_desc),
                    Choice(
                        "direct_codec", R.string.direct_codec_label, R.string.direct_codec_desc,
                        options = listOf(
                            Option("h264", text = "H.264"),
                            Option("h265", R.string.direct_codec_h265),
                        ),
                    ),
                    Choice(
                        "direct_fps_limit", R.string.direct_fps_label, R.string.direct_fps_desc,
                        options = listOf(
                            Option("auto", R.string.direct_fps_auto),
                            Option("30", text = "30"),
                        ),
                    ),
                    Choice(
                        "direct_resolution", R.string.direct_resolution_label, R.string.direct_resolution_desc,
                        options = listOf(
                            Option("auto", R.string.direct_resolution_auto),
                            Option("highest", R.string.direct_resolution_highest),
                            Option("lowest", R.string.direct_resolution_lowest),
                            Option("800x480", text = "800 × 480"),
                            Option("1280x720", text = "1280 × 720"),
                            Option("1920x1080", text = "1920 × 1080"),
                            Option("2560x1440", text = "2560 × 1440"),
                        ),
                    ),
                    Choice("direct_dpi_car", R.string.direct_dpi_car_label, R.string.direct_dpi_car_desc, optionsData = "direct_dpi_car_list"),
                    Stepper("direct_dpi_percent", 50, 200, 5, label = R.string.direct_dpi_label, desc = R.string.direct_dpi_desc, unit = "%"),
                    Choice(
                        "direct_clock", R.string.direct_clock_label, R.string.direct_clock_desc,
                        options = listOf(
                            Option("off", R.string.direct_clock_off),
                            Option("top_end", R.string.direct_clock_top_end),
                            Option("top_start", R.string.direct_clock_top_start),
                            Option("top_center", R.string.direct_clock_top_center),
                            Option("bottom_center", R.string.direct_clock_bottom_center),
                            Option("bottom_start", R.string.direct_clock_bottom_start),
                            Option("bottom_end", R.string.direct_clock_bottom_end),
                        ),
                    ),
                    Stepper("direct_av_offset", -400, 600, 10, label = R.string.direct_av_offset_label, desc = R.string.direct_av_offset_desc, format = R.string.direct_av_offset_value),
                    Switch("direct_car_mic", R.string.direct_car_mic_label, R.string.direct_car_mic_desc),
                    Switch("direct_keep_awake", R.string.direct_keep_awake_label, R.string.direct_keep_awake_desc),
                ),
                showIf = listOf(on("direct_mode")),
            ))
            // Wireless: l'autoradio accoppiata in Bluetooth, il modo di parlarle, e il collegamento a mano
            add(Card(
                listOf(
                    Heading(R.string.direct_wireless_title, R.string.direct_wireless_desc),
                    Choice("direct_wireless_device", R.string.direct_wireless_device, optionsData = "direct_bt_devices"),
                    Switch("direct_wireless_learn", R.string.direct_wireless_learn_label, R.string.direct_wireless_learn_desc),
                    Choice("direct_known_cars", R.string.direct_known_cars_label, optionsData = "direct_known_cars_list"),
                    Choice(
                        "direct_handshake", R.string.direct_handshake_label, R.string.direct_handshake_desc,
                        options = listOf(
                            Option("auto", R.string.direct_handshake_auto),
                            Option("builtin", R.string.direct_handshake_builtin),
                            Option("adapter", R.string.direct_handshake_adapter),
                        ),
                        buttons = true,
                    ),
                    Switch("direct_wireless_release_bt", R.string.direct_wireless_release_bt_label, R.string.direct_wireless_release_bt_desc),
                    Choice(
                        "direct_wireless_release_bt_car", R.string.direct_wireless_release_bt_car_label,
                        R.string.direct_wireless_release_bt_car_desc, optionsData = "direct_bt_devices",
                        showIf = listOf(on("direct_wireless_release_bt")),
                    ),
                    // Senza Shizuku la condivisione dello schermo non zittisce il telefono da sola: si abbassa il volume (non si
                    // sa ancora se l'auto senta meno anche lei; 100% = non tocca niente)
                    Stepper(
                        "direct_phone_volume_percent", 0, 100, 10,
                        label = R.string.direct_phone_volume_label, desc = R.string.direct_phone_volume_desc, unit = "%"
                    ),
                    // I tasti Permessi e Collega ora sono in cima alla sezione, appena dopo l'interruttore di accensione
                ),
                showIf = listOf(on("direct_mode")),
            ))
            // Android Auto e CarWeb vogliono lo stesso accessorio USB
            add(Card(
                listOf(
                    Buttons(
                        label = R.string.direct_aa_title, descKey = "direct_aa_info",
                        buttons = listOf(
                            Btn(R.string.direct_aa_open, nat = "direct_aa_settings", notPhone = R.string.not_available_in_car),
                            Btn(R.string.direct_aa_notifications, nat = "phone_notification_access", notPhone = R.string.not_available_in_car),
                            Btn(R.string.direct_aa_disable, act = "direct_aa_disable", outline = true, confirmTap = true),
                            Btn(R.string.direct_aa_enable, act = "direct_aa_enable", outline = true),
                        ),
                    ),
                ),
                showIf = listOf(on("direct_mode")),
            ))
        }
    )

    // Le liste di TV, Radio e Podcast: si vedono e si tolgono dovunque, si aggiungono dal telefono (indirizzi e password non
    // passano dalla pagina: le finestre per scriverli sono quelle dell'app)
    private fun media() = Section(
        "media", R.string.settings_category_media,
        listOf(
            Card(
                listOf(
                    Heading(R.string.iptv_title, R.string.iptv_desc),
                    Items("iptv_tv", "iptv_remove", scope = "tv"),
                    Buttons(
                        phoneNote = R.string.iptv_add_on_phone,
                        buttons = listOf(
                            Btn(R.string.iptv_add_m3u, nat = "iptv_m3u:tv", outline = true),
                            Btn(R.string.iptv_add_m3u_file, nat = "iptv_file:tv", outline = true),
                            Btn(R.string.iptv_add_xtream, nat = "iptv_xtream:tv", outline = true),
                        )
                    ),
                ),
                id = "tv"
            ),
            Card(
                listOf(
                    Heading(R.string.radio_lists_title, R.string.radio_lists_desc),
                    Items("iptv_radio", "iptv_remove", scope = "radio"),
                    Buttons(
                        phoneNote = R.string.iptv_add_on_phone,
                        buttons = listOf(
                            Btn(R.string.iptv_add_m3u, nat = "iptv_m3u:radio", outline = true),
                            Btn(R.string.iptv_add_m3u_file, nat = "iptv_file:radio", outline = true),
                            Btn(R.string.radio_add_country, nat = "iptv_country:radio", outline = true),
                        )
                    ),
                ),
                id = "radio"
            ),
            Card(
                listOf(
                    Heading(R.string.podcast_lists_title, R.string.podcast_lists_desc),
                    Items("iptv_podcast", "iptv_remove", scope = "podcast"),
                    Buttons(
                        phoneNote = R.string.iptv_add_on_phone,
                        buttons = listOf(
                            Btn(R.string.podcast_add_rss, nat = "iptv_rss:podcast", outline = true),
                            Btn(R.string.podcast_add_opml, nat = "iptv_opml:podcast", outline = true),
                            Btn(R.string.radio_add_country, nat = "iptv_country:podcast", outline = true),
                        )
                    ),
                ),
                id = "podcast"
            ),
        )
    )

    /** Il nome del motore di ricerca come lo scrive chi lo fa (sono nomi propri: uguali in ogni lingua). */
    private fun searchEngineName(engine: SearchEngine): String = when (engine) {
        SearchEngine.GOOGLE -> "Google"
        SearchEngine.DUCKDUCKGO -> "DuckDuckGo"
        SearchEngine.BING -> "Bing"
        SearchEngine.YAHOO -> "Yahoo"
    }

    private fun web() = Section(
        "web", R.string.settings_category_web,
        listOf(
            Card(listOf(Switch("dark_pages", R.string.dark_pages_label, R.string.dark_pages_desc))),
            Card(
                listOf(
                    // Lo zoom di base delle pagine: ogni sito può avere il suo (preferito > modifica), e desktop o mobile si sceglie
                    // per sito dall'icona; l'impostazione generale «modalità desktop» è stata tolta nella 2.8
                    Stepper("display_scale", 25, 150, 5, format = R.string.mobile_zoom_label),
                    Stepper("desktop_scale", 25, 150, 5, format = R.string.desktop_zoom_label),
                )
            ),
            Card(
                listOf(
                    Switch("adblock", R.string.adblock_label, R.string.adblock_desc),
                    // La lista dei siti pubblicitari: quale usare (anche una a piacere), quanti siti, quando è stata scaricata
                    Choice(
                        "adblock_list", R.string.adblock_lists_choice, optionsData = "adblock_list_options",
                        ask = Ask("custom", "adblock_custom_set", "adblock_custom", R.string.adblock_lists_custom_phone),
                        showIf = listOf(on("adblock"))
                    ),
                    Buttons(
                        label = R.string.adblock_lists_custom, descKey = "adblock_custom_url", hideWithoutPhone = true,
                        buttons = listOf(Btn(R.string.adblock_lists_custom_change, nat = "adblock_custom")),
                        showIf = listOf(on("adblock"), eq("adblock_list", "custom"))
                    ),
                    Buttons(
                        label = R.string.adblock_lists_label, descKey = "adblock_list_info",
                        buttons = listOf(Btn(R.string.adblock_lists_update, act = "adblock_update")),
                        showIf = listOf(on("adblock"))
                    ),
                    Switch("adblock_youtube", R.string.adblock_youtube_label, R.string.adblock_youtube_desc),
                    Switch(
                        "adblock_youtube_prune", R.string.adblock_youtube_prune_label, R.string.adblock_youtube_prune_desc,
                        showIf = listOf(on("adblock_youtube"))
                    ),
                )
            ),
            Card(
                listOf(
                    Switch("force_max_youtube_quality", R.string.force_max_youtube_quality_label, R.string.force_max_youtube_quality_desc),
                    Choice(
                        "youtube_quality", R.string.youtube_quality_selected_label, optionsData = "youtube_quality_options",
                        showIf = listOf(on("force_max_youtube_quality"))
                    ),
                )
            ),
            Card(
                listOf(
                    Switch("sponsorblock", R.string.sponsorblock_label, R.string.sponsorblock_desc),
                    Choice(
                        "sponsorblock_level", R.string.sponsorblock_level_label, optionsData = "sponsorblock_options",
                        showIf = listOf(on("sponsorblock"))
                    ),
                )
            ),
            Card(listOf(Switch("multi_window", R.string.multi_window_label, R.string.multi_window_desc))),
            // Microfono, posizione e file del telefono: ogni sito chiede e la scelta resta per quel sito
            Card(
                listOf(
                    Switch("auto_site_permissions", R.string.site_permissions_auto_label, R.string.site_permissions_auto_desc),
                    Items(
                        "site_permissions", "site_permission_remove",
                        empty = R.string.site_permissions_empty, listLabel = R.string.site_permissions_list_label
                    ),
                )
            ),
            Card(
                listOf(
                    Checks(
                        "clear_options", "clear_data",
                        label = R.string.clear_data_label, desc = R.string.clear_data_desc,
                        button = R.string.confirm_button, refresh = R.string.refresh_cache
                    )
                )
            ),
        )
    )

    // Sciolte, in fondo: la prova degli aggiornamenti (solo build di prova), le novità, il README
    private fun more(debug: Boolean) = Section(
        "more", R.string.settings_title,
        buildList {
            if (debug) {
                add(Card(listOf(Switch("debug_update_test", R.string.debug_update_test_label, R.string.debug_update_test_desc))))
            }
            add(
                Card(
                    listOf(
                        Buttons(
                            label = R.string.whats_new_label, desc = R.string.whats_new_desc,
                            buttons = listOf(Btn(R.string.whats_new_label, act = "whats_new"))
                        )
                    ),
                    showIf = listOf(on("has_whats_new"))
                )
            )
            add(
                Card(
                    listOf(
                        Buttons(
                            label = R.string.open_readme, desc = R.string.open_readme_desc,
                            buttons = listOf(Btn(R.string.open_readme, link = "readme"))
                        )
                    )
                )
            )
        },
        plain = true
    )

    // ------------------------------------------------------------------
    // Per i test e per SettingsApi: che chiavi ci sono
    // ------------------------------------------------------------------

    /** Le righe di una scheda, anche quelle dentro un gruppo. */
    fun flatten(rows: List<Row>): List<Row> = rows.flatMap { row -> if (row is Group) listOf(row) + flatten(row.rows) else listOf(row) }

    fun allRows(debug: Boolean = true): List<Row> = sections(debug).flatMap { it.cards }.flatMap { flatten(it.rows) }

    /** Le chiavi che una riga permette di cambiare: ognuna dev'essere scrivibile (SettingsApi.settingKeys). */
    fun interactiveKeys(debug: Boolean = true): Set<String> = allRows(debug).mapNotNull { row ->
        when (row) {
            is Switch -> row.key
            is Choice -> row.key
            is Stepper -> row.key
            is Actions -> row.key
            else -> null
        }
    }.toSet()

    /** Gli elenchi che la pagina chiede all'app (`data[…]`): voci delle scelte, elenchi, caselle, tasti. */
    fun dataKeys(debug: Boolean = true): Set<String> = allRows(debug).mapNotNull { row ->
        when (row) {
            is Choice -> row.optionsData
            is Items -> row.data
            is Checks -> row.data
            is Actions -> row.key
            else -> null
        }
    }.toSet()

    /** Tutte le chiavi dei valori che la pagina legge: condizioni, testi dei valori, massimi e riassunti. */
    fun referencedKeys(debug: Boolean = true): Set<String> {
        val keys = mutableSetOf<String>()
        fun conds(list: List<Cond>) = list.forEach { keys += it.key }
        sections(debug).forEach { section ->
            section.cards.forEach { card ->
                conds(card.showIf)
                flatten(card.rows).forEach { row ->
                    conds(row.showIf)
                    when (row) {
                        is Switch -> {
                            keys += row.key
                            row.blockedIf?.let { keys += it.key }
                        }
                        is Choice -> {
                            keys += row.key
                            row.ask?.let { keys += it.unlessKey }
                        }
                        is Stepper -> {
                            keys += row.key
                            row.maxKey?.let { keys += it }
                        }
                        is Buttons -> row.descKey?.let { keys += it }
                        is Group -> keys += row.summaryKey
                        is Actions -> keys += row.key
                        else -> Unit
                    }
                }
            }
        }
        return keys
    }

    /** Gli id delle stringhe di tutta la pagina, per controllare che esistano in tutte le lingue. */
    fun stringIds(debug: Boolean = true): Set<Int> {
        val ids = mutableSetOf<Int>()
        fun add(id: Int) {
            if (id != 0) ids += id
        }
        sections(debug).forEach { section ->
            add(section.title)
            section.cards.flatMap { flatten(it.rows) }.forEach { row ->
                when (row) {
                    is Switch -> {
                        add(row.label); add(row.desc); add(row.descOn); add(row.descOff); add(row.blockedDesc)
                        row.confirm?.let { add(it.title); add(it.message); add(it.ok); add(it.cancel) }
                    }
                    is Choice -> {
                        add(row.label); add(row.desc)
                        row.options.forEach { add(it.label) }
                        row.ask?.let { add(it.notPhone) }
                    }
                    is Stepper -> { add(row.label); add(row.desc); add(row.format) }
                    is Buttons -> {
                        add(row.label); add(row.desc); add(row.phoneNote)
                        row.buttons.forEach { add(it.text); add(it.notPhone) }
                    }
                    is Heading -> { add(row.label); add(row.desc) }
                    is Group -> { add(row.label); add(row.desc); add(row.summary) }
                    is Items -> { add(row.empty); add(row.listLabel) }
                    is Checks -> { add(row.label); add(row.desc); add(row.button); add(row.refresh) }
                    is Actions -> Unit
                }
            }
        }
        return ids
    }
}
