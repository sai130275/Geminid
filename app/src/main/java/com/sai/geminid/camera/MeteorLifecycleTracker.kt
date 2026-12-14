package com.sai.geminid.camera

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Tracks per-run and per-repeating-sequence lifecycle state so intentional backpressure pauses
 * and stale sequence/run callbacks cannot corrupt active capture or stop reconciliation.
 */
internal class MeteorLifecycleTracker {
    enum class SequenceEndAction {
        IGNORE_STALE,
        INTENTIONAL_PAUSE_COMPLETE,
        DRAIN_COMPLETE,
        UNEXPECTED_STOP
    }

    private val runCounter = AtomicLong(0)
    val activeRunId = AtomicLong(0)
    val sequenceGeneration = AtomicLong(0)
    val captureSequenceDrained = AtomicBoolean(false)
    private val intentionallyPausedSequences = ConcurrentHashMap.newKeySet<Long>()

    @Volatile var state: String = "IDLE"
    @Volatile var repeatingCapture: Boolean = false
    @Volatile var pausedForBackpressure: Boolean = false

    fun beginRun(): Pair<Long, Long> {
        val runId = runCounter.incrementAndGet()
        activeRunId.set(runId)
        val seqGen = sequenceGeneration.incrementAndGet()
        captureSequenceDrained.set(false)
        intentionallyPausedSequences.clear()
        pausedForBackpressure = false
        repeatingCapture = true
        state = "RUNNING"
        return runId to seqGen
    }

    fun pauseForBackpressure(): Boolean {
        if (state != "RUNNING" || !repeatingCapture || pausedForBackpressure) return false
        pausedForBackpressure = true
        repeatingCapture = false
        intentionallyPausedSequences.add(sequenceGeneration.get())
        return true
    }

    fun beginResumeRepeating(): Long? {
        if (state != "RUNNING" || !pausedForBackpressure) return null
        val seqGen = sequenceGeneration.incrementAndGet()
        captureSequenceDrained.set(false)
        return seqGen
    }

    fun finishResumeRepeating(success: Boolean) {
        if (success) {
            pausedForBackpressure = false
            repeatingCapture = true
        }
    }

    fun beginStop(): Boolean {
        if (state != "RUNNING" && state != "ERROR") return false
        state = "DRAINING"
        repeatingCapture = false
        return true
    }

    fun onSequenceCompleted(runId: Long, seqGen: Long): SequenceEndAction =
        evaluateSequenceEnd(runId, seqGen)

    fun onSequenceAborted(runId: Long, seqGen: Long): SequenceEndAction =
        evaluateSequenceEnd(runId, seqGen)

    private fun evaluateSequenceEnd(runId: Long, seqGen: Long): SequenceEndAction {
        if (runId != activeRunId.get()) return SequenceEndAction.IGNORE_STALE
        if (seqGen != sequenceGeneration.get()) return SequenceEndAction.IGNORE_STALE
        captureSequenceDrained.set(true)
        if (state == "RUNNING") {
            return if (seqGen in intentionallyPausedSequences || pausedForBackpressure) {
                SequenceEndAction.INTENTIONAL_PAUSE_COMPLETE
            } else {
                SequenceEndAction.UNEXPECTED_STOP
            }
        }
        return SequenceEndAction.DRAIN_COMPLETE
    }

    fun canFinishStop(
        pendingCaptureFrames: Long,
        readerEmpty: Boolean,
        pendingImagesEmpty: Boolean,
        metadataEmpty: Boolean,
        writerOutstanding: Int
    ): Boolean {
        return state == "DRAINING" &&
            captureSequenceDrained.get() &&
            pendingCaptureFrames <= 0L &&
            readerEmpty &&
            pendingImagesEmpty &&
            metadataEmpty &&
            writerOutstanding == 0
    }

    fun finishRun(hasError: Boolean): Long {
        state = if (hasError) "STOPPED_WITH_ERRORS" else "STOPPED"
        pausedForBackpressure = false
        repeatingCapture = false
        return activeRunId.getAndIncrement()
    }
}
