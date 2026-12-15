#!/usr/bin/env python3
"""focused-password.py <pid> — does the focused control of that app take a password?

Prints yes, no, or unknown (the app publishes no accessibility tree, so this machine cannot tell). AT-SPI only:
reads roles and states, never a value.
"""
import sys
import time

try:
    import gi
    gi.require_version("Atspi", "2.0")
    from gi.repository import Atspi
except Exception:
    print("unknown")
    raise SystemExit(0)


def main(pid: int) -> str:
    deadline = time.monotonic() + 0.8
    desktop = Atspi.get_desktop(0)
    queue = []
    for i in range(desktop.get_child_count()):
        app = desktop.get_child_at_index(i)
        if app is not None and app.get_process_id() == pid:
            queue.append(app)
    seen = 0
    while queue and seen < 4000 and time.monotonic() < deadline:
        node = queue.pop(0)
        seen += 1
        try:
            states = node.get_state_set()
            if states.contains(Atspi.StateType.FOCUSED):
                if node.get_role() == Atspi.Role.PASSWORD_TEXT:
                    return "yes"
                if node.get_role() in (Atspi.Role.ENTRY, Atspi.Role.TEXT, Atspi.Role.TERMINAL):
                    return "no"
            for i in range(min(node.get_child_count(), 200)):
                child = node.get_child_at_index(i)
                if child is not None:
                    queue.append(child)
        except Exception:
            continue
    return "unknown"


if __name__ == "__main__":
    try:
        print(main(int(sys.argv[1])))
    except Exception:
        print("unknown")
