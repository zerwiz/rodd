// The drawing layer: a transparent, click-through layer-shell surface over every screen. It draws what it is told
// (pixels, logical) and nothing else, takes no keyboard or pointer, and clears itself after a while.
//   qs -p <this folder> ipc call skydive draw '{"screen":"…","ttl":12000,"marks":[…]}'
//   qs -p <this folder> ipc call skydive clear
import QtQuick
import Quickshell
import Quickshell.Io
import Quickshell.Wayland

ShellRoot {
    id: root
    property var marks: []
    property string screenName: ""

    function show(json) {
        const p = JSON.parse(json);
        root.screenName = p.screen || "";
        root.marks = p.marks || [];
        ttl.interval = p.ttl || 12000;
        ttl.restart();
    }
    function wipe() { root.marks = []; ttl.stop(); }

    Timer { id: ttl; onTriggered: root.wipe() }

    IpcHandler {
        target: "skydive"
        function draw(json: string): string { root.show(json); return "drawn " + root.marks.length; }
        function clear(): string { root.wipe(); return "clear"; }
        function ping(): string { return "pong"; }
    }

    Variants {
        model: Quickshell.screens
        PanelWindow {
            id: win
            required property var modelData
            screen: modelData
            visible: root.marks.length > 0 && (root.screenName === "" || root.screenName === modelData.name)
            color: "transparent"
            anchors { top: true; bottom: true; left: true; right: true }
            exclusionMode: ExclusionMode.Ignore
            WlrLayershell.layer: WlrLayer.Overlay
            WlrLayershell.keyboardFocus: WlrKeyboardFocus.None
            WlrLayershell.namespace: "rodd-skydive"
            mask: Region {}

            Repeater {
                model: root.marks
                Item {
                    id: mark
                    required property var modelData
                    anchors.fill: parent
                    readonly property string kind: modelData.type
                    readonly property string words: modelData.label || modelData.text || ""

                    Rectangle {
                        visible: mark.kind === "box"
                        x: (mark.modelData.x1 || 0) - 4
                        y: (mark.modelData.y1 || 0) - 4
                        width: (mark.modelData.x2 || 0) - (mark.modelData.x1 || 0) + 8
                        height: (mark.modelData.y2 || 0) - (mark.modelData.y1 || 0) + 8
                        color: "transparent"
                        radius: 6
                        border.color: "#ffb52e"
                        border.width: 3
                    }
                    Canvas {
                        visible: mark.kind === "arrow"
                        anchors.fill: parent
                        onPaint: {
                            const c = getContext("2d");
                            c.reset();
                            if (mark.kind !== "arrow") return;
                            const m = mark.modelData, a = Math.atan2(m.y2 - m.y1, m.x2 - m.x1);
                            c.strokeStyle = c.fillStyle = "#ffb52e";
                            c.lineWidth = 4;
                            c.beginPath(); c.moveTo(m.x1, m.y1); c.lineTo(m.x2 - 10 * Math.cos(a), m.y2 - 10 * Math.sin(a)); c.stroke();
                            c.beginPath(); c.moveTo(m.x2, m.y2);
                            c.lineTo(m.x2 - 18 * Math.cos(a - 0.45), m.y2 - 18 * Math.sin(a - 0.45));
                            c.lineTo(m.x2 - 18 * Math.cos(a + 0.45), m.y2 - 18 * Math.sin(a + 0.45));
                            c.closePath(); c.fill();
                        }
                    }
                    Rectangle {
                        visible: mark.words !== ""
                        readonly property real ax: mark.kind === "label" ? mark.modelData.x : mark.modelData.x1 || 0
                        readonly property real ay: mark.kind === "label" ? mark.modelData.y : mark.modelData.y1 || 0
                        x: Math.max(4, Math.min(ax, parent.width - width - 4))
                        y: Math.max(4, ay - height - 8)
                        width: caption.implicitWidth + 16
                        height: caption.implicitHeight + 8
                        radius: 6
                        color: "#ee0e0c09"
                        border.color: "#ffb52e"
                        Text { id: caption; anchors.centerIn: parent; text: mark.words; textFormat: Text.PlainText; color: "#f4ead6"; font.pixelSize: 15 }
                    }
                }
            }
        }
    }
}
