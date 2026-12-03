package com.psurvival.worker

/**
 * Selects bounded UI evidence while retaining the first observation and the
 * newest post-action observations. This prevents a long scenario's initial
 * navigation snapshots from evicting the state-change postcondition.
 */
internal object WorkerEvidenceSnapshotSelector {
    fun selectIndices(snapshotCount: Int, maxSnapshots: Int): List<Int> {
        if (snapshotCount <= 0 || maxSnapshots <= 0) return emptyList()
        if (snapshotCount <= maxSnapshots) return (0 until snapshotCount).toList()
        if (maxSnapshots == 1) return listOf(snapshotCount - 1)
        val trailingCount = maxSnapshots - 1
        return (listOf(0) + ((snapshotCount - trailingCount) until snapshotCount)).distinct()
    }
}
