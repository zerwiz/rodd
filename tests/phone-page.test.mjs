import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, existsSync } from 'node:fs';
import vm from 'node:vm';

const SRC = readFileSync(new URL('../android/app/src/main/assets/phone-page.js', import.meta.url), 'utf8');

// A page with the settings button and the desktop-only fields, just enough DOM for the script.
function page({ android = true } = {}) {
  const listeners = [];
  const els = {};
  const el = (id, parent) => {
    const e = { id, hidden: false, style: {}, parent,
      closest(sel) {
        let n = this;
        while (n) { if (sel.split(',').some(s => n.matches(s.trim()))) return n; n = n.parent; }
        return null;
      },
      matches(sel) { return sel === '#' + this.id || (sel === '.field' && this.cls === 'field') || (sel === '.field-row' && this.cls === 'field-row'); } };
    els[id] = e;
    return e;
  };
  const field = (id, cls = 'field') => { const f = el('wrap-' + id); f.cls = cls; const i = el(id, f); return { f, i }; };
  for (const id of ['conn-field', 'transport-field', 'audio-input', 'audio-output-field', 'playback-buffer-field', 'gate-field', 'rodd-mind', 'instructions']) field(id);
  field('voice', 'field-row');
  const keep = field('rodd-android');
  el('settings-btn');
  const opened = [];
  const ctx = {
    document: { getElementById: (id) => els[id] || null, addEventListener: (t, fn, cap) => listeners.push({ t, fn, cap }) },
    MutationObserver: undefined,
  };
  if (android) ctx.RoddAndroid = { openSettings: () => opened.push(1), version: () => '0.5.3' };
  ctx.window = ctx;
  vm.createContext(ctx);
  vm.runInContext(SRC, ctx);
  const click = (id) => {
    const ev = { target: els[id], stopped: false, prevented: false,
      preventDefault() { this.prevented = true; }, stopPropagation() { this.stopped = true; }, stopImmediatePropagation() { this.stopped = true; } };
    listeners.filter(l => l.t === 'click').forEach(l => l.fn(ev));
    return ev;
  };
  return { els, opened, click, listeners, keep };
}

test('inside the app the desktop-only fields are hidden and the Android update row stays', () => {
  const p = page();
  for (const id of ['conn-field', 'transport-field', 'audio-input', 'audio-output-field', 'playback-buffer-field', 'gate-field', 'rodd-mind', 'instructions'])
    assert.equal(p.els['wrap-' + id].hidden, true, id);
  assert.equal(p.els['wrap-voice'].hidden, true, 'the desktop conversation voice row');
  assert.equal(p.keep.f.hidden, false, 'Rödd on Android stays');
});

test('the settings button opens the phone settings and the desktop dialog never sees the click', () => {
  const p = page();
  const ev = p.click('settings-btn');
  assert.deepEqual(p.opened, [1]);
  assert.equal(ev.stopped, true);
  assert.equal(ev.prevented, true);
  assert.equal(p.listeners.find(l => l.t === 'click').cap, true, 'capture phase, so it runs first');
});

test('another click is left alone', () => {
  const p = page();
  const ev = p.click('rodd-android');
  assert.deepEqual(p.opened, []);
  assert.equal(ev.stopped, false);
});

test('outside the app (no RoddAndroid) the script does nothing at all', () => {
  const p = page({ android: false });
  assert.equal(p.listeners.length, 0);
  assert.equal(p.els['wrap-gate-field'].hidden, false);
});

test('every hidden id exists in the face\'s own settings page, when the face is on this machine', () => {
  const face = process.env.RODD_UI_INDEX;
  if (!face || !existsSync(face)) return;
  const html = readFileSync(face, 'utf8');
  const ids = [...SRC.matchAll(/"([a-z-]+)"/g)].map(m => m[1]).filter(s => s !== 'use strict');
  for (const id of ['conn-field', 'transport-field', 'audio-input', 'audio-output-field', 'playback-buffer-field', 'gate-field', 'rodd-mind', 'instructions', 'voice'])
    assert.ok(ids.includes(id) && html.includes(`id="${id}"`), id);
});

test('0.5.3 freeze: hiding writes nothing already hidden, and the observer ignores its own writes', () => {
  // The observer watches the very attributes the hiding writes, and an unchanged write still queues a record:
  // 0.5.3 spun forever on the phone and the load bar stuck. Here the writes are counted.
  let writes = 0, observed;
  const mk = (id) => {
    let h = false, d = '';
    const e = { id, style: {}, closest() { return this; }, matches() { return false; } };
    Object.defineProperty(e, 'hidden', { get: () => h, set: (v) => { writes++; h = v; } });
    Object.defineProperty(e.style, 'display', { get: () => d, set: (v) => { writes++; d = v; } });
    return e;
  };
  const els = {};
  for (const id of ['conn-field', 'transport-field', 'audio-input', 'audio-output-field', 'playback-buffer-field', 'gate-field', 'rodd-mind', 'instructions', 'voice']) els[id] = mk(id);
  els['settings-modal'] = {};
  let taken = 0;
  const ctx = {
    document: { getElementById: (id) => els[id] || null, addEventListener() {} },
    MutationObserver: class { constructor(fn) { observed = fn; } observe() {} takeRecords() { taken++; return []; } },
    RoddAndroid: { openSettings() {} },
  };
  ctx.window = ctx;
  vm.createContext(ctx);
  vm.runInContext(SRC, ctx);
  const first = writes;
  assert.ok(first > 0);
  observed();
  observed();
  assert.equal(writes, first, 'a second pass writes nothing');
  assert.ok(taken >= 2, 'the observer drops its own records');
});
