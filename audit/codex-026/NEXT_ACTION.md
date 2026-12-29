# WO-026 · pra-dispatch 1
Dasar 177086c, sumber aplikasi dan alat b2e668d9b1aafd5148cd1ad36829764ffc5ccc6a. Baseline 7/11, pertama 9/11, kandidat 11/11. Regresi pertama 2.943/2.944, tiga ketidaksesuaian CH24 dalam satu metode uji. Setelah koreksi izin awal, CH24 dan CH26 serta 50 uji terarah lulus, build debug, Kotlin release, instrumentasi dan lint lokal lulus. Regresi dua modul sedang diulang.

Run terakhir #76. Saat checkpoint 0/2 terpakai. Alokasikan satu dispatch pada SHA checkpoint ini sesudah pemeriksaan remote. Sebelum tindakan CI selanjutnya periksa run sejak #76, termasuk rerun. Sisa setelah dispatch pertama 1/2, khusus koreksi berbukti. Jangan menggandakan dispatch. Pertahankan Draft PR #1, V12 milik Owner. A008 belum dimulai.
