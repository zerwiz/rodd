// keep.js — every chat box stays put until the conversation is ended by hand (2026-12-14, asked by voice:
// "nothing collapses or clears while we are still talking").
//
// A conversation begins at the first start and ends ONLY at the stop button or "Restart conversation". A lost
// socket, a lowered engine, an automatic re-open and a reload of the face are all the same conversation.
// Copied into ui/ by patch-ui.py; ui/chat.js no longer expires or evicts a box that holds words.
const KEY = "rodd.conversation";

export function createKeeper({ history, stack, store }) {
  let ended = !store.getItem(KEY);
  let pinned = true;   // follow the newest box, until the reader scrolls up to an older one

  const save = () => {
    if (ended) return;
    // a snapshot's data URL would fill the store; the picture stays on screen, only the copy drops it
    const slim = (html) => html.replace(/ src="(data|blob):[^"]*"/g, "");
    try { store.setItem(KEY, JSON.stringify({ history: slim(history.innerHTML), stack: slim(stack.innerHTML) })); }
    catch (err) { console.warn("[rodd] the conversation could not be kept across a reload:", err); }
  };

  return {
    save,
    follow() { if (pinned) stack.scrollTop = stack.scrollHeight; },
    scrolled() { pinned = stack.scrollHeight - stack.scrollTop - stack.clientHeight < 24; },

    /** called by every start: clears only when the last conversation was ended */
    begin(chat) {
      if (!ended) return false;
      chat.clear();
      stack.replaceChildren();
      ended = false; pinned = true;
      save();
      return true;
    },

    /** the stop button: the orb's boxes fade; the history panel keeps the words until the next conversation */
    end() {
      ended = true;
      store.removeItem(KEY);
      for (const el of [...stack.querySelectorAll(".bubble")]) {
        el.classList.remove("in");
        el.classList.add("out");
        setTimeout(() => el.remove(), 400);
      }
    },

    /** after a reload of the face mid-conversation, put the boxes back */
    restore() {
      if (ended) return false;
      let kept;
      try { kept = JSON.parse(store.getItem(KEY)); } catch { return false; }
      if (!kept) return false;
      if (kept.history) history.innerHTML = kept.history;
      if (kept.stack) stack.innerHTML = kept.stack;
      // a recording and a half-heard turn died with the old page
      for (const el of [...history.querySelectorAll(".hist-audio")]) el.remove();
      for (const el of [...stack.querySelectorAll(".bubble.voice, .bubble.out")]) el.remove();
      for (const el of [...stack.querySelectorAll(".bubble")]) el.classList.add("in");
      // restored tool rows lost their click handlers
      for (const head of [...history.querySelectorAll(".hist-tool-header")]) {
        head.addEventListener("click", () => {
          const open = head.getAttribute("aria-expanded") === "true";
          head.setAttribute("aria-expanded", String(!open));
          head.nextElementSibling?.classList.toggle("open", !open);
        });
      }
      return true;
    },
  };
}

/** wire a keeper to the page */
export function keepConversation() {
  const history = document.getElementById("chat-history");
  const stack = document.getElementById("bubble-stack");
  const keeper = createKeeper({ history, stack, store: window.sessionStorage });
  const watch = { childList: true, subtree: true, characterData: true, attributes: true };
  new MutationObserver(() => keeper.save()).observe(history, watch);
  new MutationObserver(() => { keeper.save(); keeper.follow(); }).observe(stack, watch);
  stack.addEventListener("scroll", () => keeper.scrolled(), { passive: true });
  return keeper;
}
