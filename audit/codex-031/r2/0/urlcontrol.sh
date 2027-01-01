set -eu
d=audit/codex-031/r2/0
t=$(mktemp -d)
sed "s/'cari di web peta bakau'/'cari peta bakau'/g;/for l in /i\ if k not in ['go','backup']:continue" "$d/web.py" >"$t/url.py"
sed "s|\$d/web.py|$t/url.py|" "$d/web.sh" >"$t/control.sh"
bash "$t/control.sh"
