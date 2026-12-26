package com.example.asu.observe

/**
 * Baseline pemutaran musik sesaat untuk satu tugas.
 *
 * Keadaan MediaSession sebelum aksi musik dijalankan disimpan di sini, sehingga
 * verifikasi akhir dapat membandingkan "sebelum" dan "sesudah". Bila lagu sudah
 * diputar sebelum aksi, aksi baru tidak boleh dianggap berhasil. Hanya disimpan
 * di RAM, dibatasi jumlah entri, dan tidak pernah ditulis ke disk.
 */
object MusicPlaybackBaselineStore {
    const val MAX_ENTRIES = 16

    internal data class Baseline(
        val state: MusicPlaybackEvidence.PlaybackState,
        val expectedTitle: String?,
        /**
         * Package pemutar target yang di-resolve planner saat baseline dibuat. Boleh
         * null bila target tidak dapat dipastikan dari rencana; verifikasi kemudian
         * memakai package yang benar-benar di-resolve saat eksekusi atau gagal-tertutup.
         */
        val expectedPackage: String?
    )

    private val lock = Any()
    private val baselines = LinkedHashMap<String, Baseline>()

    /**
     * Mencatat baseline hanya bila taskId belum punya baseline. Rencana yang
     * dilanjutkan (resume) mempertahankan baseline dari percobaan pertama, sehingga
     * lagu yang sudah diputar di percobaan sebelumnya tidak tiba-tiba dianggap hasil
     * aksi baru.
     */
    internal fun record(taskId: String, baseline: Baseline) {
        if (taskId.isBlank()) return
        synchronized(lock) {
            if (baselines.containsKey(taskId)) return
            baselines[taskId] = baseline
            while (baselines.size > MAX_ENTRIES) {
                val oldest = baselines.keys.firstOrNull() ?: break
                baselines.remove(oldest)
            }
        }
    }

    /**
     * Menimpa baseline yang ada. Dipakai ketika target pemutar aktual baru diketahui
     * setelah `openApp` (mis. perintah generik "Putar lagu Bunga" tanpa menyebut
     * aplikasi): baseline awal yang mungkin tanpa identitas diganti dengan baseline
     * dari package yang benar-benar diluncurkan, diambil SEBELUM aksi pemutaran.
     * First-wins tetap berlaku untuk resume/replan (lihat [record]).
     */
    internal fun replace(taskId: String, baseline: Baseline) {
        if (taskId.isBlank()) return
        synchronized(lock) {
            baselines[taskId] = baseline
            while (baselines.size > MAX_ENTRIES) {
                val oldest = baselines.keys.firstOrNull() ?: break
                baselines.remove(oldest)
            }
        }
    }

    internal fun get(taskId: String): Baseline? = synchronized(lock) { baselines[taskId] }

    internal fun clear(taskId: String) {
        synchronized(lock) { baselines.remove(taskId) }
    }

    internal fun clearForTest() {
        synchronized(lock) { baselines.clear() }
    }
}
