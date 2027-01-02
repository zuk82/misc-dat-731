2026-12-30T17:41:01Z
# CH30-R4 · protokol sebelum pengukuran
ASU-R4-OUTER-34. Dasar CI 85 ecf371ee47a27104df3fed9cba1087b235de3a39,
handoff d03e18062ba0f2b15c903861eef94cb389bf7897, produksi 023d34c200776e2365707e83a37c9e15f65685c3.
PLAN.tsv merinci variasi, dibaca bersama prasyarat dan kriteria lengkap ACCEPTANCE_CRITERIA.tsv.
BL-01/02 terpisah. Hanya data sintetis dalam satu proses, Robolectric 33 dan Room berkas.
Larangan dispatch termasuk rerun dan pemicu tidak langsung.

* A mencari kenari. Jika lintas tahap, kenari lalu nilam. Parsial hanya kenari berhasil,
  nilam kosong. Setiap baris benar persis “• q — https://example.org/r4-q”.
  Penutup lengkap “✅ Tujuan selesai dan bukti hasil terverifikasi: Semua hasil pencarian terverifikasi.”
  Dua baris parsial “Bagian yang belum tersedia — nilam” dan
  “Pencarian tidak menemukan hasil. Coba kueri alternatif.” Pisahkan LF.
  Cocokkan payload utuh dan identitas pemilik/sesi, tanpa cuplikan.
  Hanya take sinkron sekali di Main, urutan Chat → suara jika diminta → entri persisten
  setelah buka ulang. Respons ambigu tidak memberi bukti tampilan atau audio.
* B READY, rantai lain, anak tahap berikutnya. Publikasikan lewat ManagedPlan.publish
  dan advanceStage. Untuk overlap, tahan sesudah INSERT sebelum UPDATE induk,
  setelah snapshot kanal sasaran. Lepas saat pengirim tersuspensi sesudah tawaran
  kosong atau sudah memasuki validasi ulang. Bukti urutan kejadian, bukan sleep.
  Wajib buktikan dua mutasi dalam transaksi yang sama, akhir luar, baca balik induk
  retired dan anak ada atau rollback induk asli dan anak absen, serta A tetap.
  Akhiran 1 dan 2 adalah satu atau dua instance Room pada berkas sama. Sarangkan
  transaksi nyata, dengan rollback luar atau kegagalan anak yang memaksa rollback.
  Ulangi commit dan rollback pada kedua topologi. Ulangan di luar denominator.
* Prioritas memakai API produksi. Untuk stale mutasikan langkah atau hapus sumber
  sebelum take. sharedChange/Delete sesudah validasi terakhir, A tetap. Konflik
  pertama netral juga mendahului interupsi hak dan waktu pada R4-16/17,22,29,33.
  Gunakan STOP, izin pulih, pemilik, sesi, ekspor, pembatalan dan kedaluwarsa
  terpisah. Bedakan tidak ada listener, ack kosong, take lalu false/throw/cancel,
  closure lama, dua kali atau thread lain. Injeksi konflik riwayat sebelum commit
  dengan bukti tidak bertahan dan exception sesudah commit secara terpisah.
* Persaingan dari snapshot setara melalui barrier sebelum CAS. Satu menang,
  tunggu yang kalah keluar sebelum pengiriman, periksa kepemilikan. Resume permintaan
  sama sesudah buka ulang. UNKNOWN tanpa bukti dilarang sukses atau replay.
  Uji penahanan hanya di salinan terpisah, termasuk perubahan bukti dan kontrol sah,
  nol fallback sukses serta jurnal tetap ada.
* Dua kesempatan termasuk upaya tanpa tawaran. Satu tenggat monoton 1500 ms
  dari konflik, uji tahan penulis sampai timeout, dua transaksi terpisah dan lewat
  waktu saat baca atau take. Jam hak dan waktu operasi kembali dicatat terpisah.
  Probe pemilik helper, kedua begin, akhir fisik, exception, rollback, autocommit,
  cache, pembatalan penunggu lain, dan kesehatan sesudah gagal finalisasi.
* Catat urutan, durasi, generasi, otorisasi, transaksi dan pembacaan global vs
  per putaran, tulis, CAS, aksi/web/model/efek dan penutupan. Maksimal satu baca
  per sumber unik per validasi, nol SQL Main, nol transaksi atau kunci pengirim
  ketika callback, nol SQL koordinasi dan nol kerja tambahan karena pemulihan.
  quiet tanpa konflik, neutral dengan B, overlap dengan pembaca lain teratribusi.
* Gagal prasyarat atau barrier adalah masalah fixture, tidak boleh jadi PASS.
  Simpan percobaan awal, ulangi dengan instrumen identik. FAIL bila hasil salah,
  hilang, ganda, usang atau ada replay. Mutasi negatif isi, duplikasi dan efek
  harus ditolak terpisah. Kasus penting dinilai lintas jejak dan bukan dari JUnit saja.
  Status baris mengikuti variasi terlemah. Jangan ubah denominator lama atau oracle.
