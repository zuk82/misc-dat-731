# Putusan R2-1 untuk Project Owner

**R2_1_PARTIAL. Pertahankan Draft PR dan tahan promosi.** Kelemahan pemeriksa terbukti dan sudah dikoreksi. Proyeksi prompt sekarang mempertahankan anggaran permintaan. Pada uji pencarian dahulu, hasil web tampil sebelum hitungan. Bukti belum mencakup setiap pemanggil, setiap penerima atau pemulihan setelah proses mati.

Proyeksi [CP63](https://github.com/zuk82/misc-dat-731/commit/1a5459249483b82e04b47351abe2a91aea4c96aa) · Integrasi [CP68](https://github.com/zuk82/misc-dat-731/commit/a6ebe6af97e84f6e265d06412dc97f158c2348e4) · [Produksi CP69](https://github.com/zuk82/misc-dat-731/commit/96ef1bf413cfea779e490b069dab9a8a64804d50) · [Matriks putusan](ASU-WO031-R2-1-CLOSURE-ACCEPTANCE.tsv) · [Reproduksi](REPRODUCE.md)

## Jawaban untuk 20 pertanyaan

1. **Temuan Dev Lead benar.** CP59 menerima empat jejak dengan hasil mendahului penawaran. Kombinasi tiga Chat juga diterima setelah kedua manifest dihitung ulang.
2. **Keempatnya sekarang ditolak.** Dua kelompok masing-masing 32 uji negatif lulus, termasuk pemeriksa CP59 dengan modul R3 baru. Kontrol positif menerima kedua pemenang D1 yang sah.
3. **Delta oracle didukung untuk delapan fixture.** Empat perbedaan berasal dari CAS prioritas independen. B1 tetap memerlukan revalidasi sesudah rollback dan C1 tetap menolak hasil. Belum cukup bukti untuk menyatakan semua kemungkinan sumber independen.
4. **Tidak ditemukan regresi produksi yang disamarkan di delapan jejak.** Pemeriksa antara di CP61 terlalu ketat untuk D1. Koreksi CP65 mensyaratkan pemenang tunggal konsisten dari penawaran sampai hasil. Tidak ada assertion fixture yang dihapus.
5. **Belum semua jalur terbukti.** Dua reproduksi proyeksi CP59 mengizinkan upaya ganda pada objek anggaran. Perbaikan menutup jalur itu. Wrapper yang menerima teks tanpa identitas permintaan masih perlu penelusuran.
6. **Tidak ada perluasan hak yang teramati pada kontrol fallback.** Pada revoke, ABA, STOP, pembatalan, pergantian profil dan keluaran parsial tidak ada upaya cadangan. Cakupan terbatas pada transport sintetis.
7. **Callback lama ditahan pada kontrol row.** Sembilan uji lulus. Validasi penerima akhir untuk semua 268 disposisi belum terbukti.
8. **F01–F04 bertahan dalam reproduksi terbatas, F05 parsial.** Variasi waktu, pergantian proses dan jaminan setiap sink tetap terbuka.
9. **Pekerjaan independen dipertahankan.** Hasil 45, 37, 64 dan 68 tetap tersedia pada variasi yang sesuai. Harga dependen tanpa sumber angka tidak diterka.
10. **Urutan sudah sesuai pada tujuh kontrol.** Untuk bunga kapas, tautan terverifikasi muncul lalu 832725. P1b tanpa hasil menampilkan status dahulu lalu 45. Urutan hitung dahulu tetap berfungsi.
11. **Dua dari 34 subtujuan parsial.** history membuktikan retensi baris lokal tanpa izin prompt, belum membuktikan penyimpanan sebagai catatan. recover membuktikan pembacaan sesuai sesi, belum membuktikan peninjauan setelah restart dengan DISPLAY baru. Jangan menambah STORE secara tersirat.
12. **Latensi CP59 tidak meningkat secara konsisten.** Dua seri enam batch menghasilkan arah perubahan yang berbeda untuk kalkulasi. Dalam seri terakhir p95 CP69 dibanding CP59 turun dari 9,729 ke 8,988 ms untuk kalkulasi dan 126,567 ke 125,433 ms untuk campuran. Selang median berpasangan mencakup nol.
13. **CPU dan memori bervariasi antarseri.** Pada seri terakhir CPU JVM median 26,626 detik dan RSS puncak median 464.256 KiB, masing-masing sekitar 0,3% dan 1,0% lebih rendah dari CP59. Satu model dan satu kueri tiruan per campuran. Nol berkas dan SQL blocking teramati di Main pada probe biaya. Tidak ada data tagihan atau baterai.
14. **1.500 ms dipatuhi pada objek yang diuji.** Tepat pada tenggat sudah ditolak. Enam belas pengikut sesudah pembukaan ulang Room tidak mengulang penawaran. Objek baru tanpa CAS luar menerima arm ketiga dalam uji isolasi. Realisme pada perangkat tidur belum terbukti.
15. **Rollback luas tidak disarankan.** Memulihkan CP59 mengembalikan kelemahan proyeksi dan urutan. Tiga belas reverse/forward source lulus. Perilaku aman, preservasi data dan kompilasi tiap kombinasi belum terbukti.
16. **CI kandidat** dirinci pada bagian integrasi di bawah. Cakupan yang tidak disediakan workflow tetap terpisah dari putusan CI.
17. **Empat dispatch Closure, nol rerun.** #93 menjawab integrasi awal R3. #94 menguji perubahan produksi dan koreksi D1. #95 menambahkan diagnostik sesudah kegagalan #94. #96 menguji CP69 setelah perbaikan prioritas. Tiga dispatch mandat induk #90–92 tetap dicatat terpisah.
18. **Bukti tersanitasi berada di GitHub.** Gunakan GITHUB_HANDOFF.md dan indeks pascapublikasi untuk memeriksa pengiriman ZIP. Artefak Actions memiliki masa retensi terbatas. Tidak ada data privat dalam serahan yang dimaksudkan untuk publik.
19. **R2-2 diperlukan bila Owner menghendaki kesinambungan transaksi setelah proses mati.** Identitas hasil, arm, waktu konflik dan receipt tidak dapat dipulihkan dari memori yang hilang. Ketidakpastian hak STORE dan celah callback dalam proses tetap pekerjaan tersendiri.
20. **Belum layak ditutup atau otomatis dilanjutkan.** Selesaikan bukti sink, batas permintaan, pengujian review dan rollback. Owner perlu menetapkan kebijakan retensi dan peninjauan sebelum memberi mandat persistensi baru.

T1 PARTIAL. T2 serta WO-032 HOLD. ACC-01 OFF. V12 dan F-10 milik Owner. Tidak ada merge, instalasi pada perangkat Owner atau aktivasi.

## Integrasi akhir

[CI #96](https://github.com/zuk82/misc-dat-731/actions/runs/53257566152) pada CP69 lulus. JUnit 2.900 app dan 293 discovery tanpa gagal atau skip. R3 8/8, CH24 48/48, emulator API 29 dan 33, APK debug bertanda tangan v2, kompilasi Kotlin release dan lint sukses. Ada 279 peringatan dan nol error. [Arsip APK debug](https://github.com/zuk82/misc-dat-731/actions/runs/53257566152/artifacts/18449801661) tersedia dengan retensi tiga hari, bukan aset prerelease. Pemeriksaan tanda tangan mengandalkan apksigner pada runner. Penyebab persis kegagalan #94 belum diketahui meski #95 dan #96 lulus.

Pada pembekuan CP70, 25 dari 35 item I dan 15 dari 25 RC berstatus IMPLEMENTED_VERIFIED dalam cakupan masing-masing. Sisanya PARTIAL. AC04 terverifikasi pada input berlabel, AC05–09 parsial. Verifikasi publik RC24 dan RC25 dicatat setelah pembekuan. Tetap R2_1_PARTIAL.
