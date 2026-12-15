# 2026-12-15 · rodd: Skydive mode on another machine, and a yes that cannot be her own echo

**What:** `screen_look`, `screen_point` and `screen_do` take a configured machine; it runs `skydive/desktop/cli.mjs`
there over SSH. A yes must now be a whole short answer, and her question no longer contains one.

**Why:** the same mode on every machine; and a microphone near a speaker could have heard her ask and confirmed.

**How it is held:** only configured names; the request travels on stdin; the other machine's walls apply; closing the
pipe stops it. Tests: `node --test tests/*.test.mjs` (the SSH child is faked).
