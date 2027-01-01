# WO-ASU-CODEX-031-R2-0-CLOSURE · laporan engineering

ASU-031-R2-0-CLOSURE-CP41, 19 bagian hingga ASU-031-R2-0-CLOSURE-CP41-END, lima sasaran, O1–O6. Kesimpulan teknis R2_0_PASS untuk pembekuan pada lingkup kontrak. Putusan pengiriman mensyaratkan tiga pemeriksaan eksternal di DELIVERY.tsv. CP41 dan seluruh hasil V4 termasuk kegagalan tetap tersedia. Laporan lama mencerminkan waktu penulisannya.

## Sumber dan metode

Repository publik zuk82/misc-dat-731, branch codex/asu-takeover-001, [Draft PR 1](https://github.com/zuk82/misc-dat-731/pull/1). [GitHub Actions #89](https://github.com/zuk82/misc-dat-731/actions/runs/53112299879/attempts/2) digunakan kembali. V4 `8b72ed76ea240097a51c537e1afcf6f94040f910`, CP30 `526883c0a3ce4442e86a57b46a0292055b7c8d53`, CP41 `cb566810228d1132eaaba6a4a7683187b9ee0fbd`. Tree produksi `5dc38a3b4383e0d7db6fd7edb16ffca7dad4fbce`. Kondisi awal ada di closure/plan.md. REMOTE.tsv eksternal memuat SHA aktual setiap checkpoint. Seluruh perubahan CP31 hingga penyerahan terbatas pada audit ini.

Baseline memeriksa 290 hash CP30. Verifikasi 7 lock, 121 hash CP41, digest 3.172 identitas dari 324 suite dan 12 kontrol Robolectric CP40–41. Angka 38/38 dan 394/394 yang dilaporkan Dev Lead adalah bukti historis. Arsip lama tidak diautentikasi ulang dari sesi ini. XML CI individual tidak tersedia. Tidak ada dispatch, rerun, regresi penuh, APK, boot TCG, akses provider produksi atau pembukaan sisihan. Kompilasi debug hanya untuk classpath fixture DL-02 karena keluaran build tidak tersedia. CP38 release tidak dibangun ulang.

## Kewenangan dan perbedaan oracle

Lihat closure/review.md. Dari 268 instruksi terbuka, 107 tepat, 85 dibatasi, 22 lokal dan 54 tidak terjangkau. Tidak ada UNRESOLVED dalam review sumber V4 dengan batas dunia tertutup. Kategori 76 tanpa kandidat awal berjumlah 52 argument, 13 setter, 3 default, 3 null_or_cycle, 2 argument dan return, serta satu masing-masing opcode, coroutine dan return. Closure mempertahankan kandidat CP41 untuk perbandingan.

- 21864 dan 21914 menerima empat blok node dan tiga blok URI/gesture. 22309 adalah badan template inline privat, efek sebenarnya ada dalam kedua adapter. Cek sebelum efek sesuai T.openUri, tapAt, swipe, clickText, typeText, scroll dan globalBack.
- 8628/8634 memakai closure dari SearchHandoff.send pada kedua sisi insert. Waktu dan finality merupakan dua pemeriksaan berbeda. 24056 membaca consent sementara di scope bound. Nilai null melewatkan validasi opsional pada jalur langsung.
- 50.127 event, 30.168 grup dan 554 FunctionN adalah hitungan statis. CP43 memetakan 526 baris. CP46 menambahkan 125 pasangan komponen dan keluarga dari entry, menjadi 651. Seluruh 435 ID CP41 serta hash sumber tetap dihubungkan. Pasangan tambahan konservatif dapat mencakup jalur yang tidak pernah aktif. Pemeriksaan yang diperlukan dan kepatuhan V4 dipisahkan.
- B14 dan AC03 menilai peta dan kontrol. Penilaian mengandalkan review manual yang dapat diaudit, dilengkapi uji konsistensi, bukan bukti formal seluruh perilaku perangkat. Tidak meliputi implementasi internal OS atau engine pihak ketiga. Penerima yang belum dapat diikat saat runtime harus ditahan.

## Kualitas bukti

DL-01 terdokumentasi di closure/dl01.txt. Setelah kedua ACK dihapus, hash lokal sah dan pemeriksa lama menerima. Kini 35 mutasi negatif ditolak, termasuk seluruh keluarga wajib. Interleaving pembacaan independen diterima. Lihat closure/checks.md. Sepuluh mutasi hash dan 69 penghilangan terhadap pin lama tetap diverifikasi. Sebelum finalisasi, uji pengembangan menemukan duplikasi kontrol clean pada A1 dan H. Rekonsiliasi membandingkan 12 baris kedua tabel terhadap 11 identitas clean-replay dan memeriksa urutan tiap jejak secara terpisah. Pada validasi awal CL14, pemeriksa salah mengharapkan 15 kolom. Header dan kelima baris memiliki 16 kolom termasuk rujukan bukti. Validasi dikoreksi tanpa mengubah temuan. Pencocokan source-sites menggunakan sumber tracked. KSP release tidak ada dalam worktree, evidence DAO memakai graf CP38.

DL-02 berada di closure/dl02/results.md dan PARTIAL-RACE. Raw nanoTime pada 16 uji baru, mikrodetik lama dikonversi ke ns dengan presisi aslinya. Seluruh enam ulangan tertunda melanggar tenggat target. Keempat warmup dan dua belas pengukuran tetap ada. Tidak ada duplikasi take sukses. HISTORICAL_UNRESOLVED dipertahankan. Tidak ada inferensi prevalensi, sebab pasti, ataupun performa HP. O3 menggunakan ≥ tepat, mengoreksi singkatan > pada baris slow ORACLE-DELTA tanpa mengubah berkas beku.

## Serahan

CL17, CL18 dan CL20 memerlukan checkout terpisah, kecocokan GitHub dan uji ekstraksi sesudah commit. Di snapshot berstatus EXTERNAL. Di samping kedua ZIP, CLOSURE-ACCEPTANCE.tsv memuat hasil ketiganya sesudah deliver.py berhasil. Bandingkan SHA dengan REMOTE.tsv. Jangan memakai laporan historis atau hash lokal sebagai autentikasi independen. Tidak ada rollback produksi yang diperlukan. Untuk membandingkan versi gunakan worktree terpisah pada CP41. Jangan menghapus riwayat audit. F01–F05 dan batas penerimaan berada di PRODUCT-FINDINGS. Mandat berikut hanya setelah keputusan Owner.

## CP47 · portabilitas paket

Percobaan ekspor CP46 dari checkout bersih berhasil memeriksa sumber, tetapi verify.py berhenti saat impor resolve.py pada ekstraksi EVIDENCE di dekat akar. Akses D.parents[3] mengasumsikan kedalaman checkout meskipun mode --repo tidak dipakai. CP47 menormalkan jalur induk tanpa mengindeks ancestor yang belum tentu ada. Ulang seluruh ekspor dan ekstraksi. Tidak ada perubahan jejak, klasifikasi atau persyaratan. Paket percobaan CP46 tidak dipakai sebagai serahan.
