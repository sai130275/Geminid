package com.sai.geminid.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeteorLifecycleTrackerTest {

    @Test
    fun intentionalBackpressurePause_completesSequenceWithoutStoppingOrErroring() {
        val tracker = MeteorLifecycleTracker()
        val (runId, seqGen1) = tracker.beginRun()

        assertEquals("RUNNING", tracker.state)
        assertTrue(tracker.repeatingCapture)
        assertFalse(tracker.pausedForBackpressure)

        assertTrue(tracker.pauseForBackpressure())
        assertTrue(tracker.pausedForBackpressure)
        assertFalse(tracker.repeatingCapture)

        val action = tracker.onSequenceCompleted(runId, seqGen1)
        assertEquals(MeteorLifecycleTracker.SequenceEndAction.INTENTIONAL_PAUSE_COMPLETE, action)
        assertEquals("RUNNING", tracker.state)
        assertTrue(tracker.captureSequenceDrained.get())
    }

    @Test
    fun resumeRepeating_resetsSequenceDrained_andIgnoresOlderSequenceCompletion() {
        val tracker = MeteorLifecycleTracker()
        val (runId, seqGen1) = tracker.beginRun()
        assertTrue(tracker.pauseForBackpressure())

        val seqGen2 = tracker.beginResumeRepeating()
        assertNotNull(seqGen2)
        assertTrue(seqGen2!! > seqGen1)
        assertFalse(tracker.captureSequenceDrained.get())
        tracker.finishResumeRepeating(true)
        assertFalse(tracker.pausedForBackpressure)
        assertTrue(tracker.repeatingCapture)

        // Late onCaptureSequenceCompleted for seqGen1 must not drain or stop seqGen2.
        assertEquals(
            MeteorLifecycleTracker.SequenceEndAction.IGNORE_STALE,
            tracker.onSequenceCompleted(runId, seqGen1)
        )
        assertFalse(tracker.captureSequenceDrained.get())
        assertEquals("RUNNING", tracker.state)

        // Stop while seqGen2 is active cannot finish until seqGen2 drains.
        assertTrue(tracker.beginStop())
        assertFalse(
            tracker.canFinishStop(
                pendingCaptureFrames = 0,
                readerEmpty = true,
                pendingImagesEmpty = true,
                metadataEmpty = true,
                writerOutstanding = 0
            )
        )

        assertEquals(
            MeteorLifecycleTracker.SequenceEndAction.DRAIN_COMPLETE,
            tracker.onSequenceCompleted(runId, seqGen2)
        )
        assertTrue(
            tracker.canFinishStop(
                pendingCaptureFrames = 0,
                readerEmpty = true,
                pendingImagesEmpty = true,
                metadataEmpty = true,
                writerOutstanding = 0
            )
        )
    }

    @Test
    fun unexpectedSequenceTermination_whileRunning_requestsStop() {
        val tracker = MeteorLifecycleTracker()
        val (runId, seqGen) = tracker.beginRun()

        val action = tracker.onSequenceCompleted(runId, seqGen)
        assertEquals(MeteorLifecycleTracker.SequenceEndAction.UNEXPECTED_STOP, action)

        assertTrue(tracker.beginStop())
        assertEquals("DRAINING", tracker.state)
    }

    @Test
    fun sequenceAborted_whileRunning_orPaused_requestsStop() {
        val tracker = MeteorLifecycleTracker()
        val (runId, seqGen) = tracker.beginRun()

        assertEquals(
            MeteorLifecycleTracker.SequenceEndAction.UNEXPECTED_STOP,
            tracker.onSequenceAborted(runId, seqGen)
        )

        assertTrue(tracker.beginStop())
        assertEquals(
            MeteorLifecycleTracker.SequenceEndAction.DRAIN_COMPLETE,
            tracker.onSequenceAborted(runId, seqGen)
        )
    }

    @Test
    fun staleRunCallbacks_areIgnored_andStopRequiresZeroPendingFramesAndWriter() {
        val tracker = MeteorLifecycleTracker()
        val (runId1, seqGen1) = tracker.beginRun()
        assertTrue(tracker.beginStop())
        assertEquals(runId1, tracker.finishRun(hasError = false))
        assertEquals("STOPPED", tracker.state)

        val (runId2, seqGen2) = tracker.beginRun()
        assertEquals(
            MeteorLifecycleTracker.SequenceEndAction.IGNORE_STALE,
            tracker.onSequenceCompleted(runId1, seqGen1)
        )
        assertEquals(
            MeteorLifecycleTracker.SequenceEndAction.IGNORE_STALE,
            tracker.onSequenceAborted(runId1, seqGen1)
        )
        assertNull(tracker.beginResumeRepeating())

        assertTrue(tracker.beginStop())
        assertEquals(
            MeteorLifecycleTracker.SequenceEndAction.DRAIN_COMPLETE,
            tracker.onSequenceCompleted(runId2, seqGen2)
        )
        assertFalse(
            tracker.canFinishStop(
                pendingCaptureFrames = 1,
                readerEmpty = true,
                pendingImagesEmpty = true,
                metadataEmpty = true,
                writerOutstanding = 0
            )
        )
        assertFalse(
            tracker.canFinishStop(
                pendingCaptureFrames = 0,
                readerEmpty = true,
                pendingImagesEmpty = true,
                metadataEmpty = true,
                writerOutstanding = 1
            )
        )
        assertTrue(
            tracker.canFinishStop(
                pendingCaptureFrames = 0,
                readerEmpty = true,
                pendingImagesEmpty = true,
                metadataEmpty = true,
                writerOutstanding = 0
            )
        )
    }

    @Test
    fun intentionalBackpressurePause_abortsSequenceWithoutStoppingOrErroring() {
        val tracker = MeteorLifecycleTracker()
        val (runId, seqGen1) = tracker.beginRun()

        assertTrue(tracker.pauseForBackpressure())
        val action = tracker.onSequenceAborted(runId, seqGen1)
        assertEquals(MeteorLifecycleTracker.SequenceEndAction.INTENTIONAL_PAUSE_COMPLETE, action)
        assertEquals("RUNNING", tracker.state)
        assertTrue(tracker.captureSequenceDrained.get())
    }

    @Test
    fun resumeRepeating_ignoresOlderSequenceAbortion() {
        val tracker = MeteorLifecycleTracker()
        val (runId, seqGen1) = tracker.beginRun()
        assertTrue(tracker.pauseForBackpressure())

        val seqGen2 = tracker.beginResumeRepeating()!!
        tracker.finishResumeRepeating(true)

        assertEquals(
            MeteorLifecycleTracker.SequenceEndAction.IGNORE_STALE,
            tracker.onSequenceAborted(runId, seqGen1)
        )
        assertFalse(tracker.captureSequenceDrained.get())
        assertEquals("RUNNING", tracker.state)

        assertEquals(
            MeteorLifecycleTracker.SequenceEndAction.UNEXPECTED_STOP,
            tracker.onSequenceAborted(runId, seqGen2)
        )
    }

    @Test
    fun stopWhileBackpressurePaused_drainsCorrectlyBeforeAndAfterPauseCompletion() {
        // Case 1: pause sequence already completed before stopCapture()
        val tracker1 = MeteorLifecycleTracker()
        val (runId1, seqGen1) = tracker1.beginRun()
        assertTrue(tracker1.pauseForBackpressure())
        assertEquals(
            MeteorLifecycleTracker.SequenceEndAction.INTENTIONAL_PAUSE_COMPLETE,
            tracker1.onSequenceCompleted(runId1, seqGen1)
        )
        assertTrue(tracker1.beginStop())
        assertTrue(
            tracker1.canFinishStop(
                pendingCaptureFrames = 0,
                readerEmpty = true,
                pendingImagesEmpty = true,
                metadataEmpty = true,
                writerOutstanding = 0
            )
        )

        // Case 2: stopCapture() called while pause sequence completion is still in-flight
        val tracker2 = MeteorLifecycleTracker()
        val (runId2, seqGen2) = tracker2.beginRun()
        assertTrue(tracker2.pauseForBackpressure())
        assertTrue(tracker2.beginStop())
        assertFalse(
            tracker2.canFinishStop(
                pendingCaptureFrames = 0,
                readerEmpty = true,
                pendingImagesEmpty = true,
                metadataEmpty = true,
                writerOutstanding = 0
            )
        )
        assertEquals(
            MeteorLifecycleTracker.SequenceEndAction.DRAIN_COMPLETE,
            tracker2.onSequenceCompleted(runId2, seqGen2)
        )
        assertTrue(
            tracker2.canFinishStop(
                pendingCaptureFrames = 0,
                readerEmpty = true,
                pendingImagesEmpty = true,
                metadataEmpty = true,
                writerOutstanding = 0
            )
        )
    }
}
