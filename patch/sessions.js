// sessions.js — Rödd remembers a conversation, and an old one can be continued (plan 451 part 5), and the Allfather picks
// which arm holder he talks to (part 6).
//
// The house keeps every conversation (toolbox: POST /session, GET /sessions, GET /sessions/<id>): a date and a title
// from what he first said. This file is the window's half:
//   · it SAVES as it goes (a lost line or a closed window leaves the words kept; the same id is the same conversation);
//   · "Continue an old conversation" lists them; picking one puts its words in the history panel and, when the line
//     opens, hands the engine the last turns again so it answers with that context;
//   · "Talk to" names the arm holder his words are carried to, one choice kept in the house for every window.
// Copied into ui/ by patch-ui.py. The same page serves the desktop window and the phone.

export const PRIME_TURNS = 12;     // the engine is re-primed with at most this many last turns
export const SAVE_EVERY_MS = 4000; // a quiet moment after a turn before it is saved

const roleOf = (who) => (who === "Allfather" ? "user" : "assistant");

/** the engine's own events that put earlier turns back into its context */
export function primeEvents(turns, n = PRIME_TURNS) {
  return (turns || []).filter((t) => t && String(t.text || "").trim()).slice(-n).map((t, i) => ({
    type: "conversation.item.create",
    item: {
      id: `resume_${i}_${Date.now().toString(36)}`, type: "message", role: roleOf(t.who),
      content: [{ type: roleOf(t.who) === "user" ? "input_text" : "output_text", text: String(t.text).trim() }],
    },
  }));
}

/** one conversation's record: a fresh one, or the old one picked to continue */
export function createRecord({ resume, uuid, nowIso }) {
  const old = resume && resume.id ? resume : null;
  return {
    id: old ? old.id : uuid(),
    started: old && old.started ? old.started : nowIso(),
    title: old && old.title ? old.title : "",
    turns: old ? old.turns.map((t) => ({ ...t })) : [],
    seen: new Set(),
  };
}

/** a finished line of speech becomes a turn (a partial or an empty one does not; a repeat is dropped) */
export function addLine(record, d, nowIso) {
  if (!record || !d || d.partial || !String(d.text || "").trim()) return false;
  const key = `${d.itemId || ""}|${d.text}`;
  if (record.seen.has(key)) return false;
  record.seen.add(key);
  record.turns.push({ who: d.role === "user" ? "Allfather" : "Nanna", text: String(d.text).trim(), at: nowIso() });
  return true;
}

export function payload(record, nowIso) {
  return { id: record.id, started: record.started, ended: nowIso(), title: record.title || undefined, turns: record.turns };
}

export async function listConversations(toolbox, fetchFn = fetch) {
  const res = await fetchFn(`${toolbox}/sessions`, { cache: "no-store" });
  if (!res.ok) throw new Error(`the house did not list the conversations (${res.status})`);
  return (await res.json()).sessions || [];
}

export async function loadConversation(toolbox, id, fetchFn = fetch) {
  const res = await fetchFn(`${toolbox}/sessions/${encodeURIComponent(id)}`, { cache: "no-store" });
  if (!res.ok) throw new Error(`that conversation could not be read (${res.status})`);
  return res.json();
}

/** the talk-to choice: GET gives {host, hosts, voice, brief}; set("") returns him to Nanna */
export async function talkState(toolbox, fetchFn = fetch) {
  const res = await fetchFn(`${toolbox}/talk`, { cache: "no-store" });
  return res.ok ? res.json() : { host: "", hosts: [], brief: "" };
}

export async function talkSet(toolbox, host, fetchFn = fetch) {
  const res = await fetchFn(`${toolbox}/talk`, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ host }) });
  return res.json();
}

/** the menu: a header button "Continue an old conversation", a list of date + title, and the "Talk to" choice.
 *  Large touch targets (a phone taps this too). `onContinue(conversation)` and `onTalk(state)` are the window's. */
export function mountMenu({ doc, toolbox, onContinue, onTalk, fetchFn = fetch }) {
  const anchor = doc.getElementById("chat-btn");
  if (!anchor || doc.getElementById("continue-btn")) return null;
  const button = doc.createElement("button");
  button.id = "continue-btn";
  button.className = "icon-btn";
  button.type = "button";
  button.title = "Continue an old conversation";
  button.setAttribute("aria-label", "Continue an old conversation");
  button.textContent = "↺";
  anchor.parentNode.insertBefore(button, anchor);

  const dialog = doc.createElement("dialog");
  dialog.id = "continue-modal";
  dialog.className = "modal";
  dialog.innerHTML =
    '<div class="modal-content" style="min-width:min(32rem,92vw);max-height:80vh;overflow:auto">' +
    '<header class="modal-header"><h2>Continue an old conversation</h2>' +
    '<button type="button" class="icon-btn" id="continue-close" aria-label="Close" style="min-width:44px;min-height:44px">✕</button></header>' +
    '<label class="field"><span>Talk to</span><select id="talk-to" style="min-height:44px"></select></label>' +
    '<p id="continue-note" class="hint" role="status"></p>' +
    '<ul id="continue-list" style="list-style:none;padding:0;margin:0"></ul></div>';
  doc.body.appendChild(dialog);
  const list = dialog.querySelector("#continue-list");
  const note = dialog.querySelector("#continue-note");
  const select = dialog.querySelector("#talk-to");
  dialog.querySelector("#continue-close").addEventListener("click", () => dialog.close());

  const fillTalk = async () => {
    const state = await talkState(toolbox, fetchFn).catch(() => ({ host: "", hosts: [] }));
    select.replaceChildren();
    const choices = [["", "Nanna (this window)"], ...(state.hosts || []).map((h) => [h, `The arm holder on ${h}`])];
    for (const [value, label] of choices) {
      const option = doc.createElement("option");
      option.value = value; option.textContent = label; option.selected = value === (state.host || "");
      select.appendChild(option);
    }
    onTalk?.(state);
  };
  select.addEventListener("change", async () => {
    const state = await talkSet(toolbox, select.value, fetchFn).catch(() => null);
    note.textContent = state && state.ok ? (state.host ? `Your words now go to the arm holder on ${state.host}.` : "You are talking to Nanna.") : "That choice was refused.";
    if (state && state.ok) onTalk?.(state);
  });

  button.addEventListener("click", async () => {
    list.replaceChildren();
    note.textContent = "Reading the conversations…";
    dialog.showModal();
    fillTalk();
    try {
      const rows = await listConversations(toolbox, fetchFn);
      note.textContent = rows.length ? "" : "No conversation has been kept yet.";
      for (const row of rows) {
        const item = doc.createElement("li");
        const pick = doc.createElement("button");
        pick.type = "button";
        pick.className = "btn";
        pick.style.cssText = "width:100%;min-height:48px;text-align:left;margin:4px 0";   // style-guard: allow — a touch target for the phone
        pick.textContent = `${row.date} — ${row.title} (${row.turns} turns)`;
        pick.addEventListener("click", async () => {
          pick.disabled = true;
          try {
            const conversation = await loadConversation(toolbox, row.id, fetchFn);
            dialog.close();
            await onContinue(conversation);
          } catch (err) {
            note.textContent = String(err.message || err);
            pick.disabled = false;
          }
        });
        item.appendChild(pick);
        list.appendChild(item);
      }
    } catch (err) {
      note.textContent = `The house did not answer: ${err.message || err}`;
    }
  });
  fillTalk();
  return { button, dialog, refresh: fillTalk };
}
