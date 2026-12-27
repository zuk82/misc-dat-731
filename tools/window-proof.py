"""Read a fresh disposable AVD dump from stdin. Never log node text or full trees."""
import os
import re
import sys
import xml.etree.ElementTree as ET

assert os.environ["GITHUB_ACTIONS"] == "true"
stage, wanted = sys.argv[1:]
try:
    tree = ET.fromstring(sys.stdin.buffer.read())
except ET.ParseError:
    sys.exit(stage + " hierarchy unavailable")
nodes = [node for node in tree.iter("node") if node.get("package") == "com.example.asu.qxpdjj"]
if not nodes:
    sys.exit(stage + " package absent")
visible = {}
for node in nodes:
    rect = [int(v) for v in re.findall(r"-?\d+", node.get("bounds", ""))]
    if len(rect) != 4:
        continue
    x, y, right, bottom = rect
    if x < 0 or y < 0 or right <= x or bottom <= y:
        continue
    key = node.get("resource-id", "").split("/")[-1]
    if node.get("class") == "android.widget.RadioButton" and node.get("text") in ("Gelap", "Terang"):
        key = node.get("text")
    if key:
        visible[key] = (node, rect)
labels = sorted(visible.keys() & {"homeWordmark", "chatModeLabel", "etMessage", "btnSend",
                                 "btnActionSettings", "catGeneral", "Terang", "Gelap"})
print(stage, "nodes", len(nodes), "controls", labels, file=sys.stderr)
if wanted not in visible:
    if wanted == "etMessage" and "homeWordmark" in visible:
        sys.exit(stage + " wrong page (Home)")
    sys.exit(stage + " missing control " + wanted)
node, (x, y, right, bottom) = visible[wanted]
if wanted == "etMessage":
    if node.get("class") != "android.widget.EditText" or node.get("enabled") != "true":
        sys.exit(stage + " input disabled or wrong role")
    print(stage, "input bounds", x, y, right, bottom, file=sys.stderr)
if stage == "selected" and node.get("checked") != "true":
    sys.exit("Theme selection not applied")
print((x + right) // 2, (y + bottom) // 2)
