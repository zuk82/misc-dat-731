# Penahanan darurat

Jika publikasi tidak dapat dipercaya, gunakan STOP dan hentikan penggunaan serta distribusi pilot. Simpan checkpoint dan jurnal. Jangan kembali ke #84 yang dapat kehilangan hasil sah atau #83 yang dapat mengirim isi usang. Jangan menghapus data, menghidupkan lagi hak lama, mereset reservasi, membuka hasil terminal, mempromosikan UNKNOWN atau mengulang aksi.

## Cakupan patch terpisah

hold.patch menahan tiga panggilan ke deliverSearch pada pohon produksi 08a238c. Jalur awal dan lanjutan lengkap mempertahankan CAS penutupan serta cabang yang mencegah fallback sukses generik. Kedua jalur parsial berbagi deliverPartial, yang tetap memvalidasi dan memperebutkan partialOffered. Penanda tertulis dan pagar pembersihan tetap aktif. Hanya deklarasi deliverSearch yang tersisa. Patch tidak mengembalikan cara publikasi R1 atau R2.

Penahanan menutup hasil final, termasuk hasil sah. Pesan kemajuan dan pelaksanaan tugas masih mungkin berlangsung. Karena itu prosedur insiden memakai STOP. Mode ini bukan kandidat operasi normal dan tidak disertakan dalam APK CI. Untuk pemulihan gunakan checkout R3 yang masih memuat seluruh pengaman. Ulangi pemeriksaan positif dan negatif sesudah penyebab insiden ditutup. Jangan meneruskan hasil dari penawaran sebelumnya.

## Verifikasi dan reproduksi

hold-results.txt dan hold-traces.jsonl mencatat 4/4 diagnostik Robolectric 33 pada 08a238c. P1A lengkap, P4A dengan suara dan P5B dua penerus masing-masing menutup satu kali. P2A parsial mencatat satu putaran untuk klaim dan nol penutupan sukses. Nol isi final pada Chat, TTS dan riwayat. P5B terbaca SUCCEEDED/closed. Batas ini tidak menilai tampilan fisik atau audio kemajuan.

Saat estafet, penerapan patch diuji kembali di worktree bersih. SHA-256 orkestrator hasil patch dan kelas diagnostik yang dibentuk ulang cocok dengan hold-results.txt. Karena pohon produksi dan fixture Publication30Test tidak berubah, hasil eksekusi 4/4 sebelumnya tetap berlaku. Pengujian ini di luar 3.102 identitas. Jalankan bila perlu di worktree lepas dengan JDK 17 dan SDK 34 dari checkout lengkap penyerahan.

```sh
set -eu
A="$PWD/audit/codex-030/r3"
export RUNNER_TEMP="$(mktemp -d)"
git worktree add --detach "$RUNNER_TEMP/hold" 08a238ce310e19afc0f2eabe14cf38dea1222f6f
cd "$RUNNER_TEMP/hold"
git apply --check "$A/hold.patch"
git apply "$A/hold.patch"
git grep -n 'deliverSearch(' -- app/src/main
python3 -B "$A/hold-probe.py"
sed -n '2,3p' "$A/hold-results.txt" | sha256sum -c -
bash tools/ci-native-runtime.sh
./gradlew -I tools/ci-native-runtime.gradle --max-workers=3 :app:testDebugUnitTest --tests '*EmergencyHoldTest'
```
