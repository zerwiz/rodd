// keep.test.mjs — the chat boxes stay until the conversation is ended (patch/keep.js). `node smoke/keep.test.mjs`
import assert from "node:assert/strict";
import { createKeeper } from "../patch/keep.js";

const store = () => { const m = new Map(); return { getItem: (k) => m.get(k) ?? null, setItem: (k, v) => m.set(k, v), removeItem: (k) => m.delete(k) }; };
const box = () => ({
  innerHTML: "", scrollTop: 0, scrollHeight: 0, clientHeight: 0, cleared: 0,
  replaceChildren() { this.innerHTML = ""; this.cleared++; },
  querySelectorAll: () => [],
});
let cleared = 0;
const chat = { clear: () => cleared++ };

const s = store(), history = box(), stack = box();
const k = createKeeper({ history, stack, store: s });
assert.equal(k.begin(chat), true, "the first start is a new conversation");
history.innerHTML = "<p>words</p>"; stack.innerHTML = '<div class="bubble">words</div>'; k.save();
assert.equal(k.begin(chat), false, "an automatic re-open is the same conversation");
assert.equal(cleared, 1, "nothing is cleared by a re-open");

const h2 = box(), st2 = box();
const reloaded = createKeeper({ history: h2, stack: st2, store: s });
assert.equal(reloaded.restore(), true, "a reload of the face puts the boxes back");
assert.equal(h2.innerHTML, "<p>words</p>");
assert.equal(reloaded.begin(chat), false, "and the next start still does not clear them");

reloaded.end();
reloaded.save();
assert.equal(createKeeper({ history: box(), stack: box(), store: s }).restore(), false, "an ended conversation is not brought back");
assert.equal(reloaded.begin(chat), true, "after stop, the next start is a new conversation");
assert.equal(cleared, 2);
console.log("keep: every proof held");
