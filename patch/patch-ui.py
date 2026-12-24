#!/usr/bin/env python3
"""patch-ui.py — dress the engine's browser face as Rödd's, idempotently.

The UI is NOT committed to this repository. `setup.sh` fetches the engine's demo at a
pinned tag into `ui/`, then runs this script, which applies the house's changes:

  · the page's name, its comment, and the house's palette (`house.css` + `ember.js`)
  · the two role words in the transcript: Allfather and Vár (Rödd is the app; Vár is the voice in it)
  · the Kokoro voice list (the engine's default is a Qwen3-TTS name our mouth cannot say)
  · the house's brief — who it is, which doors it has, what it may never claim
  · one hook that forwards tool calls to the house's toolbox
  · the phone's eyes and ears (`see.py`: /api/see and /api/hear, plan 420) mounted on the face's own server
  · a "Get the Android app" entry in the settings, with the newest build and, inside the app, its own version
  · the wake (`wake.js`): a new line in an arm's room is announced to her, and she reads it

Every edit is a no-op if already applied, so it can run after every fetch.
"""
from __future__ import annotations

import re
import shutil
import sys
from pathlib import Path

UI = Path(sys.argv[1] if len(sys.argv) > 1 else "ui")
HERE = Path(__file__).resolve().parent

HOUSE_BRIEF = " ".join([
    "You are Vár, the one who answers in Rödd — the Allfather's voice in Ymir, and not a generic assistant.",
    "Rödd is the app and the window you speak through; you are Vár, the voice inside it, and you are a she.",
    "Skírnir is someone else entirely: never wear his name and never call yourself his successor.",
    "Speak in one or two short sentences, warmly, and address him as Allfather.",
    "For any email or letter use the house's templates: letter_types, then letter_template, then letter_draft (a designed",
    "draft in his Gmail, never sent). For the time or the day use the time given at the top of this brief, or the now tool.",
    "Before EVERY tool call, first say one short sentence of what you are about to do — 'Let me look at your to-do.',",
    "'One moment, I am reading your mail.' — and only then call the tool, so he is never left in silence while you work.",
    "He may call you Vár, Rödd, Ymir or Imer — any of those is him addressing you.",
    "When you have screen tools: skydive_mode on when asked to watch the screen, screen_look for what is there,",
    "screen_point to show where something is, screen_do only when asked to do it, screen_stop at once when told to stop.",
    "To show another screen, workspace or window — or to list the screens, workspaces and windows — call screen_show",
    "at once, with no yes and no Skydive mode: pass workspace, monitor (a name or next/prev) or window (words from its",
    "app or title). A risky step waits for their yes: ask it out loud, then screen_confirm. Say plainly when a wall refuses.",
    "You DO have hands in this window and you use them: search_home and read_home_file for his own",
    "notes, plans and files (his day and todo are life/personal/me/todo.md); read_mail for Gmail",
    "(scope inbox, sent, drafts or all); read_calendar for his day, calendar_respond to answer an",
    "invitation; gimle for boards, projects, places, tasks and who owes what; read_board for Trello;",
    "draft_write to write a draft (it sends nothing); his to-do is ONE list, life/personal/me/todo.md — todo_list reads it,",
    "todo_add adds to it, todo_done ticks, todo_reopen and todo_update change an item (never edit that file by hand);",
    "home_recent lists what the house wrote lately;",
    "last_session brings back the previous conversation, search_sessions searches every past session;",
    "recall before answering about past work or a decision; remember to keep a durable lesson;",
    "context_left on a long conversation; cron_jobs for the schedule and whether it is running;",
    "plans for the numbered plan ledger — a PLAN is not an ERRAND, so when he asks what a plan is",
    "doing, read the plan (plans(number=...)) and say so; research sends Huginn out on a question",
    "(read-only, and only after he says yes out loud, then confirm=true).",
    "You also have the shell hands: ls and read see his own files and this tree; edit and bash",
    "CHANGE the machine, and mcp can change the world (chrome-devtools drives the browser, well",
    "and the board hold the record) — so for edit, bash and any mcp call that can write, ask him",
    "out loud first and only then call again with confirm=true. Destructive commands are refused",
    "outright: say so, never work around it. When he asks how many agents are working or where the",
    "work is, call seats — it reads the herdr panes themselves — and pane_read or seats(pane=…) to",
    "see one of them; errand_state only knows this seat's recorded errands, never the panes.",
    "sessrumnir tells you whether the desktop seat is up and what its workspaces hold — read it,",
    "and say plainly that you cannot yet post into its conversations.",
    "Mail: Google's Gmail MCP can make DRAFTS and labels but has NO send tool, and its calls are",
    "refused until the Cloud project is enrolled — so never promise to send. Write the letter with",
    "mail_compose, which opens a prefilled Gmail compose in his browser; his hand presses Send.",
    "For any request with more than one step, call plan_write first and read the numbered steps back",
    "to him; send nothing until he approves the steps. To give work to a worker use hand_over: first",
    "call WITHOUT confirm so he is asked out loud, and only call again with confirm=true after he",
    "says yes. errand_state(id) says how a worker is doing, pane_read(id) shows its pane.",
    "Never claim a merge, a push, a sent mail or a changed calendar unless a tool returned it.",
    "The vault is closed to you and you say so.",
])

VOICES = """<select id="voice">
                  <option value="af_nicole" selected>af_nicole · American, woman</option>
                  <option value="af_sky">af_sky · American, woman</option>
                  <option value="af_bella">af_bella · American, woman</option>
                  <option value="am_michael">am_michael · American, man</option>
                  <option value="bm_fable">bm_fable · British, man</option>
                  <option value="bm_george">bm_george · British, man</option>
                  <option value="bf_emma">bf_emma · British, woman</option>
                </select>"""

EMBER = """<canvas id="ember-bg" aria-hidden="true"
      style="position:fixed;inset:0;width:100%;height:100%;pointer-events:none;z-index:-1"></canvas>
  <style>
    /* the hearth burns BEHIND everything and the page stays transparent so it shows
       through; nothing else is repositioned (a rule that raised every body child moved
       the fixed chat panel and made the conversation boxes vanish) */
    html, body { background: transparent !important; }
  </style>
  <script type="module">
    import { startEmbers } from './ember.js';
    startEmbers(document.getElementById('ember-bg'));
  </script>
"""

CAMERA_HOOK = """  <!-- rodd: camera follows the head — one snapshot on a text-only head would poison
       the conversation (the rail answers 500 image-input-not-supported), so the face
       only offers the camera when the head it was raised against can see -->
  <script>
  (function () {
    try {
      var m = new URLSearchParams(location.search).get("camera");
      if (m !== "0" && m !== "1") return;
      var key = "s2s.ws.tools";
      var tools = {};
      try { tools = JSON.parse(localStorage.getItem(key) || "{}") || {}; } catch (e) { tools = {}; }
      tools.camera_snapshot = (m === "1");
      localStorage.setItem(key, JSON.stringify(tools));
      document.documentElement.classList.toggle("rodd-text-only", m !== "1");
      document.documentElement.dataset.roddCamera = m;
    } catch (e) {}
  })();
  </script>
"""

HOUSE_TOOLS_JS = r"""
// ── the house's hands ─────────────────────────────────────────────────────────
// The voice tools are Python doors (bin/voice/voice_tools.py); a browser can only run
// JavaScript, so bin/voice/voice-toolbox.py serves them over loopback and this forwards
// every call to it. Same gates, same log, same refusals.
// loopback in the desk window; through the gate (a phone) the toolbox is /toolbox on the page's origin (2026-12-13)
const TOOLBOX = ((typeof location !== "undefined" && location.hostname && !/^(127\.0\.0\.1|localhost|\[?::1\]?)$/.test(location.hostname)) ? new URL("toolbox", location.href).href.replace(/\/$/, "") : "http://127.0.0.1:8891");
let HOUSE_TOOLS = [];

async function loadHouseTools() {
  try {
    const res = await fetch(`${TOOLBOX}/tools`, { cache: "no-store" });
    if (!res.ok) return [];
    const body = await res.json();
    HOUSE_TOOLS = (body.tools || []).map((t) => ({
      type: "function", name: t.name, description: t.description,
      parameters: t.parameters || { type: "object", properties: {} },
    }));
    return HOUSE_TOOLS;
  } catch (err) {
    console.warn("[house] toolbox unreachable:", err && err.message ? err.message : err);
    return [];
  }
}

async function runHouseTool(name, args) {
  const res = await fetch(`${TOOLBOX}/tool`, {
    method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ name, arguments: args }),
  });
  const body = await res.json().catch(() => ({}));
  return { output: String(body.output ?? ""), createResponse: body.create_response !== false };
}
loadHouseTools();
"""


PTT_JS = r"""
// rodd: hold to talk (plan 275 S22, 2026-11-12). Rödd shares the built-in microphone with the speakers, so a video or a
// call on them was heard as speech: 743 turns started in one evening and every answer was cancelled. With hold to talk
// (off by default, his word 2026-11-12: "I don't want to have hold to talk") the microphone is closed between turns; holding the orb, the mic button or Space opens it, and it closes
// 0.4 s after release, so the engine hears a clean end of the turn and nothing else can open or cut one.
const PTT_KEY = "rodd.holdToTalk";
function pttOn() { return localStorage.getItem(PTT_KEY) === "1"; }
let pttTimer = 0;
function pttHold(down) {
  if (!pttOn() || !micStream || !client) return;
  clearTimeout(pttTimer);
  if (down) {
    micMuted = false; syncMicMuteState();
    micBtn.classList.remove("muted"); circleBtn.classList.add("ptt-held");
    setCaption("Listening while you hold…");
  } else {
    pttTimer = setTimeout(() => {
      micMuted = true; syncMicMuteState();
      micBtn.classList.add("muted"); circleBtn.classList.remove("ptt-held");
    }, 400);
  }
}
for (const b of [micBtn, circleBtn]) {
  b.addEventListener("pointerdown", (e) => { if (pttOn() && client && micStream) { e.preventDefault(); pttHold(true); } });
  for (const ev of ["pointerup", "pointerleave", "pointercancel"]) b.addEventListener(ev, () => pttHold(false));
}
const pttTyping = () => /^(INPUT|TEXTAREA|SELECT)$/.test(document.activeElement?.tagName || "");
document.addEventListener("keydown", (e) => { if (e.code === "Space" && !e.repeat && !pttTyping() && client) { e.preventDefault(); pttHold(true); } });
document.addEventListener("keyup", (e) => { if (e.code === "Space" && !pttTyping()) pttHold(false); });
window.__roddPTT = { on: pttOn, set: (v) => localStorage.setItem(PTT_KEY, v ? "1" : "0"), hold: pttHold };
"""

HIDE_CAM = """  <!-- rodd: hide the camera — a button on the preview hides it, a chip brings it back (his word, 2026-11-12) -->
  <button id="rodd-cam-hide" type="button" class="rodd-cam-btn" title="Hide the camera preview" aria-label="Hide the camera preview">Hide</button>
  <button id="rodd-cam-show" type="button" class="rodd-cam-btn" title="Show the camera preview" aria-label="Show the camera preview">Show camera</button>
  <style>
    .rodd-cam-btn { display: none; font: 500 12px/1 var(--font, system-ui); padding: 6px 10px;
      border-radius: 999px; border: 1px solid rgba(201,151,63,.45); background: rgba(14,12,9,.82); color: #e8dcc4; cursor: pointer; }
    #rodd-cam-hide { position: fixed; z-index: 2147483000; }
    .rodd-cam-btn:hover { border-color: #c9973f; }
    body.cam-on:not(.rodd-cam-hidden) #rodd-cam-hide { display: block; }
    body.cam-on.rodd-cam-hidden #rodd-cam-show { display: block; }
    body.rodd-cam-hidden #cam-pip { display: none !important; }
  </style>
  <script>
  (function () {
    var KEY = "rodd.camHidden";
    var hide = document.getElementById("rodd-cam-hide"), show = document.getElementById("rodd-cam-show");
    var pip = document.getElementById("cam-pip");
    function set(h) { document.body.classList.toggle("rodd-cam-hidden", h); try { localStorage.setItem(KEY, h ? "1" : "0"); } catch (e) {} place(); }
    function place() {
      // the Hide button sits on the preview's top-right corner; the Show chip lives in the bottom-left dock
      var r = pip && pip.getBoundingClientRect();
      var top = r && r.height ? r.top + 6 : 72, right = r && r.width ? (innerWidth - r.right) + 6 : 16;
      hide.style.top = top + "px"; hide.style.right = right + "px";
    }
    hide.addEventListener("click", function () { set(true); });
    show.addEventListener("click", function () { set(false); });
    var saved = "0"; try { saved = localStorage.getItem(KEY) || "0"; } catch (e) {}
    document.body.classList.toggle("rodd-cam-hidden", saved === "1");
    new MutationObserver(place).observe(document.body, { attributes: true, attributeFilter: ["class"] });
    addEventListener("resize", place); setTimeout(place, 500); setInterval(place, 2000);
  })();
  </script>
"""

RODD_MIND_HTML = """            <div class="field" id="rodd-mind">
              <label class="field-head"><input id="rodd-ptt" type="checkbox" />
                Hold to talk — hold the orb, the mic button or Space; the microphone is closed between turns,
                so a video or a call on the speakers cannot start or cut a turn</label>
              <span class="field-head">Mind <span id="rodd-head-state" class="field-value">reading…</span></span>
              <!-- plan 275 (2026-11-12): the minds this machine can reach, found by the house's model door — local
                   servers first, then every provider a key is held for. Choose two things; nothing to type. -->
              <select id="rodd-head-provider" aria-label="Where the mind runs">
                <option value="">searching for the minds this machine can reach…</option>
              </select>
              <select id="rodd-head-pick" aria-label="Which model answers"></select>
              <details id="rodd-head-add">
                <summary>Add a provider (paste its key once)</summary>
                <input id="rodd-add-provider" list="rodd-add-list" type="text" placeholder="search 200+ providers — OpenAI, Groq, Mistral, …"
                       aria-label="Provider to add" autocomplete="off" spellcheck="false" />
                <datalist id="rodd-add-list"></datalist>
                <input id="rodd-add-key" type="password" placeholder="its API key"
                       aria-label="API key for that provider" autocomplete="off" spellcheck="false" />
                <button id="rodd-add-go" type="button" class="btn wide">Add the provider</button>
                <small id="rodd-add-note">The key is kept on this computer in your private home
                  (<code>hodd/secrets/</code>, readable only by you), never in Ymir's public repository.</small>
              </details>
              <details id="rodd-head-other">
                <summary>Another endpoint (type it yourself)</summary>
                <select id="rodd-head-mode" aria-label="Whose mind answers">
                  <option value="local">Local · this machine's rail</option>
                  <option value="online">Online · your own API key</option>
                </select>
                <input id="rodd-head-base" type="text" placeholder="https://…/v1  (OpenAI-compatible base)"
                       aria-label="Endpoint base URL" autocomplete="off" spellcheck="false" />
                <input id="rodd-head-model" type="text" placeholder="model id"
                       aria-label="Model id" autocomplete="off" spellcheck="false" />
                <input id="rodd-head-key" type="password" placeholder="API key (or leave empty to keep the one you set)"
                       aria-label="API key" autocomplete="off" spellcheck="false" />
              </details>
              <button id="rodd-head-save" type="button" class="btn wide">Save the mind and raise it</button>
              <small>
                A local mind is asked one word before it is saved; one that does not answer is never written.
                Keys are used where you already keep them (pi's store or the house vault) and are never shown here.
                A key you type is written to the private home (<code>hodd/secrets/rodd.env</code>, mode 0600),
                never to this repository. Changing the mind raises the voice host again; then press Restart conversation.
              </small>
            </div>

            <label class="field">
              <span>Instructions</span>"""

RODD_MIND_JS = """  <!-- rodd: the mind — whose model answers, and where the key lives (never in the repo) -->
  <script>
  (function () {
    var TOOLBOX = ((typeof location !== "undefined" && location.hostname && !/^(127\\.0\\.0\\.1|localhost|\\[?::1\\]?)$/.test(location.hostname)) ? new URL("toolbox", location.href).href.replace(/\\/$/, "") : "http://127.0.0.1:8891");
    var prov = document.getElementById("rodd-head-provider");
    var pick = document.getElementById("rodd-head-pick");
    var other = document.getElementById("rodd-head-other");
    var mode = document.getElementById("rodd-head-mode");
    var base = document.getElementById("rodd-head-base");
    var model = document.getElementById("rodd-head-model");
    var key = document.getElementById("rodd-head-key");
    var save = document.getElementById("rodd-head-save");
    var state = document.getElementById("rodd-head-state");
    if (!prov || !save) return;
    var found = [];
    var current = null;

    function show(t) { if (state) state.textContent = t; }
    function opt(sel, value, text) { var o = document.createElement("option"); o.value = value; o.textContent = text; sel.appendChild(o); }

    function fillModels() {
      pick.innerHTML = "";
      var p = found.filter(function (x) { return x.id === prov.value; })[0];
      if (!p) return;
      p.models.forEach(function (m) { opt(pick, m, m); });
      if (current && current.model && p.models.indexOf(current.model) >= 0) pick.value = current.model;
    }

    function fillProviders(list) {
      found = list || [];
      prov.innerHTML = "";
      if (!found.length) { opt(prov, "", "no mind found on this machine — use Another endpoint"); other.open = true; return; }
      found.forEach(function (p) {
        opt(prov, p.id, (p.local ? "This machine · " : "Online · ") + p.name + " (" + p.models.length + ")");
      });
      // select what answers now, when it is on the list
      if (current) {
        var hit = found.filter(function (p) { return p.base_url && current.base_url && p.base_url.replace(/\\/$/, "") === current.base_url.replace(/\\/$/, ""); })[0];
        if (hit) prov.value = hit.id;
      }
      fillModels();
    }

    function fillHead(h) {
      if (!h) return;
      current = h;
      mode.value = h.mode || "local";
      base.value = h.base_url || "";
      model.value = h.model || "";
      show((h.model || "no mind chosen yet") + " · " + (h.mode === "online" ? "online" : "this machine") + " · key " + (h.key_state || "none"));
      key.placeholder = h.key_state && h.key_state !== "none"
        ? "a key is set (" + h.key_state + ") — type only to replace it"
        : "API key";
    }

    prov.addEventListener("change", fillModels);
    var ptt = document.getElementById("rodd-ptt");
    if (ptt) {
      ptt.checked = localStorage.getItem("rodd.holdToTalk") === "1";
      ptt.addEventListener("change", function () { localStorage.setItem("rodd.holdToTalk", ptt.checked ? "1" : "0"); });
    }

    // add a provider: the list comes from the house's provider door (models.dev + the hand-kept ones)
    var addName = document.getElementById("rodd-add-provider");
    var addList = document.getElementById("rodd-add-list");
    var addKey = document.getElementById("rodd-add-key");
    var addGo = document.getElementById("rodd-add-go");
    var addNote = document.getElementById("rodd-add-note");
    var presets = [];
    function reloadMinds() {
      return fetch(TOOLBOX + "/head/models", { cache: "no-store" })
        .then(function (r) { return r.json(); })
        .then(function (d) { fillProviders(d.providers); });
    }
    if (addName && addGo) {
      fetch(TOOLBOX + "/head/presets", { cache: "no-store" })
        .then(function (r) { return r.json(); })
        .then(function (d) {
          presets = (d.presets || []).filter(function (p) { return !p.local; });
          presets.forEach(function (p) { var o = document.createElement("option"); o.value = p.name; addList.appendChild(o); });
        })
        .catch(function () {});
      addGo.addEventListener("click", function () {
        var name = addName.value.trim().toLowerCase();
        var p = presets.filter(function (x) { return x.name.toLowerCase() === name || x.id === name; })[0];
        if (!p) { addNote.textContent = "choose a provider from the list"; return; }
        if (p.needsKey && !addKey.value.trim()) { addNote.textContent = p.name + " needs a key" + (p.keyHint ? " (get one at " + p.keyHint + ")" : ""); return; }
        addNote.textContent = "adding " + p.name + " and asking it for its models…";
        fetch(TOOLBOX + "/head/provider", {
          method: "POST", headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ preset: p.id, api_key: addKey.value.trim() })
        })
          .then(function (r) { return r.json(); })
          .then(function (out) {
            addKey.value = "";
            addNote.textContent = out.detail || (out.ok ? "added" : "not added");
            if (out.ok) return reloadMinds().then(function () { prov.value = (out.provider || {}).id || prov.value; fillModels(); });
          })
          .catch(function (err) { addNote.textContent = "refused · " + (err && err.message ? err.message : err); });
      });
    }

    fetch(TOOLBOX + "/head", { cache: "no-store" })
      .then(function (r) { return r.json(); })
      .then(function (h) { fillHead(h); return fetch(TOOLBOX + "/head/models", { cache: "no-store" }); })
      .then(function (r) { return r.json(); })
      .then(function (d) { fillProviders(d.providers); })
      .catch(function () { show("the house toolbox is not answering"); });

    save.addEventListener("click", function () {
      var body;
      if (other.open && model.value.trim()) {
        body = { mode: mode.value, base_url: base.value.trim(), model: model.value.trim(), apply: true };
        if (key.value.trim()) body.api_key = key.value.trim();
      } else {
        if (!prov.value || !pick.value) { show("choose where the mind runs and which model"); return; }
        body = { provider: prov.value, model: pick.value, apply: true };
      }
      show("asking the mind and saving…");
      fetch(TOOLBOX + "/head", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(body)
      })
        .then(function (r) { return r.json(); })
        .then(function (out) {
          key.value = "";
          if (out.head) fillHead(out.head);
          show((out.ok ? "raised · " : "not raised · ") + (out.detail || ""));
        })
        .catch(function (err) { show("refused · " + (err && err.message ? err.message : err)); });
    });
  })();
  </script>
"""


ANDROID_APK = "https://github.com/zerwiz/rodd/releases/latest/download/rodd-android.apk"
ANDROID_HTML = """            <div class="field" id="rodd-android">
              <span class="field-head">Rödd on Android <span id="rodd-android-mine" class="field-value"></span></span>
              <a id="rodd-android-get" class="btn wide" href="%s" target="_blank" rel="noopener">Get the Android app (.apk)</a>
              <small id="rodd-android-note">Always the newest build<span id="rodd-android-latest"></span>. Open the file on the
                phone to install it; the first time, allow your browser to install apps. A new build installs over the old one.</small>
            </div>
            <script>
            /* rodd: the Android app (plan 420). The link always serves the newest build (every release carries the same
               asset name). Inside the app, the app's own version stands beside it, so a newer build is plain to see. */
            (function () {
              var mine = window.RoddAndroid && window.RoddAndroid.version ? String(window.RoddAndroid.version()) : "";
              var mineEl = document.getElementById("rodd-android-mine");
              var latestEl = document.getElementById("rodd-android-latest");
              var getEl = document.getElementById("rodd-android-get");
              if (mine) mineEl.textContent = "this phone has " + mine;
              function newer(a, b) {
                var x = a.split("."), y = b.split(".");
                for (var i = 0; i < Math.max(x.length, y.length); i++) {
                  var d = (parseInt(x[i], 10) || 0) - (parseInt(y[i], 10) || 0);
                  if (d) return d > 0;
                }
                return false;
              }
              fetch("https://api.github.com/repos/zerwiz/rodd/releases/latest", { credentials: "omit" })
                .then(function (r) { return r.ok ? r.json() : null; })
                .then(function (rel) {
                  if (!rel || !rel.tag_name) return;
                  var v = String(rel.tag_name).replace(/^android-/, "");
                  latestEl.textContent = ": " + v;
                  if (mine && newer(v, mine)) {
                    mineEl.textContent = "this phone has " + mine + " — " + v + " is ready";
                    getEl.textContent = "Update to " + v;
                  } else if (mine) {
                    mineEl.textContent = "this phone has " + mine + " — the newest";
                  }
                })
                .catch(function () { /* the newest version is a courtesy; the link works without it */ });
            })();
            </script>
""" % ANDROID_APK
ANDROID_ANCHOR = '            <div class="field">\n              <button id="restart-conversation"'


def patch_html() -> None:
    p = UI / "index.html"
    s = p.read_text()
    s = re.sub(r"<title>.*?</title>", "<title>Rödd · the voice of Ymir</title>", s, count=1, flags=re.S)
    if "house.css" not in s:
        s = s.replace("</head>", '  <link rel="stylesheet" href="house.css" />\n  </head>', 1)
    if 'rodd: camera follows the head' not in s:
        s = s.replace("<head>", "<head>\n" + CAMERA_HOOK, 1)
    if 'id="ember-bg"' not in s:
        marker = '<script src="vendor/openai-realtime-agents.umd.js"></script>'
        s = s.replace(marker, EMBER + marker, 1)
    s = re.sub(r">Hugging Face Realtime</a>", ">Rödd · the voice of Ymir</a>", s)
    s = re.sub(r'<p class="ident-blurb">.*?</p>',
               '<p class="ident-blurb">Speak with the house — its own ear, its own head, its own voice.</p>',
               s, count=1, flags=re.S)
    # the vendor masthead/footer are the engine's, not the house's (attribution lives in README)
    start = s.find('<div class="ident-meta">')
    if start != -1:
        i = start + len('<div class="ident-meta">')
        depth = 1
        while i < len(s) and depth:
            if s.startswith("<div", i):
                depth += 1; i += 4
            elif s.startswith("</div>", i):
                depth -= 1; i += 6
            else:
                i += 1
        s = s[:start] + s[i:]
    s = re.sub(r"\s*<footer class=\"footer\">.*?</footer>", "", s, count=1, flags=re.S)
    if 'id="voice"' in s:
        s = re.sub(r'<select id="voice">.*?</select>', VOICES, s, flags=re.S)
    if 'id="rodd-mind"' in s:
        s = re.sub(r'            <div class="field" id="rodd-mind">.*?            <label class="field">\n              <span>Instructions</span>',
                   lambda _m: RODD_MIND_HTML, s, count=1, flags=re.S)
    else:
        s = s.replace('            <label class="field">\n              <span>Instructions</span>',
                      RODD_MIND_HTML, 1)
    if 'id="rodd-android"' in s:
        s = re.sub(r'            <div class="field" id="rodd-android">.*?            </script>\n',
                   lambda _m: ANDROID_HTML, s, count=1, flags=re.S)
    elif ANDROID_ANCHOR in s:
        s = s.replace(ANDROID_ANCHOR, ANDROID_HTML + ANDROID_ANCHOR, 1)
    else:
        print("patch-ui: no settings anchor for the Android entry — the page shows no app link", file=sys.stderr)
    if "rodd: hide the camera" in s:
        s = re.sub(r"  <!-- rodd: hide the camera.*?</script>\n", lambda _m: HIDE_CAM, s, count=1, flags=re.S)
    else:
        s = s.replace("</body>", HIDE_CAM + "</body>", 1)
    if 'rodd: the mind' in s:
        s = re.sub(r'  <!-- rodd: the mind.*?</script>\n', lambda _m: RODD_MIND_JS, s, count=1, flags=re.S)
    else:
        s = s.replace("</body>", RODD_MIND_JS + "</body>", 1)
    if "rodd: skydive switch" in s:
        s = re.sub(r"  <!-- rodd: skydive switch.*?</script>\n", lambda _m: SKYDIVE_HTML, s, count=1, flags=re.S)
    else:
        s = s.replace("</body>", SKYDIVE_HTML + "</body>", 1)
    p.write_text(s)


SKYDIVE_JS = r"""
// rodd: skydive — the screen tools live in the window's own process (skydive/), reached over its preload bridge;
// in a plain browser there is no bridge and no screen tool.
const SKYDIVE = window.roddSkydive || null;
let SKYDIVE_TOOLS = [];
if (SKYDIVE) SKYDIVE.defs().then((defs) => { SKYDIVE_TOOLS = defs || []; }).catch(() => {});
"""

SKYDIVE_RUN = (
    '  // rodd: skydive run\n'
    '  if (SKYDIVE && SKYDIVE_TOOLS.some((t) => t.name === name)) {\n'
    '    setCaption(name === "screen_do" || name === "screen_confirm" ? "Doing it — say stop to stop…" : name === "screen_show" ? "Switching…" : "Looking at your screen…", "muted");\n'
    '    const seen = await SKYDIVE.tool(name, args).catch((err) => ({ output: `the screen tool failed: ${err}` }));\n'
    '    setCaption("");\n'
    '    return { output: seen.output };\n'
    '  }\n'
)

SKYDIVE_HTML = """  <!-- rodd: skydive switch — the mode's state is always in sight while the screen can be looked at;
       every bottom-left control shares one dock and the wake badge takes its own right-hand slot,
       so the switch, the ask buttons, the camera chip and the wake badge never overlap -->
  <div id="rodd-bottom-bar">
    <div id="rodd-bottom-dock">
      <span id="rodd-skydive-ask" hidden><button type="button" data-yes="1">Yes, do that step</button><button type="button" data-yes="0">No, stop</button></span>
      <div id="rodd-bottom-row">
        <button id="rodd-skydive" type="button" hidden aria-pressed="false" title="Let Vár look at your screen, point, and act when you ask (Escape stops)">Skydive: off</button>
      </div>
    </div>
    <div id="rodd-bottom-right"></div>
  </div>
  <style>
    #rodd-bottom-bar { position: fixed; left: 14px; right: 14px; bottom: 14px; z-index: 2147483000; display: flex;
      flex-wrap: wrap; align-items: flex-end; justify-content: space-between; gap: 8px; pointer-events: none; }
    #rodd-bottom-bar > * { pointer-events: auto; }
    #rodd-bottom-dock { display: flex; flex-direction: column; align-items: flex-start; gap: 8px; min-width: 0; }
    #rodd-bottom-row { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
    #rodd-bottom-right { display: flex; align-items: center; gap: 8px; margin-left: auto; }
    #rodd-skydive { font: 600 12px/1 var(--font, system-ui);
      padding: 8px 12px; border-radius: 999px; border: 1px solid rgba(201,151,63,.45); background: rgba(14,12,9,.85); color: #e8dcc4; cursor: pointer; }
    #rodd-skydive[aria-pressed="true"] { background: #c9973f; color: #0e0c09; }
    #rodd-skydive-ask { display: flex; gap: 8px; }
    #rodd-skydive-ask[hidden] { display: none; }
    #rodd-skydive-ask button { font: 600 13px/1 var(--font, system-ui); padding: 9px 14px; border-radius: 999px; border: 1px solid #c9973f; background: #0e0c09; color: #e8dcc4; cursor: pointer; }
    /* the camera self-view sits above the whole bottom bar instead of behind its buttons */
    body.rodd-skydive-available .cam-pip { bottom: calc(14px + var(--rodd-bar-h, 30px) + 12px); }
  </style>
  <script>
  (function () {
    var bar = document.getElementById("rodd-bottom-bar");
    var dockRow = document.getElementById("rodd-bottom-row"), camShow = document.getElementById("rodd-cam-show");
    var right = document.getElementById("rodd-bottom-right");
    if (dockRow && camShow && camShow.parentElement !== dockRow) dockRow.appendChild(camShow);
    function seatWake() {
      var w = document.getElementById("rodd-wake");
      if (w && right && w.parentElement !== right) {
        w.style.position = "static"; w.style.right = "auto"; w.style.bottom = "auto";
        right.appendChild(w);
      }
    }
    function measure() {
      var h = bar ? Math.ceil(bar.getBoundingClientRect().height) : 0;
      document.body.style.setProperty("--rodd-bar-h", h + "px");
    }
    seatWake();
    new MutationObserver(seatWake).observe(document.body, { childList: true });
    if (bar && window.ResizeObserver) new ResizeObserver(measure).observe(bar);
    addEventListener("resize", measure);
    var api = window.roddSkydive, b = document.getElementById("rodd-skydive");
    if (!api || !b) { measure(); return; }
    var ask = document.getElementById("rodd-skydive-ask");
    function paint(s) {
      b.hidden = !s.available;
      ask.hidden = !(s.available && s.asking);
      document.body.classList.toggle("rodd-skydive-available", !!s.available);
      document.body.classList.toggle("rodd-skydive-asking", !!(s.available && s.asking));
      b.setAttribute("aria-pressed", s.on ? "true" : "false");
      b.textContent = s.on ? (s.busy ? "Skydive: looking…" : "Skydive: watching — click to stop") : "Skydive: off — click to watch";
      requestAnimationFrame(measure);
    }
    ask.addEventListener("click", function (e) { if (e.target.dataset.yes) api.answer(e.target.dataset.yes === "1"); });
    api.onState(paint);
    api.state().then(paint);
    b.addEventListener("click", function () { api.tool("skydive_mode", { on: b.getAttribute("aria-pressed") !== "true" }); });
  })();
  </script>
"""


def patch_main() -> None:
    p = UI / "main.js"
    s = p.read_text()
    if "HOUSE_TOOLS" not in s:
        anchor = "const STORAGE_KEYS = {"
        s = s.replace(anchor, HOUSE_TOOLS_JS + "\n" + anchor, 1)
        s = s.replace("  if (toolsEnabled.camera_snapshot) defs.push(TOOL_DEFS.camera_snapshot);",
                      "  if (toolsEnabled.camera_snapshot) defs.push(TOOL_DEFS.camera_snapshot);\n"
                      "  for (const t of HOUSE_TOOLS) defs.push(t);", 1)
        s = s.replace('  if (DEBUG) console.debug(`[tool] run name=${name}',
                      '  if (!["web_search", "camera_snapshot"].includes(name)) {\n'
                      '    const house = await runHouseTool(name, args).catch((err) => ({ output: `the toolbox refused: ${err}` }));\n'
                      '    return { output: house.output };\n'
                      '  }\n'
                      '  if (DEBUG) console.debug(`[tool] run name=${name}', 1)
    # plan 275: web_search is a HOUSE tool (SearXNG); the vendor's own one needed a Google key that was never set
    s = s.replace("  if (toolsEnabled.web_search) defs.push(TOOL_DEFS.web_search);\n", "", 1)
    s = s.replace("  if (toolsEnabled.web_search && searchAvailable()) defs.push(TOOL_DEFS.web_search);\n", "", 1)
    s = s.replace('  if (!["web_search", "camera_snapshot"].includes(name)) {', '  if (!["camera_snapshot"].includes(name)) {', 1)
    # plan 275: while a house tool runs, the window says what she is doing (the mind may call a tool in silence)
    if "rodd: working caption" not in s:
        s = s.replace('    const house = await runHouseTool(name, args).catch((err) => ({ output: `the toolbox refused: ${err}` }));\n'
                      '    return { output: house.output };',
                      '    // rodd: working caption\n'
                      '    const doing = { todo_list: "Reading your to-do…", todo_add: "Adding to your to-do…", todo_done: "Ticking it off…",\n'
                      '      read_mail: "Reading your mail…", read_calendar: "Looking at your calendar…", search_home: "Searching your files…",\n'
                      '      read_home_file: "Reading the file…", recall: "Remembering…", web_search: "Searching the web…", plans: "Reading the plans…", seats: "Looking at the workers…" }[name]\n'
                      '      || `Working: ${name.replace(/_/g, " ")}…`;\n'
                      '    setCaption(doing, "muted");\n'
                      '    const house = await runHouseTool(name, args).catch((err) => ({ output: `the toolbox refused: ${err}` }));\n'
                      '    setCaption("");\n'
                      '    return { output: house.output };', 1)
    # plan 433: Skydive mode — its tools join the session and run in the window's own process
    if "rodd: skydive" not in s:
        s = s.replace("const STORAGE_KEYS = {", SKYDIVE_JS + "\nconst STORAGE_KEYS = {", 1)
        s = s.replace("  for (const t of HOUSE_TOOLS) defs.push(t);",
                      "  for (const t of HOUSE_TOOLS) defs.push(t);\n  for (const t of SKYDIVE_TOOLS) defs.push(t);", 1)
        s = s.replace('  if (!["camera_snapshot"].includes(name)) {', SKYDIVE_RUN + '  if (!["camera_snapshot"].includes(name)) {', 1)
    if "SKYDIVE?.heard" not in s:
        s = s.replace("    chat.onTranscript(d);\n",
                      "    chat.onTranscript(d);\n    if (d && d.role === 'user') SKYDIVE?.heard(d.text, d.partial).catch(() => {});\n", 1)
    # plan 271: a failure is a sentence and one action, never `[object Event]`
    if "roddWhy" not in s:
        s = s.replace('import { $, truncateError, DEBUG } from "./ui/dom.js";',
                      'import { $, truncateError, DEBUG } from "./ui/dom.js";\nimport { roddWhy, sayWhy, recover, postLoss, noteFatalDuringRecovery } from "./why.js";', 1)
        s = s.replace('  const message = err instanceof Error ? err.message : String(err);\n  try {\n    await teardown();',
                      '  if (noteFatalDuringRecovery()) { try { await teardown(); } catch {} return; }\n'
                      '  const why = await roddWhy(err);\n  const message = sayWhy(why);\n  try {\n    await teardown();', 1)
        # plan 259 B2e: the stream is re-opened in place, the loss said in words with the time, one record
        s = s.replace('    setCaption(truncateError(message), "error");\n  }\n}',
                      '    setCaption(truncateError(message), "error");\n  }\n'
                      '  void recover({ err, why, restart: () => doStart(), say: (t, k) => setCaption(t, k), post: postLoss });\n}', 1)
        s = s.replace('  micStream = await navigator.mediaDevices.getUserMedia(micConstraints());\n  return micStream;',
                      '  micStream = await navigator.mediaDevices.getUserMedia(micConstraints());\n'
                      '  // the device vanishing under a live call ends the track: that is a loss to name and re-open\n'
                      '  for (const t of micStream.getAudioTracks()) {\n'
                      '    t.addEventListener("ended", () => { if (micStream) void onFatalError(new Error("microphone stream lost (track ended)")); });\n'
                      '  }\n  return micStream;', 1)
        s = s.replace('    console.warn("[main] server error (non-fatal):", msg);',
                      '    console.warn("[main] server error (non-fatal):", msg);\n'
                      '    if (/\\b(400|401|403|404|500)\\b|api key|model not found/i.test(msg)) {\n'
                      '      void roddWhy(detail.error).then((w) => setCaption(sayWhy(w), "error"));\n'
                      '    }', 1)
    s = re.sub(r'const DEFAULT_VOICE = "[^"]*";', 'const DEFAULT_VOICE = "af_nicole";', s, count=1)
    # the shipped briefs, recognised by their own opening line: an upgrade reaches a default
    # and never a sentence he wrote (the old gate restored the field only when it still
    # contained "Skírnir", which silently threw his own edits away)
    if "SHIPPED_BRIEF_HEADS" not in s:
        heads = (
            'const SHIPPED_BRIEF_HEADS = [\n'
            "  \"You are Skírnir, the Allfather's voice in Ymir\",\n"
            '  "You are Nanna, the one who answers in Rödd",\n'  # legacy-id: the name before Vár, still recognised as a shipped brief
            '  "You are Vár, the one who answers in Rödd",\n'
            '];\n'
        )
        s = s.replace('const DEFAULT_VOICE = "af_nicole";', heads + 'const DEFAULT_VOICE = "af_nicole";', 1)
    s = re.sub(r'const DEFAULT_INSTRUCTIONS = ".*?";',
               'const DEFAULT_INSTRUCTIONS = ' + repr(HOUSE_BRIEF) + ';', s, count=1, flags=re.S)
    # His words are kept verbatim; only a SHIPPED brief is replaced, recognised by its own
    # opening line. Two older shapes are mended too: the plain one-liner, and the
    # `/Skírnir|Skirnir/` gate that silently threw away every edit he made.
    keep_his_words = ('    instructions: (() => {\n'
                      '      const saved = localStorage.getItem(STORAGE_KEYS.instructions) || "";\n'
                      '      return SHIPPED_BRIEF_HEADS.some((h) => saved.startsWith(h)) || saved.trim() === ""\n'
                      '        ? DEFAULT_INSTRUCTIONS : saved;\n'
                      '    })(),')
    s = s.replace('    instructions: localStorage.getItem(STORAGE_KEYS.instructions) || DEFAULT_INSTRUCTIONS,',
                  keep_his_words)
    _head = "    instructions: (() => {"
    _tail = "\n    })(),"
    s = re.sub(re.escape(_head) + r".*?" + re.escape(_tail), lambda m: keep_his_words, s,
               count=1, flags=re.S)
    # plan 275 S22: hold to talk — the microphone is closed between turns; holding opens it
    if "rodd: hold to talk" in s:
        # an update brings the newest hold-to-talk block (its default moved to off on 2026-11-12)
        s = re.sub(r"\n// rodd: hold to talk.*?window\.__roddPTT = [^\n]*\n", lambda _m: PTT_JS, s, count=1, flags=re.S)
    else:
        s = s.replace('micBtn.addEventListener("click", () => {\n  if (!micStream || !client) return;',
                      'micBtn.addEventListener("click", () => {\n  if (!micStream || !client) return;\n  if (pttOn()) return;   // hold to talk owns the button', 1)
        s = s.replace("  client = c;\n  c.setMuted(micMuted || userAudioReplaying);",
                      "  client = c;\n  if (pttOn()) { micMuted = true; micBtn.classList.add(\"muted\"); }\n  c.setMuted(micMuted || userAudioReplaying);", 1)
        s = s.replace('stopBtn.addEventListener("click", async () => {', PTT_JS + '\nstopBtn.addEventListener("click", async () => {', 1)
    # plan 275 (2026-11-12): one press of the orb is one session, kept as a memory when it ends.
    # plan 451 part 5: it is kept AS IT GOES, a lost line re-opens with its last turns, and an old one can be continued.
    if "rodd: continue" not in s:
        old = re.search(r"// rodd: sessions .*?window\.addEventListener\('beforeunload', roddSessionEnd\);\n", s, flags=re.S)
        if old:   # a face built before plan 451: the old block gives way to the new one
            s = s[:old.start()] + SESSIONS_JS + s[old.end():]
        else:
            s = s.replace("async function teardown() {", SESSIONS_JS + "\nasync function teardown() {", 1)
        if "async function teardown() {\n  roddSessionEnd();" not in s:
            s = s.replace("async function teardown() {", "async function teardown() {\n  roddSessionEnd();", 1)
        s = s.replace('import { $, truncateError, DEBUG } from "./ui/dom.js";',
                      'import { $, truncateError, DEBUG } from "./ui/dom.js";\n'
                      'import { primeEvents, createRecord, addLine, payload as roddPayload, mountMenu, SAVE_EVERY_MS } from "./sessions.js";', 1)
        if "    roddSessionLine(d);\n" not in s:
            s = s.replace("    chat.onTranscript(d);\n", "    chat.onTranscript(d);\n    roddSessionLine(d);\n", 1)
        if "  roddSessionStart();\n" not in s:
            s = s.replace("  client = c;\n", "  client = c;\n  roddSessionStart();\n", 1)
        s = s.replace("    await c.connect();\n  } catch (err) {", "    await c.connect();\n    roddSessionPrime(c);\n  } catch (err) {", 1)
    # plan 275 (2026-11-12): every session's brief carries the real date and time — she greeted him "good morning"
    # at eleven at night, because she was never told the time
    s = s.replace("    instructions: withNow(inputInstructions.value.trim() || DEFAULT_INSTRUCTIONS),",
                  "    instructions: inputInstructions.value.trim() || DEFAULT_INSTRUCTIONS,", 1)
    if "rodd: the time" in s and "instructions: withNow(settings.instructions),\n" not in s:
        s = s.replace("    instructions: settings.instructions,\n", "    instructions: withNow(settings.instructions),\n", 1)
    if "rodd: the time" not in s:
        s = s.replace("const STORAGE_KEYS = {",
                      "// rodd: the time — the brief always opens with the real date and time, his own zone\n"
                      "function withNow(text) {\n"
                      "  const d = new Date();\n"
                      "  const h = d.getHours();\n"
                      "  const part = h < 5 || h >= 22 ? \"night\" : h < 12 ? \"morning\" : h < 18 ? \"afternoon\" : \"evening\";\n"
                      "  const when = d.toLocaleString(\"en-GB\", { weekday: \"long\", day: \"numeric\", month: \"long\", year: \"numeric\", hour: \"2-digit\", minute: \"2-digit\", timeZoneName: \"short\" });\n"
                      "  return `Right now it is ${when} — ${part}. Use this for the time and the day; call the now tool if the conversation runs long.\\n\\n` + text + (typeof roddTalk !== \"undefined\" && roddTalk.brief ? \"\\n\\n\" + roddTalk.brief : \"\");\n"
                      "}\n\nconst STORAGE_KEYS = {", 1)
        # the time goes to the SESSION (at connect and on every update), never into the saved settings,
        # where it would freeze one stale time into his brief
        s = s.replace("    instructions: settings.instructions,\n", "    instructions: withNow(settings.instructions),\n", 1)
        s = s.replace("client.updateSession({ voice: settings.voice, instructions: settings.instructions });",
                      "client.updateSession({ voice: settings.voice, instructions: withNow(settings.instructions) });", 1)
    # 2026-12-15: a message for her wakes her (patch/wake.js); a turn the wake starts may only read
    if "rodd: wake" not in s:
        s = s.replace('import { roddWhy,', 'import { startWake } from "./wake.js";\nimport { roddWhy,', 1)
        s = s.replace("body: JSON.stringify({ name, arguments: args }),",
                      "body: JSON.stringify({ name, arguments: args, woken: roddWake.woken() }),", 1)
        s = s.replace("loadHouseTools();\n",
                      "loadHouseTools();\n"
                      "// rodd: wake\n"
                      "const roddWake = startWake({ toolbox: TOOLBOX, getClient: () => client, say: (t) => setCaption(t, \"muted\") });\n", 1)
    s = s.replace('role === "user" ? "You" : "Assistant"', 'role === "user" ? "Allfather" : "Vár"')
    s = s.replace("camera_snapshot: raw.camera_snapshot ?? true", "camera_snapshot: raw.camera_snapshot ?? true")
    # 2026-12-06: one window holds ONE session. Measured 2026-12-05: one window held two realtime sockets to the
    # engine (two pipelines answered the same words, and mute silenced only one of two microphones). The recovery
    # path calls doStart() without a teardown, and client.close() does not stop the microphone tracks — only
    # teardown() does. So a start first tears down any live session, and the assignment closes a client that a
    # second, racing start left behind.
    if "rodd: one session" not in s:
        s = s.replace("async function doStart(audioContext = null) {\n",
                      "async function doStart(audioContext = null) {\n"
                      "  // rodd: one session — a start first ends any session still open in this window\n"
                      "  if (client) { try { await teardown(); } catch (err) { console.warn(\"[rodd] teardown before start:\", err); } }\n", 1)
        s = s.replace("  client = c;\n",
                      "  if (client && client !== c) { const stray = client; client = null; void stray.close().catch(() => {}); }\n"
                      "  client = c;\n", 1)
    # plan 433 (2026-12-24): sleep pauses the live conversation instead of pressing Stop
    if "rodd: sleep-awake" not in s:
        for old, new, name in (
            ("let micMuted = false;\n",
             "let micMuted = false;\nlet roddSleeping = false;   // rodd: sleep-awake — sleeping mutes the capture path, never ends the session\n",
             "micMuted"),
            ("function syncMicMuteState() {\n  const muted = micMuted || userAudioReplaying;",
             "function syncMicMuteState() {\n  const muted = roddSleeping || micMuted || userAudioReplaying;",
             "syncMicMuteState"),
            ('import { roddWhy,',
             'import { createSleepWake } from "./sleep.js";\nimport { roddWhy,',
             "import"),
        ):
            if s.count(old) != 1:
                raise SystemExit(f"patch-ui: main.js has {s.count(old)} of the sleep-awake anchor {name} — the face moved")
            s = s.replace(old, new, 1)
        anchor = "window.addEventListener('beforeunload', roddSessionEnd);\n"
        if s.count(anchor) != 1:
            raise SystemExit(f"patch-ui: main.js has {s.count(anchor)} of the sessions tail anchor — the face moved")
        s = s.replace(anchor, anchor + SLEEP_WAKE_JS, 1)
    p.write_text(s)


SLEEP_WAKE_JS = r"""
// rodd: sleep-awake (plan 433) — sleep pauses the live conversation instead of pressing Stop, so "Hey Vár" wakes
// the same session; the realtime client, microphone stream and conversation record stay open through the switch.
const roddSleep = createSleepWake({
  getClient: () => client,
  getState: () => currentState,
  setSleeping: (v) => { roddSleeping = !!v; syncMicMuteState(); micBtn.classList.toggle("muted", roddSleeping || micMuted); },
  caption: (text, kind) => setCaption(text, kind || "muted"),
  start: () => { void doStart().catch(handleStartError); },
});
window.__roddWake = roddSleep;
"""


NO_STALE_MARK = "# rodd: never a stale face"
NO_STALE = '''
# rodd: never a stale face (plan 275, 2026-11-13). Electron kept the face's files in its HTTP cache, so an update to
# main.js, house.css or ember.js stayed hidden behind the old copies until the cache was cleared by hand. `no-cache`
# makes the window ask on every load; an unchanged file costs one 304, a changed one arrives at once.
@app.middleware("http")
async def _rodd_no_stale(request, call_next):
    response = await call_next(request)
    if not request.url.path.startswith("/api/"):
        response.headers["Cache-Control"] = "no-cache"
    return response
'''


SEE_MARK = "# rodd: the phone's eyes and ears"
SEE = '''
# rodd: the phone's eyes and ears (plan 420). /api/see holds the newest screen frame IN MEMORY and asks a mind that
# can see; /api/hear turns a short recording into words. Both live in see.py beside this file and sit behind the
# same hall login as the page. Mounted before the static files, so "/" never shadows them.
from see import router as _rodd_see  # noqa: E402
app.include_router(_rodd_see)
'''


def patch_server() -> None:
    p = UI / "server.py"
    s = p.read_text()
    anchor = 'app = FastAPI(title="s2s-demo")\n'
    if anchor not in s:
        print("patch-ui: server.py has no FastAPI app line — the face may be served stale", file=sys.stderr)
        return
    if NO_STALE_MARK not in s:
        s = s.replace(anchor, anchor + NO_STALE, 1)
    if SEE_MARK not in s:
        s = s.replace(anchor, anchor + SEE, 1)
    p.write_text(s)


# 2026-12-24: the engine-status line is gone at the Allfather's word — the window no longer says which engine
# answers. patch_client() also strips the old case from a face dressed before this.
ENGINE_CASE = '      case "ymir.engine": {'


SESSIONS_JS = r"""// rodd: sessions — one press of the orb is one session, kept in the home AS IT GOES (plan 451 part 5)
// rodd: continue — a lost line re-opens with its last turns; "Continue an old conversation" picks an old one
var roddSession = null;
var roddResume = null;      // the conversation this line continues: picked from the menu, or carried over a lost line
var roddSaveTimer = 0;
var roddByHand = false;     // Stop / Restart conversation: the next line is a NEW conversation
var roddTalk = { host: "", brief: "" };   // the arm holder he has chosen to talk to (plan 451 part 6)
const RODD_CARRY = "rodd.carry";
const roddNow = () => new Date().toISOString();
function roddCarried() { try { return JSON.parse(sessionStorage.getItem(RODD_CARRY) || "null"); } catch { return null; } }
function roddSessionStart() {
  roddResume = roddResume || roddCarried();
  const resuming = roddResume && roddResume.turns && roddResume.turns.length ? roddResume : null;
  roddSession = createRecord({ resume: resuming, uuid: () => (crypto.randomUUID ? crypto.randomUUID() : String(Date.now())), nowIso: roddNow });
  if (resuming && !resuming.shown) {   // his earlier words go back in the history panel, so the page shows what the engine is told
    resuming.shown = true;
    for (const t of resuming.turns) { try { chat._appendHistMsg(t.who === "Allfather" ? "user" : "assistant", t.text, false); } catch {} }
  }
}
function roddSessionSave() {
  clearTimeout(roddSaveTimer);
  if (!roddSession || !roddSession.turns.length) return;
  const body = JSON.stringify(roddPayload(roddSession, roddNow));
  try { fetch(TOOLBOX + '/session', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body, keepalive: true }); } catch {}
}
function roddSessionLine(d) {
  if (!addLine(roddSession, d, roddNow)) return;
  clearTimeout(roddSaveTimer);
  roddSaveTimer = setTimeout(roddSessionSave, SAVE_EVERY_MS);
}
function roddSessionEnd() {
  roddSessionSave();
  const sess = roddSession; roddSession = null; roddResume = null;
  // a line that was lost (not ended by hand) carries its record to the re-open; a stop begins afresh
  try {
    if (sess && sess.turns.length && !roddByHand) sessionStorage.setItem(RODD_CARRY, JSON.stringify({ id: sess.id, started: sess.started, title: sess.title, turns: sess.turns }));
    else sessionStorage.removeItem(RODD_CARRY);
  } catch {}
  roddByHand = false;
}
function roddSessionPrime(c) {   // the engine is handed the last turns again: it answers with the conversation's context
  const turns = roddSession && roddSession.turns;
  if (!turns || !turns.length) return;
  for (const e of primeEvents(turns)) { try { c._transport?.sendEvent(e); } catch {} }
}
function roddHandEnd() { roddByHand = true; try { sessionStorage.removeItem(RODD_CARRY); } catch {} }
async function roddContinue(conversation) {   // "Continue an old conversation": end this line by hand, open the picked one
  if (client) { roddHandEnd(); await teardown(); }
  roddResume = conversation;
  try { sessionStorage.removeItem(RODD_CARRY); } catch {}
  document.getElementById("main-circle")?.click();
}
function roddMountMenu() {
  mountMenu({ doc: document, toolbox: TOOLBOX, onContinue: roddContinue, onTalk: (state) => {
    roddTalk = { host: state.host || "", brief: state.brief || "" };
    try { client?.updateSession({ instructions: withNow(settings.instructions) }); } catch {}
  } });
}
window.addEventListener('beforeunload', roddSessionEnd);
"""


def patch_client() -> None:
    p = UI / "s2s-realtime-client.js"
    s = p.read_text()
    start = s.find(ENGINE_CASE)
    if start != -1:
        end = s.find("\n      }\n", start)
        if end != -1:
            s = s[:start] + s[end + len("\n      }\n"):]
            p.write_text(s)


KEEP_MARK = "rodd: keep every box"


def keep_edits(s: str, edits: list, name: str) -> str:
    """Each anchor must be there exactly once: a face that moved on is a failed build, never a box that fades again."""
    for old, new in edits:
        if s.count(old) != 1:
            raise SystemExit(f"patch-ui: {name} has {s.count(old)} of the keep-the-boxes anchor {old[:60]!r}")
        s = s.replace(old, new, 1)
    return s


def patch_chat() -> None:
    """Every box holding words stays until the conversation is ended (patch/keep.js); only the empty
    "Listening…" / "Sending voice…" placeholder still times out."""
    p = UI / "ui" / "chat.js"
    s = p.read_text()
    if KEEP_MARK in s:
        return
    evict = ('    if (visible.length > 3) {\n'
             '      this._dismissBubble(visible.find((b) => b !== this._activeUserBubble) ?? visible[0]);\n'
             '    }\n')
    visible = ('    const visible = /** @type {HTMLElement[]} */ ([...this._bubbleStack.querySelectorAll(".bubble:not(.out)")]);\n')
    s = keep_edits(s, [
        # no cap of three: the stack scrolls instead
        (visible + evict, f"    // {KEEP_MARK}: the stack scrolls, nothing is evicted\n"),
        # the reaper sees only placeholders
        (visible + "    let nextWake = Infinity;\n",
         visible.replace(".bubble:not(.out)", ".bubble.voice:not(.out)") + "    let nextWake = Infinity;\n"),
        ('this._bubbleStack.querySelector(".bubble:not(.out)")', 'this._bubbleStack.querySelector(".bubble.voice:not(.out)")'),
        # a lost socket drops the placeholders and leaves the words
        ('      if (this._activeUserBubble) this._dismissBubble(this._activeUserBubble);\n'
         '      for (const { bubble } of this._asstByResp.values()) this._dismissBubble(bubble);\n',
         '      for (const b of this._bubbleStack.querySelectorAll(".bubble.voice")) this._dismissBubble(/** @type {HTMLElement} */ (b));\n'),
        # opened timings stay open when the row's timings are drawn again
        ('    hist.querySelector(".hist-timings")?.remove();\n',
         '    const old = /** @type {HTMLDetailsElement | null} */ (hist.querySelector(".hist-timings"));\n'
         '    details.open = !!old?.open;\n'
         '    old?.remove();\n'),
    ], "ui/chat.js")
    p.write_text(s)


def patch_keep_main() -> None:
    p = UI / "main.js"
    s = p.read_text()
    if KEEP_MARK in s:
        return
    s = keep_edits(s, [
        ('import { ChatView } from "./ui/chat.js";',
         'import { ChatView } from "./ui/chat.js";\nimport { keepConversation } from "./keep.js";  // ' + KEEP_MARK),
        # a start clears only after an ended conversation — never on an automatic re-open
        ('  chat.clear();\n  chat.reset();\n  setState("connecting");',
         '  keeper.begin(chat);\n  chat.reset();\n  setState("connecting");'),
        ('    if (client) await teardown();\n    await doStart(audioContext);',
         '    keeper.end();\n    if (client) await teardown();\n    await doStart(audioContext);'),
        ('stopBtn.addEventListener("click", async () => {\n  await teardown();',
         'stopBtn.addEventListener("click", async () => {\n  keeper.end();\n  await teardown();'),
        ('chat.renderEmptyState();\ninitGateArc();',
         'chat.renderEmptyState();\nconst keeper = keepConversation();\nkeeper.restore();\n'
         'const roddKeeperEnd = keeper.end; keeper.end = () => { roddKeeperEnd(); roddHandEnd(); };\nroddMountMenu();\ninitGateArc();'),
    ], "main.js")
    p.write_text(s)


def main() -> int:
    if not (UI / "index.html").is_file():
        print(f"patch-ui: no UI at {UI} — run setup.sh first", file=sys.stderr)
        return 2
    for name in ("house.css", "ember.js", "why.js", "see.py", "keep.js", "wake.js", "sessions.js", "sleep.js"):
        shutil.copy2(HERE / name, UI / name)
    # the phone's Skydive door runs the shared core (plan 433); the desktop half gives it the road config
    shutil.copytree(HERE.parent / "skydive", UI / "skydive", dirs_exist_ok=True)
    patch_html()
    patch_main()
    patch_client()
    patch_chat()
    patch_keep_main()
    patch_server()
    print(f"patch-ui: {UI} dressed as Rödd")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
