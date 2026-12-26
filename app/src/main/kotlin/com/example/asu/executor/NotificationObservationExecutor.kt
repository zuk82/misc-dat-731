package com.example.asu.executor

/** Pure read-only result policy; Android permission/status checks stay at the ActionExecutor boundary. */
internal class NotificationObservationExecutor {
    fun execute(
        target: String,
        accessEnabled: Boolean,
        listenerConnected: Boolean,
        render: (Int) -> String
    ): ActionResult {
        if (!accessEnabled) {
            return ActionResult(
                ActionStatus.FAILED,
                "Akses pembaca notifikasi belum diberikan. Aktifkan sekali melalui aSu Doctor > Akses baca notifikasi.",
                action = ToolRegistry.OBSERVE_NOTIFICATIONS,
                target = target
            )
        }
        if (!listenerConnected) {
            return ActionResult(
                ActionStatus.RESULT_UNKNOWN,
                "Akses notifikasi sudah tercatat aktif, tetapi layanan belum tersambung. Periksa kembali akses notifikasi Android.",
                action = ToolRegistry.OBSERVE_NOTIFICATIONS,
                target = target
            )
        }
        val parsedLimit = target.trim().toIntOrNull()
        val limit = when {
            target.isBlank() -> DEFAULT_LIMIT
            parsedLimit != null && parsedLimit in 1..MAX_LIMIT -> parsedLimit
            else -> return ActionResult(
                ActionStatus.REJECTED,
                "Batas notifikasi harus berupa angka 1 sampai $MAX_LIMIT.",
                action = ToolRegistry.OBSERVE_NOTIFICATIONS,
                target = target
            )
        }
        return ActionResult(
            ActionStatus.SUCCEEDED,
            render(limit),
            action = ToolRegistry.OBSERVE_NOTIFICATIONS,
            target = limit.toString()
        )
    }

    companion object {
        const val DEFAULT_LIMIT = 10
        const val MAX_LIMIT = 20
    }
}
