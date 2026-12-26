'use strict';
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const { test } = require('node:test');

const html = fs.readFileSync(path.join(__dirname, '../app/src/main/assets/www/index.html'), 'utf8');
function section(start, end) {
  const i = html.indexOf(start);
  const j = html.indexOf(end, i);
  assert.ok(i >= 0 && j > i, start);
  return html.slice(i, j);
}

test('Back dismisses one layer, retaining the native callback until the last dialog closes', () => {
  const events = {};
  const messages = [];
  const window = {
    addEventListener(name, fn) { events[name] = fn; },
    WhatColorShell: { postMessage(message) { messages.push(JSON.parse(message)); } }
  };
  const document = { body: { children: [] }, addEventListener() {} };
  class MutationObserver { observe() {} }
  const stack = vm.runInNewContext(section('const dialogFocus =', 'return { open, close };') +
    'return { open, close }; })(); dialogFocus', { window, document, MutationObserver });
  const dismissed = [];
  for (const name of ['result', 'info']) {
    const dialog = { contains: () => false, focus() {} };
    stack.open(dialog, dialog, () => { dismissed.push(name); stack.close(dialog); });
  }
  events['android-back']();
  assert.deepEqual(dismissed, ['info']);
  assert.deepEqual(messages, [{ kind: 'dialog-state', open: true }]);
  events['android-back']();
  events['android-back']();
  assert.deepEqual(dismissed, ['info', 'result']);
  assert.deepEqual(messages[1], { kind: 'dialog-state', open: false });
});

test('Android gives a settings path for denial, including when prompts stop', () => {
  const problem = vm.runInNewContext(section('function cameraProblem(', 'function showCameraError(') +
    'cameraProblem', { window: { WHATCOLOR_SHELL: 'android' }, navigator: { userAgent: 'Android' } });
  for (const name of ['NotAllowedError', 'PermissionDeniedError', 'SecurityError']) {
    const result = problem({ name });
    assert.equal(result.settings, true);
    assert.match(result.text, /App settings.*Permissions.*Camera/);
    assert.equal(result.retry, true);
  }
  assert.ok(!problem({ name: 'NotFoundError' }).settings);
  assert.doesNotMatch(section('function showCameraError(', '// Torch toggle').split('cameraUploadBtn.addEventListener')[0], /switchTab/);
});

test('The result labels the match, Copy keeps the bare hex, and Share names the match', async () => {
  let copy, share, copied, shared;
  const hex = { dataset: {}, classList: { add() {} }, setAttribute() {} };
  const context = {
    resultHeroHex: hex, resultHeroMatch: { style: {} }, resultHeroName: {},
    resultSpinner: { classList: { add() {}, remove() {} } }, showResult() {}, setLabel() {},
    announce() {}, noteNativeSuccess() {}, getTextColor() {}, spokenLabel: () => 'vivid red',
    apiFetch: async () => ({ ok: true, json: async () => ({
      matches: [{ hex: '#da1d38', name: 'Incubation Red' }]
    }) }),
    document: { addEventListener(_, fn) { copy = fn; }, documentElement: { hasAttribute: () => true } },
    $: () => ({ addEventListener(_, fn) { share = fn; } }),
    navigator: { clipboard: { async writeText(value) { copied = value; } },
      async share(data) { shared = data; } },
    location: {}, setTimeout() {}
  };
  vm.runInNewContext(section('async function identifyColor(', '// --- Modal open/close') +
    section('// Tap-to-copy on any', '// --- Native completion') +
    section('const shareBtn =', '// --- Paste an image') +
    html.match(/const capitalize = .*;/)[0], context);
  await context.identifyColor('#D7263D');
  assert.equal(context.currentResult.sampledHex, '#D7263D');
  assert.equal(hex.textContent, 'Closest match #DA1D38');
  copy({ target: { closest: () => hex } });
  assert.equal(copied, '#DA1D38');
  await share();
  assert.equal(shared.text, 'Vivid red. Closest match: Incubation Red (#DA1D38).');
  assert.match(shared.url, /hex=da1d38$/);
});
