"""Compare own debug builds using baksmali 2.5.2 + runtime dependencies in lib/."""
import hashlib
import json
from pathlib import Path
import subprocess
import sys
import tempfile
from zipfile import ZipFile


def sha(data):
    return hashlib.sha256(data).hexdigest()


def inventory(path):
    classes, resources, placement = {}, {}, {}
    with ZipFile(path) as apk, tempfile.TemporaryDirectory() as temp:
        for name in apk.namelist():
            if name.startswith("META-INF/"):
                continue
            data = apk.read(name)
            resources[name] = sha(data)
            if not name.endswith(".dex"):
                continue
            target = Path(temp, sha(data))
            dex = target.with_suffix(".dex")
            dex.write_bytes(data)
            subprocess.run(["java", "-Xmx1g", "-cp", "lib/*", "org.jf.baksmali.Main",
                            "disassemble", "-j", "3", "-o", target, dex], check=True)
            for item in target.rglob("*.smali"):
                key = str(item.relative_to(target))
                assert key not in classes
                classes[key] = sha(item.read_bytes())
                placement[key] = name
    assert classes
    return resources, classes, placement


if __name__ == "__main__":
    left, a, x = inventory(sys.argv[1])
    right, b, y = inventory(sys.argv[2])
    delta = [k for k in a.keys() & b.keys() if a[k] != b[k]]
    print(json.dumps(dict(localClasses=len(a), ciClasses=len(b),
                          classSymmetricDifference=len(a.keys() ^ b.keys()),
                          differentSmali=len(delta),
                          differentAsuSmali=sum(k.startswith("com/example/asu/") for k in delta),
                          differentDexPlacement=sum(x[k] != y[k] for k in x.keys() & y.keys()),
                          differentOutsideMetaInf=sorted(k for k in left.keys() | right.keys()
                                                         if left.get(k) != right.get(k))), indent=2))
