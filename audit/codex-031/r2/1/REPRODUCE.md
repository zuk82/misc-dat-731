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

## CP54
Pada 35ba9b6, jalankan tugas Gradle di prepare.sh CP47 tanpa pemeriksaan diff V4. Jalankan bash audit/codex-031/r2/1/dl02.sh dengan RUNNER_TEMP berisi d1-classpath dan sdk. Ambil results.jsonl dari observer.*. Dalam salinan bukti, taruh hasil baru sebagai dl02.jsonl dan jalankan python3 -B race.py. Tanda waktu ns relatif, t0 dari observer sebelum invalidated, tSettle mengamati jumlah chat saat kontrol kembali ke harness. Tidak membuktikan settlement durabel. Putaran nol pemanasan. Implementasi pertama pemeriksa mengira ACK string, diperbaiki sesuai boolean JSON.

Jalankan bash audit/codex-031/r2/1/schedules.sh untuk 11 jadwal JVM tiga kali. h-first.tsv adalah percobaan awal dengan delegasi Noop, tidak siap dan barrier menunggu tanpa callback. Fixture baru menyatakan kesiapan eksplisit. Implementasi H1 mengatur timeout hanya saat menunggu writer. H2 dibuktikan terpisah untuk dua CAS prioritas melalui Outer30Test.typedPriorities. Kasus blocked lama menginjeksi tambahan UPDATE mentah yang tidak terklasifikasi agar tetap mencapai batas kedua setelah independensi CAS dibuktikan. twice/second 000 asli ada di CP47. Pada f73458e, ulang 16 metode di outer.txt dengan SDK uji 35 sesuai CP47, termasuk regrant, perubahan sumber, cancel dan dua konflik. CI memakai SDK asli 33. Tidak ada perubahan terhadap kasus CP47 tersimpan.
