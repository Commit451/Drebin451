// Run in CI with node --test. Exercise the same browser bridge used by JS and Wasm.
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { test } from 'node:test';

const path = '/app/test_app-0123456789_____';
const apk = 'https://github.com/Commit451/Drebin451/releases/latest/download/Drebin451-share.apk';
const entries = new Map([['drebin451.pendingInstall', JSON.stringify({path, time: 1})]]);
const downloads = [];
const storage = {
    setItem: (key, value) => entries.set(key, value),
    getItem: key => entries.get(key) ?? null,
    removeItem: key => entries.delete(key),
};
globalThis.window = {
    location: {origin: 'https://drebin451.com', assign(url) { this.href = url; }},
    navigator: {userAgent: 'Android'},
    localStorage: storage,
    document: {createElement: () => ({click() { downloads.push([this.href, this.referrerPolicy]); }})},
};
const require = createRequire(import.meta.url);
function loadPage() {
    const script = require.resolve('../app/webApp/src/webMain/resources/share-install.js');
    delete require.cache[script];
    require(script);
    return window.drebinShareInstall;
}
const share = loadPage();

test('a later visit discards expired data even without an install', () => {
    assert.equal(entries.size, 0);
});

test('nothing pending until a download, latest click wins, callback is one-shot', () => {
    assert.equal(share.take(), '');
    assert.equal(share.download(path, apk), true);
    assert.deepEqual(downloads.pop(), [apk, 'no-referrer']);
    const release = path + '/releases/build-1';
    share.download(release, apk);
    const tab = loadPage();
    assert.equal(tab.take(), release);
    assert.equal(loadPage().take(), '');
    share.open(release);
    assert.ok(window.location.href.startsWith(`intent://drebin451.com${release}#Intent;scheme=https;package=com.commit451.drebin451;`));
});

test('stale, future, damaged and non-share data never become a navigation', () => {
    share.download(path, apk);
    const [key, value] = entries.entries().next().value;
    for (const invalid of ['{', 'null', JSON.stringify({path, time: 1}),
        JSON.stringify({path, time: Date.now() + 60000}),
        JSON.stringify({path: '//other.test/app/abc', time: Date.now()}),
        JSON.stringify({path: '/app/..', time: Date.now()})]) {
        entries.set(key, invalid);
        assert.equal(share.take(), '');
        assert.equal(entries.size, 0);
    }
    assert.equal(JSON.parse(value).path, path);
});

test('blocked storage does not block the APK or send a share to GitHub', () => {
    window.localStorage = null;
    assert.equal(share.download(path, apk), false);
    assert.deepEqual(downloads.pop(), [apk, 'no-referrer']);
    assert.equal(share.take(), '');
    window.localStorage = storage;
});
