// hypr.mjs — what the compositor says is on the screen (Hyprland). Parsing is pure; the caller runs hyprctl.

/** The monitor a picture is taken of: the focused one. Logical size is what the overlay draws in. */
export function focusedMonitor(monitors) {
  const m = monitors.find((x) => x.focused) || monitors[0];
  if (!m) return null;
  const turned = (m.transform || 0) % 2 === 1;
  const scale = m.scale || 1;
  const w = Math.round(m.width / scale), h = Math.round(m.height / scale);
  return { name: m.name, x: m.x, y: m.y, width: turned ? h : w, height: turned ? w : h,
    workspaces: [m.activeWorkspace?.id, m.specialWorkspace?.id || null].filter((v) => v !== null && v !== undefined) };
}

/** Every window a picture of that monitor would show. */
export function visibleWindows(clients, monitor) {
  const shown = new Set(monitor.workspaces);
  return clients.filter((c) => c.mapped !== false && !c.hidden && shown.has(c.workspace?.id))
    .map((c) => ({ app: c.class || '', title: c.title || '', ...(c.at && c.size ? { x: c.at[0] - monitor.x, y: c.at[1] - monitor.y, w: c.size[0], h: c.size[1] } : {}) }));
}

/**
 * Popups are layer surfaces, not windows, so no wall sees them: they are blacked out instead. → boxes in the
 * monitor's logical pixels. A surface smaller than the screen is the popup itself; a full-height column (which stays
 * mapped when empty) is blacked out from the top, by the number of cards; an unknown number blacks out the column.
 */
export function popupBoxes(layers, monitor, count) {
  const levels = layers?.[monitor.name]?.levels || {};
  return Object.values(levels).flat().filter((l) => /notif|mako|dunst|swaync/i.test(l.namespace || '')).flatMap((l) => {
    let h = l.h;
    if (l.h >= monitor.height * 0.9) {
      if (count === 0) return [];
      if (count > 0) h = Math.min(l.h, 60 + 120 * count);
    }
    return [{ x: l.x - monitor.x, y: l.y - monitor.y, w: l.w, h }];
  });
}

/** Would a click at (x, y) land on a window of class `own`? A fullscreen window of another app hides it. */
export function hitsWindow(clients, monitor, x, y, own) {
  const shown = new Set(monitor.workspaces);
  const here = clients.filter((c) => c.mapped !== false && !c.hidden && shown.has(c.workspace?.id));
  const full = here.find((c) => c.fullscreen >= 2);
  if (full) return own.test(full.class || '');
  return visibleWindows(here, monitor).some((w) => own.test(w.app) && x >= w.x && x <= w.x + w.w && y >= w.y && y <= w.y + w.h);
}

/** A workspace as a positive number or a plain name; '' when it is neither. */
export function cleanWorkspace(value) {
  const s = String(value ?? '').trim();
  if (/^[1-9][0-9]{0,3}$/.test(s)) return s;
  if (/^[A-Za-z][A-Za-z0-9._-]{0,31}$/.test(s)) return s;
  return '';
}

/** The window a query names: exact class, exact title, then class or title containing it; ties go to the most recently focused. */
export function pickWindow(clients, query) {
  const q = String(query || '').trim().toLowerCase();
  if (!q) return null;
  const rank = (c) => {
    const cls = String(c.class || '').toLowerCase(), title = String(c.title || '').toLowerCase();
    if (cls === q) return 4;
    if (title === q) return 3;
    if (cls.includes(q)) return 2;
    if (title.includes(q)) return 1;
    return 0;
  };
  const hits = (clients || []).filter((c) => c.mapped !== false).map((c) => ({ c, r: rank(c) })).filter((x) => x.r);
  if (!hits.length) return null;
  hits.sort((a, b) => b.r - a.r || ((a.c.focusHistoryID ?? 1e9) - (b.c.focusHistoryID ?? 1e9)));
  return hits[0].c;
}

/** One short text listing the monitors, workspaces and their windows, for the voice to choose from. */
export function deskSummary(monitors, workspaces, clients) {
  const shown = (clients || []).filter((c) => c.mapped !== false);
  const label = (c) => [c.class, c.title].filter(Boolean).join(' — ') || '(untitled)';
  const mons = (monitors || []).map((m) => `${m.name}${m.focused ? ' (focused)' : ''} — workspace ${m.activeWorkspace?.id ?? '?'}`);
  const byWs = new Map();
  for (const w of workspaces || []) byWs.set(String(w.id), { wins: [] });
  for (const c of shown) {
    const id = String(c.workspace?.id ?? '');
    if (!id) continue;
    if (!byWs.has(id)) byWs.set(id, { wins: [] });
    byWs.get(id).wins.push(label(c));
  }
  const ws = [...byWs.entries()].sort((a, b) => (Number(a[0]) || 9999) - (Number(b[0]) || 9999) || a[0].localeCompare(b[0]))
    .map(([id, v]) => `${id}${v.wins.length ? `: ${v.wins.join(' · ')}` : ''}`);
  return `Screens: ${mons.join('; ') || 'none'}. Workspaces: ${ws.join('; ') || 'none'}.`;
}

/** The dispatcher spellings to focus a workspace, monitor or window: Lua (Hyprland 0.56+) and classic. */
export function focusDispatch(target) {
  if (target.workspace !== undefined) {
    const ws = String(target.workspace);
    return { lua: `hl.dsp.focus({ workspace = "${ws}" })`, classic: `workspace ${ws}` };
  }
  if (target.monitor !== undefined) {
    const mon = String(target.monitor);
    return { lua: `hl.dsp.focus({ monitor = "${mon}" })`, classic: `focusmonitor ${mon}` };
  }
  const a = String(target.address || '');
  return { lua: `hl.dsp.focus({ window = "address:${a}" })`, classic: `focuswindow address:${a}` };
}
