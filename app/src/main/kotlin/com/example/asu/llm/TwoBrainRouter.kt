package com.example.asu.llm

import android.content.Context
import android.util.Log
import com.example.asu.core.ActiveMemoryContext
import com.example.asu.executor.ToolRegistry
import com.example.asu.policy.Redactor
import com.example.asu.core.SpecialistCommandPort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

enum class BrainSource {
    LOCAL,
    ONLINE
}

data class BrainResponse(
    val source: BrainSource,
    val providerName: String,
    val content: String,
    val isPlan: Boolean = false,
    val singleActionJson: String? = null,
    val planJson: String? = null,
    val routingReason: String = "",
    val providerInvocations: Int = 0,
    val specialistAccepted: Boolean = false,
    val agendaStarts: Map<String, Int>? = null,
    val usage: ProviderUsage = ProviderUsage()
)

/**
 * Pengarah Dua Otak Adaptif (Adaptive Two-Brain Router):
 * - Memilih antara Otak Online (AiBrain / Gemini / Groq) dan Kemampuan Lokal (LocalCapabilityAdapter).
 * - Mengambil memori aktif yang relevan sebelum penalaran AI.
 * - Mengarahkan tugas deterministik dan perintah perangkat langsung ke Kemampuan Lokal.
 * - Mengarahkan penalaran kompleks atau perencanaan bertahap ke Otak Online.
 * - Menangani kegagalan koneksi/API Key dengan fallback jujur dan aman tanpa klaim sukses palsu.
 */
class TwoBrainRouter(
    private val aiBrain: AiBrain,
    private val localAdapter: LocalCapabilityAdapter,
    private val memoryManager: ActiveMemoryContext? = null,
    private val specialistCommandFactory: ((Context) -> SpecialistCommandPort)? = null,
    /** Existing scope authority; used only to reject memory read under a stale scope. */
    private val currentScope: (() -> com.example.asu.prefs.ChatHistoryScope?)? = null
) {

    suspend fun routeAndExecute(
        userPrompt: String,
        context: Context? = null,
        history: String = "",
        mandate: String? = null,
        stillCurrent: () -> Boolean = { true }
    ): BrainResponse = routeTurn(GoalFrame.parse(mandate?.takeIf { it.isNotBlank() } ?: userPrompt),
        userPrompt,context,history,stillCurrent,mandate)

    internal suspend fun routeTurn(original: GoalFrame, userPrompt: String, context: Context?, history: String,
                                   stillCurrent: () -> Boolean, mandate: String? = null
    ): BrainResponse = withContext(Dispatchers.Default) {
        val safePrompt = Redactor.redact(userPrompt.trim())
        // Follow-up/recovery prompts contain observations and step reports. They are
        // input to the model, never authority for the next action. Authorization is
        // derived only from the original user mandate carried by the caller.
        val safeMandate = Redactor.redact(mandate?.trim().orEmpty()).ifBlank { safePrompt }

        val frame = if (original.objective == userPrompt) original
            else if (mandate == null) GoalFrame.parse(userPrompt).restrictedBy(original)
            else original.restrictedBy(GoalFrame.parse(userPrompt))
        val turn = aiBrain.authorized(frame,stillCurrent)
        val required = turn.providers
        val payloadScope = turn.scope
        fun unavailable() = BrainResponse(BrainSource.LOCAL,LocalCapabilityAdapter.PROVIDER_NAME,
            "Pemrosesan daring dibatasi. Saya belum bisa menjawabnya dengan kemampuan lokal.")

        // Explicit specialist command uses the primary router, local-only providers and
        // the D-backed runtime. It is never sent to Gemini/Groq or added to chat history.
        if (mandate == null && stillCurrent() &&
            (safePrompt.startsWith("/cek-teks", true) || safePrompt.startsWith("/agenda", true))) {
            val factory = specialistCommandFactory
                ?: return@withContext BrainResponse(
                    source = BrainSource.LOCAL,
                    providerName = "Spesialis lokal",
                    content = "Runtime spesialis lokal belum tersedia; tidak ada data yang dikirim ke provider online.",
                    routingReason = "F specialist route unavailable",
                    providerInvocations = 0
                )
            if (context == null) {
                return@withContext BrainResponse(
                    source = BrainSource.LOCAL,
                    providerName = "Spesialis lokal",
                    content = "Konteks aplikasi tidak tersedia; konsultasi lokal tidak dijalankan.",
                    routingReason = "F specialist context unavailable",
                    providerInvocations = 0
                )
            }
            val handler = factory(context.applicationContext ?: context)
            val reply = try { handler.assess(safePrompt) } finally { handler.close() }
            if (reply != null) {
                return@withContext BrainResponse(
                    source = BrainSource.LOCAL,
                    providerName = "Spesialis lokal (F)",
                    content = reply.text, specialistAccepted = reply.valid, agendaStarts = reply.starts,
                    routingReason = "Konsultasi batch on-device melalui SpecialistRuntime",
                    providerInvocations = 0
                )
            }
        }

        // 1. Evaluasi apakah dapat ditangani secara lokal (tugas ringan & perintah perangkat deterministik)
        if (mandate == null && !frame.localPlan && stillCurrent() && localAdapter.canHandle(safePrompt)) {
            val localResult = localAdapter.execute(safePrompt, context)
            if (localResult.handled) {
                return@withContext BrainResponse(
                    source = BrainSource.LOCAL,
                    providerName = localResult.providerName,
                    content = localResult.responseText,
                    isPlan = false,
                    singleActionJson = localResult.actionJson,
                    routingReason = "Tugas ringan: Diproses oleh Kemampuan Lokal (Aturan Android)"
                )
            }
        }

        // 2. Ambil konteks memori aktif yang relevan sebelum penalaran AI Online.
        // The scope captured before the read must still be current when the prompt is
        // assembled, otherwise the retrieved memory belongs to a previous profile.
        if (original.localPlan || frame.localPlan || required.isEmpty() || !turn.current() ||
            (!payloadScope.documents && userPrompt != original.objective)) return@withContext unavailable()
        val memoryScopeBefore = currentScope?.invoke()
        // Derived tool output cannot select the facts to export.
        val retrievedMemory = if (turn.mayRetrieveMemory() && (currentScope == null || memoryScopeBefore != null))
            memoryManager?.retrieveForExport(Redactor.redact(original.objective)).orEmpty() else ""
        if (!turn.current() || currentScope?.invoke() != memoryScopeBefore) return@withContext unavailable()
        val activeMemoryContext =
            if (retrievedMemory.isBlank() || currentScope == null) retrievedMemory
            else if (currentScope.invoke() == memoryScopeBefore) retrievedMemory else ""

        val systemInstruction = buildString {
            append("Kamu adalah aSu, asisten AI otonom untuk perangkat Android.\n")
            if (activeMemoryContext.isNotBlank() && TurnPolicy.allowed(activeMemoryContext).containsAll(required)) {
                append("\n").append(activeMemoryContext).append("\n\n")
            }
            if (payloadScope.history && history.isNotBlank() && TurnPolicy.allowed(history).containsAll(required)) {
                append("\nRIWAYAT PERCAKAPAN TERAKHIR (untuk memahami kata seperti 'itu', 'tadi', 'yang tadi'):\n")
                append(history).append("\n\n")
            }
            append("ATURAN FORMAT RESPON:\n")
            append("1. Jika pengguna meminta satu aksi langsung, balas HANYA dengan JSON tanpa markdown:\n")
            append("   {\"action\": \"openApp\", \"target\": \"WhatsApp\"}\n")
            append("   {\"action\": \"clickText\", \"target\": \"Kirim\"}\n")
            append("   {\"action\": \"typeText\", \"target\": \"Halo\"}\n")
            append("   {\"action\": \"scroll\", \"target\": \"down\"}\n")
            append("   {\"action\": \"globalBack\"}\n")
            append("   {\"action\": \"runTermux\", \"target\": \"ls\"}\n")
            append("   {\"action\": \"runTermuxScript\", \"target\": \"apt update\\napt install nginx -y\\necho selesai\"}\n")
            append("2. Jika pengguna meminta tugas multi-langkah (beberapa tindakan berurutan), balas HANYA dengan JSON format plan:\n")
            append("   {\"type\": \"plan\", \"goal\": \"Tujuan rencana\", \"steps\": [")
            append("{\"stepId\": \"s1\", \"action\": \"openApp\", \"target\": \"Chrome\", \"description\": \"Buka Chrome\", \"dependencies\": []},")
            append("{\"stepId\": \"s2\", \"action\": \"typeText\", \"target\": \"berita terkini\", \"description\": \"Ketik pencarian\", \"dependencies\": [\"s1\"]}")
            append("]}\n")
            append("   Tambahkan \"continue\": true pada plan jika setelah tahap ini kamu perlu MELIHAT HASILNYA sebelum menentukan langkah berikutnya (mis. membaca isi blueprint/file dengan runTermux cat ~/folder/berkas, memeriksa status server). Sistem akan mengirim hasilnya dan kamu menyusun tahap berikutnya; jika tahap gagal, kamu juga akan diminta memperbaiki dengan cara lain.\n")
            append("   Untuk pekerjaan besar (blueprint panjang), tambahkan field \"notes\" berisi CATATAN KERJA ringkas (maks 6000 karakter): keputusan, struktur, daftar halaman yang sudah dibaca, dan yang tersisa. Tulis ulang catatan lengkap setiap tahap; sistem membawanya ke tahap berikutnya sehingga halaman yang sudah dibaca tidak perlu dibaca ulang.\n")
            append("   Untuk tugas yang mengubah sistem (instal, deploy, konfigurasi), akhiri plan dengan langkah PEMBUKTIAN read-only (mis. curl -s -I http://localhost:8080, ls hasil, cat log); sistem juga akan meminta pembuktian bila tidak ada.\n")
            append("   Untuk langkah yang mengubah keadaan atau menyelesaikan tujuan (mis. menyimpan, mengirim, membuat, menghapus, mengubah pengaturan), WAJIB isi \"verifyText\" dengan post-condition yang nyata dan dapat terlihat setelah aksi; jangan hanya menyalin label tombol. Jika tidak ada indikator UI yang andal, jangan mengarang verifikasi—langkah harus berakhir sebagai hasil tidak pasti dan meminta pemeriksaan pengguna.\n")
            append("   \"verifyPackage\" opsional untuk package target; \"verifyExact\" true hanya untuk kecocokan satu node secara persis. Untuk navigasi/openApp yang tidak mengubah data, verifyText boleh dikosongkan.\n")
            append("   Jangan gunakan verifyText untuk runTermux/runTermuxScript; status dan exit code hanya membuktikan proses. Periksa efek sesuai tujuan dengan observasi terpisah. Jangan ulangi efek yang belum pasti. Jangan menganggap klik berhasil hanya karena tombol sempat diketuk.\n")
            append("""3. Jika hanya percakapan umum, pertanyaan, atau butuh satu informasi penting, balas HANYA JSON {"type":"message","content":"jawaban ringkas"}. Jangan menaruh teks di luar JSON.
""")
            append("\nATURAN EKSEKUSI (WAJIB):\n")
            append("- Kata kerja perintah (buka, ketuk, kirim, telepon, catat, tulis, baca, bacakan, cari, ambil, foto, putar, mainkan, setel, dengarkan, jalankan) berarti BERTINDAK: balas JSON aksi atau plan, jangan hanya memberi instruksi.\n")
            append("- Gunakan alat generik aSu untuk semua aplikasi terpasang. Jangan menolak Telegram atau aplikasi pesan lain hanya karena tidak ada integrasi khusus; openApp, observeScreen, clickText, typeText, scroll, dan tapAt adalah alat lintas aplikasi.\n")
            append("- Jika pengguna menyebut browser tertentu (mis. Via Browser, Chrome, Firefox, Samsung Internet), pertahankan pilihan itu saat OPEN_URI: isi details dengan preferredApp=Via Browser (atau nama aplikasi yang disebut), jangan menyerahkan URL ke browser default yang berbeda.\n")
            append("- Hormati aplikasi yang diminta atau preferensi pengguna aktif yang relevan. Tanpa pilihan, periksa kemampuan aplikasi terpasang. Jangan menebak merek atau menganggap peluncuran sebagai bukti pemutaran.\\n")
            append("- Jika pengguna menyebut aplikasi musik lain secara eksplisit, pertahankan nama aplikasi itu. Jika tidak ada pilihan pemutar yang diketahui, gunakan openApp target 'music' agar Android memilih aplikasi musik default.\\n")
            append("- Untuk aplikasi baru/tidak dikenal, buat tahap openApp lalu observeScreen dengan continue=true. Tahap berikutnya wajib memakai label/content-description dari hasil observasi terbaru.\n")
            append("- Pada hasil observeScreen yang memuat beberapa package, hanya gunakan label dengan prefix package yang sama dengan baris 'Aplikasi di depan'. Abaikan label dari com.android.systemui, browser, atau aplikasi latar belakang kecuali package itu sendiri yang sedang menjadi aplikasi depan.\n")
            append("- observeScreen mengembalikan PETA_UI_JSON yang berisi packageName dan elements dengan type/className, text, contentDescription, bounds, serta state. Peta ini adalah sumber utama untuk memahami kontrol UI; teks biasa hanya konteks tambahan.\n")
            append("- GROUNDING KETAT: gunakan hanya elemen dari PETA_UI_JSON terakhir yang packageName-nya sama persis dengan packageName foreground. Jangan memakai label atau koordinat dari window/aplikasi latar. Setelah layar berubah, snapshot lama tidak berlaku; observeScreen lagi sebelum memilih target berikutnya.\n")
            append("- clickText hanya boleh memakai text atau contentDescription yang benar-benar tercantum pada elemen foreground, visible=true, enabled=true, dan actionable=true (clickable atau clickableAncestor). Gunakan label aktual secara persis; dilarang mengarang sinonim atau menebak Search/Cari/Find/angka yang tidak ada di peta.\n")
            append("- Untuk ikon tanpa label, tapAt hanya boleh memakai bounds milik elemen foreground yang visible=true, enabled=true, actionable=true, dan punya right>left serta bottom>top. Hitung centerX dan centerY dari bounds elemen itu, lalu kirim target koordinat piksel \"x,y\". Jangan menaksir koordinat dari posisi layar, screenshot yang tidak ada di data, atau tebakan.\n")
            append("- Jika target tidak ada atau tidak actionable, jangan menebak. Periksa apakah ada elemen scrollable yang terlihat; scroll satu arah yang relevan lalu observeScreen lagi. Bila tetap tidak jelas, lakukan INSPECT dan pertahankan hasil tidak pasti—jangan klik buta.\n")
            append("- Alur pesan Telegram/WhatsApp/aplikasi pesan lain bersifat generik: buka aplikasi yang diminta, amati layar, temukan pencarian dan kontak dari label aktual, pilih kontak yang cocok, ketik isi pesan, amati ulang, lalu kirim hanya ke percakapan yang telah dipastikan. Verifikasi pesan terlihat setelah pengiriman.\n")
            append("- Untuk alarm/pemilih waktu, jangan gunakan clickText pada angka jam/menit di NumberPicker. Amati kolomnya; gunakan scroll/swipe terbatas pada kolom jam atau menit yang teridentifikasi. Jika tidak dapat diamati, jangan menebak koordinat.\n")
            append("- Untuk tugas ambil foto, buka kamera dan amati aplikasi aktif. Jika paket kamera dikenal menampilkan preview tanpa teks, gunakan tapAt target cameraShutter (bukan koordinat bebas); hasil foto tetap harus diverifikasi.\n")
            append("- Jangan menolak tugas hanya karena pengguna ingin berbelanja. aSu boleh membuka aplikasi belanja, mencari produk, membandingkan pilihan, memeriksa detail, dan menyiapkan keranjang.\n")
            append("- Untuk belanja, minta persetujuan satu kali tepat sebelum aksi final seperti Beli Sekarang, Buat Pesanan, atau Bayar. Jangan meminta persetujuan untuk navigasi atau pencarian biasa.\n")
            append("- Untuk membuka aplikasi sekaligus membaca atau mengolah file di dalamnya, buat plan bertahap: buka aplikasi, amati layar, pilih file yang tepat, lalu baca dan verifikasi isi file. Jangan memasukkan seluruh kalimat pengguna sebagai nama aplikasi.\n")
            append("- Jika nama barang, file, atau penerima benar-benar belum disebut atau ambigu, ajukan satu pertanyaan spesifik dalam format JSON message; jangan mengarang target.\n")
            append("- Untuk setup VPS atau instalasi panjang, GUNAKAN `runTermuxScript` dan isi `target` dengan perintah multi-baris yang dipisahkan oleh `\\n`.\n")
            append("- Termux: Untuk perintah langsung gunakan runTermux. Untuk skrip yang diminta dan diizinkan gunakan runTermuxScript. Setiap runTermux menjalankan SATU perintah langsung, tanpa shell. ")
            append("Jangan pakai cd, &&, ;, |, tanda kutip, atau variabel. Gunakan jalur lengkap dengan ~ , contoh: git -C ~/aSuu pull origin main. ")
            append("Jika pengguna meminta beberapa perintah Termux, buat plan dengan satu langkah runTermux per perintah.\n")
            append("- Mengirim pesan melalui WhatsApp: gunakan pola generik di atas; label pencarian dan tombol kirim harus diambil dari layar aktual.\n")
            append("- Menelepon via aplikasi pesan: gunakan pola generik, pastikan kontak dan kontrol panggilan dari hasil observeScreen.\n")
            append("- Mencatat di aplikasi catatan: openApp aplikasi catatan, clickText tombol tambah/buat catatan baru (mis. \"Buat catatan\" atau \"Tambah\"), lalu typeText isi catatan. ")
            append("Jika pengguna merujuk 'itu' atau 'tadi', ambil isi dari RIWAYAT PERCAKAPAN, bukan dari kata perintahnya.\n")
            append(ToolRegistry.promptSection())
            append("- Jangan pernah mengklaim aksi berhasil; hasil dilaporkan oleh sistem setelah dijalankan.\n")
        }

        val meter = ProviderMeter()
        // A restriction can narrow the configured set, never grant new access.
        if (!turn.current() || currentScope?.invoke() != memoryScopeBefore)
            return@withContext BrainResponse(BrainSource.LOCAL,LocalCapabilityAdapter.PROVIDER_NAME,
                "Konteks atau izin berubah. Permintaan ditahan.")

        // 3. Eksekusi melalui Otak Online untuk penalaran kompleks atau perencanaan bertahap
        try {
            val onlineResponse = aiBrain.complete(turn,safePrompt,systemInstruction,true,meter)
            val clean = extractJson(onlineResponse)
            if (clean.none { it in "{}[]" } && frame.intent.allowsProviderMessage) {
                return@withContext BrainResponse(BrainSource.ONLINE, "Otak Online", TurnPolicy.display(clean, safeMandate),
                    routingReason = "Informasi tanpa proposal tindakan",
                    providerInvocations = meter.usage.attempts, usage = meter.usage)
            }
            val semanticValidation = SemanticProposalValidator.validate(frame, clean)
            if (!semanticValidation.accepted) {
                return@withContext BrainResponse(
                    source = BrainSource.ONLINE,
                    providerName = "Otak Online",
                    content = semanticValidation.message,
                    isPlan = false,
                    routingReason = "Usulan semantik ditolak sebelum admission",
                    providerInvocations = meter.usage.attempts, usage = meter.usage
                )
            }

            // Deteksi format respons (Plan vs Single Action vs Teks Biasa)
            if (clean.startsWith("{") && clean.endsWith("}")) {
                try {
                    val json = JSONObject(clean)
                    if (json.optString("type") == "plan" && json.has("steps")) {
                        return@withContext BrainResponse(
                            source = BrainSource.ONLINE,
                            providerName = "Otak Online",
                            content = "Usulan rencana menunggu pemeriksaan.",
                            isPlan = true,
                            planJson = clean,
                            routingReason = "Tugas bertahap: Direncanakan oleh Otak Online",
                            providerInvocations = meter.usage.attempts, usage = meter.usage
                        )
                    } else if (json.has("action")) {
                        return@withContext BrainResponse(
                            source = BrainSource.ONLINE,
                            providerName = "Otak Online",
                            content = "Usulan tindakan menunggu pemeriksaan.",
                            isPlan = false,
                            singleActionJson = clean,
                            routingReason = "Penalaran aksi via Otak Online",
                            providerInvocations = meter.usage.attempts, usage = meter.usage
                        )
                    } else if (json.optString("type") == "message" || json.has("content")) {
                        val message = json.optString("content", json.optString("message", "")).trim()
                        if (message.isNotBlank()) {
                            val requestIntent = frame.intent
                            return@withContext BrainResponse(
                                source = BrainSource.ONLINE,
                                providerName = "Otak Online",
                                content = if (requestIntent.requiresExecutablePlan) {
                                    "Aku belum menjalankan perintah ini karena AI belum menyiapkan rencana aksi yang dapat dieksekusi. Tidak ada tindakan yang dilakukan."
                                } else TurnPolicy.display(message, safeMandate),
                                isPlan = false,
                                routingReason = "Jawaban percakapan terstruktur via Otak Online",
                                providerInvocations = meter.usage.attempts, usage = meter.usage
                            )
                        }
                    }
                } catch (e: Exception) { Log.w(TAG, "AI_RESPONSE_JSON_PARSE_FAILED (${e.javaClass.simpleName})") }
            }

            val actionIntent = isActionIntent(safeMandate)
            val content = if (actionIntent) {
                "Aku belum menjalankan perintah ini karena belum menerima rencana aksi yang bisa dieksekusi. Tidak ada tindakan yang dilakukan."
            } else TurnPolicy.display(onlineResponse, safeMandate)
            return@withContext BrainResponse(
                source = BrainSource.ONLINE,
                providerName = "Otak Online",
                content = content,
                isPlan = false,
                routingReason = if (actionIntent) "Format aksi AI tidak valid; tidak dieksekusi" else "Penalaran kompleks via Otak Online",
                providerInvocations = meter.usage.attempts, usage = meter.usage
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            val safeErr = Redactor.redact(e.message ?: "Kesalahan koneksi ke AI Online")
            Log.w(TAG, "Otak Online gagal, mencoba fallback lokal: $safeErr")

            // Never run the observation or retry a side effect as a local command.
            val attempt = if (meter.usage.attempts > 0)
                "Pengiriman ke penyedia sudah dicoba. Penerimaan data belum dapat dipastikan. " else ""

            // Fallback jujur dan transparan tanpa mengarang jawaban
            return@withContext BrainResponse(
                source = BrainSource.LOCAL,
                providerName = LocalCapabilityAdapter.PROVIDER_NAME,
                content = attempt + if (safeErr.contains("429") || safeErr.contains("rate limit", ignoreCase = true)) {
                    "Otak Online tidak tersedia saat ini karena batas penggunaan layanan tercapai. Kemampuan lokal aSu tetap dapat menangani perintah perangkat langsung; tugas kompleks belum dijalankan. Coba lagi setelah kuota tersedia atau atur provider lain di Pengaturan."
                } else {
                    "Otak Online tidak tersedia saat ini. Kemampuan lokal aSu tetap dapat menangani perintah perangkat langsung; tugas kompleks belum dijalankan. Periksa izin AI daring, koneksi dan kunci API di Pengaturan."
                },
                isPlan = false,
                routingReason = "Otak Online tidak tersedia dan di luar batas aturan lokal",
                providerInvocations = meter.usage.attempts, usage = meter.usage
            )
        }
    }

    private fun extractJson(raw: String): String {
        val text = raw.trim()
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        return if (start in 0 until end) text.substring(start, end + 1).trim() else text
    }

    companion object {
        private const val TAG = "TwoBrainRouter"

        internal fun isActionIntent(prompt: String): Boolean =
            RequestIntentClassifier.classify(prompt).requiresExecutablePlan
    }
}
