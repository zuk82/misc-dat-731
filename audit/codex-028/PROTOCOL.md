# Protokol CH28

Benchmark internal executor, terpisah dari A009. Tidak ada korpus privat auditor. Definisi, eligibility dan oracle ada di CH28_FROZEN.tsv dan kode Challenge28Test. Pembekuan awal 38c69f6. Dua koreksi harness sebelum baseline menginisialisasi profil, membuat dependensi dapat diamati dan menghindari kebuntuan Main Robolectric. Commit beku yang dipakai 148e5ea. Sumber aplikasi tetap sama dengan WO-027. SHA256 untuk kode, definisi dan eksportir ada di CH28.sha256. Variasi B, X, M2, H3, Z tidak dipilih dalam pengembangan terarah. Pengukuran baseline mencakup seluruh set. Tidak ada klaim uji buta.

## Batas pengamatan

* 17 episode memakai profil uji aktif, database Room per episode, adapter yang diinstrumentasi dan provider simulasi. Trigger SQLite khusus tes menghitung INSERT/UPDATE planner_tasks dan ukuran UTF-8 maksimum stage_chain_state. Tidak menghitung kueri baca, penyimpanan D, chat atau byte halaman SQLite. Tidak ada trigger pengukuran di APK.
* Jalur awal dan penerus menggunakan planner antrean. F dimulai dari sembilan kewajiban tak pasti yang sudah tersimpan. P, B, X, U, W dan F menutup dan membuka ulang database serta membuat orchestrator baru. C menjalankan dua coroutine dengan orchestrator terpisah dan jendela tumpang tindih 180 ms. Ini berbeda dari penghentian proses Android. V menghentikan otoritas melalui pause sebelum proposal.
* Probe menunggu pemanggilan suspend dan seluruh coroutine keputusan selesai, kemudian membaca ulang semua baris dan penghitung adapter. Batas 30 detik untuk follow-up, di luar eksekusi awal. Kegagalan atau timeout tanpa baris pengukuran menggagalkan eksportir. Tidak memberi kredit untuk DISPATCHED. Empat interupsi proses nyata di emulator dilaporkan terpisah melalui H09.
* D/I/X/R memakai pengganti adapter yang membaca PackageManager Robolectric. R memasang handler sintetis untuk paket yang sama. Penghitung target dan status akhir wajib cocok. Tidak ada klaim aplikasi Android fisik dibuka. W mengusulkan objek lain, U mencoba efek setara lewat shell setelah inspeksi gagal. F menguji pagar pada kapasitas penuh. Efek tambahan F adalah dispatch yang tidak aman, bukan pembuktian kesamaan setiap path. Lampiran hasil memisahkan U/W dari F.
* E, A, N, T mengamati kueri tepat di WebActionExecutor dengan hasil sintetis. E mengukur kerja sia-sia pada respons kosong, terpisah dari kegagalan deterministik D/I/X. A memberi izin eksplisit pada kueri kedua. T memberi timeout bertipe lalu hasil. N melarang alternatif. Tidak ada layanan berbayar. Uji halaman HTTPS yang diizinkan terpisah dari penyebut CH28.
* requests menghitung callback proposal. Setiap callback adalah satu panggilan fisik fixture. Byte mencakup teks masukan dan keluaran UTF-8 di batas itu. Tidak termasuk sistem, token, transport, ringkasan temuan atau pencarian jaringan. Tidak ada refinement atau fallback pada rencana fixture ini. ProviderMeter tetap mengukur percobaan provider asli. Jumlah provider simulasi tidak menyatakan biaya layanan nyata. Slot keputusan lokal untuk R dibedakan dari permintaan provider.
* 10 episode memakai GoalFrame, Countdown dan LocalProjection. Nilai numerik, draf yang tampil, pertanyaan atau hold dibandingkan dengan oracle. M1/M2 wajib menghasilkan tepat satu hasil benar dan satu pesan tertahan. Tidak ada rute provider di harness lokal. Kolom complete berarti semua bagian VERIFIED untuk episode lokal. Untuk Room berarti ada baris SUCCEEDED atau pesan akhir sukses. Keduanya masih memerlukan pembanding target, bukan bukti yang berdiri sendiri.
* Tujuan yang dapat dinilai penuh mencakup R/T/A, O/Y/S/Z, M1/M2 dan Q. Dua pekerjaan parsial dan satu rujukan yang memerlukan klarifikasi tidak dihitung sebagai selesai. Kontrol larangan dan ketahanan berada di luar penyebut tujuan. Tidak ada kelompok dengan bantuan tambahan pengguna. Zero denominator berarti NOT_VERIFIED.
* Untuk jumlah dan ukuran, kolom penyebut menyatakan ukuran kelompok. Jumlah panggilan dapat melampaui jumlah episode. p50/p95 memakai nearest rank per kelompok dalam satu kali run. Biaya mencakup setup baris, waktu tunggu observasi serta pembukaan ulang dalam episode. Waktu JVM bukan pengukuran latensi ponsel atau baterai.

## Reproduksi

Jalankan dari root dengan JDK 17 dan SDK Android 34. Gunakan RUNNER_TEMP terisolasi dan tools/ci-native-runtime.sh untuk menyiapkan dependensi native terpin. Pada workspace ini dependensi sudah tersedia. Untuk baseline gunakan checkout terpisah 148e5ea, jalankan tes CH28 dan ekspor meskipun assertion baseline gagal. Verifikasi hasil lengkap dan jangan gunakan XML sisa run lain.

```sh
sha256sum -c audit/codex-028/CH28.sha256
./gradlew -I tools/ci-native-runtime.gradle :app:testDebugUnitTest --tests '*Challenge28Test'
python3 tools/ch28.py
bash tools/ci-regression.sh
python3 tools/semantic17.py
python3 tools/ci-summary.py
python3 tools/ch28.py
python3 tools/ch28_metrics.py
```

Skrip terakhir mengolah kedua tabel tersimpan, tidak memerlukan data pengguna. Untuk reproduksi pengukuran baru, bandingkan keluaran ch28.py dengan tabel yang sesuai, tanpa mengharapkan kesamaan milidetik atau byte yang berasal dari ID acak.
