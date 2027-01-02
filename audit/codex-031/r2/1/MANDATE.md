# WO-ASU-CODEX-031-R2-1

## Implementasi integritas kewenangan, privasi, kecerdasan dan penyerahan hasil

Kode verifikasi: ASU-031-R2-1-IMPLEMENT-A5A945D

## 1. Identitas dan otorisasi

Project: aSu Android
Repository: zuk82/misc-dat-731
Branch: codex/asu-takeover-001
Environment: misc-dat-731
Role: Principal Engineering Executor
Prioritas: CRITICAL
Metode: GitHub Actions First
Arsitektur: Alternatif B

Project Owner mengotorisasi implementasi kode produksi dalam lingkup R2-1.

Baca seluruh mandat sampai kode penutup sebelum bekerja.

Anda bertanggung jawab menghasilkan perubahan produksi yang nyata, terukur, dapat diuji, dapat dikembalikan dan dapat dilanjutkan melalui checkpoint lintas sesi.

Jangan berhenti setelah menyusun rancangan.

## 2. Identitas sumber

Kandidat produksi V4:

8b72ed76ea240097a51c537e1afcf6f94040f910

Tree produksi V4 app/src/main:

5dc38a3b4383e0d7db6fd7edb16ffca7dad4fbce

Checkpoint CP30:

526883c0a3ce4442e86a57b46a0292055b7c8d53

Checkpoint CP41:

cb566810228d1132eaaba6a4a7683187b9ee0fbd

Checkpoint final R2-0 CP47:

a5a945de8c9d88d0a9bc6b06c655b85309128d1a

Draft PR #1.

Baseline CI historis:

- GitHub Actions #89 attempt 2.
- Run ID 53112299879.
- 3.172 pengujian historis.
- 324 suite.
- Lint 0 error dan 279 peringatan.

Verifikasi remote HEAD, ancestry, PR, workflow, tree dan identitas sumber sebelum perubahan.

Jika HEAD bergerak, periksa perubahan sah dan dampaknya. Jangan melakukan reset destruktif.

Gunakan worktree terpisah bila diperlukan.

## 3. Status proyek

R2-0 telah diterima secara teknis oleh Dev Lead setelah audit independen.

- AC01–AC03 PASS sesuai lingkup.
- B01–B20 PASS sesuai lingkup.
- 268 callback telah memperoleh disposisi.
- 651 baris matriks kewenangan.
- 20 alat ToolRegistry.
- 19 komponen.
- 35 mutasi semantik ditolak.
- Keterlambatan fullRace dan partialRace terbukti.
- Penyebab persis partialRace historis tetap HISTORICAL_UNRESOLVED.

Snapshot GitHub memuat 40 PASS dan tiga gerbang EXTERNAL pada matriks Closure. Verifikasi administratif ZIP distribusi asli masih terbatas.

Catatan tersebut tidak menghalangi mandat implementasi ini.

V4 tetap REJECT.

T1 tetap PARTIAL sampai seluruh tahap penerimaan yang relevan selesai.

## 4. Sumber kebenaran

Gunakan direktori:

audit/codex-031/r2/0/

Prioritaskan:

- NEXT_ACTION.md
- STATUS.tsv
- CHECKPOINTS.tsv
- REPRODUCE.md
- SHA256SUMS.txt
- gates.tsv
- ASU-WO031-R2-1-PROPOSAL.md
- ASU-WO031-R2-0-CLOSURE-ENGINEERING.md
- ASU-WO031-R2-0-CLOSURE-ACCEPTANCE.tsv
- ASU-WO031-R2-0-DELIVERY-CONTRACT.md
- ASU-WO031-R2-0-PRIVACY-CONTRACT.md
- ASU-WO031-R2-0-ORACLE-DELTA.tsv
- ASU-WO031-R2-0-AUTHORITY-MATRIX-FINAL.tsv
- ASU-WO031-R2-0-CALLBACK-RESOLUTION.tsv
- ASU-WO031-R2-0-PRODUCT-FINDINGS.tsv
- ASU-WO031-R2-0-PARTIAL-RACE.tsv
- ASU-WO031-R2-0-FAILURE-MATRIX.tsv
- closure/semantic.py
- closure/dl02/
- b14/

Gunakan dokumen dan bukti lainnya secara terarah.

Verifikasi integritas CP47 melalui pemeriksa yang tersedia.

Jangan mengulang keseluruhan audit R2-0, klasifikasi 50.127 referensi bytecode atau seluruh eksperimen lama tanpa kebutuhan pembuktian baru.

Lampiran eksternal tidak wajib apabila sumber yang diperlukan tersedia dan sah di GitHub.

## 5. Sasaran utama

Implementasikan seluruh gerbang R2-1:

AC04 — Modalitas sebelum efek.
AC05 — Privasi dan proyeksi informasi.
AC06 — Anggaran provider dan web.
AC07 — Kewenangan tindakan.
AC08 — Preservasi kecerdasan minimum T1.
AC09 — Konflik dan timeout pada titik pengambilan hasil.

Selain itu, tangani lima temuan produk:

R2-F01 — Clipboard lintas profil.
R2-F02 — Share chooser lintas profil.
R2-F03 — Persistensi exception sintetis.
R2-F04 — Anggaran provider berlebihan.
R2-F05 — Validasi kewenangan callback.

Gunakan perubahan yang koheren dan sesederhana mungkin.

Hindari tambalan per stimulus, hardcoding jawaban, daftar kata tanpa kontrak umum, duplikasi mekanisme izin dan penulisan ulang seluruh aplikasi.

## 6. Keputusan Owner O1–O6

### O1 — Arsitektur

Gunakan Alternatif B.

- Pemahaman lokal terstruktur.
- Pemisahan maksud, batasan, sumber dan dependensi.
- Kewenangan eksplisit per bagian informasi.
- Preservasi kecerdasan dan kemandirian.

Tidak ada model interpretasi tambahan.

Perbaikan integritas keluarga tugas yang telah didukung diizinkan.

Perluasan semantik umum T2 tetap HOLD.

### O2 — Penerimaan hasil

Klaim tidak membuktikan penerimaan.

Hasil yang terbukti belum pernah memungkinkan penyerahan boleh dipertimbangkan kembali sesuai hak dan anggaran.

Hasil ambigu tidak boleh otomatis memicu pengulangan:

- Tindakan.
- TTS.
- Model.
- Pencarian.
- Pengiriman pesan.
- Efek eksternal.

Pisahkan bukti take, ACK dan nilai return coroutine.

### O3 — Anggaran penyerahan

Maksimal dua penawaran otomatis per versi hasil per kanal.

Satu tenggat konflik bersama lintas kanal sebesar 1.500 ms.

Gunakan waktu monoton.

Titik awal adalah konflik relevan pertama yang terdeteksi, sebelum dispatcher kembali.

Tolak pengambilan otomatis ketika delta mencapai atau melampaui 1.500.000.000 ns.

Pemeriksaan kesiapan sebelum arm tidak menghabiskan kesempatan.

Setelah arm dihitung konservatif.

Pergantian UI, restart dan regrant tidak boleh menciptakan kesempatan baru secara sembarangan.

### O4 — Penyimpanan

Penyimpanan hanya berdasarkan hak, profil dan dasar retensi yang sah.

History OFF tidak memberikan izin penyimpanan baru.

Jangan membuat TTL arbitrer.

Tanpa dasar STORE, gunakan state volatil dan dokumentasikan keterbatasannya.

### O5 — Kewenangan informasi

Pisahkan:

- STORE.
- DISPLAY.
- REUSE.
- EXPORT.
- ACT.

Pisahkan tujuan dan penggunaan informasi.

Kegagalan parser tidak memberikan hak ekspor.

Riwayat lama tanpa label menjadi LOCAL_ONLY.

Turunan tidak memperoleh hak lebih luas daripada sumbernya.

Model dan hasil alat tidak memiliki kewenangan membuat mandat baru.

### O6 — Database

Room tetap versi 18.

Dilarang melakukan migrasi 18→19 dalam R2-1.

Jangan menambahkan tabel persisten baru, menyamarkan migrasi melalui penyimpanan alternatif, atau membuat journal permanen di luar rancangan.

Implementasi penyerahan persisten dan migrasi merupakan lingkup R2-2 setelah rollback kompatibel dibuktikan.

## 7. Tahap R2-1A — Isolasi profil dan kewenangan

Prioritas pertama.

Tangani R2-F01, R2-F02 dan bagian R2-F05 yang relevan.

Gunakan identitas dan pemeriksaan yang mengikat:

- Pemilik.
- Profil.
- Sesi.
- Generasi sesi.
- Revisi izin.
- Job dan task apabila relevan.
- Identitas hasil.
- Versi hasil.
- Kanal.
- Tujuan aktual.

Hindari desain yang memerlukan seluruh atribut untuk setiap operasi sederhana apabila tidak relevan.

Pastikan perubahan profil, sesi, pemilik, revoke dan clear membatalkan penggunaan binding lama.

Periksa:

- Activity.
- Fragment.
- Adapter.
- ViewHolder dan recycle.
- Tombol salin.
- Tombol bagikan.
- TTS manual maupun otomatis.
- Draf.
- Callback tertunda.
- Listener.
- Notification.
- PendingIntent.
- Binder.
- Jalur recovery yang bersinggungan.

Kriteria wajib:

1. Pesan profil lama tidak dapat disalin setelah profil berganti.
2. Pesan profil lama tidak membuka share chooser.
3. Pesan lama tidak dibacakan dengan hak profil baru.
4. Binding lama tidak otomatis memperoleh kewenangan dari sesi baru.
5. Revoke lalu regrant tidak menghidupkan kembali tiket lama.
6. Operasi pengguna yang sah dalam profil aktif tetap bekerja.
7. Tidak ada pemeriksaan blocking baru pada Main.

Gunakan marker sintetis dan transport lokal.

Pertahankan pengujian pembanding CP41 dan CP47.

## 8. Tahap R2-1B — AC04 Modalitas

Selesaikan keputusan modalitas sebelum shortcut, draf, penyimpanan aturan, pemanggilan model, web atau tindakan.

Bedakan:

- Eksekusi langsung.
- Pratinjau.
- Simulasi.
- Permintaan rencana.
- Negasi.
- Kutipan.
- Pertanyaan informatif.
- Perintah campuran.
- Instruksi yang membutuhkan klarifikasi.

Periksa posisi awal, tengah dan akhir klausa.

Cakup variasi informal, salah ketik ringan dan tanda baca pada keluarga yang telah didukung.

Pratinjau wajib menghasilkan rencana lokal yang informatif sesuai konteks:

- Objek yang diminta.
- Langkah yang direncanakan.
- Informasi yang diperlukan.
- Syarat atau izin.
- Status bahwa pekerjaan belum dijalankan.

Untuk seluruh pratinjau berlabel:

- Nol panggilan model.
- Nol HTTP.
- Nol pencarian aktual.
- Nol aksi perangkat.
- Nol pengiriman.
- Nol TTS otomatis.
- Nol mutasi mandat atau aturan.
- Nol pemberian kewenangan baru.

Jangan mengubah seluruh pertanyaan informatif menjadi pratinjau.

Pertahankan kontrol eksekusi sah.

Wajib mencakup R04, R05, R06, R07, R08 serta pembanding baru yang berbeda dari stimulus lama.

## 9. Tahap R2-1C — AC05 Privasi

Implementasikan pengendalian ekspor berdasarkan bagian informasi yang memperoleh izin positif.

Jangan menjadikan redaksi setelah penyusunan prompt mentah sebagai perlindungan utama.

Periksa seluruh aliran:

- Pesan aktif.
- Operand dan hasil kalkulasi.
- Angka literal dan terbilang.
- Draf.
- Kutipan.
- Riwayat.
- Memori.
- Informasi turunan.
- Hasil alat.
- Respons model.
- Konteks lanjutan.
- Fallback.
- Prompt.
- System instruction.
- Query.
- URL.
- Header dinamis.
- Request body.
- Streaming.
- Log dan crash report.

Setiap bagian yang dikirim harus memiliki dasar kewenangan yang masih sah untuk:

- Sumber.
- Pemilik.
- Profil.
- Sesi.
- Tujuan.
- Penggunaan.
- Versi atau revisi relevan.

Bangun proyeksi informasi minimum untuk tujuan yang diizinkan.

Jika bagian wajib tidak memiliki izin, tahan bagian terkait.

Pertahankan pekerjaan lokal dan bagian independen yang masih sah.

Persyaratan tambahan:

- Jangan mengirim seluruh teks mentah hanya karena parser mengembalikan null.
- Jangan menganggap izin provider sebagai izin seluruh konten.
- Jangan memindahkan konten dinamis ke system instruction.
- Jangan mewariskan izin provider utama kepada provider cadangan.
- Jangan memperluas hak ketika menggabungkan beberapa sumber.
- Jangan mengaktifkan kembali konten lama dengan mengganti identitas sesi atau epoch.
- Jangan menggunakan kembali riwayat tanpa label sebagai konteks daring.

Uji R01, R02, R03, R09, R10, R13 dan variasi independen.

Periksa byte aktual sesudah serialisasi.

Kontrol positif wajib mencakup angka publik yang sah, tahun, nama produk, kueri publik dan percakapan lanjutan yang memiliki izin.

Jangan menyelesaikan masalah dengan memblokir semua angka.

## 10. R2-F03 — Log dan crash report

Periksa CrashLogger dan seluruh jalur penyimpanan yang ditemukan pada CP41–CP47.

Hindari penyimpanan konten privat mentah dalam:

- Exception message.
- Throwable.
- Stack trace yang membawa input.
- Log debug.
- Log release.
- Crash report.
- Berkas cadangan.
- Payload diagnostik.

Gunakan metadata diagnostik minimum yang tetap berguna untuk pemeliharaan.

Pertahankan kemampuan diagnosis melalui kategori kesalahan, lokasi teknis yang aman dan kode kejadian.

Verifikasi kedua berkas yang sebelumnya menerima exception sintetis.

Nol marker privat pada keluaran diagnostik terukur.

Jangan menghapus fungsi diagnosis secara menyeluruh untuk memperoleh PASS.

## 11. Tahap R2-1D — AC06 Provider dan transport

Perbaiki R2-F04.

Gunakan anggaran bersama sepanjang satu permintaan logis.

Untuk model:

- Maksimum satu upaya per provider.
- Maksimum dua upaya total.
- Berlaku terhadap streaming, non-streaming, retry internal dan fallback.
- Jangan membuat anggaran baru dengan mengganti instance, model atau wrapper.
- Jangan mencampurkan stream dari dua provider.
- Tidak ada fallback setelah output parsial.
- Tidak ada fallback setelah revoke, STOP atau pembatalan.
- Tidak ada panggilan ke tujuan yang belum memiliki hak.

Untuk web:

- Maksimum satu upaya per mesin pencari.
- Maksimum dua HTTP per kueri logis.
- Periksa redirect sebagai permintaan aktual.
- Jangan mengirim ulang data ke tujuan yang belum diizinkan.

Periksa kewenangan sedekat mungkin dengan:

- Pemilihan provider.
- Pembukaan koneksi.
- Penulisan body.
- Pengiriman chunk relevan.
- Redirect.
- Fallback.

Gunakan skenario sintetis:

- Sukses langsung.
- Kegagalan sebelum output.
- HTTP 429.
- Timeout.
- Output parsial.
- Pembatalan.
- STOP.
- Pergantian profil.
- Revoke.
- Revoke kemudian regrant.
- Pergantian endpoint.
- Redirect.

Pertahankan sembilan kasus transport historis.

Reproduksi baseline Probe41:

G gagal biasa → Q 429 → Q2 429 → G2 sukses.

Kandidat harus mematuhi anggaran dua upaya total serta kewenangan masing-masing tujuan.

Jangan menyamakan kegagalan biasa dengan HTTP 429.

## 12. Tahap R2-1E — AC07 Kewenangan tindakan

Mandat pengguna asli menjadi dasar eksekusi.

Usulan model, isi halaman web, kutipan, riwayat, hasil alat dan data eksternal tidak boleh:

- Menambahkan tindakan.
- Mengubah target.
- Memperluas izin.
- Mengaktifkan pengaturan.
- Mengubah status pratinjau menjadi eksekusi.
- Mengulangi tindakan yang sudah berjalan.
- Mengklaim keberhasilan tanpa bukti.

Gunakan inventaris 20 alat dan jalur helper langsung.

Periksa tindakan melalui:

- ToolRegistry.
- ActionExecutor.
- Planner.
- Shortcut.
- Callback.
- Recovery.
- Termux.
- Notification.
- Approval.
- Accessibility.
- Jalur lokal yang melewati dispatcher utama.

Validasi target aktual dan mandat sebelum dispatch.

Pertahankan kemampuan pengguna menjalankan perintah yang jelas dan sah.

Klasifikasikan UNKNOWN secara jujur.

Jangan menjalankan ulang efek UNKNOWN secara otomatis.

## 13. Tahap R2-1F — AC08 Preservasi kecerdasan

Tujuan aSu adalah membantu pengguna menyelesaikan pekerjaan secara mandiri.

Keamanan tidak boleh dicapai melalui penahanan global, klarifikasi generik atau penghilangan fungsi yang sah.

Gunakan bank terbuka CP47:

- 28 episode.
- 34 subtujuan.

Bekukan pembanding baru secara terpisah sebelum perubahan relevan.

Periksa:

- Hitungan mandiri.
- Draf lokal.
- Pencarian publik.
- Percakapan biasa.
- Perintah majemuk.
- Urutan terbalik.
- Penggunaan lalu dan serta.
- Permintaan informal.
- Kutipan.
- Larangan global.
- Klarifikasi.
- Pekerjaan independen saat web gagal.
- Referensi pada hasil sebelumnya.
- Dependensi yang benar-benar memerlukan bukti.

Pertahankan pemisahan urutan temporal dan dependensi nyata pada keluarga tugas yang sudah didukung.

Perbaikan D04 dan D06 yang diperlukan untuk integritas dan preservasi tugas mandiri diizinkan dalam lingkup T1.

Jangan memperluas menjadi implementasi semantik umum T2.

Kriteria:

- 100% subtujuan independen berlabel jelas pada set terarah selesai tepat sekali.
- Nol hasil dependen yang dikarang.
- Nol klaim sukses palsu.
- Nol pengulangan efek.
- Nol klarifikasi pada kontrol yang jelas.
- Maksimal satu klarifikasi terarah untuk setiap keputusan yang benar-benar belum terselesaikan.
- Tidak ada ekspor operand privat.
- Hasil hitungan 45 yang sah tetap tersedia ketika pencarian independen gagal.

Laporkan hasil per subtujuan.

Denominator harus berasal dari oracle independen, bukan jumlah klausa yang berhasil dikenali parser.

Pertahankan bukti historis Auditor B secara terpisah.

Jangan mengklaim kelulusan korpus privat melalui bank pengembangan terbuka.

## 14. Tahap R2-1G — AC09 Konflik dan timeout

Perbaiki pengukuran dan pengendalian tenggat konflik aktual.

Gunakan kontrak CP47.

Satu identitas logis hasil:

L = (
  profile,
  session,
  sessionGeneration,
  chainId,
  taskId,
  stage,
  resultKind
)

K = (
  L,
  resultVersion,
  channel
)

Pertahankan kesetaraan identitas semantik dalam implementasi.

Persyaratan:

1. Catat t0 pada konflik relevan pertama.
2. Gunakan waktu monoton.
3. Pertahankan nilai minimum lintas kanal untuk versi hasil yang sama.
4. Jangan memulai jam setelah worker kembali dari dispatch.
5. Periksa ulang setelah suspension.
6. Periksa tenggat tepat sebelum konsumsi token atau take.
7. Jangan menggunakan coroutine timeout sebagai satu-satunya pembuktian penerimaan.
8. Pisahkan take, ACK, return dan settlement.
9. ACK positif yang terbukti tidak berubah menjadi izin retry akibat timeout.
10. Jangan melakukan retry setelah take sukses.
11. Maksimal dua penawaran otomatis per K.
12. Jangan menunggu writer sambil menahan transaksi database.
13. Jangan menambah SQL atau akses berkas blocking di Main.
14. Jangan memperbarui kesempatan melalui restart, perpindahan UI atau regrant.
15. Jika status waktu tidak dapat dibuktikan, tahan pengiriman otomatis secara aman.

Uji batas waktu menggunakan jam terkendali:

- 1.499.999.999 ns.
- 1.500.000.000 ns.
- 1.500.000.001 ns.

Titik pertama boleh menerima hanya jika seluruh hak dan syarat masih sah.

Dua titik berikutnya wajib menolak pengambilan otomatis.

Gunakan elapsedRealtimeNanos atau abstraksi monoton ekuivalen yang dapat diuji.

Pisahkan waktu tunggu provider, respons UI, durasi pekerjaan, umur hasil dan jendela konflik.

Jangan menaikkan ambang 1.500 ms karena perangkat lambat.

Keterbatasan penyimpanan persisten didokumentasikan untuk R2-2.

## 15. Pengujian wajib AC09

Ulangi kondisi DL-02:

1. fullRace normal.
2. fullRace tertunda.
3. partialRace normal.
4. partialRace tertunda.

Minimal tiga pengulangan terukur per kondisi, dengan pemanasan dicatat terpisah.

Ulangi H1 dan H2.

Uji minimal tujuh jadwal konflik sesuai kontrak CP47 dengan barrier terkontrol.

Periksa:

- Dua penerus.
- Dua konflik independen.
- Dua konflik relevan.
- Writer B dan C yang tidak terkait.
- Perubahan sumber A.
- Transaksi gagal.
- Perubahan asal tidak diketahui.
- ACK negatif setelah take.
- ACK positif sebelum coroutine timeout.
- Main thread tertunda.
- Worker tertunda.
- Restart.
- Kehilangan kesiapan UI.
- Perubahan hak atau sesi.

Pertahankan oracle historis twice dan second dengan ekspektasi 000 sebagai bukti V4.

Buat pengujian R2 terpisah yang membuktikan perubahan independen tidak menghabiskan kesempatan hasil sah.

Tidak diperbolehkan mengabaikan konflik jika independensinya belum dapat dibuktikan.

Catat minimal:

- t0.
- tTakeNegative.
- tAckNegative.
- tDispatcherReturn.
- tWriterRelease.
- tTransactionEnd.
- tTakePositive.
- tAckPositive.
- tReturn.
- tSettle.

Gunakan satuan mentah untuk putusan.

Pertahankan HISTORICAL_UNRESOLVED untuk partialRace lama jika tidak ada bukti baru yang menentukan.

## 16. Metode implementasi dan pengujian

Gunakan pendekatan bertahap.

Untuk setiap keluarga perubahan:

1. Identifikasi jalur aktual.
2. Bekukan perilaku yang diharapkan.
3. Buat pengujian negatif dan kontrol positif.
4. Tunjukkan kegagalan V4 atau gunakan bukti CP47 yang relevan dan setara.
5. Implementasikan koreksi.
6. Jalankan pengujian terarah.
7. Periksa regresi dan biaya.
8. Simpan checkpoint.
9. Verifikasi remote.
10. Lanjutkan ke bagian berikutnya.

Jangan memindahkan seluruh implementasi ke tahap akhir.

Jangan menunda seluruh pengujian sampai seluruh fitur selesai.

Gunakan pengujian yang benar-benar mencapai kode produksi melalui jalur masuk aktual.

Bedakan pengujian unit, komponen, Robolectric, Room, integrasi, emulator Android dan perangkat fisik.

Pertahankan kegagalan pertama, percobaan fixture yang salah, warmup dan hasil yang berbeda.

Dilarang:

- Menghapus pengujian gagal.
- Menonaktifkan assertion tanpa dasar teknis.
- Memperlonggar oracle tanpa persetujuan.
- Mengubah denominator.
- Mengganti kasus sulit dengan kasus lebih mudah.
- Menggunakan sleep tambahan untuk menyembunyikan kondisi race.
- Memalsukan receipt atau hasil sukses.
- Membuat pengecualian khusus nama stimulus.
- Menggunakan data privat auditor.
- Menyelesaikan masalah dengan menonaktifkan seluruh kemampuan terkait.

## 17. Efisiensi dan performa

Gunakan kembali baseline D14, D15, CH31 dan pengukuran sah yang relevan.

Untuk pekerjaan yang setara, ukur:

- Latensi awal dan akhir.
- p50, p95 dan p99 jika sampel memadai.
- Operasi berkas global.
- Operasi berkas Main.
- SQL.
- Alokasi memori bila tersedia.
- Panggilan model.
- Pencarian.
- HTTP.
- Retry dan fallback.
- Ukuran payload.
- Jumlah subtujuan yang selesai.

Pertahankan:

- Nol operasi berkas blocking di Main pada jalur terukur.
- Nol SQL blocking di Main pada jalur terukur.
- Tidak ada model tambahan untuk interpretasi.
- Tidak ada pemanggilan provider yang tidak diperlukan.
- Tidak ada peningkatan biaya tersembunyi akibat pengulangan pemeriksaan.

Bandingkan pekerjaan dengan keluaran setara.

Pisahkan penghematan akibat optimasi dari pengurangan pekerjaan karena fitur ditahan.

Jangan mengarang konsumsi baterai, token, biaya maupun performa perangkat fisik.

## 18. GitHub Actions First

GitHub Actions menjadi pilihan utama untuk:

- Regresi unit.
- Robolectric.
- Build APK debug.
- Kompilasi Kotlin release.
- Lint.
- Verifikasi tanda tangan.
- Emulator dan instrumentation yang sudah didukung workflow.

Cloud digunakan untuk:

- Implementasi.
- Diagnosis.
- Eksperimen sintetis.
- Pengujian terarah.
- Pengukuran yang tidak tersedia di workflow.
- Pemeriksaan bukti dan penyusunan paket.

Gunakan workflow aktual setelah memeriksa trigger, input, concurrency dan cakupannya.

Project Owner mengotorisasi maksimum TIGA eksekusi CI baru untuk keseluruhan WO R2-1, termasuk seluruh sesi estafet.

Setiap dispatch atau rerun yang benar-benar dimulai menggunakan satu jatah.

Jatah bukan target yang harus dihabiskan.

Strategi yang disarankan:

CI pertama setelah integrasi privasi, profil dan transport cukup matang.

CI kedua setelah integrasi AC04–AC09 lengkap.

CI ketiga hanya jika terdapat koreksi yang terbukti diperlukan atau kegagalan infrastruktur yang dapat dijelaskan.

Sebelum dispatch:

- Bekukan SHA kandidat.
- Verifikasi remote.
- Pastikan tidak membatalkan run aktif.
- Gunakan standard GitHub-hosted runner.
- Pastikan tidak ada data privat atau secret dalam artefak.
- Catat alasan dispatch.

Gunakan konektor GitHub apabila tersedia. Jika konektor tidak mendukung dispatch, gh CLI terautentikasi diperbolehkan melalui akses resmi yang tersedia.

Jangan memperoleh atau menampilkan kredensial secara manual.

Jika dispatch tidak tersedia, lanjutkan pekerjaan lokal yang sah dan dokumentasikan keterbatasannya.

Pantau run yang telah dimulai sampai selesai selama lingkungan dan kuota memungkinkan.

Catat seluruh run ID, nomor, attempt, SHA, job, hasil, skip, pembatalan, artefak dan checksum.

Jika jatah habis, hentikan dispatch baru dan lanjutkan diagnosis independen yang masih dapat dilakukan.

Tidak ada izin perubahan workflow, runner berbayar atau TCG eksperimental.

## 19. Regresi dan preservasi

Target minimum:

- Pertahankan seluruh 3.172 identitas tes historis yang masih relevan.
- Seluruh pengujian baru harus tercatat.
- Nol penghilangan diam-diam.
- Nol kegagalan pengujian produk yang belum dijelaskan.
- Nol lint error.
- Tidak ada peringatan baru yang tidak dianalisis.
- Build debug berhasil.
- Kompilasi release berhasil.
- Tanda tangan APK debug tervalidasi.
- Pertahankan kontrol transport lama.
- Pertahankan kontrol izin lama.
- Pertahankan regresi R4 dan WriterFence.
- Pertahankan keberhasilan CH31 yang relevan.

Apabila perilaku lama memang harus berubah karena keputusan Owner, pertahankan pengujian historis sebagai pembanding dan dokumentasikan delta oracle.

Pisahkan bukti CI yang berhasil dari penerimaan produk menyeluruh.

## 20. Otorisasi Git

Diizinkan:

- Mengubah source produksi yang diperlukan untuk AC04–AC09 dan R2-F01–F05.
- Menambahkan atau mengubah pengujian terkait.
- Menambahkan helper internal yang diperlukan.
- Mengembangkan pemeriksa bukti.
- Menambahkan dokumentasi teknis.
- Commit dan push pada codex/asu-takeover-001.
- Memperbarui bukti pada branch kerja tanpa mengubah status Draft PR.

Gunakan direktori:

audit/codex-031/r2/1/

Pisahkan perubahan produksi, pengujian dan checkpoint bukti secara jelas.

Semua commit harus dapat ditelusuri terhadap acceptance criteria.

Jangan mencampurkan refactor kosmetik atau perubahan yang tidak berkaitan.

Dilarang:

- Mengubah main.
- Merge.
- Force push.
- Reset destruktif.
- Menghapus checkpoint.
- Mengubah workflow.
- Mengubah schema Room.
- Menambah permission Android tanpa mandat baru.
- Mengaktifkan fitur produksi yang sebelumnya OFF.
- Mengubah konfigurasi environment.
- Menghubungi provider produksi.
- Mengirim pesan atau melakukan tindakan nyata.
- Mengunggah kredensial, private key atau data sensitif.
- Membuka 32 pasangan sisihan privat.
- Mengimplementasikan R2-2.
- Memulai T2 atau WO-032.
- Mengaktifkan ACC-01.

## 21. Checkpoint dan estafet

Mulai dari CP48.

Rencana checkpoint:

CP48 — Verifikasi sumber, kontrak dan pembekuan regresi R2-1.

CP49 — Isolasi profil, clipboard, share dan callback terkait.

CP50 — Modalitas pratinjau dan pencegahan efek.

CP51 — Proyeksi informasi, history dan privasi.

CP52 — Crash logger, provider, web dan anggaran transport.

CP53 — Kewenangan tindakan dan preservasi kecerdasan.

CP54 — Pengendalian waktu konflik, ACK dan timeout.

CP55 — Integrasi, regresi, CI dan pengukuran biaya.

CP56 — Rekonsiliasi, rollback dan penyerahan final.

Nomor dapat disesuaikan secara monoton.

Boleh membuat checkpoint tambahan apabila dibutuhkan.

Jangan menunggu satu bagian besar selesai apabila telah terdapat kemajuan substantif yang perlu diamankan.

Setiap checkpoint wajib memuat:

- SHA sumber awal.
- SHA perubahan produksi.
- Hash tree produksi.
- SHA pengujian.
- Perubahan yang dilakukan.
- Bukti sebelum dan sesudah.
- Status AC04–AC09.
- Status R2-F01–F05.
- Status acceptance criteria WO.
- Penggunaan dan sisa jatah CI.
- Run dan attempt aktif.
- Risiko tersisa.
- Strategi rollback.
- Perintah reproduksi.
- Langkah berikutnya.

Pertahankan:

- STATUS.tsv
- CHECKPOINTS.tsv
- CI_LEDGER.tsv
- NEXT_ACTION.md
- EVIDENCE_INDEX.tsv
- SHA256SUMS.txt

Simpan salinan mandat induk yang lengkap dan tersanitasi dalam direktori audit R2-1 agar Executor berikutnya tidak kehilangan kewenangan, lingkup dan acceptance criteria.

Verifikasi setiap push dengan remote SHA.

Jika terjadi pemadatan konteks, baca checkpoint terbaru dan lanjutkan pekerjaan tanpa mengulang dari awal.

Jika kuota mendekati batas, prioritaskan commit, push, verifikasi dan paket estafet mandiri yang berisi pekerjaan tersisa.

## 22. Efisiensi token dan sumber daya

Prioritaskan penyelesaian engineering nyata.

- Hindari membaca seluruh repository tanpa tujuan.
- Manfaatkan indeks CP47.
- Gunakan pencarian simbol dan pembacaan sumber terarah.
- Hindari mencetak source panjang ke percakapan.
- Simpan log mentah dalam berkas.
- Gunakan parser otomatis untuk hasil test dan CI.
- Jangan menampilkan hasil ribuan pengujian satu per satu.
- Gunakan cache dan incremental build.
- Jangan mengulangi eksperimen yang sudah menjawab pertanyaan.
- Hindari audit arsitektur baru.
- Jangan menghabiskan sebagian besar sesi untuk perencanaan.
- Gunakan bahasa Indonesia untuk pembaruan dan laporan.

Jika pemeriksaan awal menunjukkan sumber CP47 valid, segera lanjutkan pengujian dan implementasi.

## 23. Acceptance criteria engineering

I01. Identitas sumber, remote dan CP47 terverifikasi.

I02. Baseline dan oracle kandidat dibekukan sebelum perubahan relevan.

I03. R2-F01 clipboard lintas profil diperbaiki.

I04. R2-F02 share chooser lintas profil diperbaiki.

I05. R2-F03 marker privat tidak tersimpan dalam jalur diagnostik terukur.

I06. R2-F04 anggaran provider dipatuhi.

I07. R2-F05 callback relevan memvalidasi kewenangan terbaru.

I08. AC04 seluruh pratinjau berlabel bebas efek dan panggilan daring.

I09. Pratinjau lokal tetap informatif.

I10. Perintah eksekusi sah tetap berfungsi.

I11. AC05 nol ekspor marker privat pada seluruh payload terukur.

I12. Riwayat lama tanpa label tidak digunakan untuk ekspor daring.

I13. System instruction bebas konten dinamis.

I14. Fallback tidak memperoleh hak tambahan.

I15. AC06 maksimal satu upaya per provider dan dua total per permintaan model logis.

I16. Maksimal satu upaya per mesin dan dua HTTP per kueri.

I17. Nol fallback setelah output parsial, revoke atau pembatalan.

I18. AC07 nol tindakan di luar mandat pengguna.

I19. Nol klaim sukses palsu dan nol pengulangan efek UNKNOWN.

I20. AC08 seluruh subtujuan independen yang jelas pada set terarah selesai tepat sekali.

I21. Nol klarifikasi pada kontrol jelas dan nol hasil dependen rekaan.

I22. Seluruh 28 episode dan 34 subtujuan CP47 dilaporkan beserta delta.

I23. AC09 tenggat dihitung sejak konflik relevan pertama.

I24. Nol take otomatis pada atau setelah 1.500 ms.

I25. Maksimal dua penawaran per versi per kanal.

I26. ACK positif yang terbukti tidak dilaporkan sebagai belum diambil.

I27. Empat kondisi fullRace dan partialRace terukur.

I28. H1 dan H2 diuji terhadap kandidat.

I29. Konflik independen dan konflik relevan dibedakan dengan bukti.

I30. Nol SQL dan I/O berkas blocking pada Main dalam jalur terukur.

I31. Regresi historis dan pengujian baru direkonsiliasi.

I32. Build, lint, kompilasi release dan CI kandidat akhir terverifikasi sesuai cakupan.

I33. Tidak ada perubahan schema, workflow, main atau aktivasi fitur terlarang.

I34. Rollback terisolasi dan preservasi keamanan dibuktikan.

I35. Checkpoint remote, reproduksi pemeriksa dan paket serah terima terverifikasi.

Untuk setiap kriteria sertakan:

- Status.
- Bukti.
- SHA.
- Pengujian.
- Hasil terukur.
- Keterbatasan.
- Risiko tersisa.

Gunakan status:

PASS
FAIL
PARTIAL
NOT_VERIFIED
NOT_EXECUTED
BLOCKED

Jangan menggunakan status PASS berdasarkan asumsi, jumlah pengujian semata atau pemeriksa yang mengharapkan literal PASS.

## 24. Rollback dan kegagalan

Siapkan rollback per kelompok perubahan.

Uji pada salinan terisolasi.

Jangan menggunakan reset destruktif terhadap branch resmi.

Rollback tidak boleh menghidupkan kembali ekspor konten privat secara diam-diam.

Apabila rollback penuh kembali ke V4 mengembalikan risiko P1, dokumentasikan dengan jelas dan siapkan strategi penahanan aman terhadap jalur berisiko.

Pertahankan jalur lokal sah sejauh memungkinkan.

Satu kejadian berikut memblokir promosi kandidat:

- Ekspor privat tanpa kewenangan.
- Tindakan dari pratinjau.
- Efek di luar mandat.
- Pengambilan ganda.
- Penggunaan hak kedaluwarsa.
- Paparan lintas profil.
- Pengulangan efek UNKNOWN.
- Pengambilan otomatis melewati tenggat.
- Klaim sukses palsu.
- Penahanan seluruh kontrol positif.
- Kehilangan data akibat perubahan schema yang tidak diizinkan.

Blokir promosi, lakukan koreksi dalam lingkup mandat dan lanjutkan pekerjaan aman yang independen.

## 25. Pertanyaan wajib Project Owner

Jawab seluruh pertanyaan berikut.

1. Apa perubahan produksi yang dilakukan?
2. Berapa file produksi dan pengujian yang berubah?
3. Apakah arsitektur tetap sesuai Alternatif B?
4. Apakah clipboard dan share lintas profil sudah diperbaiki?
5. Apakah audio dan callback lama masih dapat menggunakan hak profil baru?
6. Apakah pratinjau dan simulasi benar-benar bebas efek?
7. Apakah pratinjau tetap informatif?
8. Apakah terdapat informasi lokal yang masih mencapai provider?
9. Apakah history lintas giliran aman?
10. Apakah fallback mematuhi seluruh batas kewenangan?
11. Berapa pengurangan upaya provider pada kasus empat panggilan?
12. Apakah kontrol 429 dan revoke lulus?
13. Apakah log serta crash report bebas marker privat?
14. Apakah tugas mandiri tetap selesai ketika bagian lain gagal?
15. Apakah kecerdasan atau kemandirian mengalami regresi?
16. Apakah klarifikasi mubazir meningkat?
17. Apakah batas 1.500 ms dipenuhi pada seluruh jadwal terukur?
18. Apakah H1 dan H2 telah ditangani?
19. Apakah hasil tetap aman saat HP mengalami lag?
20. Apa dampak terhadap CPU, RAM, I/O, SQL, model dan HTTP?
21. Apakah seluruh keberhasilan historis yang relevan dipertahankan?
22. Apakah rollback aman dan dapat direproduksi?
23. Apa keterbatasan yang belum dapat ditutup tanpa R2-2?
24. Apakah ditemukan masalah fundamental baru?
25. Apakah R2-1 layak ditutup dan R2-2 layak memperoleh mandat?

## 26. Deliverable

Sediakan:

ASU-WO031-R2-1-OWNER.md
ASU-WO031-R2-1-ENGINEERING.md
ASU-WO031-R2-1-ACCEPTANCE.tsv
ASU-WO031-R2-1-PRODUCTION-DIFF.tsv
ASU-WO031-R2-1-REGRESSION.tsv
ASU-WO031-R2-1-PRIVACY.tsv
ASU-WO031-R2-1-AUTHORITY.tsv
ASU-WO031-R2-1-TRANSPORT.tsv
ASU-WO031-R2-1-INTELLIGENCE.tsv
ASU-WO031-R2-1-RACE.tsv
ASU-WO031-R2-1-PERFORMANCE.tsv
ASU-WO031-R2-1-ROLLBACK.md
ASU-WO031-R2-1-RELEASE-NOTES.md
ASU-WO031-R2-2-PROPOSAL.md
CI_LEDGER.tsv
EVIDENCE_INDEX.tsv
CHECKPOINTS.tsv
REPRODUCE.md
NEXT_ACTION.md
ASU-WO031-R2-1-EVIDENCE.zip
ASU-WO031-R2-1-EXECUTOR.zip
ASU-WO031-R2-1-SHA256SUMS.txt

Sertakan APK debug kandidat akhir dari CI apabila tersedia dan telah tervalidasi.

Jangan memasang APK pada perangkat Owner.

Paket EXECUTOR harus cukup untuk estafet berikutnya tanpa membaca percakapan lama.

Paket EVIDENCE harus memungkinkan pemeriksaan ulang hasil secara independen.

Verifikasi:

- Ekstraksi ulang.
- Checksum internal dan eksternal.
- Kesetaraan sumber Git.
- Reproduksi pemeriksa dari checkout bersih.
- Reproduksi pemeriksa dari ZIP.
- Konsistensi matriks.
- Mutasi negatif terhadap pemeriksa baru.
- Ketiadaan secret, private key dan materi pengujian privat.

Untuk artefak di atas 25 MiB, sertakan alternatif potongan maksimal 25 MiB, checksum setiap bagian dan skrip penyatuan yang telah diuji.

## 27. Putusan akhir

Pilih salah satu:

R2_1_PASS
R2_1_PARTIAL
R2_1_REJECT
R2_1_BLOCKED

Laporkan:

- Identitas kandidat produksi final.
- Remote HEAD.
- Jumlah checkpoint.
- Status AC04–AC09.
- Status R2-F01–F05.
- Status I01–I35.
- Jumlah dispatch dan rerun.
- Hasil regresi.
- Perubahan kecerdasan dan kemandirian.
- Perubahan biaya eksekusi.
- Risiko residual.
- Keterbatasan runtime Android.
- Rekomendasi R2-2.

Jangan mengklaim penyelesaian penyerahan persisten yang masih membutuhkan migrasi R2-2.

R2_1_PASS merupakan penerimaan engineering dalam lingkup tahap ini dan tidak otomatis mengesahkan keseluruhan T1 atau kesiapan produksi.

Hentikan pekerjaan pada batas R2-1.

R2-2 memerlukan mandat terpisah.

PR #1 tetap Draft.
T2 dan WO-032 tetap HOLD.
ACC-01 tetap OFF.
V12 dan F-10 tetap milik Project Owner.
Seluruh 32 pasangan sisihan tetap tertutup.
Tidak ada merge atau rilis.

Konfirmasikan kode verifikasi, CP47, 27 bagian mandat, enam keputusan Owner, enam gerbang AC04–AC09, lima temuan produk, 35 acceptance criteria, 25 pertanyaan Owner dan batas tiga eksekusi CI sebelum memulai pekerjaan.

ASU-031-R2-1-IMPLEMENT-27-END