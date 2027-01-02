package com.example.asu.chat

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.text.InputType
import android.widget.EditText
import androidx.activity.result.ActivityResultCaller
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.example.asu.core.AsuMode
import com.example.asu.core.ModeGateDecision
import com.example.asu.llm.LocalCapabilityAdapter
import com.example.asu.llm.WhatsAppDraft
import com.example.asu.llm.WhatsAppDraft.Route
import com.example.asu.monitor.InteractionSession
import com.example.asu.monitor.ModeGate
import com.example.asu.monitor.ModeStore
import com.example.asu.policy.ApprovalStore
import com.example.asu.policy.PackageRulesStore
import com.example.asu.policy.Policy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One foreground review at a time. No chat history, saved state or planner row for draft data. */
internal class WhatsAppDraftController(caller: ActivityResultCaller, private val status: (String) -> Unit) {
    private val recent = RecentDraft()
    private val expiry = android.os.Handler(android.os.Looper.getMainLooper())
    private var previewDialog: AlertDialog? = null
    private val forget = Runnable { recent.clear(); previewDialog?.dismiss(); previewDialog = null }
    private var pending: Review? = null
    private var dialog: AlertDialog? = null
    private var picking: Review? = null
    private var requesting: Review? = null
    private val picker = caller.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val review = picking ?: return@registerForActivityResult
        picking = null
        if (pending !== review || !review.currentOwner()) return@registerForActivityResult
        if (it.resultCode != Activity.RESULT_OK) cancel()
        else {
            val uri = it.data?.data
            if (uri?.scheme == "content" && uri.authority == ContactsContract.AUTHORITY) review.lookup(uri)
            else review.manual()
        }
    }
    private val permission = caller.registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        val review = requesting ?: return@registerForActivityResult
        requesting = null
        if (pending !== review || !review.currentOwner()) return@registerForActivityResult
        if (it) review.lookup() else review.manual()
    }

    private fun cancel() {
        pending?.mandate?.cancel()
        pending = null
        dialog?.dismiss()
        dialog = null
    }

    fun clear() {
        cancel()
        picking = null
        requesting = null
        expiry.removeCallbacks(forget)
        forget.run()
    }

    private val preview = Regex("""(?i)jangan kirim(?: dulu)?[,]?\s+(?:tunjukkan|tampilkan) draf(?:nya)?[.!]?""")
    fun isPreview(input: String) = preview.matches(input.trim())

    suspend fun handle(input: String, activity: Activity, owner: LifecycleOwner): Boolean {
        if (pending != null) {
            if (input.trim().equals("batal", true)) cancel()
            else status("Selesaikan atau batalkan draf sebelumnya dahulu.")
            return true
        }
        val edit = RecentDraft.localEdit(input)
        val inspecting = isPreview(input)
        val incomplete = if (edit || inspecting) null else WhatsAppDraft.incompleteSend(input)
        val parsed = if (edit || inspecting) null else LocalCapabilityAdapter.localDraft(input) ?: incomplete
        if (!edit && !inspecting && parsed == null) {
            recent.clear()
            return false
        }
        val window = com.example.asu.core.DeliveryAuthority.window() ?: return true
        val (ticket, authorized) = withContext(Dispatchers.IO) {
            val initial = com.example.asu.ExecutionControl.ticket(activity)
            initial to com.example.asu.ExecutionControl.valid(activity, initial)
        }
        if (!owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) ||
            activity.isFinishing || pending != null || window.arm()?.take() != true) return true
        fun valid() = ticket.owner != null && com.example.asu.ExecutionControl.valid(activity, ticket)
        val last = if (authorized && ticket.owner != null) recent.get(android.os.SystemClock.elapsedRealtime(), ticket)
            else { forget.run(); null }
        if (edit) {
            if (last == null) status("Tidak ada draf terbaru dalam sesi ini. aSu tidak mengirim apa pun.")
            else {
                val editor = EditText(activity).apply {
                    isSaveEnabled = false
                    setText(last.draft.payload)
                    setSelection(text.length)
                }
                previewDialog = AlertDialog.Builder(activity).setTitle("Sunting draf lokal")
                    .setMessage("Tidak ada pengiriman dari aSu. Periksa sendiri aplikasi yang sudah terbuka. Perubahan hanya berlaku di sini.")
                    .setView(editor).setNegativeButton("Tutup", null)
                    .setPositiveButton("Simpan sementara") { _, _ ->
                        val body = editor.text.toString().trim()
                        if (!valid() || recent.get(android.os.SystemClock.elapsedRealtime(), ticket) !== last ||
                            body.isBlank() || body.length > 4000) {
                            status("Draf tidak diubah. Periksa sesi, isi dan masa berlaku.")
                        } else {
                            // A reviewed destination cannot be inherited from a cancelled send.
                            val local = DraftMandate(last.draft.edit(body), last.pkg)
                            recent.replace(last, local)
                            status("Draf diperbarui sementara. Tersisa peninjauan penerima dan isi. Tidak ada pengiriman.")
                        }
                    }.show()
            }
            return true
        }
        if (inspecting) {
            if (last == null) status("Belum ada draf lokal terbaru. Sebutkan penerima dan isinya.")
            else previewDialog = AlertDialog.Builder(activity).setTitle("Draf terakhir untuk " + last.draft.recipient)
                .setMessage(last.draft.payload).setPositiveButton("Tutup", null).show()
            return true
        }
        val draft = requireNotNull(parsed)
        val previous = if (draft.recipient.equals("kontak yang tadi saya pilih", true)) last else null
        recent.clear()
        // A first draft may precede the first ordinary chat message. Create only
        // the enabled context's identity, never enable history or persist the body.
        if (!authorized) {
            status("Sesi atau kontrol berubah. Tinjau ulang draf.")
            return true
        }
        val reviewTicket = if (ticket.owner != null) ticket else {
            // Creating the first identity retires the old epoch. There is no
            // earlier draft to inherit. Bind only the identity just created,
            // keeping the original control revision and checking it on IO.
            val admission = withContext(Dispatchers.IO) {
                if (!window.current()) return@withContext null
                val scope = runCatching {
                    com.example.asu.prefs.UserPrefs(activity).currentChatHistoryScope()
                }.getOrElse { return@withContext null }
                val expected = ticket.copy(owner = scope?.let {
                    listOf(it.profileId, it.sessionId, it.generation).joinToString("/")
                })
                val fresh = com.example.asu.core.DeliveryAuthority.window() ?: return@withContext null
                if (!com.example.asu.ExecutionControl.valid(activity, expected)) return@withContext null
                fresh to expected
            } ?: return true
            if (!owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) ||
                activity.isFinishing || pending != null || admission.first.arm()?.take() != true) return true
            admission.second
        }
        val review = Review(activity, owner, draft, previous, incomplete != null, reviewTicket)
        pending = review
        review.begin()
        return true
    }

    private inner class Review(
        val activity: Activity, val owner: LifecycleOwner, val initial: WhatsAppDraft,
        val previous: DraftMandate?, val incompleteSend: Boolean,
        private val ticket: com.example.asu.ExecutionControl.Ticket
    ) {
        private val unavailable = "WhatsApp atau WhatsApp Business tidak tersedia untuk membuka draf."
        var mandate: DraftMandate? = null
        private val current get() = requireNotNull(mandate)
        private val draft get() = current.draft
        private val target get() = current.pkg

        private val binding = MessageBinding()
        fun currentOwner() = pending === this && binding.current() && !activity.isFinishing && !activity.isDestroyed

        private fun finish(message: String) {
            cancel()
            status(message)
        }

        private fun show(builder: AlertDialog.Builder) {
            if (!currentOwner()) return
            dialog = builder.setNegativeButton("Batal") { _, _ -> cancel() }
                .setOnCancelListener { cancel() }.show()
        }

        private fun intent(url: String, pkg: String) = Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(pkg)

        private fun allowed(start: Boolean): Boolean {
            if (!currentOwner() || !com.example.asu.ExecutionControl.valid(activity, ticket)) {
                finish("Akses atau sesi berubah. Tinjau ulang draf.")
                return false
            }
            val decision = runCatching {
                val mode = ModeStore(activity).get()
                val session = InteractionSession(activity)
                if (start && mode == AsuMode.MONITOR) session.start()
                ModeGate.authorize(mode, ModeGate.forTool("openUri"), session, ModeGate.isScreenInteractive(activity))
            }.getOrDefault(ModeGateDecision.MODE_OFF)
            if (decision != ModeGateDecision.ALLOW) {
                finish(ModeGate.message(decision))
                return false
            }
            if (Policy.decide(target, ApprovalStore(activity), PackageRulesStore(activity)) is Policy.Decision.HardBlock) {
                finish("Aplikasi diblokir oleh aturan paket.")
                return false
            }
            return true
        }

        fun begin() {
            val apps = previous?.let { listOf(it.pkg) } ?: listOf("com.whatsapp", "com.whatsapp.w4b")
            val pkg = apps.firstOrNull {
                intent("https://wa.me/12345678", it).resolveActivity(activity.packageManager) != null
            } ?: return finish(unavailable)
            mandate = DraftMandate(initial, pkg)
            if (!allowed(true)) return
            if (!initial.explicitApp && previous == null) {
                val label = if (pkg == "com.whatsapp") "WhatsApp" else "WhatsApp Business"
                show(AlertDialog.Builder(activity).setTitle("Siapkan draf di $label?")
                    .setMessage(if (incompleteSend) "Isi pesan belum ada. Saya hanya akan menyiapkan draf. Pengiriman memerlukan perintah dan persetujuan terpisah."
                        else "Aplikasi belum disebutkan. Lanjutkan untuk meninjau draf tanpa mengirim.")
                    .setPositiveButton("Lanjutkan") { _, _ -> resolve() })
            } else resolve()
        }

        private fun resolve() {
            val ref = draft.recipient
            if (ref.equals("kontak yang tadi saya pilih", true)) {
                val last = previous?.selected ?: return manual()
                return confirm(Destination(last.name, last.digits, Origin.RECENT))
            }
            if (ref.equals("saya sendiri", true) || ref.equals("diri sendiri", true)) return manual()
            val digits = WhatsAppDraft.number(ref)
            if (digits != null) return confirm(Destination(ref, digits, Origin.EXPLICIT))
            if (draft.destination(true) != Route.LOOKUP) return manual()
            if (activity.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) lookup()
            else manual(true)
        }

        fun manual(offerPermission: Boolean = false) {
            if (offerPermission) {
                show(AlertDialog.Builder(activity).setTitle("Cari ${draft.recipient} di kontak?")
                    .setPositiveButton("Izinkan pencarian") { _, _ ->
                        requesting = this
                        try {
                            permission.launch(Manifest.permission.READ_CONTACTS)
                        } catch (_: RuntimeException) {
                            requesting = null
                            manual()
                        }
                    }
                    .setNeutralButton("Pilih atau ketik nomor") { _, _ -> manual() })
                return
            }
            val field = EditText(activity).apply {
                inputType = InputType.TYPE_CLASS_PHONE
                hint = "+62… atau 08…"
                isSaveEnabled = false
            }
            val reason = when {
                draft.recipient.equals("kontak yang tadi saya pilih", true) -> "Pilih ulang kontak atau masukkan nomor."
                draft.recipient.endsWith("sendiri", true) -> "Pilih kontak Anda atau masukkan nomor sendiri."
                else -> "Pilih kontak atau masukkan nomor untuk ditinjau."
            }
            val builder = AlertDialog.Builder(activity).setTitle("Nomor untuk ${draft.recipient}")
                .setMessage(reason).setView(field)
                .setNeutralButton("Pilih kontak") { _, _ ->
                    try {
                        picking = this
                        picker.launch(Intent(Intent.ACTION_PICK)
                            .setDataAndType(Phone.CONTENT_URI, Phone.CONTENT_TYPE))
                    } catch (_: RuntimeException) {
                        picking = null
                        status("Pemilih kontak tidak tersedia. Masukkan nomor.")
                        manual()
                    }
                }
                .setPositiveButton("Tinjau") { _, _ ->
                    val digits = WhatsAppDraft.number(field.text.toString())
                    if (digits == null) {
                        status("Nomor tidak valid. Gunakan format internasional atau 08.")
                        manual()
                    } else confirm(Destination("", digits, Origin.MANUAL))
                }
            show(builder)
        }

        fun lookup(uri: Uri? = null) {
            owner.lifecycleScope.launch {
                if (!currentOwner()) return@launch
                val choices = withContext(Dispatchers.IO) {
                    if (!binding.current()) return@withContext emptyList<ContactRow>()
                    runCatching {
                        val rows = mutableListOf<ContactRow>()
                        activity.contentResolver.query(uri ?: Phone.CONTENT_URI,
                            arrayOf(Phone.CONTACT_ID, Phone.DISPLAY_NAME, Phone.NUMBER),
                            if (uri == null) "${Phone.DISPLAY_NAME} = ? COLLATE NOCASE" else null,
                            if (uri == null) arrayOf(initial.recipient) else null, null)?.use { cursor ->
                            while (cursor.moveToNext()) rows.add(ContactRow(cursor.getString(0).orEmpty(),
                                cursor.getString(1).orEmpty(), cursor.getString(2).orEmpty()))
                        }
                        rows
                    }.getOrNull().orEmpty()
                }
                if (!currentOwner()) return@launch
                val options = current.candidates(choices, uri != null)
                when (options.size) {
                    0 -> manual()
                    1 -> confirm(options.single())
                    else -> show(AlertDialog.Builder(activity).setTitle("Pilih penerima untuk ${draft.recipient}")
                        .setItems(options.mapIndexed { i, item -> "${i+1}. ${item.name}  +${item.digits}" }
                            .toTypedArray()) { _, index -> confirm(options[index]) })
                }
            }
        }

        private fun confirm(choice: Destination) {
            if (!current.select(choice)) return finish("Nomor berubah. Mulai lagi untuk memilih penerima.")
            val app = if (target == "com.whatsapp") "WhatsApp" else "WhatsApp Business"
            val editor = EditText(activity).apply {
                hint = "Isi pesan"
                isSaveEnabled = false
                setText(draft.payload)
                setSelection(text.length)
            }
            val name = choice.name.ifBlank { draft.recipient }
            val builder = AlertDialog.Builder(activity).setTitle("Tinjau draf $app")
                .setMessage("Tujuan awal: ${draft.recipient}\nPilihan: $name  +${choice.digits}\nPeriksa nomor. aSu tidak akan mengirim.")
                .setView(editor)
                .setPositiveButton("Buka draf", null)
            if (choice.origin != Origin.EXPLICIT) builder.setNeutralButton("Ganti nomor") { _, _ ->
                current.edit(editor.text.toString())
                manual()
            }
            show(builder)
            dialog?.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
                if (pending !== this || current.selected !== choice) return@setOnClickListener
                val body = editor.text.toString()
                if (body.isBlank()) {
                    editor.error = "Lengkapi isi pesan."
                    return@setOnClickListener
                }
                if (!allowed(false)) return@setOnClickListener
                current.edit(body)
                try {
                    if (!current.open(choice, body, target) { action, pkg, url ->
                        check(currentOwner() && com.example.asu.ExecutionControl.valid(activity, ticket))
                        activity.startActivity(Intent(action, Uri.parse(url)).setPackage(pkg))
                    }) return@setOnClickListener finish("Draf berubah. Tinjau ulang penerima.")
                    if (ticket.owner != null) recent.remember(current, android.os.SystemClock.elapsedRealtime(), ticket)
                    expiry.removeCallbacks(forget)
                    expiry.postDelayed(forget, 120_001L)
                    pending = null
                    dialog?.dismiss()
                    dialog = null
                    status("Permintaan membuka $app diteruskan. Periksa percakapan dan draf di layar. aSu tidak mengirim pesan.")
                } catch (_: RuntimeException) {
                    finish(unavailable)
                }
            }
        }
    }
}
