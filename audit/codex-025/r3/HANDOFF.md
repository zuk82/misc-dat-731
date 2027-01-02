# WO-ASU-CODEX-025-R3 · Verifikasi akhir Termux

[Run #72](https://github.com/zuk82/misc-dat-731/actions/runs/52349563277) · [Draft PR #1](https://github.com/zuk82/misc-dat-731/pull/1) · [Audit dan reproduksi](AUDIT.md) · [Validasi](validation.json) · [Manifest](evidence-manifest.json)

Kelanjutan dari ded46222d586e6fc1183f749b63f024d0f6c2a26 dengan perbaikan 6f2306f. SHA CI eefd4d779a90921e07c5a0e929c1b38b156d6d2a pada codex/asu-takeover-001. Sumber aplikasi identik dengan bcd3406a4c63b07f87f55057f0c4c7e51b0a97e1. Otorisasi tambahan pemilik digunakan 1/1 setelah tiga dispatch sebelumnya. Tidak ada pengulangan. Status #71 tetap gagal dalam arsip R2.

## VERIFIED_EMULATOR dan VERIFIED_REAL_PROVIDER

[API 29](ci72-api29.txt) · [API 33](ci72-api33.txt)

Pada AVD API 29 dengan Termux asli 0.118.3, dua sampel pertama melihat proses tanpa shell. Sampel ketiga mendeteksi satu shell interaktif sebelum pemeriksaan UI. Tidak ada peluncuran ulang bootstrap. Sepuluh pemeriksaan widget menemukan satu terminal tanpa dialog. Tidak ada dialog yang ditutup otomatis. Ini bukti satu pengujian berhasil pada sumber tersebut. Penyebab pasti hilangnya proses di #71 tetap belum teridentifikasi.

Upgrade, navigasi, T40 serta sembilan fase provider lulus. Pemeriksaan H09 meliputi kondisi berkas hilang, exit tanpa keluaran, digest cocok dan berbeda, perbandingan empat langkah, salinan adaptif, buat, ubah, salin, bandingkan, hapus, konflik prasyarat dan tujuan yang sudah terpenuhi. Dua restart dan reboot menguji persistensi. Satu bukti dicabut, tiga dipertahankan. E1 tidak terlihat tanpa RUN_COMMAND, dan identitas sesuai setelah izin kembali. Setelah izin dicabut lagi, pemeriksaan ditolak, jurnal tidak berubah dan tidak ada persetujuan tertunda. Diagnostik hard link terpisah memberi link_denied dengan exit 1, sesuai pengujian kegagalan yang jujur. Tidak ada klaim hard link berhasil.

| Gangguan H09 | Observasi yang diuji | Pemulihan |
|---|---|---|
| Pemanggil mati | Proses anak teramati sebelum kill | RESULT_UNKNOWN, satu job, tanpa replay |
| Penyelesaian terlambat | Operasi append selesai setelah pemanggil mati. Dua digest dan probe independen sesuai | Jurnal asal tetap RESULT_UNKNOWN, tanpa replay |
| Pencabutan izin | RUN_COMMAND dicabut saat child aktif | RESULT_UNKNOWN, satu job, tanpa replay |
| Provider berhenti | Termux dihentikan ketika ada child | RESULT_UNKNOWN, satu job, tanpa replay |

Bukti berdasarkan assertion ProviderDeviceTest dan tools/check-provider.sh serta artefak h09-interrupt.txt. Rekonsiliasi normal dan paksa memeriksa ID tetap, exit code kosong, stdout kosong, satu entri per langkah dan tanpa proses bridge aktif. Pembacaan untuk observasi tidak mengulang mutasi. Ini empat interupsi terkontrol, bukan bukti kontinuitas 24 jam atau pengujian ulang terpisah setiap baris register [28 H09](../../codex-019/H09.tsv).

Pada API 33, restart, storage, reboot, vision, penerima URI, penggantian eksplisit, penolakan, hasil salah, hasil terlambat dan penghentian pemanggil lulus. Penerima menyelesaikan satu efek dan pemanggil pulih dengan hasil tidak pasti.

## Batas mandat

VERIFIED_LOCALLY untuk 53 kontrol kesiapan dan integritas skrip. Tidak ada /dev/kvm lokal. VERIFIED_PHYSICAL_DEVICE tidak diklaim. Uji fisik, soak 24 jam, layanan berbayar, V12, merge dan rilis NOT_EXECUTED. Instalasi baru tetap OFF. V12 khusus Project Owner. Tidak ada pekerjaan WO-026 yang dimulai.

## VERIFIED_CI · #72 SUCCESS

Seluruh tiga job wajib lulus. Job historical opsional dilewati karena compare_ch24 tidak diaktifkan. [Build](ci72-build.txt) mengonfirmasi 2633 kasus app dan 293 discovery, total 2926 dalam 297 suite, gagal/error/skip 0/0/0. Ringkasan suite identik dengan lokal. Kedua digest pada [identitas](../identities.json) cocok, termasuk 2919 kasus warisan. CH24 48/48 dan CH25 32/32. Lint CI 0 error, 278 peringatan. Bukti XML tersaring berasal dari regresi lokal sebelumnya pada kode aplikasi yang sama. Workflow memproses XML di runner dan menerbitkan ringkasan.

## APK dan arsip

[APK debug #72](https://github.com/zuk82/misc-dat-731/actions/runs/52349563277/artifacts/18072054226) · com.example.asu.qxpdjj, 0.2 kode 2, min API 29, target 33, ukuran 32786852 byte. Hasil pemeriksaan apksigner v2, zipalign dan unzip lulus. Sertifikat cocok dengan log CI.

- SHA-256 APK 28465722771e4d9d35a6a7cc3e4d5566e0601891c112a8d161fd711468270b2c
- SHA-256 sertifikat ee4ac6a26408325bb1d9049616aae7ad46b3e0e03b769c76e4a3117893997fe6

APK lokal R2 diverifikasi ulang. Kunci debug lokal dan runner berbeda. Hasil AVD menguji sumber yang sama pada build job masing-masing. Jangan memasang lintas tanda tangan di atas data pemilik. Gunakan AVD uji kosong. APK GitHub dijadwalkan kedaluwarsa pada 31 Desember 2026 pukul 17.54 UTC, lima artefak lain pada 4 Januari 2027 UTC. Enam digest GitHub dan CRC ZIP cocok. Simpan APK, arsip bukti dan checksum distribusi terpisah.

Verifikasi pada checkout dokumentasi terbaru dengan perintah berikut.

```bash
git diff --exit-code eefd4d7 HEAD -- . ':!audit/codex-025' ':!docs/NEXT_ACTION.md'
(cd audit/codex-025 && sha256sum -c SHA256SUMS.txt)
```
