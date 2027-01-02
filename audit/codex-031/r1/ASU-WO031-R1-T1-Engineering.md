# WO-031-R1 · T1_PARTIAL

**Kirim lulus 8/8. D14 dan 31-16 gagal.** CI dan T2 HOLD, WO-032 HOLD, ACC-01 OFF. PR #1 Draft. D01 parsial, penilai kedua belum tersedia. Tidak membuka 32 pasangan sisihan R1. V12 dan F-10 tetap keputusan Owner.

Mandat ASU-031-T1-0F0F278 dan ASU-031-R1-B16 diterima sebagai teks hingga akhir, 18 warisan dan 16 kelompok D. Awal 0f0f2784d2c55e3ede26d78123a35b6058a90d47, parent 7e79bd2, cabang codex/asu-takeover-001. Sumber akhir 993f51771bdc6cb4a412efc8ae8cb3b94c54c8fb. Semua jalur bukti di bawah relatif ke t1/kirim kecuali disebut lain. Matriks terpisah dalam 31.tsv dan D.tsv. Penyebut saling tumpang tindih.

## Hasil pengguna

- Pada dua layar, hitungan 84 kurang 31 menghasilkan 53 sekali. Halo menampilkan satu jawaban. Draf fiktif dengan aplikasi tidak tersedia memberi penolakan. Pratinjau tanpa draf memberi status kosong di kedua layar. Tidak ada teks draf di riwayat atau pengiriman eksternal.
- Bukti awal terverifikasi di ../relay/initial/before.tsv. Activity mencatat 10 operasi berkas untuk hitungan, 15 untuk Halo dan 20 untuk draf. Fragment masing-masing 0, 15 dan 20. Hanya satu klik lolos semua syarat. Pengendali kini memilih rute sebelum membaca tiket. IO membaca revisi dan pemilik. Jawaban biasa memakai tawaran sekali pakai terpisah untuk pembaruan dan suara. Fragment mengenali pratinjau yang sudah didukung pengendali tanpa mengubah parser T2.
- cfdebba memberi 6/8. Holder kosong masih terlihat bersama jawaban pada kedua layar. b1a8d0b mematikan animasi perubahan isi baris, 8/8. Tes terarah berikutnya mendapat 93/94. Pembuatan identitas pertama membatalkan generasi lama. Pada 0a16ae5 tiket tinjauan pertama diikat ke identitas tersebut memakai revisi kontrol asli, lalu divalidasi ulang. Review005Test lulus. click3.tsv 8/8, nol berkas, preferensi teramati, SQL dan StrictMode Main pada interval klik hingga Job selesai ditambah 180 ms. Tidak mencakup seluruh dialog ketika WhatsApp terpasang atau bukti perangkat.
- Kompilasi awal observer gagal karena cabang UPDATE baru. harness.sh menambah satu callback pada salinan. clickscore.py dan seluruh oracle beku tidak diubah. Tes Review005Test hanya menyesuaikan pemanggilan suspend, mempertahankan asersi.

## Integritas dan pemulihan

P4 stabil menerima 53, PAUSE menolak. Hak 22/22, transport 9/9 pada 14bd3d0 dan ulang pada 8d86a01 dengan produksi akhir. Untuk 429 ada dua upaya berbeda, masing-masing sekali, 344 byte model terukur. Pencabutan di sela endpoint menghasilkan satu HTTP utama, nol cadangan. Tidak ada tarif atau token terverifikasi. Lihat final dan gates.

P3 pada 14bd3d0 memakai produksi b1a8d0b. Menunggu registry sebelum menutup Room menghasilkan 12 cut penuh dan 12 parsial dari Chat. Produsen ManagedPlan terpisah 12 parsial. resume.py memeriksa identitas, cut, take, ACK, izin riwayat setelah buka ulang dan efek. Noop tidak menghabiskan klaim, UI sah yang kembali dapat mengambil sekali. Kontrol balapan, rotasi, klaim sebelumnya dan ACK ambigu tidak mengulang. Pada 27 peringatan awal terdapat 10 SQLiteConnection, 5 SQLiteConnectionPool dan 12 close tanpa kelas spesifik. Nol peringatan teramati di tiga seri baru. Hubungan sebab belum terbukti.

Pemeriksa UI asli tetap **34/36**. Delapan kondisi Activity/Fragment penuh atau parsial menunjukkan satu item dan satu teks pada kedua pengamatan. Semua empat kontrol dua koneksi lulus. Dua full-claimed gagal syarat admitted dan latest=1. Jejak menunjukkan CAS=1, closed=true, admitted=false dan latest=0. Kontrol tambahan closed.py memastikan tidak ada replay, tanpa mengubah skor atau mengganti prasyarat awal. Saksi tambahan preclaim.sh pada 86d7f40 (produksi 993f517) menunjukkan 2/2 baris identik dengan expected, SUCCEEDED, admitted dan latest=1 sebelum CAS, lalu closed dan latest=0 sesudah. Ini tetap seri terpisah. Dua koneksi Room dan bukti lease dua JVM sebelumnya tidak membuktikan IPC Android. Emulator dan /dev/kvm tidak tersedia. Invalidasi antarproses, kematian proses, Binder serta audio fisik belum terbukti. D11 dan 31-14 tetap terbuka.

## Biaya dan keputusan

Seri pertama D14 memakai 2831849 dan 0a16ae5, seed 310116, urutan AB/BA, 756 per lengan termasuk 36 pemanasan. Dua pintu, enam kelas, 30 dingin dan 30 panas per kelas dan pintu. Dingin berarti Room baru dan revisi dirotasi. #86 hanya konteks historis. Tidak ada perbedaan bentuk hasil dan panggilan pada 720 pasangan terukur. Tidak ada kelas keberhasilan baru yang dibandingkan. Median dan p95 per tahap tersedia di d14/cost.tsv dalam mikrodetik, ambang per kelompok di d14/pair.tsv.

| p95 Chat akhir | Acuan ms | Batas ms | T1 ms |
|---|---:|---:|---:|
| Proyeksi dingin dari Main | 109,175 | 131,010 | 134,559 |
| Jawaban lanjutan panas dari Main | 10,702 | 20,702 | 22,172 |

22/24 kelompok lulus untuk akhir, 20/20 untuk lokal pertama yang tersedia. Empat kelompok penahanan tidak memiliki hasil lokal. final/stages.tsv menunjukkan episode pada peringkat ke-29, bukan pasangan ID yang sama. Pada proyeksi T1, web di 52,266 ms dan Chat akhir 134,559 ms. Pada jawaban lanjutan T1, giliran kedua mulai 18,367 ms. Waktu baca teramati seluruh episode masing-masing 8,226 dan 0,462 ms. Belum cukup bukti untuk mengatribusikan delta ke satu fungsi. Prioritas berikut adalah mengukur antrean Main dan IO serta validasi pasca-web sebelum mengurangi perpindahan dispatcher. Pertahankan validasi mandiri tiap kanal.

Di luar pemanasan, operasi berkas Main 15.300 menjadi 0, validasi Main 3.060 menjadi 0, preferensi Main 7.800 menjadi 0. Operasi berkas total naik 4.200 dari 78.600. Kedua lengan sama untuk SQL Main 0, baca 6.120, tulis 1.680, model 360, byte model 2.193.840, adapter 120, peristiwa web 240, TTS 840 dan efek 0. Penghitung ini tidak mengukur biaya fisik pengguna.

## Kandidat 993f517

Regresi pertama berhenti di Challenge28Test.uncertain. Main menjalankan runBlocking sementara coroutine di IO menunggu Main.immediate. Dua cuplikan stack terpisah tetap di metode yang sama. Batasi blok IO ke validasi, kembali ke konteks pemanggil sebelum menerima hasil, pertahankan pemeriksaan Job dan persaingan CAS dengan invalidasi. Kasus uncertain lulus pada overlay. Lihat reg/stall.txt dan reg/ch28fix.txt. Seri akhir di 993f517 memberi 8/8 klik, 2/2 P4, 22/22 kontrol hak dan 9/9 kontrol transport.

Seri kedua berdiri sendiri dengan jadwal beku yang sama. Biaya total dan bentuk keluaran tetap seperti seri pertama. Hasil lokal pertama lulus 18/20 kelompok tersedia, empat tidak berlaku. Chat akhir lulus 19/24. Berikut seluruh pelanggaran pada kelompok terukur. Urutan angka adalah acuan lalu kandidat dalam milidetik.

| Kelompok | p95 lokal | p95 akhir |
|---|---|---|
| cold-worker-failed | lulus | 16,561 → 42,252 |
| hot-main-failed | 9,396 → 31,138 | 19,534 → 44,209 |
| hot-main-reply | lulus | 14,664 → 74,246 |
| hot-worker-local | 5,860 → 18,727 | 5,860 → 18,727 |
| hot-worker-reply | lulus | 10,522 → 29,085 |

Pada hot-main-reply-08, entry pertama 3,302 ms, pengambilan pertama 64,616 ms, jawaban akhir 74,246 ms. Total baca teramati 0,628 ms. Selisih terbesar terjadi sebelum pengambilan pertama. Ukur jeda antrean, alokasi dan penjadwalan JVM sebelum memilih optimasi. Jangan menganggap variasi dari dua seri sebagai bukti sebab atau memilih hasil terbaik.

## Reproduksi dari GitHub

Ambil cabang kerja dan baca NEXT_ACTION.md. Gunakan checkout bersih 993f517 untuk produksi, serta checkout terpisah 2831849 untuk pembanding. Skrip pelaporan tambahan dapat diambil dari checkpoint akhir. Gunakan JDK 17, Gradle 8.7, Android SDK 34, Robolectric 4.14.1 API 33. Ekspor GRADLE_USER_HOME, JAVA_HOME, ANDROID_HOME dan RUNNER_TEMP absolut yang berbeda untuk setiap lengan. Gunakan runtime yang sama. Bila Maven menolak, gunakan salinan cache yang cocok dengan SHA-256 tools/ci-native-runtime.sh. Jangan mengganti oracle.

```bash
export JAVA_TOOL_OPTIONS=-Drobolectric.usePreinstrumentedJars=false
r=audit/codex-031/r1
k=$r/t1/kirim
h=$RUNNER_TEMP/h
bash "$r/t1/relay/setup.sh"
bash audit/codex-030/r4/local.sh classpath
./gradlew :discovery:bundleLibRuntimeToJarDebug
bash "$k/harness.sh"
bash "$h/t1/relay/click.sh" click4
python3 -B "$r/t1/relay/clickscore.py" "$RUNNER_TEMP/click4.jsonl"
bash "$k/checks.sh" controls
bash "$k/p4.sh"
# Simpan exit pemeriksa asli untuk seri P3.
bash "$k/checks.sh" p3
```

Untuk D14, siapkan classpath dan SDK yang sama pada checkout A. Dari B jalankan
`bash "$h/t1/relay/pair.sh" "$A" "$TEMP_A"` sesudah controls menyiapkan jalur instrumen. Periksa bukti tersimpan dari checkpoint akhir dengan perintah berikut.

```bash
(cd "$k" && for m in *.sha256; do sha256sum -c "$m" || exit 1; done)
python3 -B "$r/t1/relay/clickscore.py" "$k/993f517/click4.jsonl.gz"
python3 -B "$r/t1/assess.py" gaps "$k/993f517/rights.jsonl.gz"
python3 -B "$r/t1/assess.py" net "$k/993f517/net.jsonl.gz"
python3 -B "$k/resume.py" "$k"/gates/{chat,managed}.jsonl.gz
python3 -B "$k/closed.py" "$k/gates/views.jsonl.gz"
python3 -B "$r/pair.py" "$k"/d14/{base,t1}.jsonl.gz
python3 -B "$r/score.py" cost "$k"/d14/{base,t1}.jsonl.gz
python3 -B "$r/t1/assess.py" ui "$k/gates/views.jsonl.gz"
```

Perintah terakhir harus tetap melaporkan dua kegagalan. Gunakan `git diff 0f0f278 993f517 -- app/src` untuk delta estafet. Simulasi penahanan hanya di worktree terpisah melalui `bash audit/codex-031/rollback.sh 993f517` dari produksi yang cocok dan classpath tes yang sudah dibangun. Tidak menghapus data, UNKNOWN, jurnal atau checkpoint. Penahanan memberi nol planner, model dan web, R4 56/56, WriterFence 3/3. Kembali hanya dari checkout bersih setelah pengujian. Tidak ada rollback cabang bersama.

## Regresi dan batas perangkat

Dengan JAVA_TOOL_OPTIONS di atas serta OFFLINE=1, jalankan `CH31_OUT="$RUNNER_TEMP/reg.jsonl" bash audit/codex-030/r4/local.sh regression`. Ekspor hasil ke direktori baru dengan salinan t1/kirim/regression.sh yang diarahkan ke direktori keluaran kosong. Nilai isi dengan `python3 -B audit/codex-031/r1/legacy.py "$RUNNER_TEMP/reg.jsonl"`. Untuk saksi tambahan jalankan `bash "$k/preclaim.sh"` setelah checks.sh controls. Jangan memakai ulang nama keluaran di RUNNER_TEMP.

Partisi SQLite 10, aplikasi lainnya 2.869, discovery 293. Lulus 3.172/3.172 tanpa skip, kesalahan atau kehilangan identitas. Semua 3.161 metode #86 cocok. CH23 60/60, CH24 48/48, CH25 32/32, CH26 11 kontrak, CH27 A–I, CH28 dan CH29 masing-masing 27/27, CH30 18/18, R2 12 + 7 kontrol dan R3 8 + 13 kontrol. Jejak CH31 baru 69 ID, 75 giliran, 168 rentang, delapan mutasi ditolak. Lihat reg/final/identity.txt, summary.txt, exit.txt, suites.tsv dan reg/negative.txt.

R4 56/56 serta WriterFence 3/3 pada regresi dan penahanan 993f517. Untuk penahanan terakhir, pemuatan pertama Outer30Test mendahului kompilasi kelas tes dan gagal ClassNotFoundException. Sesudah kompilasi selesai, tahapan SKIP=1 asli dilanjutkan pada salinan yang sama. Lihat disabled/status.txt. Manifest debug gabungan memuat :lease_fixture. Tidak ada klaim pengujian perangkat, Binder, IPC, proses mati atau biaya fisik.

## Build dan serah terima

Sumber 993f517. Perintah `python3 -B audit/codex-030/r4/build-local.py` memakai kunci debug sementara. Build offline gagal pada dependensi AndroidX dan lint yang belum ada. Percobaan daring pertama gagal resolusi host. Gunakan proxy HTTPS Cloud pada GRADLE_OPTS dan truststore Java sistem yang sesuai. Build terakhir berhasil termasuk debug, Kotlin release, kompilasi dan APK instrumentation serta lintDebug. Tidak menjalankan instrumentation di perangkat. Lint 268 peringatan, nol error. Multiset ID, tingkat keparahan dan berkas identik dengan audit/codex-031/results/lint.tsv. Nomor baris bergeser.

APK LOCAL 33.288.020 byte, SHA-256 `8c6c97ba4f9ecab3e6970eb514d9bf826389448b0f001431dd25c987f4667091`. Verifikasi dengan `bash audit/codex-030/r4/check-apk.sh app/build/outputs/apk/debug/app-debug.apk`. Label WO-030-R4 pada baris pertama berasal dari skrip lama. Satu penanda tangan debug, v2, zipalign, CRC, manifest, DEX dan pemeriksaan berkas kunci lulus. Kunci acak membuat hash penandatanganan ulang berbeda. APK hanya di Cloud. Bukti ringkas tersedia di build/. Delta produksi beserta adaptasi tes ada di production.patch. Arsip tidak menyertakan sisihan R1 atau kunci.

**T1_PARTIAL.** Gerbang D14 tetap gagal pada kedua seri. D11, D12, D13 dan 31-14 belum dapat disahkan penuh. Lanjutkan pengukuran jeda sebelum take dan verifikasi antarproses pada lingkungan Android yang sesuai. Jangan membuka T2, CI atau sisihan. WO-031-R1 tetap terbuka.
