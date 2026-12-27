# WO-009 • checkpoint sebelum CI

Mulai dari HEAD cabang codex/asu-takeover-001. WO-008 berakhir di 2dfc7bb. Commit 951331a membekukan alat ukur pada kode produksi lama. Jangan mengulang tindakan yang hasilnya belum pasti. Pertahankan Draft #1 dan default OFF.

1. Periksa status GitHub Actions. Batas WO-009 tiga dispatch manual sesudah #29. Jangan menduplikasi run aktif.
2. Validasi BriefPlanTest, BriefOutcomeTest, AdaptiveDraftTest, Recipient005Test, LocalLaunchIntegrationTest, Termux dan ExecutionControl melalui :app:testDebugUnitTest, serta :app:compileDebugAndroidTestKotlin.
3. Konsolidasikan satu kandidat, verifikasi restart dan dua penerima API 33 serta upgrade, rollback dan tema API 29. Jika tahap gagal, ambil artefak device-proof dan periksa log per tahap.
4. Tuntaskan validasi dua modul, bandingkan suite #29, SHA APK dan sertifikat, lalu perbarui handoff. Register bersifat pelacakan. Belum ada penerimaan menyeluruh.
