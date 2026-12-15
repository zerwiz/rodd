// probe.mjs <port> — does the page answer? progress/readyState, then open the settings modal and answer again.
const port = process.argv[2];
const list = await (await fetch(`http://127.0.0.1:${port}/json`)).json();
const ws = new WebSocket(list[0].webSocketDebuggerUrl);
await new Promise((r) => (ws.onopen = r));
let id = 0; const wait = new Map();
ws.onmessage = (m) => { const d = JSON.parse(m.data); if (wait.has(d.id)) { wait.get(d.id)(d); wait.delete(d.id); } };
const ev = (expr, ms = 6000) => new Promise((res) => {
  const i = ++id; const t = setTimeout(() => res('HUNG (no answer in ' + ms + ' ms)'), ms);
  wait.set(i, (d) => { clearTimeout(t); res(d.result?.result?.value ?? JSON.stringify(d.result)); });
  ws.send(JSON.stringify({ id: i, method: 'Runtime.evaluate', params: { expression: expr, returnByValue: true } }));
});
console.log('readyState:', await ev('document.readyState'));
console.log('title:', await ev('document.title'));
console.log('after clicking the page\'s settings (modal mutates):', await ev(`(() => { const m = document.getElementById('settings-modal'); if (m) { m.classList.toggle('open'); m.setAttribute('data-probe', String(Date.now())); const f = m.querySelector('.field'); if (f) f.setAttribute('data-probe', '1'); } return 'answered'; })()`));
console.log('still answering:', await ev('1+1'));
ws.close();
