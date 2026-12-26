package com.example.asu.trigger

import com.example.asu.core.AsuMode

/** Keputusan penentuan sensor akselerometer: kapan listener getaran harus aktif? */
object ShakePolicy {
    /**
     * OFF     -> tidak pernah aktif (menghemat daya secara total dan menonaktifkan pendengar otomatis).
     * MONITOR -> aktif saat siaga (foreground service menjaga proses tetap berjalan).
     * ON      -> selalu aktif selama shakeOn bernilai true, termasuk saat layar mati (sesuai spesifikasi aSu).
     */
    fun shouldRun(mode: AsuMode, shakeOn: Boolean, screenOn: Boolean = true, taskRunning: Boolean = false): Boolean = when {
        mode == AsuMode.OFF || !shakeOn -> false
        mode == AsuMode.MONITOR -> true
        mode == AsuMode.ON -> true
        else -> false
    }
}
