// session.mjs — the mode itself: off by default, look and point behind the walls, stop at once. The platform is
// injected (see PROTOCOL.md):
//   platform.context()                     → the context walls.mjs reads
//   platform.capture(signal)               → { mime, data (base64), width, height, screen }
//   platform.scrub?(frame)                 → { frame } or { refused: reason }
//   platform.draw(marks, frame) / clear()
//   platform.log?(entry)                   one line per act: what, where, why — never the picture
import { checkWalls } from './walls.mjs';
import { ask } from './model.mjs';

export class Skydive {
  constructor({ platform, roads, deny = [], fetchImpl, now = () => Date.now(), minGapMs = 1000, sessionId = '' }) {
    Object.assign(this, { platform, roads, deny, fetchImpl, now, minGapMs, sessionId });
    this.on = false;
    this.last = 0;
    this.running = null;
    this.listeners = new Set();
  }

  onChange(fn) { this.listeners.add(fn); return () => this.listeners.delete(fn); }
  emit() { for (const fn of this.listeners) fn({ on: this.on, busy: !!this.running }); }

  async setMode(on) {
    this.on = !!on;
    if (!this.on) await this.stop();
    await this.platform.mode?.(this.on);
    this.log({ what: this.on ? 'mode on' : 'mode off' });
    this.emit();
    return this.on;
  }

  /** Stop whatever is under way and take the drawing off the screen. */
  async stop() {
    this.running?.abort();
    this.running = null;
    await this.platform.clear();
    this.emit();
  }

  log(entry) { try { this.platform.log?.(entry); } catch { /* a log that fails never breaks the act */ } }

  async guard() {
    let context;
    try { context = await this.platform.context(); } catch { context = null; }
    return { context, verdict: checkWalls(context, this.deny) };
  }

  refusal(verdict, question) {
    this.log({ what: 'refused', why: verdict.kind, question });
    return { ok: false, refused: verdict.kind, answer: verdict.reason };
  }

  /** Look at the screen and answer; with `point`, draw on what was asked for. */
  async look(question, { point = false } = {}) {
    if (!this.on) return { ok: false, refused: 'off', answer: 'Skydive mode is off. Ask to watch the screen first.' };
    this.running?.abort();
    const run = new AbortController();
    this.running = run;
    this.emit();
    try {
      const wait = this.last + this.minGapMs - this.now();
      if (wait > 0) await new Promise((r) => setTimeout(r, wait));
      let guard = await this.guard();
      if (!guard.verdict.ok) return this.refusal(guard.verdict, question);
      await this.platform.clear();
      if (run.signal.aborted) return stopped();
      let frame = await this.platform.capture(run.signal);
      this.last = this.now();
      if (this.platform.scrub) {
        const judged = await this.platform.scrub(frame);
        if (judged.refused) return this.refusal({ kind: 'screen-text', reason: judged.refused }, question);
        frame = judged.frame;
      }
      // the screen may have changed while the picture was taken: check again right before it leaves
      guard = await this.guard();
      if (!guard.verdict.ok) return this.refusal(guard.verdict, question);
      if (run.signal.aborted) return stopped();
      const reply = await ask(this.roads, { question, context: guard.context, frame, point },
        { fetchImpl: this.fetchImpl, signal: run.signal, sessionId: this.sessionId });
      if (run.signal.aborted) return stopped();
      if (point && reply.marks.length) await this.platform.draw(reply.marks, frame);
      this.log({ what: point ? 'point' : 'look', where: guard.context.active?.app || '', why: question, road: reply.road, marks: reply.marks.length });
      return { ok: true, answer: reply.answer, marks: reply.marks, road: reply.road };
    } catch (err) {
      if (run.signal.aborted) return stopped();
      this.log({ what: 'failed', why: err.message });
      return { ok: false, refused: 'failed', answer: `I could not look: ${err.message}` };
    } finally {
      if (this.running === run) this.running = null;
      this.emit();
    }
  }
}

const stopped = () => ({ ok: false, refused: 'stopped', answer: 'Stopped.' });
