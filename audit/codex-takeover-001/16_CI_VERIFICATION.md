# GitHub Actions

Riwayat #14 51906682448 success pada 8b2f53673b78be60675c819a76597bb8f7e12efe terkonfirmasi melalui GitHub. Run lama tidak mencakup R1. Workflow android-build.yml aktif, hanya workflow_dispatch, JDK 17, tes unit dan Robolectric sebelum key sementara, assembleDebug lalu upload debug APK selama tiga hari. Workflow tidak menjalankan lint atau emulator.

Dokumen Git dibekukan sebelum satu dispatch pada commit laporan agar SHA yang diuji tetap menjadi HEAD. Hasil run, URL PR bila tersedia dan checksum artefak setelah dispatch dicatat pada edisi akhir ZIP tanpa memajukan HEAD lagi. Untuk memeriksa run gunakan gh run list --workflow android-build.yml --branch codex/asu-takeover-001 --json databaseId,headSha,status,conclusion,url. Bandingkan dengan git rev-parse HEAD. Jangan mengulang dispatch.
