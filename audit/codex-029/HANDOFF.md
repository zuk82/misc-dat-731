# WO-029 · Handoff

Branch codex/asu-takeover-001, Draft PR #1. Baca STATUS.md, 00_MANDATE.md, 10_ACCEPTANCE_CRITERIA.tsv, PROTOCOL.md dan riwayat Git. Verifikasi dari akar dengan sha256sum -c audit/codex-029/FROZEN.sha256. Sumber produksi awal abba947 (CI #81, run 52601247415). Hanya audit dan docs berubah hingga HEAD awal e462a9b. Tidak ada dispatch WO-029 sebelumnya.

Gunakan JDK 17, SDK 34 dan runtime native yang dipatok tools/ci-native-runtime.sh. Jalankan ./gradlew -I tools/ci-native-runtime.gradle :app:testDebugUnitTest --tests '*Challenge29Test' lalu python3 tools/ch29.py. Baseline negatif diharapkan menghasilkan assertion gagal. Jangan pernah menyesuaikan oracle dengan produk. Lindungi pekerjaan lain, branch utama, workflow, ACC-01 OFF dan keputusan V12 serta F-10 milik Owner.

## Baseline pertama pada 483df79

Jangan ulangi baseline. Verifikasi (cd audit/codex-029 && sha256sum -c BASELINE.sha256). Semua pengukuran tersedia. Pemeriksaan awal menunjukkan hasil salah target dan persiapan saja diterima, usulan pendek bisa menghilangkan sasaran, kebutuhan alternatif sebelum sisa PLANNED ditahan, dan penutupan sukses tanpa bukti pesan menghapus konteks untuk pembacaan status. Lihat baris wrong, prepOnly, short, repair, prefix, continuePlan dan lost. Gunakan kasus dev selama pengembangan, sisihkan final sampai evaluasi sesudah implementasi. Jangan mengubah oracle.

## Implementasi pertama

Commit setelah 0aa56f7 menambahkan SearchObligations, bukti adapter, gerbang pelaporan dan anggaran, penerus lokal serta retensi status tertutup. DEVELOPMENT.txt mencatat hasil pengembangan. Jangan mengubah korpus. Jalankan Guard29Test melalui Gradle bersama seluruh CH29, lalu tools/ci-regression.sh dengan partisi SQLite. Verifikasi 2.997 identitas lama dan 35 kontrol tambahan. Belum ada dispatch atau perubahan workflow.

## Evaluasi pertama kandidat

Setelah 2fed73d109a88bfcbacfc1eb24eea52596f60c87 ditambahkan validasi bukti dari row sebelumnya dan Guard29Test.retiredSourceMustMatch sehingga total baru 36 dan target penuh 3.033. Protokol, oracle, 27 kasus dan digest tetap. DIRECTED.txt dan CH29_DIRECTED.tsv berisi uji Gradle pertama termasuk final, tanpa koreksi fixture. Regresi penuh sedang berlangsung. Simpan hasil terpisah sebagai CH29_FINAL.tsv lalu jalankan python3 tools/ch29_metrics.py. Verifikasi lokal sebelum memakai dispatch pertama dari tiga. Tidak ada dispatch WO-029 sampai checkpoint ini.
