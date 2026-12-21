package com.drdisagree.teledrive.presentation.copy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GPhotosCopyStateTest {

    private fun item(
        key: String = "k",
        downloadStage: CopyStage = CopyStage.QUEUED,
        uploadStage: CopyStage = CopyStage.QUEUED,
        downloadFraction: Pair<Long, Long> = 0L to 0L,
        uploadFraction: Pair<Long, Long> = 0L to 0L
    ) = CopyItemUi(
        key = key,
        name = "$key.jpg",
        isVideo = false,
        downloadStage = downloadStage,
        downloadedBytes = downloadFraction.first,
        downloadTotal = downloadFraction.second,
        uploadStage = uploadStage,
        uploadedBytes = uploadFraction.first,
        uploadTotal = uploadFraction.second
    )

    @Test
    fun `a finished download with a pending upload is not finished`() {
        val row = item(downloadStage = CopyStage.COMPLETED, uploadStage = CopyStage.UPLOADING)
        assertFalse(row.isFinished)
    }

    @Test
    fun `a finished download with a queued upload shows as queued`() {
        val row = item(downloadStage = CopyStage.COMPLETED, uploadStage = CopyStage.QUEUED)
        assertEquals(CopyStage.QUEUED, row.stage)
    }

    @Test
    fun `a completed upload shows as completed`() {
        val row = item(downloadStage = CopyStage.COMPLETED, uploadStage = CopyStage.COMPLETED)
        assertEquals(CopyStage.COMPLETED, row.stage)
    }

    @Test
    fun `a failed download shows as failed`() {
        val row = item(downloadStage = CopyStage.FAILED)
        assertEquals(CopyStage.FAILED, row.stage)
    }

    @Test
    fun `a completed upload is finished`() {
        assertTrue(item(downloadStage = CopyStage.COMPLETED, uploadStage = CopyStage.COMPLETED).isFinished)
    }

    @Test
    fun `a failed download is finished even without an upload`() {
        assertTrue(item(downloadStage = CopyStage.FAILED).isFinished)
        assertTrue(item(downloadStage = CopyStage.FAILED).isFailed)
    }

    @Test
    fun `a cancelled upload is finished`() {
        assertTrue(item(uploadStage = CopyStage.CANCELLED).isFinished)
    }

    @Test
    fun `fractions use bytes over total and clamp`() {
        val half = item(
            downloadStage = CopyStage.DOWNLOADING,
            downloadFraction = 50L to 100L,
            uploadStage = CopyStage.UPLOADING,
            uploadFraction = 200L to 100L
        )
        assertEquals(0.5f, half.downloadFraction, 0.001f)
        assertEquals(1f, half.uploadFraction, 0.001f)
        assertEquals(0.75f, half.fraction, 0.001f)
    }

    @Test
    fun `terminal stages read as full progress`() {
        assertEquals(1f, CopyItemUi.fractionOf(CopyStage.COMPLETED, 0L, 0L), 0.001f)
        assertEquals(1f, CopyItemUi.fractionOf(CopyStage.FAILED, 0L, 0L), 0.001f)
        assertEquals(0f, CopyItemUi.fractionOf(CopyStage.QUEUED, 10L, 10L), 0.001f)
    }

    @Test
    fun `run percent averages the item fractions`() {
        val run = CopyRunUi(
            items = listOf(
                item(
                    key = "a",
                    downloadStage = CopyStage.COMPLETED,
                    uploadStage = CopyStage.COMPLETED
                ),
                item(
                    key = "b",
                    downloadStage = CopyStage.COMPLETED,
                    uploadStage = CopyStage.UPLOADING,
                    uploadFraction = 0L to 100L
                )
            )
        )
        // a = (1 + 1) / 2 = 1, b = (1 + 0) / 2 = 0.5 -> average 0.75
        assertEquals(75, run.percent)
        assertEquals(2, run.total)
        assertEquals(1, run.completed)
    }

    @Test
    fun `run with no items is zero percent`() {
        assertEquals(0, CopyRunUi().percent)
    }
}
