/*
 * SPDX-FileCopyrightText: 2026 CatStack-pixe
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.aurora.store.data.helper

import androidx.work.WorkInfo.State
import com.aurora.store.data.model.DownloadStatus
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class DownloadQueueTest {

    private val processing = listOf(
        DownloadStatus.PURCHASING,
        DownloadStatus.DOWNLOADING,
        DownloadStatus.VERIFYING
    )

    @Test
    fun queuedAndInactiveRowsDoNotRequireAWorker() {
        for (status in DownloadStatus.entries - processing) {
            assertThat(DownloadHelper.isOrphaned(status) { error("Unexpected lookup for $status") })
                .isFalse()
        }
    }

    @Test
    fun activeWorkSurvivesRestartEvenWithFinishedHistory() {
        for (status in processing) {
            for (state in listOf(State.RUNNING, State.ENQUEUED, State.BLOCKED)) {
                val history = listOf(State.FAILED, state, State.SUCCEEDED)
                assertThat(DownloadHelper.isOrphaned(status) { history }).isFalse()
            }
        }
    }

    @Test
    fun onlyConfirmedOrphansReleaseTheQueue() {
        val finished = listOf(State.CANCELLED, State.FAILED, State.SUCCEEDED)
        for (status in processing) {
            assertThat(DownloadHelper.isOrphaned(status) { null }).isFalse()
            assertThat(DownloadHelper.isOrphaned(status) { emptyList() }).isTrue()
            assertThat(DownloadHelper.isOrphaned(status) { finished }).isTrue()
        }
    }

    @Test
    fun cancellationIncludesRetriesAndVerificationButLeavesInstallsAlone() {
        assertThat(DownloadHelper.cancellableStatuses).containsExactly(
            DownloadStatus.QUEUED,
            DownloadStatus.PURCHASING,
            DownloadStatus.DOWNLOADING,
            DownloadStatus.VERIFYING,
            DownloadStatus.COMPLETED
        )
    }

    @Test
    fun cancelAllUsesTheSharedTagAndUpdatesOnlyUsesTheUpdateTag() {
        assertThat(DownloadHelper.cancellationTag(updatesOnly = false))
            .isEqualTo(DownloadHelper.DOWNLOAD_WORKER)
        assertThat(DownloadHelper.cancellationTag(updatesOnly = true))
            .isEqualTo("DOWNLOAD_UPDATE")
    }
}
