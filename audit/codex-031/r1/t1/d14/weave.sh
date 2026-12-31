#!/bin/bash
set -euo pipefail
java --add-exports java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED "$DIAG_DIR/Dispatch.java" "$1" "$2"
