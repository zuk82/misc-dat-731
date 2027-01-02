package com.example.asu

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.example.asu.core.DiagnosticLog as Log
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import com.example.asu.accessibility.ASuAccessibilityService
import com.example.asu.chat.ChatFragment
import com.example.asu.memory.AppDatabase
import com.example.asu.core.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.monitor.MonitorService
import com.example.asu.policy.ApprovalStore
import com.example.asu.policy.PackageRulesStore
import com.example.asu.policy.Policy
import com.example.asu.policy.Redactor
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

internal fun scanFailureMessage(errorId: String): String = when (errorId) {
    "SCAN-01" -> "ERROR: SCAN-01 (detail disembunyikan)."
    "SCAN-02" -> "ERROR: SCAN-02 (detail disembunyikan)."
    "SCAN-03" -> "Scan gagal (SCAN-03). Detail disembunyikan."
    else -> "Scan gagal (SCAN-UNKNOWN). Detail disembunyikan."
}

internal enum class ScanStatus { COMPLETE, TRUNCATED, ABORTED }
internal enum class ScanAbortReason { MODE_OFF, TARGET_CHANGED, SERVICE_DISCONNECTED, STALE_REQUEST }

internal data class BoundedScanResult(
    val status: ScanStatus,
    val redactedTexts: List<String>,
    val visitedNodes: Int,
    val abortReason: ScanAbortReason? = null,
)

private const val MAX_SCAN_NODES = 400
private const val MAX_SCAN_DEPTH = 32
private const val MAX_SCAN_TEXT_ITEMS = 16
private const val MAX_SCAN_CHARS_PER_FIELD = 1024
private const val SCAN_YIELD_EVERY_NODES = 16
private const val SCAN_VERIFY_FOREGROUND_EVERY_NODES = 128

class MainActivity : AppCompatActivity() {

    lateinit var store: ModeStore
        private set
    lateinit var approvalStore: ApprovalStore
        private set
    lateinit var rulesStore: PackageRulesStore
        private set
    lateinit var prefs: UserPrefs
        private set

    var pendingApprovalPkg: String? = null

    private lateinit var viewPager: ViewPager2
    private var homeDrag: HomeDrag? = null

    // A nested scroll child can keep the events, or the pager can snap back when
    // few MOVE samples reach it. Commit only a deliberate full horizontal drag
    // originating on an idle Home page. Never translate a tap into navigation.
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (!::viewPager.isInitialized) return super.dispatchTouchEvent(event)
        val pager = viewPager
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            homeDrag = if (pager.currentItem == 1 && pager.isUserInputEnabled &&
                pager.scrollState == ViewPager2.SCROLL_STATE_IDLE && pager.width > 0) {
                val rect = android.graphics.Rect()
                if (pager.getGlobalVisibleRect(rect) && rect.contains(event.x.toInt(), event.y.toInt()))
                    HomeDrag(event.x, event.y, pager.width, event.downTime)
                else null
            } else null
        }
        val drag = homeDrag
        if (drag != null) {
            if (event.pointerCount != 1 || event.actionMasked == MotionEvent.ACTION_CANCEL ||
                pager.currentItem != 1 || !pager.isUserInputEnabled || pager.width != drag.width ||
                !drag.accepts(event.y, event.eventTime)) homeDrag = null
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                val destination = homeDrag?.destination(event.x, pager.layoutDirection == View.LAYOUT_DIRECTION_RTL)
                homeDrag = null
                if (destination != null) {
                    // Cancel the original touch target before it can also perform a click.
                    val cancel = MotionEvent.obtain(event)
                    try {
                        cancel.action = MotionEvent.ACTION_CANCEL
                        super.dispatchTouchEvent(cancel)
                    } finally { cancel.recycle() }
                    pager.setCurrentItem(destination, true)
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(event)
    }

    override fun onPause() {
        homeDrag = null
        super.onPause()
    }


    private val chatFragment = ChatFragment()
    private val homeFragment = HomeFragment()
    private val activityFragment = ActivityFragment()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scanScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var pendingScan: Runnable? = null
    private var activeScanJob: Job? = null
    @Volatile private var scanGeneration: Int = 0

    private sealed class ScanExecution {
        data class Gate(val decision: Policy.Decision) : ScanExecution()
        data class Completed(val packageName: String, val result: BoundedScanResult) : ScanExecution()
        data class Failed(val errorId: String) : ScanExecution()
        data class Aborted(val reason: ScanAbortReason) : ScanExecution()
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val message = if (granted) {
            "Izin notifikasi aktif."
        } else {
            "MONITOR tetap berjalan, tetapi notifikasi/tombol HENTIKAN mungkin tidak terlihat. " +
                "Hentikan dari aplikasi aSu atau Android Task Manager."
        }
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStore.applySaved(this)
        super.onCreate(savedInstanceState)
        store = ModeStore(this)
        approvalStore = ApprovalStore(this)
        rulesStore = PackageRulesStore(this)
        prefs = UserPrefs(this)
        setContentView(R.layout.activity_main)

        viewPager = findViewById(R.id.mainViewPager)
        viewPager.isUserInputEnabled = true

        val navTabActivity = findViewById<TextView>(R.id.navTabActivity)
        val navTabHome = findViewById<TextView>(R.id.navTabHome)
        val navTabChat = findViewById<TextView>(R.id.navTabChat)

        fun updateTabs(position: Int) {
            val activeBg = ContextCompat.getDrawable(this, R.drawable.bg_nav_tab_active)
            val inactiveBg = ContextCompat.getDrawable(this, R.drawable.bg_nav_tab_inactive)
            val activeColor = ContextCompat.getColor(this, R.color.asu_nav_active_text)
            val inactiveColor = ContextCompat.getColor(this, R.color.asu_nav_inactive_text)

            navTabActivity.isSelected = position == 0
            navTabHome.isSelected = position == 1
            navTabChat.isSelected = position == 2
            navTabActivity.background = if (position == 0) activeBg else inactiveBg
            navTabActivity.setTextColor(if (position == 0) activeColor else inactiveColor)

            navTabHome.background = if (position == 1) activeBg else inactiveBg
            navTabHome.setTextColor(if (position == 1) activeColor else inactiveColor)

            navTabChat.background = if (position == 2) activeBg else inactiveBg
            navTabChat.setTextColor(if (position == 2) activeColor else inactiveColor)
        }

        navTabActivity.setOnClickListener { viewPager.setCurrentItem(0, true) }
        navTabHome.setOnClickListener { viewPager.setCurrentItem(1, true) }
        navTabChat.setOnClickListener { viewPager.setCurrentItem(2, true) }

        val pagerAdapter = MainPagerAdapter(this)
        viewPager.adapter = pagerAdapter
        viewPager.offscreenPageLimit = 2

        viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                super.onPageSelected(position)
                updateTabs(position)
            }
        })

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (viewPager.currentItem != 1) {
                    viewPager.setCurrentItem(1, true)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        val initialPage = savedInstanceState?.getInt("activePage", 1)?.coerceIn(0, 2) ?: 1
        viewPager.setCurrentItem(initialPage, false)
        updateTabs(initialPage)

        scanScope.launch(Dispatchers.IO) {
            com.example.asu.data.TermuxJobManager.reconcileDanglingJobs(applicationContext)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("activePage", viewPager.currentItem)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    fun startMonitorNow() {
        val ok = MonitorService.start(this)
        if (!ok) Toast.makeText(this, "Gagal start monitor; periksa status service", Toast.LENGTH_LONG).show()
        requestNotificationPermissionIfNeeded()
        refresh()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        ) return
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    fun refresh() {
        homeFragment.refresh()
        activityFragment.refreshTasks()
    }

    private fun showScanDialog(title: String, message: String) {
        if (isFinishing || isDestroyed) return
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("OK", null)
            .show()
    }

    fun openBatterySettings() {
        try {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        } catch (_: Exception) {
            try {
                startActivity(Intent(Intent.ACTION_POWER_USAGE_SUMMARY))
            } catch (_: Exception) {
                Toast.makeText(this, "Tidak dapat membuka pengaturan baterai", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun isAccessibilityServiceEnabled(): Boolean {
        val expected = ComponentName(this, ASuAccessibilityService::class.java)
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        return enabled.split(':').any { flattened ->
            ComponentName.unflattenFromString(flattened.trim()) == expected
        }
    }

    fun cancelScanWork(clearResult: Boolean) {
        scanGeneration++
        pendingScan?.let(mainHandler::removeCallbacks)
        pendingScan = null
        activeScanJob?.cancel()
        activeScanJob = null
        pendingApprovalPkg = null
        if (clearResult) {
            Toast.makeText(this, "Scan dibatalkan.", Toast.LENGTH_SHORT).show()
        }
        refresh()
    }

    fun scanInSeconds(seconds: Int) {
        if (store.get() == AsuMode.OFF) {
            cancelScanWork(clearResult = false)
            Toast.makeText(this, "Mode OFF — tidak boleh scan", Toast.LENGTH_SHORT).show()
            refresh()
            return
        }
        pendingScan?.let(mainHandler::removeCallbacks)
        pendingScan = null
        activeScanJob?.cancel()
        activeScanJob = null
        pendingApprovalPkg = null
        refresh()
        val requestId = ++scanGeneration

        Toast.makeText(this, "Pindah ke app target dalam $seconds detik...", Toast.LENGTH_LONG).show()

        val runnable = Runnable {
            pendingScan = null
            if (requestId != scanGeneration || isFinishing || isDestroyed) return@Runnable
            try {
                doScan(requestId)
            } catch (_: Exception) {
                if (requestId == scanGeneration && !isFinishing && !isDestroyed) {
                    showScanDialog("Scan Gagal", scanFailureMessage("SCAN-01"))
                }
            }
        }
        pendingScan = runnable
        mainHandler.postDelayed(runnable, seconds.coerceAtLeast(0) * 1000L)
    }

    private fun doScan(requestId: Int) {
        if (requestId != scanGeneration) return
        if (store.get() == AsuMode.OFF) {
            showScanDialog("Scan Dibatalkan", "Mode OFF.")
            pendingApprovalPkg = null
            refresh()
            return
        }
        val svc = ASuAccessibilityService.instance
        if (svc == null) {
            showScanDialog("Aksesibilitas Tidak Aktif", "Accessibility service belum terhubung. Aktifkan di Pengaturan.")
            return
        }

        pendingApprovalPkg = null
        refresh()
        Toast.makeText(this, "Memindai layar secara terbatas...", Toast.LENGTH_SHORT).show()

        activeScanJob = scanScope.launch(start = CoroutineStart.UNDISPATCHED) {
            val execution = try {
                withContext(Dispatchers.Default) {
                    executeScanOnWorker(requestId, svc)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ScanExecution.Failed("SCAN-03")
            }

            if (requestId != scanGeneration || isFinishing || isDestroyed) return@launch
            if (store.get() == AsuMode.OFF) {
                pendingApprovalPkg = null
                showScanDialog("Scan Dibatalkan", "Mode OFF.")
                refresh()
                return@launch
            }

            try {
                renderExecution(execution)
            } catch (_: Exception) {
                pendingApprovalPkg = null
                showScanDialog("Scan Gagal", scanFailureMessage("SCAN-03"))
            }
            if (requestId == scanGeneration) activeScanJob = null
        }
    }

    private fun renderExecution(execution: ScanExecution) {
        when (execution) {
            is ScanExecution.Failed -> {
                pendingApprovalPkg = null
                showScanDialog("Scan Gagal", scanFailureMessage(execution.errorId))
                refresh()
            }
            is ScanExecution.Aborted -> {
                pendingApprovalPkg = null
                val msg = when (execution.reason) {
                    ScanAbortReason.MODE_OFF -> "Scan dibatalkan: mode OFF."
                    ScanAbortReason.TARGET_CHANGED -> "Scan dibatalkan: aplikasi foreground berubah."
                    ScanAbortReason.SERVICE_DISCONNECTED -> "Scan dibatalkan: Accessibility terputus."
                    ScanAbortReason.STALE_REQUEST -> "Scan dibatalkan atau digantikan permintaan baru."
                }
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                refresh()
            }
            is ScanExecution.Gate -> when (val decision = execution.decision) {
                is Policy.Decision.HardBlock -> {
                    pendingApprovalPkg = null
                    showScanDialog("HARD BLOCK", "Package: ${decision.packageName}\nAlasan: ${decision.reason}")
                    refresh()
                }
                is Policy.Decision.NeedApproval -> {
                    pendingApprovalPkg = decision.packageName
                    showScanDialog(
                        "Butuh Persetujuan",
                        "Package: ${decision.packageName}\nAlasan: ${decision.reason}\n\nSilakan setujui di halaman Beranda atau Aktivitas untuk melanjutkan."
                    )
                    refresh()
                    Toast.makeText(this, "Aplikasi butuh persetujuan", Toast.LENGTH_SHORT).show()
                }
                is Policy.Decision.Allowed, is Policy.Decision.AllowedByApproval -> {
                    pendingApprovalPkg = null
                    showScanDialog("Scan Gagal", scanFailureMessage("SCAN-03"))
                    refresh()
                }
            }
            is ScanExecution.Completed -> {
                val result = execution.result
                val builder = StringBuilder(512)
                builder.append("Foreground pkg: ").append(execution.packageName).append('\n')
                builder.append("Jumlah teks aman: ").append(result.redactedTexts.size).append('\n')
                builder.append("Node dipindai: ").append(result.visitedNodes).append('\n').append('\n')
                result.redactedTexts.take(15).forEachIndexed { i, text ->
                    builder.append(i + 1).append(". ").append(text.take(120)).append('\n')
                }
                if (result.status == ScanStatus.TRUNCATED) {
                    builder.append("\nCatatan: hasil dibatasi untuk menjaga RAM dan responsivitas.")
                }
                val formatted = builder.toString()
                showScanDialog("Hasil Scan Layar", formatted)
                Log.i("aSuScan", "scan complete status=${result.status} nodes=${result.visitedNodes} texts=${result.redactedTexts.size}")
                Toast.makeText(this, "Scan selesai: ${result.redactedTexts.size} teks aman", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun findActiveApplicationRoot(service: ASuAccessibilityService): AccessibilityNodeInfo? {
        val activeRoot = try { service.rootInActiveWindow } catch (_: Exception) { null }
        val ownPackage = packageName ?: "com.example.asu"
        val activePkg = try { activeRoot?.packageName?.toString() } catch (_: Exception) { null }

        if (activeRoot != null && activePkg != null && activePkg != ownPackage) {
            return activeRoot
        }

        try {
            val windows = service.windows
            if (!windows.isNullOrEmpty()) {
                for (window in windows) {
                    if (window.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION) {
                        val root = try { window.root } catch (_: Exception) { null } ?: continue
                        val pkg = try { root.packageName?.toString() } catch (_: Exception) { null }
                        if (pkg != null && pkg != ownPackage) {
                            return root
                        }
                    }
                }
                for (window in windows) {
                    val root = try { window.root } catch (_: Exception) { null } ?: continue
                    val pkg = try { root.packageName?.toString() } catch (_: Exception) { null }
                    if (pkg != null && pkg != ownPackage) {
                        return root
                    }
                }
            }
        } catch (e: Exception) {
            Log.w("aSuScan", "Gagal memeriksa daftar windows", e)
        }

        return activeRoot
    }

    private suspend fun executeScanOnWorker(
        requestId: Int,
        service: ASuAccessibilityService,
    ): ScanExecution {
        when {
            requestId != scanGeneration -> return ScanExecution.Aborted(ScanAbortReason.STALE_REQUEST)
            store.get() == AsuMode.OFF -> return ScanExecution.Aborted(ScanAbortReason.MODE_OFF)
            ASuAccessibilityService.instance !== service ->
                return ScanExecution.Aborted(ScanAbortReason.SERVICE_DISCONNECTED)
        }

        val rootNode = findActiveApplicationRoot(service)
            ?: return ScanExecution.Failed("SCAN-02")
        val packageName = try { rootNode.packageName?.toString() } catch (_: RuntimeException) { null }
        val decision = try {
            Policy.decide(packageName, approvalStore, rulesStore)
        } catch (_: Exception) {
            return ScanExecution.Failed("SCAN-02")
        }

        when (decision) {
            is Policy.Decision.HardBlock, is Policy.Decision.NeedApproval ->
                return ScanExecution.Gate(decision)
            is Policy.Decision.Allowed, is Policy.Decision.AllowedByApproval -> {
                if (packageName.isNullOrBlank()) {
                    return ScanExecution.Aborted(ScanAbortReason.TARGET_CHANGED)
                }
                val result = collectTextsBounded(rootNode, packageName) { visitedNodes, verifyForeground ->
                    when {
                        requestId != scanGeneration -> ScanAbortReason.STALE_REQUEST
                        store.get() == AsuMode.OFF -> ScanAbortReason.MODE_OFF
                        ASuAccessibilityService.instance !== service -> ScanAbortReason.SERVICE_DISCONNECTED
                        verifyForeground && !foregroundPackageStillMatches(service, packageName) ->
                            ScanAbortReason.TARGET_CHANGED
                        else -> null
                    }
                }
                if (result.status == ScanStatus.ABORTED) {
                    return ScanExecution.Aborted(result.abortReason ?: ScanAbortReason.TARGET_CHANGED)
                }
                return ScanExecution.Completed(packageName, result)
            }
        }
    }

    private fun foregroundPackageStillMatches(
        service: ASuAccessibilityService,
        expectedPackage: String,
    ): Boolean {
        val currentRoot = findActiveApplicationRoot(service) ?: return false
        val currentPackage = try { currentRoot.packageName?.toString() } catch (_: Exception) { null }
        return currentPackage == expectedPackage
    }

    private class MutableScanState {
        val texts = LinkedHashSet<String>(MAX_SCAN_TEXT_ITEMS * 2)
        var visitedNodes = 0
        var truncated = false
    }

    private suspend fun collectTextsBounded(
        root: AccessibilityNodeInfo,
        expectedPackage: String,
        shouldAbort: (visitedNodes: Int, verifyForeground: Boolean) -> ScanAbortReason?,
    ): BoundedScanResult {
        val state = MutableScanState()
        val initialAbort = shouldAbort(0, false)
        if (initialAbort != null) {
            return BoundedScanResult(ScanStatus.ABORTED, emptyList(), 0, initialAbort)
        }

        val abortReason = visitNodeBounded(root, expectedPackage, state, shouldAbort, depth = 0)
        if (abortReason != null) {
            return BoundedScanResult(ScanStatus.ABORTED, emptyList(), state.visitedNodes, abortReason)
        }
        val finalAbort = shouldAbort(state.visitedNodes, true)
        if (finalAbort != null) {
            return BoundedScanResult(ScanStatus.ABORTED, emptyList(), state.visitedNodes, finalAbort)
        }
        return BoundedScanResult(
            if (state.truncated) ScanStatus.TRUNCATED else ScanStatus.COMPLETE,
            state.texts.toList(),
            state.visitedNodes,
        )
    }

    private suspend fun visitNodeBounded(
        node: AccessibilityNodeInfo,
        expectedPackage: String,
        state: MutableScanState,
        shouldAbort: (visitedNodes: Int, verifyForeground: Boolean) -> ScanAbortReason?,
        depth: Int,
    ): ScanAbortReason? {
        if (depth > MAX_SCAN_DEPTH) {
            state.truncated = true
            return null
        }
        if (state.visitedNodes >= MAX_SCAN_NODES || state.texts.size >= MAX_SCAN_TEXT_ITEMS) {
            state.truncated = true
            return null
        }

        if (state.visitedNodes > 0 && state.visitedNodes % SCAN_YIELD_EVERY_NODES == 0) {
            val preYieldAbort = shouldAbort(state.visitedNodes, false)
            if (preYieldAbort != null) return preYieldAbort
            yield()
            currentCoroutineContext().ensureActive()
            val postYieldAbort = shouldAbort(
                state.visitedNodes,
                state.visitedNodes % SCAN_VERIFY_FOREGROUND_EVERY_NODES == 0,
            )
            if (postYieldAbort != null) return postYieldAbort
        }

        state.visitedNodes++
        val nodePackage = try { node.packageName?.toString() } catch (_: RuntimeException) { null }
        if (depth == 0 && nodePackage != expectedPackage) return ScanAbortReason.TARGET_CHANGED
        if (nodePackage != expectedPackage) return null
        val visible = try { node.isVisibleToUser } catch (_: RuntimeException) { false }
        if (!visible) return null
        val password = try { node.isPassword } catch (_: RuntimeException) { true }
        if (password) return null

        fun addIfUseful(value: CharSequence?) {
            if (state.texts.size >= MAX_SCAN_TEXT_ITEMS) {
                state.truncated = true
                return
            }
            if (value == null) return
            val length = try { value.length } catch (_: RuntimeException) { return }
            if (length <= 0) return
            val bounded = try {
                if (length <= MAX_SCAN_CHARS_PER_FIELD) value.toString()
                else value.subSequence(0, MAX_SCAN_CHARS_PER_FIELD).toString()
            } catch (_: RuntimeException) {
                return
            }
            if (length > MAX_SCAN_CHARS_PER_FIELD) state.truncated = true
            val safe = try { Redactor.redact(bounded).trim() } catch (_: RuntimeException) { "[FILTER_ERROR]" }
            if (safe.isNotBlank() && state.texts.add(safe)) {
                if (state.texts.size >= MAX_SCAN_TEXT_ITEMS) state.truncated = true
            }
        }

        addIfUseful(try { node.text } catch (_: RuntimeException) { null })
        if (state.texts.size < MAX_SCAN_TEXT_ITEMS) {
            addIfUseful(try { node.contentDescription } catch (_: RuntimeException) { null })
        }
        if (state.texts.size < MAX_SCAN_TEXT_ITEMS) {
            addIfUseful(try { node.hintText } catch (_: RuntimeException) { null })
        }

        if (state.texts.size >= MAX_SCAN_TEXT_ITEMS) {
            state.truncated = true
            return null
        }
        val count = try { node.childCount } catch (_: RuntimeException) { 0 }
        for (i in 0 until count) {
            if (state.texts.size >= MAX_SCAN_TEXT_ITEMS || state.visitedNodes >= MAX_SCAN_NODES) {
                state.truncated = true
                break
            }
            val child = try { node.getChild(i) } catch (_: RuntimeException) { null } ?: continue
            val childAbort = visitNodeBounded(child, expectedPackage, state, shouldAbort, depth + 1)
            if (childAbort != null) return childAbort
        }
        return null
    }

    override fun onDestroy() {
        scanGeneration++
        pendingScan?.let(mainHandler::removeCallbacks)
        pendingScan = null
        activeScanJob?.cancel()
        activeScanJob = null
        mainHandler.removeCallbacksAndMessages(null)
        scanScope.cancel()
        super.onDestroy()
    }

    fun navigateToPage(pageIndex: Int, smoothScroll: Boolean = true) {
        viewPager.setCurrentItem(pageIndex, smoothScroll)
    }

    private inner class MainPagerAdapter(activity: AppCompatActivity) : FragmentStateAdapter(activity) {
        override fun getItemCount(): Int = 3

        override fun createFragment(position: Int): Fragment = when (position) {
            0 -> activityFragment
            1 -> homeFragment
            2 -> chatFragment
            else -> homeFragment
        }
    }
}
