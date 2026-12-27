package app.androidrik.rikkahub.ui.components.cards

import kotlinx.serialization.json.Json

data class CardThemeColors(
    val dark: Boolean,
    val colors: Map<String, String>,
    val rikkaBackground: String = colors["--md-surface-container-low"] ?: "#FFFFFF",
    val rikkaForeground: String = colors["--md-on-surface"] ?: "#1F2328",
    val rikkaAccent: String = colors["--md-primary"] ?: "#1976D2",
    val fontFamily: String = "system-ui,-apple-system,Roboto,sans-serif",
    val fontSizePx: Float = 15f,
) {
    val schemeName: String get() = if (dark) "dark" else "light"

    fun allCssVariables(): Map<String, String> = buildMap {
        putAll(colors)
        put("--rikka-background", rikkaBackground)
        put("--rikka-foreground", rikkaForeground)
        put("--rikka-accent", rikkaAccent)
        put("--rikka-font-family", fontFamily)
        put("--rikka-font-size", "${fontSizePx}px")
    }
}

/**
 * Builds isolated HTML documents for interactive chat cards under `https://cards.rikkahub.invalid/`.
 */
object CardDocumentBuilder {
    const val ORIGIN = CARD_ORIGIN
    private val xmlDeclaration = Regex("""^[\s\uFEFF]*<\?xml(?=\s)[\s\S]*?\?>""", RegexOption.IGNORE_CASE)
    private val doctype = Regex("""^\s*<!doctype\s+html[^>]*>""", RegexOption.IGNORE_CASE)
    private val authorCspMeta = Regex(
        """<meta\b[^>]*http-equiv\s*=\s*(?:"content-security-policy"|'content-security-policy'|content-security-policy)[^>]*>""",
        RegexOption.IGNORE_CASE,
    )
    private val baseTag = Regex("""<base\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val rootTag = Regex("""^\s*<html(?=\s|>)(?:[^>"']|"[^"]*"|'[^']*')*>""", RegexOption.IGNORE_CASE)
    private val headTag = Regex("""^\s*<head(?=\s|>)(?:[^>"']|"[^"]*"|'[^']*')*>""", RegexOption.IGNORE_CASE)
    private val documentEnd = Regex("""</html\s*>\s*$""", RegexOption.IGNORE_CASE)

    fun buildCspHeader(allowExternalResources: Boolean): String {
        val https = if (allowExternalResources) " https:" else ""
        val assetOrigin = CARD_ASSET_BASE_URL
        return "default-src 'none'; " +
            "script-src 'unsafe-inline' $assetOrigin; " +
            "style-src 'unsafe-inline' $assetOrigin$https; " +
            "img-src data: blob:$https; " +
            "font-src data: $assetOrigin$https; " +
            "media-src data: blob:; " +
            "connect-src 'none'; " +
            "frame-src 'none'; " +
            "object-src 'none'; " +
            "worker-src 'none'; " +
            "base-uri 'none'; " +
            "form-action 'none'"
    }

    fun buildThemeUpdateScript(theme: CardThemeColors): String {
        val payload = Json.encodeToString(theme.allCssVariables())
            .replace("\u2028", "\\u2028")
            .replace("\u2029", "\\u2029")
        val scheme = Json.encodeToString(theme.schemeName)
        return "window.__rikkaApplyTheme?.($scheme,$payload);"
    }

    fun buildDocument(
        rawHtml: String,
        theme: CardThemeColors,
        allowExternalResources: Boolean,
        sourceLanguage: String = "html",
        enableInteraction: Boolean = false,
        enableCommunityCompat: Boolean = false,
    ): String {
        val csp = buildCspHeader(allowExternalResources)
        val cleaned = rawHtml
            .trimStart('\uFEFF')
            .let { xmlDeclaration.replaceFirst(it, "") }
            .let { doctype.replaceFirst(it, "") }
            .let { authorCspMeta.replace(it, "") }
            .let { baseTag.replace(it, "") }

        val htmlOpen = rootTag.find(cleaned)
        val bodyOrHead = if (htmlOpen == null) {
            cleaned
        } else {
            documentEnd.replace(cleaned.drop(htmlOpen.range.last + 1), "")
        }
        val headOpen = headTag.find(bodyOrHead)
        val variables = theme.allCssVariables().entries.joinToString("") { (k, v) -> "$k:$v;" }
        val scheme = theme.schemeName
        val isDarkFlag = if (theme.dark) "1" else "0"
        val isSvgOnly = sourceLanguage.equals("svg", ignoreCase = true)

        return buildString {
            append("<!DOCTYPE html><html data-theme=\"$scheme\" class=\"$scheme\"><head>")
            append("<meta charset=\"UTF-8\">")
            append("<meta http-equiv=\"Content-Security-Policy\" content=\"$csp\">")
            append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no\">")
            append("<meta name=\"referrer\" content=\"no-referrer\">")
            append("<meta http-equiv=\"x-dns-prefetch-control\" content=\"off\">")
            append(
                "<style>" +
                    ":root{color-scheme:$scheme;--md-is-dark:$isDarkFlag;$variables}" +
                    ":where(html){background:transparent;color:var(--md-on-surface)}" +
                    ":where(body){margin:0;padding:${if (isSvgOnly) "8px" else "12px"};max-width:100%;overflow-x:auto;box-sizing:border-box;display:flow-root;" +
                    "background:transparent;color:var(--md-on-surface);" +
                    "font-family:var(--rikka-font-family);font-size:var(--rikka-font-size)}" +
                    ":where(body > svg[viewBox]){display:block;max-width:100%;height:auto;margin:0 auto}" +
                    ":where(body > svg:not([viewBox])){display:block;margin:0 auto}" +
                    ":where(a){color:var(--md-primary)}" +
                    ":where(hr){border:none;border-top:1px solid var(--md-outline-variant)}" +
                    ":where(code,pre){background:var(--md-surface-container-high);color:var(--md-on-surface);border-radius:6px}" +
                    ":where(table){border-color:var(--md-outline-variant)}" +
                    "</style>",
            )
            append("<script>$RUNTIME_SCRIPT</script>")
            if (enableInteraction) {
                append("<script>$INTERACTION_SCRIPT</script>")
                if (enableCommunityCompat) append("<script>$COMMUNITY_COMPAT_SCRIPT</script>")
            }
            if (headOpen == null) {
                append("</head>")
                append(bodyOrHead)
            } else {
                append(bodyOrHead.drop(headOpen.range.last + 1))
            }
            append("</html>")
        }
    }

    private val RUNTIME_SCRIPT = """
        (() => {
          'use strict';
          for (const name of ['RTCPeerConnection', 'webkitRTCPeerConnection', 'mozRTCPeerConnection']) {
            try {
              Object.defineProperty(window, name, { value: undefined, configurable: false, writable: false });
            } catch (_) {}
          }
          const host = window.RikkaCardInternal;
          const root = document.documentElement;
          let currentTheme = root.dataset.theme === 'dark' ? 'dark' : 'light';
          let currentColors = {};
          const originalMediaTexts = new WeakMap();
          const schemeQueryRe = /\(\s*prefers-color-scheme\s*:\s*(dark|light)\s*\)/gi;
          const matchMediaRecords = new Set();
          const nativeMatchMedia = typeof window.matchMedia === 'function' ? window.matchMedia.bind(window) : null;

          function rewriteSchemeQuery(query, theme) {
            return String(query).replace(schemeQueryRe, (_, target) =>
              target.toLowerCase() === theme ? '(min-width: 0px)' : 'not all'
            );
          }

          function syncCssMediaRules(theme) {
            for (const sheet of Array.from(document.styleSheets || [])) {
              let rules;
              try {
                rules = sheet.cssRules;
              } catch (_) {
                continue;
              }
              if (!rules) continue;
              const visit = list => {
                for (const rule of Array.from(list)) {
                  if (rule.type === 4 && rule.media) {
                    const base = originalMediaTexts.get(rule) ?? rule.media.mediaText;
                    if (schemeQueryRe.test(base)) {
                      schemeQueryRe.lastIndex = 0;
                      originalMediaTexts.set(rule, base);
                      rule.media.mediaText = rewriteSchemeQuery(base, theme);
                    }
                    schemeQueryRe.lastIndex = 0;
                  }
                  if (rule.cssRules && rule.cssRules.length) visit(rule.cssRules);
                }
              };
              visit(rules);
            }
          }

          function notifyMatchMedia(theme) {
            for (const rec of Array.from(matchMediaRecords)) {
              const next = rec.evaluate(theme);
              if (next !== rec.matches) {
                rec.matches = next;
                const event = { matches: next, media: rec.media, type: 'change' };
                if (typeof rec.mql.onchange === 'function') {
                  try { rec.mql.onchange(event); } catch (_) {}
                }
                for (const fn of Array.from(rec.listeners)) {
                  try { fn(event); } catch (_) {}
                }
              }
            }
          }

          if (nativeMatchMedia) {
            window.matchMedia = query => {
              const text = String(query);
              if (!schemeQueryRe.test(text)) {
                schemeQueryRe.lastIndex = 0;
                return nativeMatchMedia(text);
              }
              schemeQueryRe.lastIndex = 0;
              const listeners = new Set();
              const evaluate = theme => nativeMatchMedia(rewriteSchemeQuery(text, theme)).matches;
              const rec = { media: text, matches: false, evaluate, listeners, mql: null };
              let onchange = null;
              const updateSubscription = () => {
                if (listeners.size || onchange !== null) {
                  if (!matchMediaRecords.has(rec)) {
                    rec.matches = evaluate(currentTheme);
                    matchMediaRecords.add(rec);
                  }
                } else {
                  matchMediaRecords.delete(rec);
                }
              };
              const mql = {
                get media() { return text; },
                get matches() { return evaluate(currentTheme); },
                get onchange() { return onchange; },
                set onchange(fn) {
                  onchange = typeof fn === 'function' ? fn : null;
                  updateSubscription();
                },
                addEventListener(type, fn) { if (type === 'change') mql.addListener(fn); },
                removeEventListener(type, fn) { if (type === 'change') mql.removeListener(fn); },
                addListener(fn) {
                  if (typeof fn !== 'function') return;
                  listeners.add(fn);
                  updateSubscription();
                },
                removeListener(fn) {
                  listeners.delete(fn);
                  updateSubscription();
                },
                dispatchEvent() { return true; },
              };
              rec.mql = mql;
              return mql;
            };
          }

          window.RikkaCardTheme = Object.freeze({
            get theme() { return currentTheme; },
            get dark() { return currentTheme === 'dark'; },
            get colors() { return Object.assign({}, currentColors); },
          });

          window.__rikkaApplyTheme = (theme, colors) => {
            const nextTheme = theme === 'dark' ? 'dark' : 'light';
            const changed = nextTheme !== currentTheme;
            currentTheme = nextTheme;
            currentColors = colors || {};
            root.dataset.theme = nextTheme;
            root.classList.toggle('dark', nextTheme === 'dark');
            root.classList.toggle('light', nextTheme === 'light');
            root.style.colorScheme = nextTheme;
            root.style.setProperty('--md-is-dark', nextTheme === 'dark' ? '1' : '0');
            for (const [name, color] of Object.entries(currentColors)) root.style.setProperty(name, color);
            syncCssMediaRules(nextTheme);
            if (changed) notifyMatchMedia(nextTheme);
            try {
              window.dispatchEvent(new CustomEvent('rikka-theme-change', {
                detail: { theme: nextTheme, dark: nextTheme === 'dark', colors: Object.assign({}, currentColors) }
              }));
            } catch (_) {}
          };

          let scheduled = false, exportScheduled = false, lastHeight = 0, lastZones = '';
          let mutatedSeq = 0, lastMutatedSeq = -1, lastMeasureWidth = 0, pureResizeEchoes = 0;

          function measureExportHeight(body) {
            const bodyRect = body.getBoundingClientRect();
            const bodyCs = getComputedStyle(body);
            const padBottom = (parseFloat(bodyCs.paddingBottom) || 0) + (parseFloat(bodyCs.borderBottomWidth) || 0);
            const bodyMarginBottom = parseFloat(bodyCs.marginBottom) || 0;
            let childrenBottom = 0;
            for (const child of body.children) {
              const tag = child.tagName;
              if (tag === 'SCRIPT' || tag === 'STYLE' || tag === 'LINK') continue;
              const cs = getComputedStyle(child);
              if (cs.display === 'none' || cs.position === 'fixed') continue;
              const r = child.getBoundingClientRect();
              const b = (r.bottom - bodyRect.top) + (parseFloat(cs.marginBottom) || 0);
              if (b > childrenBottom) childrenBottom = b;
            }
            const byChildren = childrenBottom > 0 ? Math.ceil(childrenBottom + padBottom + bodyMarginBottom) : 0;
            const byBody = Math.ceil(Math.max(body.scrollHeight, bodyRect.height));
            let base;
            if (byChildren > 0 && byBody >= innerHeight && byChildren < byBody && Math.abs(byBody - innerHeight) <= 64) {
              base = byChildren;
            } else {
              base = Math.max(byChildren, byBody);
            }
            const hasHScroll = document.documentElement.scrollWidth > innerWidth + 1 || body.scrollWidth > body.clientWidth + 1;
            const hBuffer = hasHScroll ? 18 : 0;
            const subpixelBuffer = base !== innerHeight ? 2 : 0;
            return Math.max(48, Math.min(12000, base + hBuffer + subpixelBuffer));
          }

          function flushExportHeight() {
            const body = document.body;
            if (!body || !window.parent || window.parent === window) return;
            const height = measureExportHeight(body);
            if (height !== lastHeight) {
              const isEcho = height > lastHeight &&
                lastHeight > 0 &&
                innerWidth === lastMeasureWidth &&
                mutatedSeq === lastMutatedSeq &&
                innerHeight >= lastHeight - 2;
              if (isEcho) {
                pureResizeEchoes += 1;
                if (pureResizeEchoes >= 2) return;
              } else {
                pureResizeEchoes = 0;
              }
              lastHeight = height;
              lastMeasureWidth = innerWidth;
              lastMutatedSeq = mutatedSeq;
              try {
                window.parent.postMessage({ type: 'rikka-card-height', height }, '*');
              } catch (_) {}
            }
          }

          function schedule() {
            if (!host) {
              // Offscreen cross-origin sandboxed iframes freeze requestAnimationFrame in Chromium;
              // schedule via microtask so below-the-fold cards resize before scroll/print.
              if (exportScheduled) return;
              exportScheduled = true;
              Promise.resolve().then(() => {
                exportScheduled = false;
                flushExportHeight();
              });
              return;
            }
            if (scheduled) return;
            scheduled = true;
            requestAnimationFrame(() => {
              scheduled = false;
              const body = document.body;
              if (!body || !host) return;
              const rect = body.getBoundingClientRect();
              const height = Math.ceil(Math.max(body.scrollHeight, rect.height));
              const zones = [];
              if (body.scrollWidth > body.clientWidth + 1) {
                zones.push([0, 0, innerWidth, innerHeight, false, false,
                  body.scrollLeft > 1, body.scrollLeft + body.clientWidth < body.scrollWidth - 1, false]);
              }
              for (const element of body.querySelectorAll('*')) {
                if (zones.length >= 64) break;
                if (element.tagName === 'INPUT' && element.type === 'range') {
                  const r = element.getBoundingClientRect();
                  if (r.bottom <= 0 || r.top >= innerHeight || r.width <= 0 || r.height <= 0 || r.height > 96) continue;
                  zones.push([r.left - 8, r.top - 8, r.right + 8, r.bottom + 8,
                    false, false, false, false, true]);
                  continue;
                }
                const canV = element.scrollHeight > element.clientHeight + 1;
                const canH = element.scrollWidth > element.clientWidth + 1;
                if (!canV && !canH) continue;
                const cs = getComputedStyle(element);
                const ovY = canV && /^(auto|scroll|overlay)$/.test(cs.overflowY);
                const ovX = canH && /^(auto|scroll|overlay)$/.test(cs.overflowX);
                if (!ovY && !ovX) continue;
                const r = element.getBoundingClientRect();
                if (r.bottom <= 0 || r.top >= innerHeight || r.width <= 0) continue;
                zones.push([r.left, r.top, r.right, r.bottom,
                  ovY && element.scrollTop > 1,
                  ovY && element.scrollTop + element.clientHeight < element.scrollHeight - 1,
                  ovX && element.scrollLeft > 1,
                  ovX && element.scrollLeft + element.clientWidth < element.scrollWidth - 1,
                  false]);
              }
              const zonesJson = JSON.stringify(zones);
              if (height !== lastHeight || zonesJson !== lastZones) {
                lastHeight = height;
                lastZones = zonesJson;
                try {
                  host.reportLayout(height, zonesJson);
                } catch (_) {}
              }
            });
          }

          if (!host && window.parent && window.parent !== window) {
            addEventListener('message', ev => {
              if (ev.source === window.parent && ev.data && ev.data.type === 'rikka-card-measure') {
                lastHeight = 0;
                lastZones = '';
                pureResizeEchoes = 0;
                schedule();
              }
            });
          }

          addEventListener('DOMContentLoaded', () => {
            syncCssMediaRules(currentTheme);
            if (document.body) {
              new ResizeObserver(schedule).observe(document.body);
              new MutationObserver(() => {
                mutatedSeq += 1;
                pureResizeEchoes = 0;
                schedule();
              }).observe(document.body, {
                subtree: true, childList: true, attributes: true, characterData: true
              });
            }
            addEventListener('scroll', schedule, true);
            addEventListener('resize', schedule);
            addEventListener('load', schedule, true);
            addEventListener('load', schedule);
            if (!host) setTimeout(flushExportHeight, 60);
            if (document.fonts && document.fonts.ready) {
              document.fonts.ready.then(schedule, schedule);
            }
            schedule();
          }, { once: true });
        })();
    """.trimIndent()

    /**
     * Async `window.RikkaCard` shim over the `RikkaCardInternal.rpc` interface (package 4).
     *
     * Every call becomes a Promise resolved by `__rikkaCardResolve`, which Kotlin triggers
     * after the dispatcher validated rate limits, payload size, click authorization and the
     * privacy lock. No `$` is used so this stays a plain Kotlin raw string.
     */
    private val INTERACTION_SCRIPT = """
        (() => {
          'use strict';
          const host = window.RikkaCardInternal;
          if (!host || typeof host.rpc !== 'function') return;
          const pending = new Map();
          let seq = 0;
          const TIMEOUT_MS = 10000;
          window.__rikkaCardResolve = (id, ok, payloadJson) => {
            const key = String(id);
            const entry = pending.get(key);
            if (!entry) return;
            pending.delete(key);
            clearTimeout(entry.timer);
            if (!ok) {
              entry.reject(new Error(String(payloadJson === null || payloadJson === undefined ? 'card bridge error' : payloadJson)));
              return;
            }
            if (payloadJson === null || payloadJson === undefined) {
              entry.resolve(null);
              return;
            }
            try { entry.resolve(JSON.parse(payloadJson)); }
            catch (_) { entry.reject(new Error('invalid card bridge payload')); }
          };
          function call(method, params) {
            return new Promise((resolve, reject) => {
              const id = String(++seq);
              const timer = setTimeout(() => { pending.delete(id); reject(new Error('card bridge timeout')); }, TIMEOUT_MS);
              pending.set(id, { resolve: resolve, reject: reject, timer: timer });
              try {
                host.rpc(id, String(method), params === undefined ? null : JSON.stringify(params));
              } catch (err) {
                pending.delete(id);
                clearTimeout(timer);
                reject(err);
              }
            });
          }
          const card = {
            getState: () => call('getState'),
            setState: state => call('setState', state),
            toast: message => call('toast', { text: String(message === null || message === undefined ? '' : message) }),
            expand: () => call('expand'),
            compose: (text, replace) => call('compose', {
              text: String(text === null || text === undefined ? '' : text),
              replace: replace !== false
            }),
            requestSend: text => call('requestSend', { text: String(text === null || text === undefined ? '' : text) }),
            getVars: () => call('getVars'),
            setVars: (vars, replace) => call('setVars', { vars: vars || {}, replace: replace === true }),
            getChatMessages: limit => call('getChatMessages', { limit: Number(limit) || 20 }),
            triggerSlash: command => call('triggerSlash', { command: String(command === null || command === undefined ? '' : command) })
          };
          Object.freeze(card);
          try {
            Object.defineProperty(window, 'RikkaCard', { value: card, configurable: false, writable: false });
          } catch (_) {
            window.RikkaCard = card;
          }
        })();
    """.trimIndent()

    /**
     * Controlled `window.TavernHelper` subset (package 4 §7.3).
     *
     * Deliberately absent: `generate`, `setChatMessages`, jQuery and any extension calling —
     * cards stay unable to rewrite history or spend balance on their own.
     */
    private val COMMUNITY_COMPAT_SCRIPT = """
        (() => {
          'use strict';
          const card = window.RikkaCard;
          if (!card) return;
          const listeners = new Map();
          const helper = {
            getVariables: () => card.getVars(),
            insertOrAssignVariables: vars => card.setVars(vars || {}, false),
            replaceVariables: vars => card.setVars(vars || {}, true),
            getChatMessages: () => card.getChatMessages(20),
            triggerSlash: command => card.triggerSlash(String(command === null || command === undefined ? '' : command)),
            eventOn: (name, fn) => {
              if (typeof fn !== 'function') return;
              const list = listeners.get(String(name)) || [];
              list.push(fn);
              listeners.set(String(name), list);
            },
            eventEmit: (name, payload) => {
              const list = (listeners.get(String(name)) || []).slice();
              for (const fn of list) {
                try { fn(payload); } catch (_) {}
              }
            },
            eventRemoveListener: (name, fn) => {
              const list = listeners.get(String(name));
              if (!list) return;
              listeners.set(String(name), list.filter(item => item !== fn));
            }
          };
          try {
            Object.defineProperty(window, 'TavernHelper', { value: helper, configurable: false, writable: false });
          } catch (_) {
            window.TavernHelper = helper;
          }
        })();
    """.trimIndent()
}
