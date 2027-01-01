# WO-ASU-CODEX-031-R2-1
Gunakan checkout bersih codex/asu-takeover-001. Dari akar repo jalankan
```bash
d=audit/codex-031/r2/1
(cd "$d" && sha256sum --quiet -c SHA256SUMS.txt)
git worktree add --detach ../cp47 a5a945de8c9d88d0a9bc6b06c655b85309128d1a
```
Dalam ../cp47 ikuti bagian checkout Git bersih di audit/codex-031/r2/0/REPRODUCE.md. Gunakan JDK 17, SDK 34, Gradle 8.7, runtime sintetis API 35 sesuai closure/cp41/REPRODUCE.md. Hindari kredensial produksi. Gunakan bank.tsv (28 episode, 34 subtujuan), publicB.tsv dan ASU-WO031-R2-0-ORACLE-DELTA.tsv dari CP47 terpisah dari oracle.tsv. Pembanding Probe39/41, DL02 dan riwayat twice/second 000 tetap beku. partialRace lama HISTORICAL_UNRESOLVED.

PR 1 diverifikasi terbuka Draft menuju development/executor2-stage-e. main 16182d3eb13f8f624b888010059ce021ef139f11. Workflow android-build.yml manual, compare_ch24 false, ubuntu-latest, konkurensi per ref membatalkan run aktif. Periksa ledger dan run aktif sebelum dispatch. Batas tiga termasuk rerun. Tidak ada merge, rilis atau migrasi.
CP49 memakai RowAuthorityTest. Jalankan ./gradlew :app:testDebugUnitTest --tests "*RowAuthorityTest". Untuk V4 tambahkan hanya tes dari 6f19a49. Pengukuran lokal memakai K2JVMCompiler 1.9.24 -module-name app_debug dan RunR4 di atas classpath debug prepare.sh. Dahulukan kelas perubahan sebelum JAR V4.

CP50–52. Jalankan unit test TurnModalityTest, ProjectionR21Test, DiagnosticsR21Test, TransportBudgetR21Test, CrashLoggerTest dan AiBrainFallbackMessageTest. Perbandingan V4 baris asli di b14/relay.txt. Dua oracle lama tetap di Git V4. I05 menggantikan harapan isi stack dan perangkat dengan larangan atribut mentah. I06 menggantikan keberhasilan upaya keempat dengan kegagalan setelah dua provider. Nama metode tetap. CP51-post dan CP51-b dari post.sh dan b.sh pada kelas kandidat 90af751 kemudian sanitize.py. Percobaan pertama harness gagal akses internal, diulang dengan kelas dalam runtime JAR. Percobaan awal kompilasi logger gagal pada alias sendiri, diselesaikan sebelum tes. Log mentah tidak dipublikasikan.

CI pertama direncanakan pada CP52 untuk menilai integrasi profil, privasi, log dan transport. Workflow manual Android debug build. Input compare_ch24 false. Tidak menyertakan data atau kunci pengguna. Ledger diperbarui setelah service mengonfirmasi.
