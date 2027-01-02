"""Check a fresh disposable emulator hierarchy without logging its contents."""
import re
import sys
import xml.etree.ElementTree as ET

try:
    nodes = list(ET.parse(sys.stdin).iter("node"))
except ET.ParseError:
    sys.exit("H09 xml=false")


def visible(node):
    bounds = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
    if not bounds or node.get("visible-to-user") == "false":
        return False
    x, y, right, bottom = map(int, bounds.groups())
    return right > x and bottom > y


terminal = [n for n in nodes if n.get("resource-id") == "com.termux:id/terminal_view"
            and n.get("package") == "com.termux" and n.get("enabled") == "true" and visible(n)]
dialog = any(n.get("resource-id") in {"android:id/alertTitle", "android:id/button1",
                                      "android:id/progress"} for n in nodes)
print("H09 terminal_count", len(terminal), "dialog", dialog)
sys.exit(int(len(terminal) != 1 or dialog))
