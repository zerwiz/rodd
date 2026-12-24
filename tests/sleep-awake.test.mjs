// Headless: sleep pauses the live conversation instead of pressing Stop, and wakes the same session.
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import { createSleepWake } from '../patch/sleep.js';
import { fromPage } from '../skydive/core/wake.mjs';

test('the wake state follows the real session: live is awake, paused or ended is asleep, off stays off', () => {
  assert.equal(fromPage('asleep', { live: true, paused: false }), 'awake');
  assert.equal(fromPage('awake', { live: false, paused: false }), 'asleep');
  assert.equal(fromPage('awake', { live: true, paused: true }), 'asleep');
  assert.equal(fromPage('asleep', { live: false, paused: false }), 'asleep');
  assert.equal(fromPage('off', { live: true, paused: false }), 'off');
  assert.equal(fromPage('awake', null), 'awake');
});

test('sleep pauses the live session: mutes, cancels the answer in flight, and never closes the client', () => {
  const events = [];
  const client = { close() { events.push('close'); }, _transport: { interrupt(arg) { events.push(['interrupt', arg]); } } };
  const sw = createSleepWake({
    getClient: () => client, getState: () => 'listening',
    setSleeping: (v) => events.push(['sleeping', v]),
    caption: (text, kind) => events.push(['caption', text, kind]),
    start: () => events.push('start'),
  });
  assert.deepEqual(sw.status(), { live: true, paused: false });
  assert.deepEqual(sw.pause(), { ok: true, live: true, paused: true });
  assert.deepEqual(sw.status(), { live: true, paused: true });
  assert.ok(events.some((e) => Array.isArray(e) && e[0] === 'sleeping' && e[1] === true));
  assert.ok(events.some((e) => Array.isArray(e) && e[0] === 'interrupt' && e[1] === true));
  assert.ok(!events.includes('close'));
  assert.ok(!events.includes('start'));

  // a second sleep is a quiet no-op; wake resumes the same client without starting a new one
  events.length = 0;
  assert.deepEqual(sw.pause(), { ok: true, live: true, paused: true });
  assert.deepEqual(events, []);
  assert.deepEqual(sw.resume(), { ok: true, live: true, paused: false });
  assert.ok(events.some((e) => Array.isArray(e) && e[0] === 'sleeping' && e[1] === false));
  assert.ok(events.some((e) => Array.isArray(e) && e[0] === 'caption' && e[1] === ''));
  assert.ok(!events.includes('start'));
  assert.ok(!events.includes('close'));
});

test('wake with no session starts one; sleep with no session does nothing', () => {
  const events = [];
  const sw = createSleepWake({
    getClient: () => null, getState: () => 'idle',
    setSleeping: (v) => events.push(['sleeping', v]), caption: () => {},
    start: () => events.push('start'),
  });
  assert.deepEqual(sw.pause(), { ok: false, live: false, paused: false });
  assert.deepEqual(events, []);
  assert.deepEqual(sw.resume(), { ok: true, live: false, paused: false, started: true });
  assert.deepEqual(events, [['sleeping', false], 'start']);

  const e2 = [];
  const busy = createSleepWake({
    getClient: () => null, getState: () => 'connecting',
    setSleeping: () => {}, caption: () => {}, start: () => e2.push('start'),
  });
  assert.equal(busy.resume().started, false);
  assert.deepEqual(e2, []);
});

test('a session that ends while paused clears the pause on the next status', () => {
  const events = [];
  let client = { _transport: { interrupt() {} } };
  const sw = createSleepWake({
    getClient: () => client, getState: () => (client ? 'listening' : 'idle'),
    setSleeping: (v) => events.push(['sleeping', v]), caption: () => {}, start: () => {},
  });
  sw.pause();
  client = null;
  assert.deepEqual(sw.status(), { live: false, paused: false });
  assert.ok(events.some((e) => e[0] === 'sleeping' && e[1] === false));
});

test('the window wake code never presses Stop or the orb for sleep or wake', () => {
  const src = fs.readFileSync(new URL('../src/wake.js', import.meta.url), 'utf8');
  assert.ok(!src.includes('#stop-btn'), 'sleep must not click the stop button');
  assert.ok(!src.includes('#main-circle'), 'wake must not press the orb');
  assert.ok(src.includes('__roddWake.pause') && src.includes('__roddWake.resume'));
  assert.ok(!/resolve\(!!err/.test(src), 'a failed in-call guard is not a call');
  assert.ok(src.includes('fromPage'), 'the wake state follows the page session');
  const sleep = fs.readFileSync(new URL('../patch/sleep.js', import.meta.url), 'utf8');
  assert.ok(!sleep.includes('teardown') && !/\.close\(/.test(sleep), 'sleep never tears the session down');
});
