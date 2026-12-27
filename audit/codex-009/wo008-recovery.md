# Rekonstruksi WO-008

Basis [69f7abc](https://github.com/zuk82/misc-dat-731/commit/69f7abc) sampai [2dfc7bb](https://github.com/zuk82/misc-dat-731/compare/69f7abc...2dfc7bb) mencakup tujuh commit, 31 berkas, 990 baris masuk dan 119 keluar. Salinan lokal bersih disinkronkan lewat fast-forward. Tidak ada perubahan lokal WO-008 lain yang bisa dipulihkan.

| Commit | Yang dipertahankan |
|---|---|
| cba6f2b | Amplop hasil Termux, kegagalan penyedia dan isolasi status |
| d839035 | Intent dan URI dari Chat, dua penerima, D dan E1, halaman aktif |
| 750d3c7 | BriefPlan, agenda, penahanan saat tulis gagal, pemulihan setelah proses mati |
| 06e75a2 | Tiket pembuatan shell dan status planner tanpa teks bebas |
| b8faea6 | Isolasi Room dalam pengujian mode |
| cb6d7ec | Persiapan Android Q dan penghentian penerima dari host setelah tanda terima |
| 2dfc7bb | Validasi Safe Mode atas perintah asli, penolakan pemutaran jurnal tersensor |

[CI 27](https://github.com/zuk82/misc-dat-731/actions/runs/52054692917) adalah hasil hijau terdahulu. [CI 28](https://github.com/zuk82/misc-dat-731/actions/runs/52059765262) di b8faea6 lulus enam titik restart dan penerima URI menyelesaikan pemuatan setelah proses pemanggil dihentikan. Host kemudian menunggu isi persis seluruh riwayat URI sebelum membuka papan, sedangkan instrumentasi sudah menunggu layar papan. Setelah 25 detik instrumentasi gagal. Saat itu penerima mematikan proses sendiri. Log tidak mencatat isi aktual berkas dan tidak membuktikan penyebab ketidakcocokan. cb6d7ec memindahkan penghentian ke host. WO-009 menambah konfirmasi host setelah penghentian dan setelah tanda siap setiap skenario, menunggu aktivitas sumber ditutup serta melaporkan tahap dan jumlah node tanpa teks layar.

[CI 29](https://github.com/zuk82/misc-dat-731/actions/runs/52060970347) di 2dfc7bb menghasilkan 2.451 kasus aplikasi dan 293 discovery, 243 suite, nol gagal, error dan skip. Lint CI 314 peringatan. Artefak 17956887882 menyimpan hitungan suite. Artefak 17956627378 dan 17957210048 menunjukkan Home terang dan startup kembali HOT. Tidak ada gambar swipe. Pesan generik keluar sebelum pengukuran piksel swipe. Status start tidak menjamin fokus atau halaman yang terlihat. Pemeriksaan baru merekam fokus, jenis kontrol, dimensi, orientasi dan kecerahan terpisah, tanpa menyimpan hierarki.

Sumber register tambahan 147 baris tidak ditemukan sebagai berkas WO-008 dalam riwayat Git yang tersedia, artefak #29, ruang kerja atau pencarian Dropbox. Rekonstruksi WO-009 menggunakan teks identitas sumber. Kesamaan jumlah tidak membuktikan kesamaan dengan salinan yang hilang.
