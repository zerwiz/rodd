// sessions.test.mjs — a conversation is kept as it goes and can be continued (patch/sessions.js, plan 451 part 5).
// `node smoke/sessions.test.mjs`
import assert from "node:assert/strict";
import { primeEvents, createRecord, addLine, payload, listConversations, loadConversation, talkState, talkSet, PRIME_TURNS } from "../patch/sessions.js";

const stamp = () => "2026-12-15T10:00:00.000Z";
let n = 0; const uuid = () => `id-${++n}`;

// a fresh conversation takes lines; partials, empties and repeats are not turns
const fresh = createRecord({ resume: null, uuid, nowIso: stamp });
assert.equal(fresh.id, "id-1");
assert.equal(addLine(fresh, { role: "user", text: " hello ", itemId: "a" }, stamp), true);
assert.equal(addLine(fresh, { role: "user", text: "hel", partial: true }, stamp), false, "a half-heard turn is not kept");
assert.equal(addLine(fresh, { role: "assistant", text: "  " }, stamp), false, "an empty one is not kept");
assert.equal(addLine(fresh, { role: "user", text: " hello ", itemId: "a" }, stamp), false, "a repeat is dropped");
assert.deepEqual(fresh.turns.map((t) => [t.who, t.text]), [["Allfather", "hello"]]);

// continuing: the old id, the old start and the old words are the record's own, and new lines extend them
const old = { id: "old-7", started: "2026-12-14T08:00:00Z", title: "Plan the fix", turns: [{ who: "Allfather", text: "one" }, { who: "Nanna", text: "two" }] };
const cont = createRecord({ resume: old, uuid, nowIso: stamp });
assert.equal(cont.id, "old-7"); assert.equal(cont.started, old.started);
addLine(cont, { role: "user", text: "three", itemId: "b" }, stamp);
const body = payload(cont, stamp);
assert.deepEqual(body.turns.map((t) => t.text), ["one", "two", "three"], "the continued conversation extends its own record");
assert.equal(body.id, "old-7"); assert.equal(body.title, "Plan the fix");
assert.equal(old.turns.length, 2, "the picked conversation is not mutated");

// priming: the last turns only, user speech as input_text and hers as output_text, in order
const many = Array.from({ length: 20 }, (_, i) => ({ who: i % 2 ? "Nanna" : "Allfather", text: `t${i}` }));
const events = primeEvents(many);
assert.equal(events.length, PRIME_TURNS);
assert.equal(events[0].item.content[0].text, "t8"); assert.equal(events.at(-1).item.content[0].text, "t19");
assert.equal(events[0].item.role, "user"); assert.equal(events[0].item.content[0].type, "input_text");
assert.equal(events[1].item.role, "assistant"); assert.equal(events[1].item.content[0].type, "output_text");
assert.ok(events.every((e) => e.type === "conversation.item.create" && e.item.id.startsWith("resume_")));
assert.equal(primeEvents([{ who: "Nanna", text: "  " }]).length, 0, "no empty turn is sent to the engine");

// the house's doors, with a fake fetch
const calls = [];
const fetchFn = async (url, opt = {}) => {
  calls.push([url, opt.method || "GET"]);
  const reply = (data, ok = true, status = 200) => ({ ok, status, json: async () => data });
  if (url.endsWith("/sessions")) return reply({ sessions: [{ id: "x", date: "2026-12-15 09:00", title: "T", turns: 2 }] });
  if (url.endsWith("/sessions/x")) return reply({ id: "x", turns: [] });
  if (url.endsWith("/sessions/missing")) return reply({}, false, 404);
  if (url.endsWith("/talk") && opt.method === "POST") return reply({ ok: true, host: JSON.parse(opt.body).host });
  return reply({ host: "host-a", hosts: ["host-a"], brief: "b" });
};
assert.equal((await listConversations("http://t", fetchFn))[0].title, "T");
assert.equal((await loadConversation("http://t", "x", fetchFn)).id, "x");
await assert.rejects(loadConversation("http://t", "missing", fetchFn), /could not be read \(404\)/);
assert.equal((await talkState("http://t", fetchFn)).host, "host-a");
assert.equal((await talkSet("http://t", "nidavellir", fetchFn)).host, "nidavellir");
assert.ok(calls.some(([u, m]) => u === "http://t/talk" && m === "POST"));
console.log("sessions: every proof held");
