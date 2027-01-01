#!/bin/bash
# The historical script pins C. Substitute only the tested SHA in temporary copies.
set -euo pipefail
f=$(cd "$(dirname "$0")" && pwd)
src=$(git rev-parse "$1^{commit}")
git diff --exit-code "$src" -- app discovery tools
d=$(mktemp -d "${RUNNER_TEMP:?}/rollback.XXXXXX")
cp "$f/../closure/quarantine.patch" "$d/"
for script in chain quarantine; do
  sed "s/5deb91bc71b66ff6056097655e0f70b7eaa7f4f3/$src/g" "$f/../closure/$script.sh" >"$d/$script.sh"
done
# chain.sh uses the checked-out HEAD as a guard.
sed -i 's/test "$(git rev-parse HEAD)" = /git diff --exit-code HEAD /;s/^git diff --exit-code HEAD \([0-9a-f]\{40\}\)$/git diff --exit-code HEAD \1 -- app discovery tools/' "$d/chain.sh"
bash "$d/chain.sh"
bash "$d/quarantine.sh" "$2"
