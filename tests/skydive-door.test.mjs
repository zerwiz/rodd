import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { answer } from '../skydive/door.mjs';
import { GRAMMAR } from '../skydive/core/wake.mjs';

const context = { windows: [{ app: 'com.android.settings', title: 'Settings' }], active: { app: 'com.android.settings', title: 'Settings' },
  passwordFocused: false, tree: 'button "Dark theme" at 500,300' };
const frame = { mime: 'image/jpeg', data: 'eA==', width: 1, height: 1 };
const roads = [{ name: 't', baseUrl: 'http://example.invalid/v1', model: 'm' }];
const reply = (content) => ({ ok: true, json: async () => ({ choices: [{ message: { content } }] }) });

test('an acting request comes back as one cleaned step, and the tree reaches the model', async () => {
  let sent;
  const fetchImpl = async (url, opts) => { sent = opts.body; return reply('{"answer":"Tapping.","action":{"do":"click","x":500,"y":300,"risk":""}}'); };
  const out = await answer({ question: 'turn on dark theme', context, frame, act: true }, { roads, fetchImpl });
  assert.equal(out.done, false);
  assert.equal(out.action.do, 'click');
  assert.match(sent, /Dark theme/);
});

test('a wall refuses before any model is asked', async () => {
  const fetchImpl = async () => { throw new Error('must not be asked'); };
  const out = await answer({ question: 'x', context: { ...context, passwordFocused: true }, frame }, { roads, fetchImpl });
  assert.equal(out.refused, 'password');
  assert.equal((await answer({ question: 'x', frame }, { roads, fetchImpl })).refused, 'unknown');
});

test('no picture, no model', async () => {
  await assert.rejects(answer({ question: 'x', context }, { roads }), /picture/);
});

test('the phone hears the same wake grammar as the desk, plus "stop"', () => {
  const java = readFileSync(new URL('../android/app/src/main/java/org/zerwiz/rodd/Voice.java', import.meta.url), 'utf8');
  const list = java.match(/GRAMMAR = \{([\s\S]*?)\};/)[1];
  const words = [...list.matchAll(/"([^"]*)"/g)].map((m) => m[1]);
  assert.deepEqual([...words].sort(), [...GRAMMAR, 'stop'].sort());
});
