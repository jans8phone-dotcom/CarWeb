package com.fcaronte.aabrowser.web

import org.json.JSONObject

/** Writing into page fields (typed text, Bluetooth keyboard keys, focus capture) for the Main and the Wide. */
object InputScripts {

    fun getInjectTextScript(text: String): String {
        // Il testo come stringa JSON: proteggendo solo l'apostrofo, virgolette, barre rovesciate e a capo
        // rompevano lo script, e un testo preparato apposta poteva eseguire codice nella pagina.
        // Si scrive dove sta il cursore come la tastiera del browser: negli editor fatti in JavaScript (Lexical di
        // WhatsApp Web, Quill di Gemini) innerText cambiato da fuori veniva annullato o finiva all'inizio, con le
        // lettere della tastiera dell'auto al contrario.
        // Il campo può aver perso il focus intanto (WhatsApp Web nella Main non riceveva niente): come nella Wide si
        // usa l'ultimo campo toccato, gli si rende il focus e, se il cursore non è più lì dentro, lo si mette in
        // fondo; selectionchange subito, altrimenti gli editor (Lexical) usano ancora la selezione di prima.
        // Restituisce come ha scritto (exec, paste, refocused:..., no-target, ...), per i log
        return """
        (function(text) {
            $EDITABLE_FIELD_JS
            $INSERT_TEXT_JS
            const el = [document.activeElement, window.__aabTypingTarget, window.__savedInputElement].find(isEditable);
            if (!el) return 'no-target';
            const now = Date.now();
            if (el.lastInjectTime && (now - el.lastInjectTime < 100) && el.lastInjectText === text) return 'duplicate';
            el.lastInjectTime = now;
            el.lastInjectText = text;

            // Prima del focus: dando il focus a un editor senza cursore il browser lo mette all'inizio
            const sel = window.getSelection();
            const caretInside = !el.isContentEditable || (sel.rangeCount > 0 && el.contains(sel.anchorNode));
            const refocused = document.activeElement !== el;
            if (refocused) el.focus({ preventScroll: true });
            if (!caretInside) {
                const range = document.createRange();
                range.selectNodeContents(el);
                range.collapse(false);
                sel.removeAllRanges();
                sel.addRange(range);
            }
            if (refocused || !caretInside) document.dispatchEvent(new Event('selectionchange'));
            const prefix = refocused || !caretInside ? 'refocused:' : '';
            const method = insertText(el, text);
            if (method) return prefix + method;

            if (el.isContentEditable) {
                el.textContent = (el.textContent || '') + text;
                el.dispatchEvent(new Event('input', { bubbles: true }));
                return prefix + 'textContent';
            }
            const val = el.value || '';
            const start = typeof el.selectionStart === 'number' ? el.selectionStart : val.length;
            const end = typeof el.selectionEnd === 'number' ? el.selectionEnd : val.length;
            const proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
            Object.getOwnPropertyDescriptor(proto, 'value').set.call(el, val.substring(0, start) + text + val.substring(end));
            try { el.selectionStart = el.selectionEnd = start + text.length; } catch (e) {}
            el.dispatchEvent(new Event('input', { bubbles: true }));
            el.dispatchEvent(new Event('change', { bubbles: true }));
            return prefix + 'value';
        })(${JSONObject.quote(text)});
        """.trimIndent()
    }

    fun getAutoSaveActiveElementScript(): String {
        return """
    (function() {
        document.addEventListener('focusin', function(e) {
            var path = typeof e.composedPath === 'function' ? e.composedPath() : [];
            var el = path.length ? path[0] : e.target;   // auch Felder in Web-Komponenten (Shadow DOM)
            if (el && (el.tagName === 'INPUT' || el.tagName === 'TEXTAREA' || el.isContentEditable)) {
                window.__savedInputElement = el;
                window.__savedSelectionStart = el.selectionStart || 0;
                window.__savedSelectionEnd = el.selectionEnd || 0;
            }
        });
    })();
    """.trimIndent()
    }

    /**
     * Un tasto di una tastiera Bluetooth nella pagina della Wide. Alla WebView di una Presentation i tasti veri non arrivano (il
     * mouse sì, come tocchi): si scrive con JavaScript, la strada che già funziona per la tastiera di Android Auto, ma senza il
     * filtro dei doppioni di [getInjectTextScript] (una doppia di una dattilografa veloce non è un doppione). [action]: "text"
     * (con [text]), "backspace", "delete", "enter", "left", "right", "up", "down", "home", "end", "pageup", "pagedown", "tab",
     * "shifttab", "selectall", "copy", "cut", "undo", "redo". Nel campo con il focus scrive o sposta il cursore; senza un campo
     * le frecce, Pag, Home, Fine e Spazio scorrono la pagina e Tab passa al controllo dopo. Restituisce cosa ha fatto (log).
     */
    fun getBtKeyScript(action: String, text: String = ""): String {
        return """
        (function(action, text) {
            $EDITABLE_FIELD_JS
            $INSERT_TEXT_JS
            const el = [document.activeElement, window.__aabTypingTarget, window.__savedInputElement].find(isEditable);
            const field = !!el && (el.tagName === 'INPUT' || el.tagName === 'TEXTAREA') && typeof el.selectionStart === 'number';
            const root = document.scrollingElement || document.documentElement;
            const scroll = (dx, dy) => { root.scrollBy(dx, dy); return 'scroll'; };
            const setValue = (value, caret) => {
                const proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
                Object.getOwnPropertyDescriptor(proto, 'value').set.call(el, value);
                try { el.selectionStart = el.selectionEnd = caret; } catch (e) {}
                el.dispatchEvent(new Event('input', { bubbles: true }));
                return 'value';
            };
            if (el && document.activeElement !== el) el.focus({ preventScroll: true });

            if (action === 'text') {
                if (!el) return text === ' ' ? scroll(0, Math.round(innerHeight * 0.85)) : 'no-target';
                const method = insertText(el, text);
                if (method) return method;
                if (field) {
                    const val = el.value || '';
                    return setValue(val.substring(0, el.selectionStart) + text + val.substring(el.selectionEnd), el.selectionStart + text.length);
                }
                el.textContent = (el.textContent || '') + text;
                el.dispatchEvent(new Event('input', { bubbles: true }));
                return 'textContent';
            }
            if (action === 'backspace' || action === 'delete') {
                if (!el) return 'no-target';
                if (document.execCommand(action === 'backspace' ? 'delete' : 'forwardDelete')) return 'exec';
                if (!field) return 'none';
                let from = el.selectionStart, to = el.selectionEnd;
                if (from === to) { if (action === 'backspace') from = Math.max(0, from - 1); else to = Math.min(el.value.length, to + 1); }
                return setValue(el.value.slice(0, from) + el.value.slice(to), from);
            }
            if (action === 'enter') {
                const target = el || document.activeElement || document.body;
                const init = { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true, cancelable: true };
                const go = target.dispatchEvent(new KeyboardEvent('keydown', init));
                target.dispatchEvent(new KeyboardEvent('keypress', init));
                if (go) {
                    if (el && el.tagName === 'TEXTAREA') insertText(el, '\n');
                    else if (el && el.isContentEditable) document.execCommand('insertParagraph');
                    else if (el && el.form) { if (el.form.requestSubmit) el.form.requestSubmit(); else el.form.submit(); }
                    else if (/^(A|BUTTON|SUMMARY)${'$'}/.test(target.tagName)) target.click();
                }
                target.dispatchEvent(new KeyboardEvent('keyup', init));
                return go ? 'enter' : 'enter-handled';
            }
            if (['left', 'right', 'up', 'down', 'home', 'end'].includes(action)) {
                if (field) {
                    const length = el.value.length, collapsed = el.selectionStart === el.selectionEnd;
                    let at;
                    if (action === 'left') at = collapsed ? Math.max(0, el.selectionStart - 1) : el.selectionStart;
                    else if (action === 'right') at = collapsed ? Math.min(length, el.selectionEnd + 1) : el.selectionEnd;
                    else at = (action === 'home' || action === 'up') ? 0 : length;
                    el.setSelectionRange(at, at);
                    return 'caret';
                }
                if (el) {
                    const unit = (action === 'home' || action === 'end') ? 'lineboundary' : (action === 'up' || action === 'down') ? 'line' : 'character';
                    getSelection().modify('move', (action === 'left' || action === 'home' || action === 'up') ? 'backward' : 'forward', unit);
                    document.dispatchEvent(new Event('selectionchange'));
                    return 'caret';
                }
                if (action === 'home') return scroll(0, -root.scrollTop);
                if (action === 'end') return scroll(0, root.scrollHeight);
                return scroll(action === 'left' ? -56 : action === 'right' ? 56 : 0, action === 'up' ? -56 : action === 'down' ? 56 : 0);
            }
            if (action === 'pageup' || action === 'pagedown') return scroll(0, Math.round(innerHeight * 0.85) * (action === 'pageup' ? -1 : 1));
            if (action === 'tab' || action === 'shifttab') {
                const list = Array.from(document.querySelectorAll('a[href],button,input,select,textarea,summary,[tabindex]'))
                    .filter(e => !e.disabled && e.tabIndex >= 0 && e.type !== 'hidden' && (e.offsetWidth || e.offsetHeight || e.getClientRects().length));
                if (!list.length) return 'none';
                const at = list.indexOf(document.activeElement);
                const next = list[action === 'tab' ? (at + 1) % list.length : (at <= 0 ? list.length - 1 : at - 1)];
                next.focus();
                next.scrollIntoView({ block: 'nearest' });
                return 'focus';
            }
            const commands = { selectall: 'selectAll', copy: 'copy', cut: 'cut', undo: 'undo', redo: 'redo' };
            if (commands[action]) return document.execCommand(commands[action]) ? 'exec' : 'none';
            return 'unknown';
        })(${JSONObject.quote(action)}, ${JSONObject.quote(text)});
        """.trimIndent()
    }

    /**
     * Wide: Android Auto concede la tastiera alle app con template solo a schermo intero e intanto la pagina
     * perde il focus. Questo script memorizza il campo di testo PRIMA di aprire la tastiera e ne restituisce
     * testo e suggerimento (per precompilarla); null se non c'è un campo scrivibile.
     */
    fun getCaptureInputTargetScript(): String {
        return """
        (function() {
            $EDITABLE_FIELD_JS
            const el = isEditable(document.activeElement) ? document.activeElement : window.__savedInputElement;
            if (!isEditable(el)) {
                window.__aabTypingTarget = null;
                return null;
            }
            window.__aabTypingTarget = el;
            const isPassword = el.type === 'password';
            const text = isPassword ? '' : (el.isContentEditable ? el.innerText : el.value) || '';
            return {
                // Su una riga, come il campo della tastiera di Android Auto: un editor vuoto (WhatsApp Web, Gemini) dà
                // "\n" e quello che si scriveva finiva sulla seconda riga, che non si vede
                value: text.replace(/^\s*[\r\n]+|[\r\n]+\s*$/g, '').replace(/\s*[\r\n]+\s*/g, ' '),
                hint: el.getAttribute('placeholder') || el.getAttribute('aria-label') || '',
                password: isPassword
            };
        })();
        """.trimIndent()
    }

    /**
     * Scrive [text] nel campo memorizzato da [getCaptureInputTargetScript] come un input vero e, visto che
     * il tasto della tastiera di Android Auto è "Cerca", invia il modulo solo se è un campo di ricerca.
     * [append] (dettatura): il testo va in fondo a quello che c'è, con uno spazio; altrimenti lo sostituisce.
     */
    fun getSetInputTextScript(text: String, append: Boolean = false): String {
        return """
        (function(text, append) {
            $EDITABLE_FIELD_JS
            $INSERT_TEXT_JS
            const el = [window.__aabTypingTarget, document.activeElement, window.__savedInputElement].find(isEditable);
            if (!el) return 'no-target';

            function fireInput(value) {
                el.dispatchEvent(new InputEvent('input', { bubbles: true, inputType: 'insertText', data: value }));
                el.dispatchEvent(new Event('change', { bubbles: true }));
            }

            el.focus();
            let value = text;
            let method = 'value';
            if (el.isContentEditable) {
                // Gli editor fatti in JavaScript (Lexical di WhatsApp Web, ...) annullano un textContent cambiato
                // da fuori e ignorano un InputEvent finto: si seleziona e si scrive come la tastiera del browser.
                // selectionchange subito, altrimenti l'editor usa ancora la selezione di prima (provato su Lexical)
                const current = (el.innerText || '').replace(/\s+$/, '');
                const range = document.createRange();
                range.selectNodeContents(el);
                if (append) range.collapse(false);
                const sel = window.getSelection();
                sel.removeAllRanges();
                sel.addRange(range);
                document.dispatchEvent(new Event('selectionchange'));
                const insert = append && current && text ? ' ' + text : text;
                value = append ? current + insert : text;
                const written = insert ? insertText(el, insert) : (document.execCommand('delete') ? 'exec' : null);
                method = written || 'textContent';
                if (!written) {
                    el.textContent = value;
                    fireInput(value);
                }
            } else {
                const current = (el.value || '').replace(/\s+$/, '');
                if (append && current && text) value = current + ' ' + text;
                // Setter nativo: i siti React ignorano un semplice el.value = ...
                const proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
                Object.getOwnPropertyDescriptor(proto, 'value').set.call(el, value);
                try { el.setSelectionRange(value.length, value.length); } catch (e) {}
                fireInput(value);
            }

            const name = (el.getAttribute('name') || '').toLowerCase();
            const isSearch = el.type === 'search' ||
                ['searchbox', 'combobox'].includes(el.getAttribute('role')) ||
                el.getAttribute('enterkeyhint') === 'search' ||
                !!el.closest('[role="search"]') ||
                ['q', 'query', 'search', 'search_query', 's'].includes(name);
            if (!isSearch || !text) return 'typed:' + method;

            if (el.form) {
                if (typeof el.form.requestSubmit === 'function') el.form.requestSubmit(); else el.form.submit();
            } else {
                const keyInit = { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true, cancelable: true };
                el.dispatchEvent(new KeyboardEvent('keydown', keyInit));
                el.dispatchEvent(new KeyboardEvent('keyup', keyInit));
            }
            return 'submitted';
        })(${JSONObject.quote(text)}, $append);
        """.trimIndent()
    }

    // Scrive nel campo dove sta il cursore come la tastiera del browser. Se execCommand non va, negli editor fatti in
    // JavaScript (Lexical, Quill, ...) un incolla che l'editor gestisce da solo; null = nessuno dei due
    private const val INSERT_TEXT_JS = """
        function insertText(el, text) {
            if (document.execCommand('insertText', false, text)) return 'exec';
            if (!el.isContentEditable) return null;
            try {
                const data = new DataTransfer();
                data.setData('text/plain', text);
                const event = new ClipboardEvent('paste', { clipboardData: data, bubbles: true, cancelable: true });
                if (!el.dispatchEvent(event)) return 'paste';
            } catch (e) {}
            return null;
        }
    """

    private const val EDITABLE_FIELD_JS = """
        function isEditable(el) {
            if (!el || !(el instanceof Element) || !el.isConnected) return false;
            if (el.isContentEditable) return true;
            if (el.disabled || el.readOnly) return false;
            if (el.tagName === 'TEXTAREA') return true;
            if (el.tagName !== 'INPUT') return false;
            return ['text', 'search', 'email', 'url', 'tel', 'password', 'number'].includes((el.type || 'text').toLowerCase());
        }
    """
}
