# Penahanan darurat publikasi pencarian

**Jangan downgrade ke #83 atau membalik SearchPublication.** Jika integritas diragukan, hentikan penggunaan pilot dan distribusi, gunakan STOP, pertahankan data, reservasi, status UNKNOWN, bukti terminal dan jurnal. Jangan memulai ulang aksi, menghapus database, merotasi izin untuk melewati pagar atau mengirim ulang hasil lama. Penahanan berikut adalah perubahan sumber untuk evaluasi di salinan terisolasi. Tidak ada perubahan pada APK #84.

## Pemeriksaan teknis

[hold.patch](hold.patch) mengubah hanya empat panggilan privat deliverSearch menjadi Unit. Dua berada pada jalur lanjutan lengkap dan parsial, dua di jalur awal lengkap dengan TTS dan parsial. Sesudah patch hanya deklarasi metode yang tersisa. CAS clear masih mengonsumsi versi terminal yang tepat. return pada lanjutan lengkap dan cabang else if pada awal lengkap tetap mencegah peralihan ke klaim sukses generik. Tidak ada perubahan pada verifikasi bukti, penulis Room, pembatalan, decoder, anggaran, pengakuan izin atau pemulihan. Pesan status tugas historis masih mungkin muncul. Mode ini sengaja menahan juga hasil sah, sehingga tidak memenuhi syarat operasi normal.

Jalankan dari checkout penyerahan pada mesin uji dengan SDK, JDK dan dependensi sesuai [LOCAL.md](LOCAL.md). Worktree baru hanya untuk diagnostik. Jangan menerapkan patch ke cabang resmi.

```sh
set -eu
A="$PWD/audit/codex-030/r2"
export RUNNER_TEMP="$(mktemp -d)"
git worktree add --detach "$RUNNER_TEMP/hold" 123223c6522532ccae45b4fb85c83daa9101b109
cd "$RUNNER_TEMP/hold"
sha256sum --quiet -c audit/codex-030/r2/TARGETED.sha256
git apply --check "$A/hold.patch"
git apply "$A/hold.patch"
git diff --stat
git grep -n 'deliverSearch(' -- app/src/main
python3 -B "$A/hold-probe.py"
bash tools/ci-native-runtime.sh
./gradlew -I tools/ci-native-runtime.gradle --max-workers=3 :app:testDebugUnitTest --tests '*EmergencyHoldTest'
```

[hold-probe.py](hold-probe.py) membuat kelas tambahan tersendiri dari fixture berhash tetap. Kelas asli dan oracle penerimaan tetap utuh. Karena metode publikasi tidak dapat dipanggil lagi, diagnostik menuntut nol putaran pembacaan pengiriman serta nol payload atau klaim final, dengan kerja sintetis dan jumlah hit yang tetap sesuai stimulus. Pada dua penerus, periksa kembali baris tertutup setelah Room dibuka ulang. Hasil ini terpisah dari penyebut 84, 3.081 dan 12. Batas jaminan hanya alur yang melewati keempat pemanggil tersebut. Penahanan tidak menonaktifkan pelaksanaan tugas, sehingga STOP tetap diperlukan saat insiden.

## Kembali ke operasi normal

Pertahankan status berhenti sampai penyebab insiden dipahami. Untuk pengujian kembali gunakan checkout R2 yang memuat seluruh penjagaan, tanpa hold.patch atau diagnostik tambahan. Pastikan semua jalur positif dan negatif kembali sesuai oracle dan tidak ada replay. Jangan membuka kembali checkpoint tertutup, menghidupkan izin yang dicabut atau memulihkan UNKNOWN otomatis. Perubahan produksi lain memerlukan validasi tersendiri. Bukti [rollback selektif R1](../rollback.txt) hanya menyangkut kelanjutan netral pada 364aab1. Prosedur itu tidak memperbaiki celah publikasi A012-A.

## Hasil pemeriksaan pada salinan terisolasi

[Empat uji lulus](hold-results.txt) tanpa kegagalan, error atau skip. [Jejak sintetis](hold-traces.jsonl) menunjukkan nol putaran pengiriman dan nol hasil final untuk P1A, P2A, P4A dan P5B. Satu penutupan masing-masing pada P1A, P4A dan P5B. P2A parsial tidak dipromosikan. Enam panggilan web sesuai enam istilah, lima hit dan satu proposal P4A. P5B terbaca SUCCEEDED/closed sesudah buka ulang. P4A masih memuat permintaan suara kemajuan langkah. Tidak ada permintaan suara hasil final. Pengujian memakai Temurin 17, Gradle 8.7 offline, SDK 34, Robolectric 33 dan Room, tiga worker maksimum, heap 5 GiB serta Kotlin dalam proses. Cache lokal memakai org.json 20240303 dan Android instrumented i7 SDK 33 dan 35 dengan digest Maven diperiksa. APK distribusi tidak memuat patch.
