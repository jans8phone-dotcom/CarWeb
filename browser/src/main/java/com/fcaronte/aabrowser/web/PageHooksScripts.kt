package com.fcaronte.aabrowser.web


/** The pieces of the lifecycle / metadata script injected at the start of every page (DRM level, visibility, media listeners...): put together by BrowserJavascript.getLifecycleAndMetadataScript. */
object PageHooksScripts {

    /**
     * DRM L3 Enforcer script.
     * Patches navigator.requestMediaKeySystemAccess to enforce SW_SECURE_DECODE (DRM L3)
     * for Widevine compatibility on streaming platforms.
     * Il livello hardware (L1, HW_SECURE_ALL) la WebView lo rifiuta (NotSupportedError, provato su DAZN il 25/10/2026).
     * Righe "AABrowser DRM:" nella console: livelli chiesti dalla pagina, mandati, risultato e quelli usati davvero.
     * Credits/Inspired by: https://github.com/kododake/AABrowser/
     */
    internal const val DRM_L3_ENFORCER_JS = """
        (function() {
            let host = '';
            try {
                host = (window.location.hostname || '').toLowerCase();
                if (host && (
                    host === 'youtube.com' || host.endsWith('.youtube.com') ||
                    host === 'googlevideo.com' || host.endsWith('.googlevideo.com') ||
                    host === 'youtube-nocookie.com' || host.endsWith('.youtube-nocookie.com')
                )) {
                    return;
                }
            } catch (_) {}

            if (typeof navigator === 'undefined' || !navigator.requestMediaKeySystemAccess) {
                return;
            }

            const patchKey = typeof Symbol !== 'undefined' && Symbol.for ? Symbol.for('__aab_drm_l3_enforced__') : '__aab_drm_l3_enforced__';
            if (navigator[patchKey]) return;

            function rewriteCapabilities(caps) {
                return Array.from(caps).map(function(cap) {
                    const newCap = Object.assign({}, cap);
                    const robustness = typeof newCap.robustness === 'string' ? newCap.robustness : '';
                    if (robustness.startsWith('HW_SECURE')) {
                        newCap.robustness = 'SW_SECURE_DECODE';
                    }
                    return newCap;
                });
            }

            // "v:HW_SECURE_ALL a:-" per ogni configurazione ("-" = nessun livello)
            function describe(configs) {
                try {
                    return Array.from(configs).map(function(config) {
                        const video = Array.from(config.videoCapabilities || []).map(function(c) { return c.robustness || '-'; });
                        const audio = Array.from(config.audioCapabilities || []).map(function(c) { return c.robustness || '-'; });
                        return 'v:' + video.join(',') + ' a:' + audio.join(',');
                    }).join(' | ');
                } catch (_) {
                    return '?';
                }
            }

            const originalRequest = navigator.requestMediaKeySystemAccess;
            const patchedRequest = function requestMediaKeySystemAccess(keySystem, configs) {
                if (keySystem === 'com.widevine.alpha' && configs) {
                    try {
                        const newConfigs = Array.from(configs).map(function(config) {
                            const newConfig = Object.assign({}, config);
                            if (config.videoCapabilities) newConfig.videoCapabilities = rewriteCapabilities(config.videoCapabilities);
                            if (config.audioCapabilities) newConfig.audioCapabilities = rewriteCapabilities(config.audioCapabilities);
                            return newConfig;
                        });
                        console.log('AABrowser DRM: page asked ' + describe(configs) + ', sent ' + describe(newConfigs));
                        return originalRequest.call(navigator, keySystem, newConfigs).then(function(access) {
                            try {
                                console.log('AABrowser DRM: granted ' + describe([access.getConfiguration()]));
                            } catch (_) {}
                            return access;
                        }, function(error) {
                            console.log('AABrowser DRM: refused (' + (error && error.name) + '), using the page request');
                            return originalRequest.call(navigator, keySystem, configs);
                        });
                    } catch (_) {
                        return originalRequest.call(navigator, keySystem, configs);
                    }
                }
                return originalRequest.call(navigator, keySystem, configs);
            };

            try {
                Object.defineProperty(patchedRequest, 'name', { value: 'requestMediaKeySystemAccess' });
                patchedRequest.toString = function() {
                    return 'function requestMediaKeySystemAccess() { [native code] }';
                };
            } catch (_) {}

            try {
                Object.defineProperty(navigator, patchKey, { value: true, enumerable: false, configurable: false });
                Object.defineProperty(navigator, 'requestMediaKeySystemAccess', {
                    value: patchedRequest,
                    writable: true,
                    configurable: true
                });
            } catch (_) {
                navigator.requestMediaKeySystemAccess = patchedRequest;
            }

            // Configurazione usata davvero dal player (la pagina può chiederne diverse e sceglierne una)
            try {
                const accessProto = window.MediaKeySystemAccess && window.MediaKeySystemAccess.prototype;
                const originalCreate = accessProto && accessProto.createMediaKeys;
                if (originalCreate) {
                    accessProto.createMediaKeys = function createMediaKeys() {
                        try {
                            console.log('AABrowser DRM: media keys created for ' + describe([this.getConfiguration()]));
                        } catch (_) {}
                        return originalCreate.apply(this, arguments);
                    };
                }
            } catch (_) {}
        })();
    """

    internal const val VISIBILITY_MOCK_JS = """
        const mockVisibility = () => {
            try {
                if (document.aabMocked) return;
                const defineProp = (obj, prop, val) => {
                    Object.defineProperty(obj, prop, {
                        get: () => val,
                        set: () => {},
                        configurable: true
                    });
                };
                defineProp(document, 'hidden', false);
                defineProp(document, 'visibilityState', 'visible');
                defineProp(document, 'webkitVisibilityState', 'visible');
                defineProp(document, 'webkitHidden', false);
                document.hasFocus = () => true;
                window.aabUserTappedPause = false;
                window.aabMarkUserPause = () => { window.aabUserTappedPause = true; window.isMediaPlaying = false; };
                window.aabMarkUserPlay = () => { window.aabUserTappedPause = false; window.isMediaPlaying = true; };
                
                // Track user interaction to allow legitimate pause() calls
                window.aabLastInteraction = 0;
                ['mousedown', 'touchstart', 'keydown'].forEach(evt => {
                    document.addEventListener(evt, () => { window.aabLastInteraction = Date.now(); }, true);
                });

                document.aabMocked = true;
            } catch (e) {}
        };
    """

    internal const val VISIBILITY_BLOCK_JS = """
        const blockEvent = (e) => { 
            if (e.type === 'blur' || e.type === 'mouseleave' || e.type.includes('visibility') || e.type === 'pagehide') {
                e.stopImmediatePropagation(); 
            }
        };
        ['visibilitychange', 'webkitvisibilitychange', 'blur', 'mouseleave', 'pagehide'].forEach(evt => {
            document.addEventListener(evt, blockEvent, true);
            window.addEventListener(evt, blockEvent, true);
        });
    """

    internal const val MEDIA_PAUSE_BLOCK_JS = """
    (function() {
        if (window.aabMediaPauseBlockInitialized) return;
        window.aabMediaPauseBlockInitialized = true;

        const origVideoPause = HTMLVideoElement.prototype.pause;
        const origAudioPause = window.HTMLAudioElement
            ? HTMLAudioElement.prototype.pause
            : null;

        function isSpotify() {
            try {
                return window.location.hostname
                    .toLowerCase()
                    .includes('spotify.com');
            } catch (e) {
                return false;
            }
        }

        function handlePause(originalPause) {
            const hostIsSpotify = isSpotify();

            /*
             * Spotify può chiamare pause() durante l'ingresso
             * o l'uscita dal fullscreen.
             *
             * In questa situazione il pause() non deve essere
             * eseguito se la musica risultava già in riproduzione.
             */
            const spotifyFullscreenTransition =
                hostIsSpotify &&
                window.aabSpotifyFullscreenTransition === true;

            if (
                window.isMediaPlaying === true &&
                !window.aabIsAdPlaying &&
                !window.aabUserTappedPause
            ) {

                /*
                 * FIX SPOTIFY:
                 * blocca il vero pause() durante il cambio
                 * di modalità fullscreen.
                 */
                if (spotifyFullscreenTransition) {
                    console.log(
                        "AABrowser: Blocked Spotify pause during fullscreen transition"
                    );
                    return;
                }

                /*
                 * Comportamento originale per gli altri siti:
                 * blocca solamente i pause automatici.
                 */
                const timeSinceInteraction =
                    Date.now() - (window.aabLastInteraction || 0);

                const isUserAction = timeSinceInteraction < 1000;

                if (!isUserAction) {
                    console.log(
                        "AABrowser: Blocked automatic pause()"
                        + (hostIsSpotify ? " on Spotify" : "")
                    );
                    return;
                }
            }

            return originalPause.apply(this, arguments);
        }

        /*
         * HTMLVideoElement
         */
        HTMLVideoElement.prototype.pause = function() {
            return handlePause.call(this, origVideoPause);
        };

        /*
         * HTMLAudioElement
         *
         * Spotify utilizza principalmente audio, quindi è
         * importante intercettare anche questo prototype.
         */
        if (origAudioPause && window.HTMLAudioElement) {
            HTMLAudioElement.prototype.pause = function() {
                return handlePause.call(this, origAudioPause);
            };
        }
    })();
"""

    internal const val METADATA_SYNC_CORE_JS = """
        function checkYouTubeCapabilities() {
            if (!window.AndroidBridge || !window.AndroidBridge.updateMediaCapabilities) return;
            const host = window.location.hostname.toLowerCase();
            // YouTube Music ha sempre una coda di brani: lo gestisce MEDIA_SESSION_TRACKS_JS
            if ((host.includes('youtube.com') && !host.includes('music.youtube.com')) || host.includes('youtubekids.com')) {
                const hasListParam = window.location.search.includes('list=') || window.location.pathname.includes('/playlist');
                const nextBtn = document.querySelector('.ytp-next-button');
                const prevBtn = document.querySelector('.ytp-prev-button');
                const hasNext = nextBtn && !nextBtn.classList.contains('ytp-button-disabled') && nextBtn.style.display !== 'none';
                const hasPrev = prevBtn && !prevBtn.classList.contains('ytp-button-disabled') && prevBtn.style.display !== 'none';
                
                const isPlaylist = hasListParam || (hasNext || hasPrev);
                if (isPlaylist) {
                    AndroidBridge.updateMediaCapabilities(false, true, true);
                } else {
                    AndroidBridge.updateMediaCapabilities(true, false, false);
                }
            }
        }

        function syncPageMetadata() {
            const getFavicon = () => {
                const icon = document.querySelector('link[rel="apple-touch-icon"]') || 
                             document.querySelector('link[rel="icon"][sizes="192x192"]') ||
                             document.querySelector('link[rel="icon"]') ||
                             document.querySelector('link[rel="shortcut icon"]');
                return icon ? icon.href : "";
            };
            if (window.AndroidBridge) {
                AndroidBridge.onMetadataUpdated(document.title, getFavicon(), window.location.href);
            }
            checkYouTubeCapabilities();
        }
        
        // Force redraw on visibility change to fix frozen video image
        document.addEventListener('visibilitychange', () => {
            if (document.visibilityState === 'visible') {
                window.dispatchEvent(new Event('resize'));
                setTimeout(() => { document.body.style.display = 'none'; document.body.offsetHeight; document.body.style.display = ''; }, 50);
            }
        });

        let lastHref = window.location.href;
        let lastTitle = document.title;
        const observer = new MutationObserver(() => {
            if (window.location.href !== lastHref) {
                lastHref = window.location.href;
                syncPageMetadata();
                if (window.location.host.includes('youtube.com') && window.AndroidBridge) {
                    AndroidBridge.onStartAdBlock();
                }
            } else if (document.title !== lastTitle) {
                lastTitle = document.title;
                syncPageMetadata();
            }
        });
        observer.observe(document.querySelector('title') || document.documentElement, { subtree: true, characterData: true, childList: true });
        window.addEventListener('yt-navigate-finish', syncPageMetadata);
        window.addEventListener('ytmusic-navigate-finish', syncPageMetadata);
        setTimeout(syncPageMetadata, 1500);

        let lastMediaTitle = "";
        let lastDuration = 0;
        let lastArtUrl = "";
        function syncMetadata() {
            if (!window.AndroidBridge) return;
            const media = document.querySelector('video, audio');
            const isSpotify = window.location.host.includes('spotify.com');
            if (!media && !isSpotify) {
                if (lastMediaTitle !== "") {
                    lastMediaTitle = "";
                    lastDuration = 0;
                    lastArtUrl = "";
                    AndroidBridge.updateMediaMetadata("", "", "", 0);
                    AndroidBridge.onMediaStatusChanged(false, 0, 1.0);
                }
                return;
            }
            let title = document.title;
            let artist = "CarWeb Audio";
            let artUrl = "";
            let duration = media && isFinite(media.duration) ? media.duration : 0;

            // Brano dichiarato dalla pagina nella Media Session (lettore locale dell'app, molti siti musicali);
            // YouTube, Spotify e Zappr lo affinano subito dopo con le loro regole
            const sessionMeta = navigator.mediaSession && navigator.mediaSession.metadata;
            if (sessionMeta && sessionMeta.title) {
                title = sessionMeta.title;
                if (sessionMeta.artist) artist = sessionMeta.artist;
                if (sessionMeta.artwork && sessionMeta.artwork.length > 0) {
                    artUrl = sessionMeta.artwork[sessionMeta.artwork.length - 1].src || "";
                }
            }
    """

    internal const val SPOTIFY_METADATA_JS = """
        const nowPlayingBar = document.querySelector('[data-testid="now-playing-bar"]');
        if (nowPlayingBar) {
            const trackEl = nowPlayingBar.querySelector('[data-testid="track-info-name"] a, [data-testid="context-item-info-title"] a, [data-testid="entity-title"]');
            const artistEl = nowPlayingBar.querySelector('[data-testid="track-info-artists"] a, [data-testid="context-item-info-subtitle"] a, [data-testid="entity-subtitle"]');
            const artEl = nowPlayingBar.querySelector('img[data-testid="cover-art-image"], img[data-testid="entity-image"], img[src*="scdn.co"]');
            if (trackEl) title = (trackEl.textContent || trackEl.innerText).trim();
            if (artistEl) artist = (artistEl.textContent || artistEl.innerText).trim();
            if (artEl && artEl.src) artUrl = artEl.src;
        }
        if ((!title || title.includes("Top 50")) && navigator.mediaSession && navigator.mediaSession.metadata) {
            const meta = navigator.mediaSession.metadata;
            if (meta.title && !meta.title.includes("Spotify")) title = meta.title;
            if (meta.artist) artist = meta.artist;
            if (meta.artwork && meta.artwork.length > 0) artUrl = meta.artwork[meta.artwork.length - 1].src;
        }
        if (artUrl && artUrl.includes("00004851")) artUrl = artUrl.replace("00004851", "0000b273");
    """

    internal const val METADATA_SYNC_FINISH_JS = """
            let lowerTitle = (title || "").toLowerCase().trim();
            if (lowerTitle.endsWith(" - youtube")) {
                title = title.substring(0, title.length - 10).trim();
                lowerTitle = title.toLowerCase();
            }

            const isGeneric = lowerTitle === "lettore web" || 
                              lowerTitle === "musica per tutti" || 
                              lowerTitle === "spotify" || 
                              lowerTitle === "youtube" || 
                              lowerTitle === "youtube music" || 
                              lowerTitle === "home" || 
                              lowerTitle === "search" || 
                              lowerTitle === "cerca" || 
                              lowerTitle === "" ||
                              lowerTitle === "aabrowser audio";

            // Anche la sola copertina conta: spesso arriva dopo il titolo
            if (!isGeneric && title && (title !== lastMediaTitle || Math.abs(duration - lastDuration) > 1 || artUrl !== lastArtUrl)) {
                lastMediaTitle = title;
                lastDuration = duration;
                lastArtUrl = artUrl;
                AndroidBridge.updateMediaMetadata(title, artist, artUrl, duration);
            }
        }
    """

    /*

     * Siti a brani (Spotify, YouTube Music, SoundCloud, CarWeb Media, ...): registrano 'nexttrack'/'previoustrack'
     * nella Media Session. Li memorizziamo per i tasti avanti/indietro di Android Auto (NEXT_SCRIPT /
     * PREVIOUS_SCRIPT li usano per primi) e segnaliamo all'app di mostrare lo skip invece di +/-10 s.
     * Play/pausa non vengono toccati. Sui video di YouTube resta la logica delle playlist.
     *
     * La WebView di Android non ha l'API Media Session (navigator.mediaSession e MediaMetadata non esistono,
     * verificato sulla WebView 153): qui la ricreiamo, così le pagine dichiarano brano, copertina e comandi
     * e syncMetadata li trova. Senza, il player di Android Auto vedeva solo il titolo della pagina.
     */
    internal const val MEDIA_SESSION_TRACKS_JS = """
    (function() {
        if (window.aabTrackHandlersInitialized) return;
        window.aabTrackHandlersInitialized = true;

        const host = window.location.hostname.toLowerCase();
        const isYouTubeVideo = (host.includes('youtube.com') && !host.includes('music.youtube.com')) ||
            host.includes('youtubekids.com');
        if (isYouTubeVideo) return;

        if (!('mediaSession' in navigator)) {
            const absoluteUrl = function(src) {
                try { return new URL(String(src), document.baseURI).href; } catch (e) { return ''; }
            };
            const AabMediaMetadata = function MediaMetadata(init) {
                const data = init || {};
                this.title = data.title ? String(data.title) : '';
                this.artist = data.artist ? String(data.artist) : '';
                this.album = data.album ? String(data.album) : '';
                this.artwork = (Array.isArray(data.artwork) ? data.artwork : [])
                    .map(function(image) {
                        return {
                            src: image && image.src ? absoluteUrl(image.src) : '',
                            sizes: (image && image.sizes) || '',
                            type: (image && image.type) || ''
                        };
                    })
                    .filter(function(image) { return image.src; });
            };
            // I comandi li chiama solo l'app (avanti/indietro qui sotto): il resto non fa nulla, come prima
            const AabMediaSession = function MediaSession() {};
            AabMediaSession.prototype.setActionHandler = function() {};
            AabMediaSession.prototype.setPositionState = function() {};
            AabMediaSession.prototype.setMicrophoneActive = function() {};
            AabMediaSession.prototype.setCameraActive = function() {};
            const session = new AabMediaSession();
            session.metadata = null;
            session.playbackState = 'none';
            try {
                Object.defineProperty(Navigator.prototype, 'mediaSession', {
                    configurable: true,
                    enumerable: true,
                    get: function() { return session; }
                });
                window.MediaMetadata = AabMediaMetadata;
                window.MediaSession = AabMediaSession;
            } catch (e) {}
        }

        window.aabMediaSessionHandlers = window.aabMediaSessionHandlers || {};
        const handlers = window.aabMediaSessionHandlers;

        // Hanno sempre una coda di brani, anche prima di registrare i comandi (player.local = CarWeb Media, non i Podcast:
        // lì Android Auto mostra i suoi -10/+10 s)
        const isTrackSite = host.includes('spotify.com') || host.includes('music.youtube.com') ||
            (host === 'player.local' && !location.pathname.startsWith('/podcast'));
        let lastReport = null;

        function report() {
            if (!window.AndroidBridge || !window.AndroidBridge.updateMediaCapabilities) return;
            const hasNext = isTrackSite || typeof handlers.nexttrack === 'function';
            const hasPrevious = isTrackSite || typeof handlers.previoustrack === 'function';
            const key = hasNext + ',' + hasPrevious;
            if (key === lastReport) return;
            lastReport = key;
            AndroidBridge.updateMediaCapabilities(!(hasNext || hasPrevious), hasNext, hasPrevious);
        }

        // A ogni avvio della riproduzione (MEDIA_LISTENERS_JS): l'app azzera i tasti a inizio pagina e quella
        // segnalazione può arrivarle dopo quella fatta qui all'avvio dello script
        window.aabReportTrackCapabilities = function() {
            lastReport = null;
            report();
        };

        if (navigator.mediaSession && typeof navigator.mediaSession.setActionHandler === 'function') {
            const originalSetActionHandler = navigator.mediaSession.setActionHandler;
            navigator.mediaSession.setActionHandler = function(action, handler) {
                if (action === 'nexttrack' || action === 'previoustrack') {
                    if (typeof handler === 'function') {
                        handlers[action] = handler;
                    } else {
                        delete handlers[action];
                    }
                    report();
                }
                return originalSetActionHandler.apply(this, arguments);
            };
        }

        if (isTrackSite) report();
    })();
"""

    internal const val MEDIA_LISTENERS_JS = """
    (function() {
        if (window.aabMediaListenersInitialized) return;
        window.aabMediaListenersInitialized = true;

        /*
         * Indica che Spotify sta entrando o uscendo
         * dalla modalità fullscreen.
         */
        window.aabSpotifyFullscreenTransition = false;

        let spotifyFullscreenTimer = null;

        function isSpotifyPage() {
            try {
                return window.location.hostname
                    .toLowerCase()
                    .includes('spotify.com');
            } catch (e) {
                return false;
            }
        }

        /*
         * Attiva la protezione durante la transizione fullscreen.
         */
        function markSpotifyFullscreenTransition() {
            if (!isSpotifyPage()) return;

            window.aabSpotifyFullscreenTransition = true;

            if (spotifyFullscreenTimer) {
                clearTimeout(spotifyFullscreenTimer);
            }

            /*
             * Lasciamo 1.5 secondi a Spotify/WebView per
             * completare il cambio di modalità.
             */
            spotifyFullscreenTimer = setTimeout(() => {
                window.aabSpotifyFullscreenTransition = false;
                spotifyFullscreenTimer = null;
            }, 1500);
        }

        /*
         * Fullscreen API standard
         */
        document.addEventListener(
            'fullscreenchange',
            markSpotifyFullscreenTransition,
            true
        );

        /*
         * WebKit
         */
        document.addEventListener(
            'webkitfullscreenchange',
            markSpotifyFullscreenTransition,
            true
        );

        /*
         * Firefox / vecchie implementazioni
         */
        document.addEventListener(
            'mozfullscreenchange',
            markSpotifyFullscreenTransition,
            true
        );

        document.addEventListener(
            'MSFullscreenChange',
            markSpotifyFullscreenTransition,
            true
        );

        /*
         * Il pointerdown può arrivare prima di fullscreenchange.
         *
         * Intercettiamo quindi anche il click sul pulsante
         * fullscreen di Spotify.
         */
        function looksLikeFullscreenButton(target) {
            if (!target || !isSpotifyPage()) return false;

            try {
                const el = target.closest(
                    'button, [role="button"], [aria-label], [data-testid]'
                );

                if (!el) return false;

                const text = (
                    el.getAttribute('aria-label') ||
                    el.getAttribute('title') ||
                    el.getAttribute('data-testid') ||
                    ''
                ).toLowerCase();

                return (
                    text.includes('fullscreen') ||
                    text.includes('full screen') ||
                    text.includes('schermo intero') ||
                    text.includes('a schermo intero') ||
                    text.includes('enter fullscreen') ||
                    text.includes('exit fullscreen') ||
                    text.includes('full-screen')
                );
            } catch (e) {
                return false;
            }
        }

        function markFullscreenPointer(event) {
            if (looksLikeFullscreenButton(event.target)) {
                markSpotifyFullscreenTransition();
            }
        }

        document.addEventListener(
            'pointerdown',
            markFullscreenPointer,
            true
        );

        document.addEventListener(
            'mousedown',
            markFullscreenPointer,
            true
        );

        document.addEventListener(
            'touchstart',
            markFullscreenPointer,
            true
        );

        document.addEventListener(
            'click',
            markFullscreenPointer,
            true
        );

        /*
         * Un media muto (anteprime, video di sfondo dei siti) non deve
         * prendersi il player di Android Auto: viene segnalato solo
         * quando si sente davvero.
         */
        function isAudible(media) {
            return !media.muted && media.volume > 0;
        }

        function reportMediaStarted(media) {
            media.aabReportedPlaying = true;

            // Tasti skip o +/-10 s di questa pagina, già pronti quando la riproduzione prende il player
            if (typeof window.aabReportTrackCapabilities === 'function') {
                window.aabReportTrackCapabilities();
            }

            if (window.AndroidBridge) {
                AndroidBridge.onMediaStatusChanged(
                    true,
                    media.currentTime,
                    media.playbackRate
                );
            }

            syncMetadata();
            setTimeout(syncMetadata, 300);
            setTimeout(syncMetadata, 800);
            setTimeout(syncMetadata, 1500);
            setTimeout(syncMetadata, 3000);
            setTimeout(syncMetadata, 5000);
        }

        /*
         * Configurazione listener dei media.
         */
        function setupMediaListeners(media) {
            if (!media || media.dataset.mediaListenersAdded) return;

            media.dataset.mediaListenersAdded = 'true';
            media.lastBridgeUpdate = 0;
            media.aabReportedPlaying = false;

            /*
             * PLAY
             */
            media.addEventListener('play', () => {
                window.isMediaPlaying = true;
                window.aabUserTappedPause = false;

                if (!isAudible(media)) {
                    // Lo stesso elemento riusato per un media muto: quello che si sentiva è finito
                    if (media.aabReportedPlaying && window.AndroidBridge) {
                        AndroidBridge.onMediaStatusChanged(
                            false,
                            media.currentTime,
                            media.playbackRate
                        );
                    }
                    media.aabReportedPlaying = false;
                    return;
                }

                reportMediaStarted(media);
            });

            /*
             * VOLUME: un media partito muto e poi riattivato conta come avvio
             */
            media.addEventListener('volumechange', () => {
                if (!media.paused && !media.aabReportedPlaying && isAudible(media)) {
                    reportMediaStarted(media);
                }
            });

            /*
             * PAUSE
             */
            media.addEventListener('pause', () => {

                /*
                 * Fallback nel caso Spotify/WebView generi comunque
                 * un evento pause durante il fullscreen.
                 *
                 * Il vero blocco viene fatto prima da
                 * MEDIA_PAUSE_BLOCK_JS.
                 */
                if (
                    isSpotifyPage() &&
                    window.aabSpotifyFullscreenTransition === true &&
                    window.isMediaPlaying === true &&
                    !window.aabUserTappedPause
                ) {
                    console.log(
                        'AABrowser: Ignored Spotify pause event during fullscreen transition'
                    );

                    window.isMediaPlaying = true;
                    return;
                }

                // Un media mai segnalato (muto) non deve toccare il player
                if (!media.aabReportedPlaying) return;
                media.aabReportedPlaying = false;

                if (window.AndroidBridge) {
                    AndroidBridge.onMediaStatusChanged(
                        false,
                        media.currentTime,
                        media.playbackRate
                    );
                }
            });

            /*
             * TIME UPDATE
             */
            media.addEventListener('timeupdate', () => {
                if (!media.aabReportedPlaying) return;

                const now = Date.now();

                if (now - media.lastBridgeUpdate > 500) {
                    if (window.AndroidBridge) {
                        AndroidBridge.onMediaTimeUpdate(
                            media.currentTime,
                            media.playbackRate,
                            !media.paused
                        );
                    }

                    media.lastBridgeUpdate = now;
                }
            });

            /*
             * DURATA
             */
            media.addEventListener(
                'durationchange',
                syncMetadata
            );

            /*
             * Media già in riproduzione quando arrivano i listener
             * (es. script iniettato a fine caricamento): il suo "play" è già passato.
             */
            if (!media.paused && isAudible(media)) {
                reportMediaStarted(media);
            }
        }

        /*
         * Osserva i nuovi elementi audio/video creati da Spotify.
         */
        const mediaObserver = new MutationObserver(() => {
            document
                .querySelectorAll('video, audio')
                .forEach(media => setupMediaListeners(media));
        });

        mediaObserver.observe(document, {
            childList: true,
            subtree: true
        });

        /*
         * Aggancia anche i media già presenti.
         */
        document
            .querySelectorAll('video, audio')
            .forEach(media => setupMediaListeners(media));

    })();
"""

    internal const val INPUT_LISTENERS_JS = """
        function notifyInputInteraction(event) {
            // In Web-Komponenten (Shadow DOM) zeigt event.target auf die Komponente, nicht auf das Feld darin
            const path = typeof event.composedPath === 'function' ? event.composedPath() : [];
            const target = path.length ? path[0] : event.target;
            const field = target instanceof Element ? target.closest('input, textarea, [contenteditable="true"]') : null;
            if (!field) return;
            if (field.tagName === 'INPUT' && field.type === 'file') {
                // I campi file aprono il selettore di sistema, non la tastiera. La WebView presenta webkitdirectory
                // come scelta multipla di file: l'app va avvisata prima, per aprire il selettore cartella
                if (event.type === 'click' && (field.webkitdirectory || field.hasAttribute('directory')) &&
                        window.AndroidBridge && typeof AndroidBridge.onFolderInputClicked === 'function') {
                    AndroidBridge.onFolderInputClicked();
                }
                return;
            }
            // Cursori (es. barre di avanzamento), caselle e pulsanti non hanno testo da scrivere
            if (field.tagName === 'INPUT' &&
                    !['text', 'search', 'email', 'url', 'tel', 'password', 'number'].includes((field.type || 'text').toLowerCase())) {
                return;
            }
            // Felder mit data-aab-keyboard (z. B. die Suchkarte mit eigenem Mikro-Knopf): sofort die Tastatur, ohne Auswahl
            if (window.AndroidBridge && field.hasAttribute && field.hasAttribute('data-aab-keyboard') &&
                    typeof AndroidBridge.onStartKeyboard === 'function') { AndroidBridge.onStartKeyboard(); return; }
            if (window.AndroidBridge) AndroidBridge.onStartInput();
        }
        document.addEventListener('focusin', notifyInputInteraction, true);
        document.addEventListener('click', notifyInputInteraction, true);
    """

    internal const val SELECT_POLYFILL_JS = """
        (function() {
            function handleDropdownTrigger(e) {
                var select = e.target.closest('select');
                if (!select) return;
                
                if (window.__aabDropdownLock) {
                    e.preventDefault();
                    e.stopPropagation();
                    e.stopImmediatePropagation();
                    return;
                }
                
                e.preventDefault();
                e.stopPropagation();
                e.stopImmediatePropagation();
                
                window.__aabDropdownLock = true;
                setTimeout(function() {
                    window.__aabDropdownLock = false;
                }, 300);

                var existing = document.getElementById('aab-custom-dropdown');
                if (existing) existing.remove();
                
                var options = select.options;
                if (!options || options.length === 0) return;
                
                var dropdown = document.createElement('div');
                dropdown.id = 'aab-custom-dropdown';
                dropdown.style = 'position:fixed;z-index:2147483647;left:10%;top:10%;width:80%;max-height:80%;overflow-y:auto;background:#111111;color:#ffffff;border:3px solid #3b82f6;border-radius:16px;box-shadow:0 15px 40px rgba(0,0,0,0.95);padding:15px;font-family:sans-serif;';
                
                var header = document.createElement('div');
                header.style = 'padding:15px 20px;font-weight:bold;font-size:20px;border-bottom:2px solid #333333;display:flex;justify-content:space-between;align-items:center;color:#3b82f6;';
                header.innerText = select.getAttribute('aria-label') || select.title || '';
                
                var closeBtn = document.createElement('button');
                closeBtn.innerText = '✕';
                closeBtn.style = 'background:transparent;color:#ff5252;border:none;font-size:24px;cursor:pointer;padding:5px 10px;';
                closeBtn.onclick = () => dropdown.remove();
                header.appendChild(closeBtn);
                dropdown.appendChild(header);
                
                var container = document.createElement('div');
                container.style = 'display:flex;flex-direction:column;padding:10px 0;';
                
                for (var i = 0; i < options.length; i++) {
                    (function(index) {
                        var opt = options[index];
                        if (opt.disabled) return;
                        var item = document.createElement('div');
                        item.style = 'padding:20px 15px;border-bottom:1px solid #222222;cursor:pointer;font-size:20px;color:#ffffff;border-radius:8px;margin:4px 0;';
                        if (opt.selected || select.selectedIndex === index) {
                            item.style.backgroundColor = '#3b82f6';
                            item.style.fontWeight = 'bold';
                        }
                        
                        var itemClickLocked = true;
                        setTimeout(function() {
                            itemClickLocked = false;
                        }, 300);
                        
                        item.onclick = function() {
                            if (itemClickLocked) return;
                            select.selectedIndex = index;
                            select.dispatchEvent(new Event('input', { bubbles: true }));
                            select.dispatchEvent(new Event('change', { bubbles: true }));
                            dropdown.remove();
                        };
                        
                        item.innerText = opt.text;
                        container.appendChild(item);
                    })(i);
                }
                dropdown.appendChild(container);
                document.body.appendChild(dropdown);
            }

            document.addEventListener('mousedown', handleDropdownTrigger, true);
            document.addEventListener('touchstart', handleDropdownTrigger, true);
            document.addEventListener('click', handleDropdownTrigger, true);
            document.addEventListener('focus', handleDropdownTrigger, true);
        })();
    """
}
