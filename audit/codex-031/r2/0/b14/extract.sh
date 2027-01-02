#!/bin/bash
set -euo pipefail
v=${1:-release}
d=audit/codex-031/r2/0/b14
tmp=$(mktemp -d)
opt=--add-exports=java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED
javac "$opt" -d "$tmp" "$d/Calls.java"
java "$opt" -cp "$tmp" Calls app/build/intermediates/runtime_app_classes_jar/"$v"/*/classes.jar discovery/build/intermediates/runtime_library_classes_jar/"$v"/*/classes.jar
