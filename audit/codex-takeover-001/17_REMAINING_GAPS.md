# Risiko yang tersisa

- P0 verifikasi lintas proses. Uji kill setelah INTENT, antar-pencabutan, menjelang commit dan sesudah commit. Periksa fence D, bukti mentah, duplikasi, profil dan pemulihan setelah boot. Buka ulang database saja tidak menguji proses Android mati.
- P0 dua database. Tidak ada commit terdistribusi. Perubahan sesudah pembacaan terakhir, operasi yang seluruh riwayatnya hilang sebelum penemuan pertama dan keterkaitan sibling jika taskId dalam JSON hilang memerlukan review. Jangan longgarkan barrier saat kepemilikan tidak dapat dibuktikan.
- P0 kebijakan owner. Sesi null memblokir tindakan. Perlu keputusan pemilik untuk jalur persetujuan saat chat history dinonaktifkan. Jangan berasumsi task lama memiliki owner per profil tanpa kolom otoritatif.
- P1 uji UI untuk pending, partial, UNKNOWN, pergantian profil dan keyguard pada Android nyata. Periksa juga pertumbuhan transitionLog pada retry jangka panjang.
- P1 triase lint lama dan restorasi 225 sumber berdasarkan kontrak, termasuk lima file inkompatibel. Kehilangan ZIP historis membatasi audit forensik.
- Belum ada audit independen atau keputusan penerimaan pemilik. Release tidak diizinkan.
