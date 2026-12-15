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
    .map((c) => ({ app: c.class || '', title: c.title || '' }));
}
