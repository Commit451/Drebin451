// Shared by the JS and Wasm landing page and the lightweight Android Auth Tab callback.
(function () {
    'use strict';
    const origin = 'https://drebin451.com';
    const key = 'drebin451.pendingInstall';
    const maxAge = 30 * 60 * 1000;
    const validPath = /^\/app\/[A-Za-z0-9_-]{24}(?:\/releases\/[A-Za-z0-9_-]{1,128})?$/;
    const isAndroid = () => /Android/i.test(window.navigator.userAgent);

    // Only a deliberate download saves an invitation. No accounts, cookies or device matching.
    function download(path, apk) {
        let saved = false;
        if (isAndroid() && window.location.origin === origin && validPath.test(path)) {
            try {
                window.localStorage.setItem(key, JSON.stringify({path, time: Date.now()}));
                saved = true;
            } catch (_) { /* Storage blocked: keep the download and manual App Link usable. */ }
        }
        const link = window.document.createElement('a');
        link.referrerPolicy = 'no-referrer';
        link.href = apk;
        link.click();
        return saved;
    }

    // Discard abandoned records on the next page load; re-check age at consumption too.
    function read(consume) {
        try {
            const raw = window.localStorage.getItem(key);
            if (raw === null) return '';
            let record;
            try { record = JSON.parse(raw); } catch (_) { /* Clear corrupt data below. */ }
            const age = record && Date.now() - record.time;
            const valid = record && Number.isSafeInteger(record.time) && age >= 0 && age <= maxAge &&
                typeof record.path === 'string' && validPath.test(record.path);
            if (consume || !valid) window.localStorage.removeItem(key);
            return valid ? record.path : '';
        } catch (_) { return ''; }
    }
    read(false);
    const take = () => read(true);

    function open(path) {
        if (!validPath.test(path)) return;
        // Same-origin HTTPS navigation may stay in the browser. Explicitly target our package.
        const fallback = encodeURIComponent(origin + path);
        window.location.assign(`intent://drebin451.com${path}#Intent;scheme=https;package=com.commit451.drebin451;S.browser_fallback_url=${fallback};end`);
    }

    window.drebinShareInstall = {isAndroid, download, take, open};
})();
