# WO-017
Basis b08835b. CI #49 pada 60af51e mendahului perubahan agenda dan rentang 01f5395. Grand Audit asli belum ditemukan. CH17 internal 60 giliran, 1–20 pengembangan dan 21–60 tahan sampai pengukuran, 12 koreksi terkait. Uji Robolectric memakai fixture CH16. Angka = menit dan alokasi wajib, Y = dua pekerjaan kemarin termasuk satu hasil tak pasti, NONE = jangan keluarkan ringkasan, ASK = minta durasi. Catat efek dan respons. Uji pemulihan terpisah. Ukur baseline sebelum perbaikan. Sisa tiga CI.

935ee66 membekukan CH17. Tambahan REC17 sebelum perubahan produksi mengukur sembilan kegagalan atau gangguan terpisah di pengingat, laporan paralel dan resolver paket. Resolver hanya mengukur pemilihan tujuan, tanpa mengirim intent. Tambahan uji empat provider palsu membandingkan pemanggilan aktual dengan jawaban router. Nilai awal belum dihitung.

Arsip Grand Audit asli diterima setelah pembekuan. Sebelum mengubah produksi, isolasi CH17 diperbaiki karena instance Chat baru kehilangan draf awal. Setiap dialog baru kini menyiapkan ulang draf yang sama dengan assertion. Input dan oracle tidak berubah. REC17 basis 3/9. Reproduksi empat panggilan vs laporan satu gagal sesuai dugaan.
