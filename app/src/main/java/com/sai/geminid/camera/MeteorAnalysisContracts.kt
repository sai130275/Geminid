package com.sai.geminid.camera

/** Extension contracts for later meteor analysis. Phase 4 only captures and preserves frame originals. */
data class MeteorFrameReference(val dataUri: String, val metadataUri: String, val sequence: Long, val timestamp: String)
data class MeteorTrailCandidate(val startX: Float, val startY: Float, val endX: Float, val endY: Float, val score: Float)
data class BrightObjectCandidate(val x: Float, val y: Float, val brightness: Float, val score: Float)
data class MeteorFrameClassification(val isMeteorCandidate: Boolean, val confidence: Float, val label: String)
data class MeteorEventCandidate(val firstSequence: Long, val lastSequence: Long, val frameUris: List<String>)
data class BackgroundStarReference(val frameUris: List<String>, val description: String? = null)

fun interface MeteorTrailDetector { fun detect(frame: MeteorFrameReference): List<MeteorTrailCandidate> }
fun interface BrightObjectDetector { fun detect(frame: MeteorFrameReference): List<BrightObjectCandidate> }
fun interface MeteorFrameClassifier { fun classify(frame: MeteorFrameReference): MeteorFrameClassification }
fun interface MeteorEventExtractor { fun extract(frames: List<MeteorFrameReference>): List<MeteorEventCandidate> }
fun interface BackgroundStarPreserver { fun preserve(frames: List<MeteorFrameReference>): BackgroundStarReference }
