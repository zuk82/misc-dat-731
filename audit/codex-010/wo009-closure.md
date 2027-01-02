# WO-009 • penutupan

HEAD awal WO-010 `ea0cd39ebe14f3050990b354734c525e4af0f231` adalah turunan 2dfc7bb. [Run 32](https://github.com/zuk82/misc-dat-731/actions/runs/52070109898) menggantikan kegagalan [30 dan 31](../codex-009/NEXT_ACTION.md). GitHub mengonfirmasi build 161002766259, API 33 161002766492 dan API 29 161002766618 berhasil. Tidak ada pengulangan sumber lama.

Audit independen pemilik mencatat 2.462 + 293 tes tanpa kegagalan atau skip, lint 0/284, Kotlin release, restart, dua penerima, navigasi, tema dan rollback fixture. Bukti historis ini melengkapi [evaluasi 110 kasus](../codex-009/evaluation.md). Tiga puluh negatif hanya menguji routing. Rollback tidak menjamin kompatibilitas tanda tangan antar-build.

Artefak 17960104448 berisi APK SHA-256 `5bbd1877bf84f2fe9945279870afcc55d6e88aa7827b4f30e9a6f1967a6cb199`, sertifikat `56f72f4df95f6b7fb2a719cc675751d8ebc136c6936f3915d3a3dfd9a654d2dd` menurut audit tersebut. ID ringkasan 17960866105, lint 17960732069, perangkat 17961020004 dan 17959982456. Metadata GitHub dan digest di validation.json pada handoff final. Bukti WO-009 asli tetap utuh.

WO-010 mengunduh ulang lima ZIP #32. Seluruh digest cocok dengan API GitHub, pembacaan CRC tiap entri lulus. apksigner memverifikasi v2 dan sidik sertifikat di atas. Data lint dan ringkasan suite asli dipakai sebagai pembanding. Tidak ada dispatch ulang untuk WO-009.
