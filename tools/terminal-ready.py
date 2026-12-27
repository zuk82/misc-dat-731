"""Inspect the disposable emulator hierarchy without printing terminal contents."""
import sys
import xml.etree.ElementTree as ET

nodes = list(ET.parse(sys.stdin).iter("node"))
terminal = [node for node in nodes if node.get("resource-id") == "com.termux:id/terminal_view"
            and node.get("package") == "com.termux" and node.get("enabled") == "true"]
print("Termux view count", len(terminal), "packages", sorted({node.get("package", "") for node in nodes}))
if len(terminal) != 1:
    print("Termux view IDs", [n.get("resource-id", "") for n in nodes if n.get("package") == "com.termux"][:20])
    sys.exit(1)
