# WO-011 · checkpoint

Basis 0ac68c3e8b0e4a162fb151c4a0d9033c1332f79a di codex/asu-takeover-001, Draft #1. Dua commit bukti sejak d5bafbd. CI #35 sukses. Korpus dibekukan a52a4aa, pengukuran 4e94261, pembandingan dua berkas dan uji interupsi H09 91eeb64. Uji lokal dan integrasi belum selesai. Jalankan ChallengeChatTest di basis dengan dua berkas uji dari 4e94261 lalu bandingkan kandidat. Tiga dispatch tersisa. OFF dan V12 dipertahankan.

## Integrasi b716071af4b551851215a948dd4706f102380daf

Chat 49/100 → 93/100 sesuai penanda beku. Uji terarah lolos termasuk dua koneksi Room, loopback, decoding, kontrol tautan dan kompilasi instrumentasi. Skenario 31, 37, 42, 60, 69, 75, 77 perlu ditinjau tanpa mengubah oracle. Hasil perangkat belum diketahui. Periksa `gh run view 52096324274`, JUnit lokal, lint serta bukti tiga aplikasi, H09, T40 dan PSS sebelum menarik kesimpulan. CI #36 berjalan, sisa dua dispatch khusus perbaikan.

## Perbaikan 8fb569e

CI #36 build gagal saat pembuatan fixture FieldChatTest karena ID field-* dipakai juga oleh ChallengeChatTest di ledger D satu proses. API 33 lolos termasuk tiga aplikasi, kematian proses dan reboot. API 29 masih berjalan. Setelah memisahkan ID, uji gabungan lolos. Tiga kasus pembacaan tanpa maksud diperbaiki setelah melihat holdout, retest 96/100. Prioritas dan FIFO saat startup, batas kontrol, pemeriksaan duplikasi URL dan segmen relatif ditambahkan. Regresi penuh sedang berjalan. Tunggu bukti job 161086692005 sebelum dispatch kedua. Dua dispatch tersisa.

## Integrasi e6e65f8

Lokal 8fb569e lulus 2.486 + 293, lint 0/272 dan APK terverifikasi. #36 API 29 kehabisan waktu saat am start -W upgrade sebelum cek Room. Probe am dibatasi dan uji foreground wajib sebelum pengukuran ulang. Sumber aplikasi identik. Periksa `gh run view 52100341570` (#37) khususnya T40, H09, tiga aplikasi dan APK. Satu dispatch tersisa.

## Kandidat 4de32b437fa4605e4a0f4a92406e357f8238cb97

CI #37 build dan API 33 lolos. API 29 gagal membandingkan seluruh baris tugas reupgrade, sementara provider H09 lolos termasuk interupsi aktif. Startup normal dapat membersihkan rantai CANCELLED. Uji T40 memisahkan snapshot saat dijeda dan pengujian pembersihan. Assembly instrumentasi dan lint lokal lolos. Periksa `gh run view 52102089185` (#38), lalu artefak dan checksum. Tidak ada kuota dispatch WO-011 tersisa.
