package com.example.asu.planner

/**
 * Kebijakan murni antrean planner.
 *
 * Mengatur penerimaan ulang tugas, pembatasan prioritas, dan urutan FIFO tanpa
 * melakukan operasi database atau memulai eksekusi.
 */
internal object PlannerQueuePolicy {
    const val MIN_PRIORITY = -100
    const val MAX_PRIORITY = 100

    fun clampPriority(priority: Int): Int =
        priority.coerceIn(MIN_PRIORITY, MAX_PRIORITY)

    /**
     * Menyiapkan snapshot tugas yang akan dimasukkan ke antrean.
     * Status selain PLANNED/READY tidak boleh ditulis ulang atau dimasukkan ulang.
     */
    fun prepareEnqueuedTask(
        task: PlannerEntity,
        existing: PlannerEntity?,
        priority: Int,
        now: Long
    ): PlannerEntity = when {
        existing != null && existing.status !in listOf(PlannerStatus.PLANNED, PlannerStatus.READY) -> existing
        existing != null -> existing.copy(
            status = PlannerStatus.READY,
            priority = clampPriority(priority),
            checkpoint = "Menunggu antrean eksekusi",
            updatedAt = now
        )
        else -> task.copy(
            status = PlannerStatus.READY,
            priority = clampPriority(priority),
            queuedAt = if (task.queuedAt > 0L) task.queuedAt else now,
            checkpoint = "Masuk antrean eksekusi",
            updatedAt = now
        )
    }

    /** Prioritas tertinggi dahulu; urutan setara memakai FIFO dan tie-break deterministik. */
    fun queuedTasks(tasks: List<PlannerEntity>): List<PlannerEntity> =
        tasks.filter { it.status == PlannerStatus.READY }
            .sortedWith(
                compareByDescending<PlannerEntity> { it.priority }
                    .thenBy { it.queuedAt }
                    .thenBy { it.createdAt }
                    .thenBy { it.taskId }
            )
}
