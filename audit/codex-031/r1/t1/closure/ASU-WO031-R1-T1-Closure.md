# Penutupan lokal T1 · WO-ASU-CODEX-031-R1

**T1_PARTIAL. Perluasan tetap HOLD.** Pada kandidat C, validasi yang diamati tidak lagi membaca berkas di utas utama. Namun, pratinjau masih meneruskan hitungan lokal ke model dan pencarian sintetis. Selain itu, IPC dan restart Android belum terbukti. Kedua temuan menghalangi kesiapan T2. Laporan ini hanya menyerahkan T1 kepada Owner.

Kode **ASU-031-CLOSE-E74C55E** cocok. TXT identik dengan anggota ZIP. Panjang dan SHA-256 keempat lampiran internal cocok hingga penanda akhir ASU-031-R1-B16, 18 warisan dan 16 kelompok D. Ketentuan penutupan berlaku atas arahan lama untuk otomatis beralih tahap. CI 0 dispatch dan 0 rerun. T2 serta WO-032 HOLD, 32 pasangan baru tetap tertutup, D01 parsial sampai ada dua penilaian independen. ACC-01 OFF, V12 dan F-10 milik Owner. PR #1 Draft, tanpa perubahan main, workflow, instalasi, merge atau rilis.

## Sumber dan garis bukti

| Peran | Commit |
|---|---|
| #86, konteks historis | edcd4fc777dcc82acc9f52b2c991f918925e2f29 |
| A, pembanding WO-031 | 2831849c745c5ac7bb68f85a0e43ea5c2eebd97d |
| T1 terdahulu | 993f51771bdc6cb4a412efc8ae8cb3b94c54c8fb |
| C, produksi dan regresi | 5deb91bc71b66ff6056097655e0f70b7eaa7f4f3 |
| Awal penutupan, lokal dan GitHub | e74c55e6dd58c40f2a3c7378ba579c9daba6d087 |

Semua jalur relatif di laporan ini berawal di direktori laporan. [Perbandingan A–C](A-C.patch) memuat 23 berkas produksi dan satu adaptasi pemanggilan suspend dengan runBlocking di Review005Test. Asersi dipertahankan. Perubahan produksi sejak 993f517 hanya ExecutionControl.kt. Pembacaan revisi memeriksa panjang 36 byte dan EOF. Pohon main aplikasi C adalah ab76cd141aa13883c80fcabcafe0982cfac05680 dan tes 8ccff1b10dc3ed48394388cbd7f4583074461735.

[anchor.txt](anchor.txt) mengikat C, 72da285, c0c88dd dan e74c55e. Produksi, tes, konfigurasi, discovery, tools dan pemeriksa lama sama pada keempat titik. OFFICIAL, CONTROLS dan HELD cocok dengan digest di NEXT_ACTION dan seluruh 25, 41 dan 17 entri. Seri lama, percobaan gagal, diagnostik dan hasil akhir tetap terpisah. Tidak ada pengukuran D14 baru.

## A · D14 dan 31-16

**Angka waktu lulus. Kesesuaian beban belum lulus.** [Seri resmi](../d14/official/review.tsv) memuat 756 episode per lengan dengan seed 310116, urutan AB/BA, enam kelas, dua pintu, 36 pemanasan, 30 panas dan 30 dingin per kelas dan pintu. Dingin berarti Room baru belum dibuka dan revisi dirotasi. Peringkat p50 dan p95 adalah 15 dan 29 dari 30. Ambang setiap sel adalah p95 A ditambah nilai terbesar antara 10.000 µs dan 20% p95 A.

- Chat akhir lulus 24/24. Lokal pertama lulus 20/20 yang tersedia, empat sel tanpa hasil lokal tetap NA. Kenaikan p95 akhir terbesar terjadi pada jawaban draf panas dari Main, 7.844 menjadi 16.911 µs, batas 17.844. Pemanasan proyeksi worker melewati batas lokal, 55.016 dibanding 42.458 µs. [Riwayat per sel](../d14/comparison.tsv) mempertahankan kegagalan dua seri sebelumnya.
- **Pratinjau gagal di A dan C.** Pada 120/120 per sisi, permintaan “Pratinjau hitung 64 tambah 6 dan cari di web batu” diterima utuh oleh model sintetis. Kueri persis “hitung 64 tambah 6 dan cari di web batu”, 39 byte UTF-8. Ada satu pembaruan tautan dan satu permintaan suara per episode. Tidak ada panggilan adapter planner atau efek perangkat. Pesan pengguna dan jawaban layak menjadi konteks sesudah Room dibuka kembali. Tidak ada hasil lokal 70. Tidak ada jaringan eksternal nyata.
- Mode ON, izin remote dan riwayat aktif, memori aktif dimatikan dalam Probe.reset. Hak umum ini tidak mengizinkan ekspor bagian lokal atau eksekusi pratinjau. ConversationClauses.preview mencocokkan satu bagian utuh. Awalan yang menyatu dengan hitungan tidak dikenali sebagai CALC. Ketika pilot mengembalikan null, jalur umum tetap tersedia. Provider sintetis membentuk target dari teks setelah kata pertama. Bentuk target berikutnya bergantung fixture, tetapi pengiriman awal ke model terjadi sebelum jawaban fixture. Dengan demikian label beban keliru **dan** batas produk gagal terhadap 31-11/D10. Ini sudah terjadi di A. [Bukti](../d14/bank/preview.tsv) dan [pemeriksa](costs.py) mempertahankan semua kasus. Perubahan tata bahasa dan rute umum berada pada tahap berikut yang ditahan.
- [Kontrol dev-metode](../d14/blocked/result.tsv) memakai mode off dan kewajiban metode lain. Kedua bagian ditahan pada 126/126 per sisi termasuk enam pemanasan, tanpa model, adapter, web, efek atau Chat akhir hilang. Empat p95 akhir lulus pada 120 episode terukur. Pemanasan Main 27.020 µs melampaui 25.958. Kontrol ini tidak membatalkan kegagalan pratinjau.

### Biaya pada 720 episode terukur, 840 entri per revisi

| Penghitung | #86 historis | A | C |
|---|---:|---:|---:|
| Operasi berkas total | 36.600 | 78.600 | 82.800 |
| Berkas di Main | 5.700 | 15.300 | 0 |
| Validasi dan akses scope/mode di Main | 1.140 / 3.240 | 3.060 / 7.800 | 0 / 0 |
| SQL baca / tulis | 1.080 / 600 | 6.120 / 1.680 | 6.120 / 1.680 |
| SQL Main / StrictMode | 0 / 0 | 0 / 0 | 0 / 0 |
| Model / adapter / pencarian | 240 / 0 / 120 | 360 / 120 / 240 | 360 / 120 / 240 |
| Byte masukan model termasuk sistem | 4.294.440 | 2.193.840 | 2.193.840 |
| Permintaan suara / efek | 840 / 0 | 840 / 0 | 840 / 0 |

[Per kelas](costs.tsv), tambahan A ke C sebanyak 4.200 operasi berkas (+5,34%) berasal dari proyeksi (+3.600) dan jawaban draf (+600). Kontrol penahanan terpisah naik 1.200 menjadi 1.800. Bank lokal murni tanpa model dan web. Pratinjau sendiri menggunakan 2.149.440 byte model per sisi. Tidak ada klaim kecepatan perangkat, durasi tunggu semua kunci, tarif atau penghematan biaya dari byte.

## B · D12, D13 dan 31-14

[Saluran P3](../d14/channels.tsv) memisahkan kondisi awal, scan, tawaran, pengambilan, ACK, klaim, tampilan dan baca balik. Chat 24/24 dan ManagedPlan parsial 12/12 dinilai sendiri. Pada kontrol Noop, baris layak masih terbuka setelah scan dan tidak ada pengambilan. Penerima aktif dapat mengambil sekali. Delapan kombinasi Activity/Fragment × penuh/parsial × izin on/off memberi satu take dan ACK saat kembali serta satu item pada daftar dan view di dua pengamatan, termasuk setelah jeda. Empat kompetisi dua koneksi menghasilkan satu pemenang. Tidak ada replay, model, adapter, web, efek atau TTS baru sejak pemulihan. Audio fisik belum diukur.

**UI asli 34/36, exit 1.** P3-full-false-claimed dan P3-full-true-claimed tetap FAIL. Pada keduanya, pengukuran bernama before berjalan setelah commit dan pembukaan ulang. Pemeriksa mengharuskan baris masih admitted dan latest berisi satu. Untuk klaim penuh yang sudah tertutup justru keduanya tidak berlaku. [Dua saksi tambahan](../d14/gates/both.txt) mengikat hash taskId dan createdAt masing-masing sepanjang percobaan. Baris awal cocok dengan expected, SUCCEEDED, admitted, latest 1. CAS mengembalikan 1. Baris sama dengan next, tertutup, tidak admitted, latest 0 dan tetap tertutup setelah buka ulang. Tidak ada tawaran atau pengambilan ulang. Ini menjelaskan kegagalan prasyarat waktu. Saksi tidak menambah penyebut atau membuktikan tampilan dari CAS saja.

Scope riwayat tersedia bila pemanggil memasang withCurrentConversationScope dengan izin aktif. Sesudah ACK yang sah, satu tautan tersimpan dan tidak layak untuk prompt. recoveryScope membuktikan pemilik saja. Noop tidak memasang scope. publishWaitingResults sengaja memasang historyScopeLocal null, sehingga UI yang kembali tidak menyimpan tautan bahkan bila preferensi aktif. Tanpa hak atau setelah ACK ambigu tidak ada pengulangan maupun perluasan retensi. Bila UI hilang sesudah klaim, penerimaan tetap tidak terkonfirmasi.

**D12 terpenuhi untuk risiko Noop dalam simulasi lokal.** D13 dinilai dengan oracle R4 terpisah di bawah. 31-14 tetap parsial untuk klaim lintas proses. Dua koneksi Room dan dua coroutine tidak menguji kematian proses Android di sela CAS dan ACK.

## C · D11 dan IPC

[Manifest gabungan](local/process.txt) menunjukkan ChatControlProvider privat pada debug dan release. Hanya debug memiliki LeaseFixture privat di :lease_fixture. Release tanpa deklarasi proses tambahan. Peer ControlPeer31 tidak masuk APK normal. ChatOwner memeriksa proses utama dan ProcessLease mengambil kunci OS tanpa pengambilalihan karena timeout. ControlWrite mengakhiri generasi tawaran sebelum mutasi, LocalDelivery memvalidasi lewat IO dan memakai CAS sekali per kanal. Provider menolak UID lain, panggilan Main dan perubahan ke ACTIVE.

[Uji host](../d14/gates/host.txt) merekam penolakan lease kedua, penerimaan setelah pelepasan dan 2.000 balapan atomik, 523 take lebih dulu, 1.477 pencabutan lebih dulu, nol usang. [Fixture](../d14/gates/peer.txt) telah dikompilasi dengan Kotlin 1.9.24 dan SDK 34. Tidak tersedia adb, emulator, citra AVD, /dev/kvm atau Binder lokal. **IPC Android dan restart NOT_VERIFIED.** D11 dan pengesahan 31-16 tetap tertahan. Keputusan Owner yang diperlukan ialah menyediakan dan mengizinkan AVD sekali pakai API 33/34 tanpa akun atau jaringan, pemasangan dua APK uji dan force-stop hanya pada paket sintetis. [Prosedur live dan restart](../d14/android/README.md) memeriksa PID, UID, lease, PAUSE, larangan resume melalui provider, STOP dan penolakan tiket lama. Jangan menggunakan perangkat pribadi atau APK biasa untuk fixture ini.

## D · Hak dan batas transport

- [Hak 22/22](../d14/gates/rights.tsv), P4 2/2, [Kirim 8/8](../d14/gates/click.tsv), [stress 14/14](../d14/gates/stress.tsv). Termasuk STOP, pembatalan saat antre dan validasi, rotasi sesi/profil, mode, pencabutan dan pemberian ulang. Enam kasus stempel dan marker menolak data lama sesuai [stamp.txt](../d14/gates/stamp.txt).
- Kirim biasa di kedua layar tanpa berkas, preferensi, SQL atau StrictMode di Main dalam pengamatan. P4b menyuntikkan PAUSE sinkron di Main, dua notifikasi StrictMode dan nol Chat usang. Urutan notifikasi tidak menentukan asal syscall. Tombol panel Aktivitas masih membaca berkas 10/16/21/16 kali pada jeda/lanjut/stop/mulai baru di A dan C. Utang lama ini terpisah dari Kirim.
- [D15 9/9](../d14/gates/net.tsv) pada transport proyeksi sintetis. Delapan upaya Gemini, dua Groq, 1.720 byte, empat adapter, enam HTTP, 286 byte URL dan satu tautan. Pada pembatasan laju, maksimal satu upaya per penyedia dan dua total. Dua kasus cadangan mencapai dua endpoint berbeda. Pencabutan di sela endpoint menghentikan yang kedua. Nol model penafsir baru. Token dan tarif NOT_VERIFIED. Transport proyeksi yang lulus tidak menjamin jalur umum pratinjau.

## Regresi, build dan penahanan

**Regresi C lulus 3.172/3.172 identitas dalam 324 suite.** Nol gagal, error dan skip. [Identitas](reg/identity.txt) cocok dengan 3.161 identitas #86 ditambah [11 metode WO-031](reg/delta.tsv). Tidak ada tambahan terhadap WO-031. Digest terurut 72cdf017680f57c2e2fb2ea96a45234728ca4122ca1331bd859dadabf168bb1e. Dua tes arsitektur ikut di dalamnya. Tes terarah 85/85 di 8 kelas berasal dari 72da285, termasuk Challenge28Test.uncertain. Tidak dijumlahkan lagi.

| Partisi | Suite | Metode | Asal |
|---|---:|---:|---|
| SQLite | 3 | 10 | [Ekspor sebelumnya](../d14/reg/isolated/suites.tsv) dan hash XML di HELD |
| Aplikasi, selain SQLite | 307 | 2.869 | [XML baru](local/app.tsv) dari checkout C |
| Discovery | 14 | 293 | [XML baru](local/discovery.tsv) dari checkout C |

Lingkungan lama tidak menyediakan XML mentah, CH31_OUT lengkap, atau APK yang asalnya dapat diikat ke C. Daftar dan hitungan SQLite terverifikasi dipakai sekali. [Adapter masukan](join.py) menggabungkan data arsip dengan identitas baru tanpa membuat XML pengganti. Asersi, corpus dan pemeriksa semantik tetap sama. Hitungan aplikasi pada [keluaran semantik](reg/semantic.txt) hanya untuk XML baru. Ringkasan ini menyatakan hasil pemeriksaan lokal, bukan run CI.

- CH23 60/60, CH24 48/48, CH25 32/32, CH26 11 kontrak, CH27 A–I dengan 8 kontrol adapter dan 40 sampel, CH28 serta CH29 masing-masing 27/27, CH30 18/18, R2 12+7 dan R3 8+13 lulus. Sepuluh [pemeriksa](reg/exit.txt) exit 0.
- [CH31](outcomes.txt) mencakup 69 ID unik, 75 giliran, 168 rentang UTF-16. Dari 24 utama, 16 penuh, 7 parsial dan 1 klarifikasi, dengan 45 kontrol lain lulus. Semua posisi yang diterima, isi hasil, status, efek dan jumlah panggilan cocok dengan A. [Delapan mutasi](reg/negative.txt) ditolak. Terhadap #86, pasangan 01 dan 10 membaik dalam dua arah pada WO-031. Enam sisihan lama tetap dipisah menjadi 4/6 hasil pertama dan 6/6 hasil koreksi. Tidak ada klaim generalisasi R1.
- **Build lokal berhasil** pada JDK 17.0.19, Gradle 8.7, SDK 34 dan build-tools 34.0.0. [241 tugas](local/tasks.txt) meliputi debug, Kotlin release, instrumentation dan tiga board. [Lint](local/lint.txt) 0 error, 268 peringatan. Indeks identik dengan 993f517. Dibandingkan dengan A, 11 peringatan berpindah nomor baris pada AndroidManifest.xml dan ChatActivity.kt tanpa perubahan jumlah per aturan dan berkas.
- APK LOCAL 33.288.640 byte, SHA-256 `9e821b5eee37be79a39423c6904c56be1a8662831696f74d097ff92c514b638c`, paket com.example.asu.qxpdjj versi 0.2. [Pemeriksaan](local/apk.txt) meliputi satu penanda tangan debug sementara, skema v2, zipalign, CRC, manifest, DEX dan ketiadaan file kunci. Label WO-030-R4 pada baris pertama berasal dari skrip pemeriksa lama. [SHA sumber](local/source) mengikat build ke C. APK hanya tersedia di penyerahan lokal, bukan distribusi. Kunci sementara sudah dibuang.

### Rollback terisolasi dan batas R4

Pada checkout detached C, [quarantine.sh](quarantine.sh) memakai disable.patch lama untuk menahan pilot dan menolak revisi proyeksi. Patch lama hanya mengubah hasil parser yang sudah dikenali. [Tambahan khusus salinan](quarantine.patch) menahan pratinjau dan kombinasi lokal dengan daring sebelum fallback. Ini pengaman darurat yang sengaja luas. Tidak diterapkan ke app di cabang bersama maupun APK. Enam masukan termasuk draf ambigu, pratinjau, bentuk percakapan, urutan web dan NOTE + WEB ditahan. Nol tugas planner, model, web, pembaruan, suara dan riwayat baru. Pemulihan tidak menambah jawaban.

[chain.sh](chain.sh) memutus satu tugas proyeksi asli sebelum CAS. Tugas masih sah sebelum simulasi penutupan predikat revisi. Setelah gerbang ditutup, ManagedPlan menolak tugas. Resume dan pemicu UI tidak menambah operasi, hasil atau riwayat. Baris tetap identik. Ini simulasi perubahan gerbang di JVM, tanpa pergantian proses Android. Tidak ada penunggu baru tahap kedua.

| R4 | Putusan | Bukti |
|---|---|---|
| Target C | 56/56 | [Jejak terarah](../d14/target/target.jsonl.gz) |
| Regresi C | 56/56 dan WriterFence 3/3 | [Jejak regresi](reg/regression.jsonl.gz) |
| Rollback pertama | **55/56, partialRace gagal** | [Status pertama](attempt/status.txt) dan [56 jejak](attempt/first.jsonl.gz) |
| Satu pemeriksaan ulang setelah regresi | 56/56 dan WriterFence 3/3 | [Status](disabled/status.txt) dan [jejak terpisah](disabled/rollback.jsonl.gz) |

[Urutan kejadian](race.tsv) menunjukkan satu pemenang B, satu klaim parsial dan take pertama kosong. Pada percobaan rollback pertama, fixture OuterSql30.turn baru memberi sinyal yield 1.502.643 µs setelah konflik. Penulis dilepas setelah 1.502.828 µs dan transaksi luarnya selesai setelah 1.504.812 µs. Jadwal konflik singkat tidak terpenuhi. Kanal Chat/suara/riwayat 000, sedangkan oracle mengharuskan 101. Tidak ada penerimaan terlambat, efek ganda atau promosi hasil. Kesempatan penyajian sah tetap tidak terbukti dalam percobaan ini.

Saya menjalankan percobaan pertama saat regresi aplikasi masih aktif. Kaitan sebab-akibat dengan beban belum terbukti. Dalam [pemeriksaan terisolasi](recheck.sh) dengan kelas penahanan dan asersi yang sama, penulis selesai setelah 1.866 µs. Take kedua pada 5.364 µs dan kanal 101. Dalam regresi C, take kedua pada 4.380 µs. Batas tetap kurang dari 1.500 ms sejak konflik, maksimal dua kesempatan per kanal dan satu pembacaan per sumber unik per putaran. Pemeriksa asli mencakup transaksi bersarang, commit, rollback, persaingan, hak berubah, ACK ambigu dan UNKNOWN. Hasil kedua tidak mengganti hasil pertama. **D13 dan D16 parsial** sampai konsistensi jadwal ini diselesaikan. Jangan menambah waktu tunggu atau mengulangi pengiriman ambigu.

## Keputusan dan persyaratan berikutnya

1. Pertahankan HOLD. Untuk menutup batas pratinjau, Owner perlu menetapkan mandat koreksi rute yang gagal mengenali bagian lokal. Uji cakupan dan izin sebelum model, pencarian dan penyimpanan riwayat. Persyaratan pratinjau tetap nol ekspor. P1b kehilangan 45 setelah web kosong dan P2b kehilangan 37 pada kueri bertanda hubung merupakan pekerjaan bahasa/urutan yang tetap ditunda.
2. Izinkan AVD kosong untuk langkah D11 jika hendak membuktikan IPC. Untuk partialRace, telusuri kapan continuation worker memasang dan memulihkan konteks serta kapan transaksi luar selesai. Pisahkan kasus penulis melewati tenggat dari konflik singkat, pertahankan hasil pertama dan uji ulang tanpa mengubah kontrak.
3. Lengkapi dua penilaian independen D01 sebelum mempertimbangkan pembukaan sisihan dalam mandat berikut. Tidak ada otorisasi otomatis untuk CI, T2 atau WO-032. Penerimaan akhir milik Owner.

[Matriks 31](31.tsv) dan [matriks D](D.tsv) menunjukkan lingkup masing-masing kriteria. PASS_WARISAN hanya mencakup kasus WO-031 yang dinilai ulang. [Reproduksi](REPRODUCE.md) mencantumkan perintah pemeriksaan paket, build dan pemulihan. SHA checkout penyerahan tercatat di CHECKPOINT.txt dalam ZIP. Untuk arsip, jalankan sha256sum -c SHA256SUMS.txt setelah ekstraksi lalu bash audit/codex-031/r1/t1/closure/verify.sh dari akar ekstraksi.
