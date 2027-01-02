# Keputusan WO-022

## Satu jalur lokal

Chat membaca mandat dari giliran asli sebelum mengeksekusi frame. Countdown.execute mengurutkan simpul di bawah mutex. Parameter, larangan, pengecualian dan referensi tetap milik GoalFrame. Hasil bernomor hanya berlaku dalam giliran itu. Syarat yang belum teramati ditahan. Langkah dengan dependensi memerlukan VERIFIED. Langkah mandiri boleh berlanjut. UNKNOWN tidak memicu percobaan ulang otomatis. Dispatch perangkat dibatasi per jenis operasi per giliran, dengan slot timer dan pengingat berbeda. Cara ini konservatif untuk dua target berbeda dengan operasi sama.

Pemeriksaan memakai tiket ExecutionControl, profil, sesi, generasi otorisasi, status coroutine dan mode ON. Chat dan TTS menerima satu proyeksi. Draf serta parameter lokal tidak ditambahkan ke riwayat prompt. Hasil HELD mencakup rencana, kekurangan informasi, pembatasan dan izin. UNKNOWN berarti bukti belum memadai. VERIFIED terikat pada jenis observasi, misalnya catatan jadwal, bukan penerimaan notifikasi. Kumpulan hasil campuran dilaporkan per langkah. Tidak ada status global persisten baru.

## Integrasi

DeviceRequest.select mencari label eksak yang unik dan memeriksa ulang sebelum executeLaunch. Peluncuran memakai ToolRegistry, kebijakan lama, bukti D dan persetujuan E1 melalui jalur peluncuran yang ada. Hanya callback bukti dan hasil SUCCEEDED dapat membuka dependensi. TwoBrainRouter dan SemanticProposalValidator tetap menolak promosi frame lokal menjadi alat provider. MultiStepPlanner tetap memegang eksekusi eksternal dan H09. Tidak ada alat shell baru atau grant turunan. Efek lokal baru tidak menerbitkan bukti D atau memori E1.

DeviceRoutes memilih API Android langsung di IO. Volume hanya untuk media eksplisit. Kamera hanya untuk senter setelah izin tersedia, tanpa permintaan otomatis. Handler Jam dan pengaturan dipilih sebelum dispatch. Panel Wi-Fi dapat turun ke setelan Wi-Fi bila panel tidak tersedia. Intent tidak pernah cukup untuk menyatakan hasil akhir. Pembacaan baterai dan pencarian aplikasi paralel pada rute DeviceRequest lama tetap berlaku. Frame dengan tepat dua pembacaan mandiri baterai dan volume dapat berjalan paralel. Frame lain tetap serial.

## Waktu dan privasi

Timer Chat lama tetap volatil. Gunakan “pasang timer persisten 7 menit” untuk menyimpan jadwal atau “setel timer android 5 menit” untuk meminta aplikasi Jam. “Ingatkan aku dalam 12 menit” dan “ingatkan saya jam 08:30” memakai slot pengingat. “Cek”, “ubah … jadi 8 menit” dan “batalkan” menerima objek “pengingat” atau “timer persisten”. Jadwal kalender mengikuti tanggal lokal terpilih dan zona sistem. Durasi memakai elapsedRealtime pada boot sama dan waktu dinding setelah reboot. AlarmManager.setAndAllowWhileIdle tidak membutuhkan izin alarm presisi.

Kunci memuat hash pemilik dan revisi kontrol. Nilai hanya memuat UUID jadwal, waktu dan nomor boot. Jadwal pengganti dipasang sebelum catatan aktif ditukar. Wakeup usang tidak dapat mengaktifkan UUID lain. Penghapusan sinkron mendahului notifikasi. Jika proses mati di antaranya notifikasi dapat hilang. Notifikasi lewat satu jam, sesi tidak cocok, mode OFF atau izin dicabut dilewati. Tidak ada janji pengiriman tepat waktu. Tidak ada isi pesan yang disimpan.
