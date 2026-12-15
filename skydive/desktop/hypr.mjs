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
