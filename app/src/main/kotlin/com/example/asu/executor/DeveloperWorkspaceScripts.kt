package com.example.asu.executor

import java.util.Base64

/** Membentuk skrip Termux dari argumen tervalidasi; data pengguna tidak pernah menjadi kode shell. */
object DeveloperWorkspaceScripts {
    data class BuiltScript(val script: String, val description: String)

    fun writeFile(path: String, content: String): BuiltScript? {
        val checked = DeveloperWorkspacePolicy.validateWorkspacePath(path)
        if (!checked.valid) return null
        if (content.toByteArray(Charsets.UTF_8).size > DeveloperWorkspacePolicy.MAX_WRITE_BYTES) return null
        val normalized = checked.normalizedPath.removePrefix("~/")
        if (normalized.split("/").size < 3) return null
        val path64 = b64(normalized)
        val content64 = b64(content)
        val python = """
import os,sys,base64,time,hashlib,shutil,tempfile
rel=base64.b64decode("$path64").decode("utf-8")
data=base64.b64decode("$content64")
home=os.path.realpath(os.path.expanduser("~"))
parts=rel.split("/")
if len(parts)<3: raise SystemExit("workspace path invalid")
base=os.path.join(home,parts[0])
if os.path.lexists(base) and os.path.islink(base): raise SystemExit("workspace symlink rejected")
os.makedirs(base,exist_ok=True)
root=os.path.join(base,parts[1])
if os.path.lexists(root) and os.path.islink(root): raise SystemExit("project symlink rejected")
os.makedirs(root,exist_ok=True)
if os.path.realpath(root)!=root: raise SystemExit("project escaped workspace")
parent=root
for part in parts[2:-1]:
    parent=os.path.join(parent,part)
    if os.path.lexists(parent) and os.path.islink(parent): raise SystemExit("parent symlink rejected")
    os.makedirs(parent,exist_ok=True)
    if os.path.commonpath([root,os.path.realpath(parent)])!=root: raise SystemExit("parent escaped workspace")
target=os.path.join(parent,parts[-1])
if os.path.islink(target): raise SystemExit("target symlink rejected")
if os.path.exists(target) and not os.path.isfile(target): raise SystemExit("target is not a regular file")
backup_dir=os.path.join(root,".asu-backups")
if os.path.lexists(backup_dir) and os.path.islink(backup_dir): raise SystemExit("backup symlink rejected")
os.makedirs(backup_dir,exist_ok=True)
if os.path.realpath(backup_dir)!=backup_dir: raise SystemExit("backup escaped workspace")
backup=""
if os.path.isfile(target):
    backup=os.path.join(backup_dir,hashlib.sha256(rel.encode()).hexdigest()+"."+str(time.time_ns())+".bak")
    shutil.copy2(target,backup)
fd,tmp=tempfile.mkstemp(prefix=".asu-write-",dir=parent)
try:
    with os.fdopen(fd,"wb") as out:
        out.write(data)
        out.flush()
        os.fsync(out.fileno())
    os.replace(tmp,target)
except Exception:
    try: os.unlink(tmp)
    except OSError: pass
    raise
print("File tersimpan: "+target)
print("Backup: "+(backup if backup else "tidak diperlukan (file baru)"))
""".trimIndent()
        return BuiltScript(pythonScript(python), "Tulis ${checked.normalizedPath} dengan backup otomatis")
    }

    /** Menambahkan isi ke akhir file (tanpa mengganti); batas 12 KB per langkah dan 1 MB per file. */
    fun appendFile(path: String, content: String): BuiltScript? {
        val checked = DeveloperWorkspacePolicy.validateWorkspacePath(path)
        if (!checked.valid) return null
        if (content.isEmpty() || content.toByteArray(Charsets.UTF_8).size > DeveloperWorkspacePolicy.MAX_WRITE_BYTES) return null
        val normalized = checked.normalizedPath.removePrefix("~/")
        if (normalized.split("/").size < 3) return null
        val path64 = b64(normalized)
        val content64 = b64(content)
        val python = """
import os,sys,base64
rel=base64.b64decode("$path64").decode("utf-8")
data=base64.b64decode("$content64")
home=os.path.realpath(os.path.expanduser("~"))
parts=rel.split("/")
if len(parts)<3: raise SystemExit("workspace path invalid")
base=os.path.join(home,parts[0])
if os.path.lexists(base) and os.path.islink(base): raise SystemExit("workspace symlink rejected")
os.makedirs(base,exist_ok=True)
root=os.path.join(base,parts[1])
if os.path.lexists(root) and os.path.islink(root): raise SystemExit("project symlink rejected")
os.makedirs(root,exist_ok=True)
if os.path.realpath(root)!=root: raise SystemExit("project escaped workspace")
parent=root
for part in parts[2:-1]:
    parent=os.path.join(parent,part)
    if os.path.lexists(parent) and os.path.islink(parent): raise SystemExit("parent symlink rejected")
    os.makedirs(parent,exist_ok=True)
    if os.path.commonpath([root,os.path.realpath(parent)])!=root: raise SystemExit("parent escaped workspace")
target=os.path.join(parent,parts[-1])
if os.path.islink(target): raise SystemExit("target symlink rejected")
if os.path.exists(target) and not os.path.isfile(target): raise SystemExit("target is not a regular file")
size=os.path.getsize(target) if os.path.exists(target) else 0
if size+len(data)>1048576: raise SystemExit("file would exceed 1 MB")
fd=os.open(target,os.O_WRONLY|os.O_APPEND|os.O_CREAT|getattr(os,"O_NOFOLLOW",0),0o644)
with os.fdopen(fd,"ab") as out:
    out.write(data)
    out.flush()
    os.fsync(out.fileno())
print("Ditambahkan "+str(len(data))+" byte ke "+target+" (ukuran sekarang "+str(size+len(data))+" byte)")
""".trimIndent()
        return BuiltScript(pythonScript(python), "Tambah ke ${checked.normalizedPath}")
    }

    fun git(workspace: String, request: DeveloperWorkspacePolicy.GitRequest): BuiltScript? =
        process(workspace, listOf("git") + request.arguments, request.description, requireGit = true)

    fun tests(workspace: String, rawCommand: String): BuiltScript? {
        val args = DeveloperWorkspacePolicy.parseTestCommand(rawCommand) ?: return null
        return process(workspace, args, "Jalankan $rawCommand", requireGit = false)
    }

    private fun process(
        workspace: String,
        args: List<String>,
        description: String,
        requireGit: Boolean
    ): BuiltScript? {
        val checked = DeveloperWorkspacePolicy.validateWorkspacePath(workspace)
        if (!checked.valid || args.isEmpty()) return null
        val root64 = b64(checked.normalizedPath.removePrefix("~/"))
        val args64 = b64(args.joinToString("\u0000"))
        val gitFlag = if (requireGit) "True" else "False"
        val python = """
import os,sys,base64,subprocess,tempfile
home=os.path.realpath(os.path.expanduser("~"))
rel=base64.b64decode("$root64").decode("utf-8")
root=os.path.join(home,rel)
if os.path.islink(root) or os.path.realpath(root)!=root: raise SystemExit("workspace symlink/escape rejected")
if not os.path.isdir(root): raise SystemExit("workspace folder not found")
args=base64.b64decode("$args64").decode("utf-8").split("\x00")
if $gitFlag:
    if not os.path.exists(os.path.join(root,".git")): raise SystemExit("Git repository not found")
    check=subprocess.run(["git","rev-parse","--show-toplevel"],cwd=root,capture_output=True,text=True,timeout=15)
    if check.returncode!=0 or os.path.realpath(check.stdout.strip())!=root: raise SystemExit("Git root mismatch")
allowed_env=("PATH","HOME","PREFIX","TMPDIR","JAVA_HOME","ANDROID_HOME","ANDROID_SDK_ROOT","ANDROID_DATA","ANDROID_ROOT","GRADLE_USER_HOME","CARGO_HOME","GOPATH","RUSTUP_HOME","LANG","LC_ALL","TERM")
env={key:os.environ[key] for key in allowed_env if key in os.environ}
env["HOME"]=home
env["GIT_TERMINAL_PROMPT"]="0"
env["GIT_ASKPASS"]="/bin/false"
env["GIT_SSH_COMMAND"]="ssh -o BatchMode=yes -o ConnectTimeout=15"
def tail(stream,limit):
    stream.seek(0,2)
    size=stream.tell()
    stream.seek(max(0,size-limit))
    return stream.read().decode("utf-8","replace")
with tempfile.TemporaryFile() as stdout_file, tempfile.TemporaryFile() as stderr_file:
    try:
        result=subprocess.run(args,cwd=root,stdout=stdout_file,stderr=stderr_file,timeout=1800,env=env)
    except subprocess.TimeoutExpired:
        out=tail(stdout_file,20000)
        err=tail(stderr_file,10000)
        if out: print(out,end="")
        if err: print(err,file=sys.stderr,end="")
        raise SystemExit("Command timed out after 30 minutes")
    out=tail(stdout_file,20000)
    err=tail(stderr_file,10000)
    if out: print(out,end="")
    if err: print(err,file=sys.stderr,end="")
    print("\nExit code: "+str(result.returncode))
    sys.exit(result.returncode)
""".trimIndent()
        return BuiltScript(pythonScript(python), description)
    }

    private fun pythonScript(source: String): String =
        "python3 -c 'exec(__import__(\"base64\").b64decode(\"${b64(source)}\"))'"

    private fun b64(value: String): String =
        Base64.getEncoder().encodeToString(value.toByteArray(Charsets.UTF_8))
}
