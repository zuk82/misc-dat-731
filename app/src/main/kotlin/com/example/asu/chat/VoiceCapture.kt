package com.example.asu.chat

import android.Manifest
import android.app.Activity
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import com.example.asu.ExecutionControl
import com.example.asu.core.DeliveryAuthority
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One owner per view. The window predates permission UI and recognizer launch.
 * ControlWrite changes it before any profile, session, consent or control write.
 * A new registry key for each launch prevents an old result matching a new request.
 */
internal class VoiceCapture {
    private var pending: Request? = null

    fun cancel() {
        pending?.close()
        pending = null
    }

    fun stopDirect() {
        // Android may stop us while the system dialog owns the foreground.
        if (pending?.external != true) cancel()
    }

    fun begin(ctx: Context, owner: LifecycleOwner, registry: ActivityResultRegistry, start: (Request) -> Unit) {
        cancel()
        val window = DeliveryAuthority.window() ?: return
        val request = Request(ctx.applicationContext, owner, registry, window)
        pending = request
        request.permission(start)
    }

    inner class Request(
        private val ctx: Context, private val owner: LifecycleOwner,
        private val registry: ActivityResultRegistry, val window: DeliveryAuthority.Window
    ) {
        private var launcher: ActivityResultLauncher<*>? = null
        private var finalReceived = false
        private var direct = true
        private val ops = ctx.getSystemService(AppOpsManager::class.java)
        @Volatile private var revoked = false
        private val observer = AppOpsManager.OnOpChangedListener { _, pkg ->
            if (pkg == null || pkg == ctx.packageName) revoked = true
        }
        val external get() = launcher != null
        private fun granted() = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        private fun valid() = pending === this && window.current() && !revoked && granted() &&
            owner.lifecycle.currentState != Lifecycle.State.DESTROYED

        fun live() = direct && !finalReceived && valid()

        fun close() {
            finalReceived = true
            launcher?.unregister()
            launcher = null
            ops?.stopWatchingMode(observer)
        }

        fun permission(start: (Request) -> Unit) {
            fun allowed() {
                if (!valid()) return
                ops?.startWatchingMode(AppOpsManager.OPSTR_RECORD_AUDIO, ctx.packageName, observer)
                start(this)
            }
            if (granted()) return allowed()
            val permission = registry.register(UUID.randomUUID().toString(),
                ActivityResultContracts.RequestPermission()) { ok ->
                if (pending !== this || finalReceived) return@register
                launcher?.unregister()
                launcher = null
                if (ok) allowed() else {
                    cancel()
                    Toast.makeText(ctx, "Izin mikrofon diperlukan", Toast.LENGTH_SHORT).show()
                }
            }
            launcher = permission
            permission.launch(Manifest.permission.RECORD_AUDIO)
        }

        fun dialog(intent: Intent, accept: (String?) -> Unit) {
            if (!live()) return
            direct = false
            val result = registry.register(UUID.randomUUID().toString(),
                ActivityResultContracts.StartActivityForResult()) { response ->
                val text = if (response.resultCode == Activity.RESULT_OK)
                    response.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
                else null
                finish(text, accept)
            }
            launcher = result
            try { result.launch(intent) } catch (e: Exception) {
                cancel()
                throw e
            }
        }

        fun result(text: String?, accept: (String?) -> Unit) {
            if (direct) finish(text, accept)
        }

        private fun finish(text: String?, accept: (String?) -> Unit) {
            if (pending !== this || finalReceived) return
            finalReceived = true
            launcher?.unregister()
            launcher = null
            owner.lifecycleScope.launch {
                try {
                    if (!valid()) return@launch
                    // Ticket validation can open the durable control stamp. Never run it on Main.
                    val allowed = withContext(Dispatchers.IO) {
                        val ticket = ExecutionControl.ticket(ctx)
                        window.current() && ExecutionControl.valid(ctx, ticket)
                    }
                    if (!allowed) return@launch
                    owner.lifecycle.withResumed {
                        if (valid() && window.arm()?.take() == true) accept(text)
                    }
                } finally {
                    if (pending === this@Request) cancel()
                }
            }
        }
    }
}
