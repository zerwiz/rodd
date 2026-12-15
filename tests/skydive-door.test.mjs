import { test } from 'node:test';
import assert from 'node:assert/strict';
import { answer } from '../skydive/door.mjs';
import { cleanActions } from '../skydive/core/actions.mjs';

const context = { windows: [{ app: 'com.android.settings', title: 'Settings' }], active: { app: 'com.android.settings', title: 'Settings' },
  passwordFocused: false, tree: 'button "Dark theme" at 500,300' };
const roads = [{ name: 't', baseUrl: 'http://example.invalid/v1', model: 'm' }];
const reply = (content) => async () => ({ ok: true, json: async () => ({ choices: [{ message: { content } }] }) });

test('a question comes back with cleaned marks and actions, and the tree reaches the model', async () => {
  let sent;
  const fetchImpl = async (url, opts) => { sent = JSON.parse(opts.body); return reply(
    'Sure: {"answer":"There.","marks":[{"type":"box","x1":1,"y1":1,"x2":20,"y2":20}],"actions":[{"do":"click","x":500,"y":300},{"do":"exec"}]}')(); };
  const out = await answer({ question: 'turn on dark theme', context, lang: 'en' }, { roads, fetchImpl });
  assert.equal(out.marks.length, 1);
  assert.deepEqual(out.actions.map((a) => a.do), ['click']);
  assert.match(JSON.stringify(sent.messages), /Dark theme/);
  assert.doesNotMatch(JSON.stringify(sent.messages), /image_url/);
});

test('a wall refuses before any model is asked', async () => {
  const fetchImpl = async () => { throw new Error('must not be asked'); };
  const out = await answer({ question: 'x', context: { ...context, passwordFocused: true } }, { roads, fetchImpl });
  assert.equal(out.refused, 'password');
  assert.equal((await answer({ question: 'x' }, { roads, fetchImpl })).refused, 'unknown');
});

test('an unknown risk is treated as outside', () => {
  assert.equal(cleanActions([{ do: 'click', x: 1, y: 1, risk: 'boom' }])[0].risk, 'outside');
});
