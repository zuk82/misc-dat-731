# Verifikasi R2-0 Closure

Di direktori penyerahan jalankan perintah berikut. Bandingkan SHA Git dengan cabang dan PR. Hash lokal sendiri tidak menentukan autentisitas.

```bash
sha256sum --quiet -c ASU-WO031-R2-0-CLOSURE-SHA256SUMS.txt
unzip -q ASU-WO031-R2-0-CLOSURE-EVIDENCE.zip -d evidence
unzip -q ASU-WO031-R2-0-CLOSURE-EXECUTOR.zip -d executor
(cd executor && sha256sum --quiet -c EXECUTOR-CONTENTS.txt)
for p in evidence executor/audit/codex-031/r2/0; do
  (cd "$p" && sha256sum --quiet -c SHA256SUMS.txt && python3 -B verify.py)
done
```

Kedua snapshot berdiri sendiri untuk verifikasi Python 3.12 dan coreutils. verify.py menjalankan kembali validasi semantik, 35 mutasi negatif dengan rehash dan satu jadwal ekuivalen. Untuk eksperimen pemeriksa lama jalankan `python3 -B closure/dl01.py` di akar evidence. Gunakan salinan yang induknya dapat ditulis. Hasil lama disimpan dalam closure/dl01.txt. Direktori closure/cp41 menyimpan salinan berkas administratif lama yang diganti. Jangan menjalankan verify.py di subdirektori salinan itu. Seluruh 121 anggota CP41 direkonstruksi oleh dl01.py berdasarkan manifest.

## Checkout Git bersih

Gunakan commit di baris terakhir REMOTE.tsv. Clone biasa dengan riwayat, lalu worktree detached baru. Dari akar checkout jalankan skrip berikut. Direktori lain dari audit tidak diperlukan di ZIP.

```bash
set -euo pipefail
d=audit/codex-031/r2/0
git merge-base --is-ancestor 8b72ed76ea240097a51c537e1afcf6f94040f910 526883c0a3ce4442e86a57b46a0292055b7c8d53
git merge-base --is-ancestor cb566810228d1132eaaba6a4a7683187b9ee0fbd HEAD
git diff --exit-code 526883c0a3ce4442e86a57b46a0292055b7c8d53 HEAD -- . ':(exclude)audit/codex-031/r2/0'
git rev-parse HEAD:app/src/main
sha256sum --quiet -c "$d/lock.txt"
python3 -B "$d/baseline.py" | cmp - "$d/ASU-WO031-R2-0-BASELINE.tsv"
python3 -B "$d/map.py" | cmp - "$d/ASU-WO031-R2-0-AUTHORITY-MATRIX.tsv"
python3 -B "$d/b14/trace.py" --repo
python3 -B "$d/closure/resolve.py" --repo
python3 -B "$d/closure/matrix.py" --repo
(cd "$d" && sha256sum --quiet -c SHA256SUMS.txt && python3 -B verify.py)
git status --short
```

Untuk ekspor ulang saat HEAD masih sama, ambil metadata GitHub PR 1 sebagai JSON minimal dengan head_sha, head, head_repo_full_name, state, draft, number, merged dan base. Simpan di luar Git. Jalankan dari checkout bersih `python3 -B "$d/closure/deliver.py" DIREKTORI_BARU PR.json`. Script membaca ref Git, tidak melakukan push. Bukti CL17, CL18 dan CL20 dihasilkan di luar ZIP untuk menghindari self-reference. Gunakan CLOSURE-ACCEPTANCE di samping ZIP untuk hasil akhir. Jangan gunakan package.py warisan sebagai paket Closure.

## Ulangan runtime opsional DL-02

Hanya pada checkout uji tanpa data pengguna. Ikuti closure/cp41/REPRODUCE.md untuk variabel JDK/SDK/Gradle, RUNNER_TEMP privat baru dan dua JAR yang dipin prepare.sh. Gunakan cache valid. Jika classpath belum tersedia, jalankan prepare.sh seperti di bawah. Harness hanya mengukur kedua race dan dua perlakuan waktu. Jangan mengganti jejak CP41 maupun runs.jsonl saat mengevaluasi hasil baru.

```bash
bash "$d/prepare.sh" > "$RUNNER_TEMP/build.log" 2>&1
bash "$d/closure/dl02/test.sh" | tee "$RUNNER_TEMP/series.txt"
trial=$(head -1 "$RUNNER_TEMP/series.txt")
python3 -B "$d/closure/dl02/capture.py" "$trial/trial.log" > "$RUNNER_TEMP/replay.jsonl"
python3 -B - "$d" "$RUNNER_TEMP/replay.jsonl" <<'PY'
import sys,json
sys.path.insert(0,sys.argv[1]+'/closure')
from semantic import race
trial=list(map(json.loads,open(sys.argv[2])))
assert len(trial)==16
for row in trial:print(*race(row,True),sep='\t')
PY
```

Simpan kegagalan asli beserta putaran pemanasan. Jangan unggah log mentah. Bila jadwal tidak tercapai, laporkan hasil aktual. Identitas pemenang, durasi, thread dan hash row dapat berubah. Bandingkan hukum urutan parsial dan keputusan O3 pada ns. Lihat closure/dl02/results.md.

CP47 memperbaiki import pemeriksa untuk direktori ekstraksi dangkal. Gunakan serahan CP47 atau lebih baru yang lolos DELIVERY.tsv, jangan gunakan ekspor percobaan CP46.
