package com.psurvival.worker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkerEvidenceSnapshotSelectorTest {
    @Test fun keepsAllSnapshotsWhenTheyFit() {
        assertEquals(listOf(0, 1, 2), WorkerEvidenceSnapshotSelector.selectIndices(3, 4))
    }

    @Test fun keepsFirstAndNewestSnapshotsWhenEvidenceIsCapped() {
        assertEquals(listOf(0, 5, 6, 7), WorkerEvidenceSnapshotSelector.selectIndices(8, 4))
    }

    @Test fun keepsTheLatestSnapshotWhenOnlyOneSlotIsAvailable() {
        assertEquals(listOf(7), WorkerEvidenceSnapshotSelector.selectIndices(8, 1))
    }

    @Test fun handlesEmptyAndInvalidLimits() {
        assertTrue(WorkerEvidenceSnapshotSelector.selectIndices(0, 4).isEmpty())
        assertTrue(WorkerEvidenceSnapshotSelector.selectIndices(8, 0).isEmpty())
    }
}
