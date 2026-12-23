// Runs in the bundled Android build before any script of the page
// (WhatColorActivity adds it as a document-start script for the app's own
// origin only).
//
// 1. Turns on the page's offline mode, the same switch the iPhone app sets,
//    and says which shell this is. index.html then names colors with the
//    bundled color-math.js and colornames.json, and skips the service worker,
//    the page counter and the links that belong to other platforms.
// 2. Gives the page navigator.share and navigator.canShare, which a WebView
//    does not have. index.html already uses them when they exist: Share
//    sends the color's name and link, Export sends the saved colors as a
//    file. Text goes to the Android share sheet; a file goes to the system
//    "save as" picker. Both are done by ShellBridge.java.
(function () {
    'use strict';
    window.WHATCOLOR_OFFLINE = true;
    window.WHATCOLOR_SHELL = 'android';

    var waiting = {};
    var nextId = 1;

    function shell() {
        var s = window.WhatColorShell;
        if (s && !s.onmessage) {
            s.onmessage = function (event) {
                var answer;
                try { answer = JSON.parse(event.data); } catch (e) { return; }
                var entry = waiting[answer.id];
                if (!entry) return;
                delete waiting[answer.id];
                if (answer.ok) entry.resolve();
                else entry.reject(new DOMException('Nothing was saved.', 'AbortError'));
            };
        }
        return s;
    }

    function asBase64(file) {
        return new Promise(function (resolve, reject) {
            var reader = new FileReader();
            reader.onload = function () {
                var url = String(reader.result);
                resolve(url.slice(url.indexOf(',') + 1));
            };
            reader.onerror = function () { reject(reader.error); };
            reader.readAsDataURL(file);
        });
    }

    function canShare(data) {
        if (!data || !shell()) return false;
        if (data.files) return data.files.length === 1;
        return !!(data.text || data.url || data.title);
    }

    function share(data) {
        var s = shell();
        if (!s || !canShare(data)) {
            return Promise.reject(new DOMException('Sharing is not available.', 'NotAllowedError'));
        }
        if (data.files) {
            var file = data.files[0];
            return asBase64(file).then(function (base64) {
                return new Promise(function (resolve, reject) {
                    var id = nextId++;
                    waiting[id] = { resolve: resolve, reject: reject };
                    s.postMessage(JSON.stringify({
                        kind: 'save-file', id: id, name: file.name,
                        type: file.type || 'application/octet-stream', base64: base64
                    }));
                });
            });
        }
        s.postMessage(JSON.stringify({
            kind: 'share-text',
            title: String(data.title || ''),
            text: [data.text, data.url].filter(Boolean).join(' ')
        }));
        return Promise.resolve();
    }

    try {
        Object.defineProperty(navigator, 'canShare', { value: canShare, configurable: true });
        Object.defineProperty(navigator, 'share', { value: share, configurable: true });
    } catch (e) {
        // Without them the page copies the text instead, as it does on a desktop browser.
    }
})();
