// ocr.mjs — the frame is read HERE, on this machine, before it may leave: a sign-in form refuses it, and anything
// shaped like a key or token is blacked out. Tesseract's TSV in, boxes out.
import { judgeText } from '../core/walls.mjs';
import { run } from './exec.mjs';

export function parseTsv(tsv) {
  return String(tsv).split('\n').slice(1).map((line) => line.split('\t'))
    .filter((f) => f.length >= 12 && f[0] === '5' && f[11].trim())
    .map((f) => ({ x: +f[6], y: +f[7], w: +f[8], h: +f[9], text: f[11].trim() }));
}

export function blankArgs(boxes) {
  return boxes.flatMap((b) => ['-draw', `rectangle ${b.x - 3},${b.y - 3} ${b.x + b.w + 3},${b.y + b.h + 3}`]);
}

export async function scrubFrame(frame, { exec = run } = {}) {
  const bytes = Buffer.from(frame.data, 'base64');
  let words;
  try { words = parseTsv(await exec('tesseract', ['stdin', 'stdout', 'tsv'], { input: bytes, timeout: 8000 })); }
  catch { return { refused: 'I cannot check the picture for secrets (the local reader failed)' }; }
  const judged = judgeText(words);
  if (judged.verdict === 'refuse') return { refused: judged.reason };
  if (!judged.blank.length) return { frame };
  const out = await exec('magick', ['-', '-fill', 'black', ...blankArgs(judged.blank), 'jpeg:-'], { input: bytes });
  return { frame: { ...frame, mime: 'image/jpeg', data: out.toString('base64') } };
}
