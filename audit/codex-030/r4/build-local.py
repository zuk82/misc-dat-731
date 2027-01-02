"""Build LOCAL only with an ephemeral debug keystore outside the checkout."""
import os
import secrets
import subprocess
import tempfile
from pathlib import Path

here = Path(__file__).resolve().parent
root = Path.cwd().resolve()
assert (root / "gradlew").is_file()
with tempfile.TemporaryDirectory(prefix="asu-local-sign-") as directory:
    key = Path(directory).resolve() / "ephemeral.keystore"
    if key.is_relative_to(root):
        raise SystemExit("Choose a temporary directory outside the checkout.")
    password = secrets.token_hex(18)
    env = dict(os.environ, ASU_DEBUG_KEYSTORE=str(key), ASU_DEBUG_ALIAS="androiddebugkey",
               ASU_DEBUG_STORE_PASSWORD=password, ASU_DEBUG_KEY_PASSWORD=password)
    subprocess.run([
        "keytool", "-genkeypair", "-keystore", str(key),
        "-storepass:env", "ASU_DEBUG_STORE_PASSWORD", "-keypass:env", "ASU_DEBUG_KEY_PASSWORD",
        "-alias", env["ASU_DEBUG_ALIAS"], "-keyalg", "RSA", "-keysize", "2048",
        "-validity", "3650", "-dname", "CN=Android Debug,O=Android,C=US"
    ], check=True, env=env)
    subprocess.run(["bash", str(here / "local.sh"), "build"], check=True, env=env)
