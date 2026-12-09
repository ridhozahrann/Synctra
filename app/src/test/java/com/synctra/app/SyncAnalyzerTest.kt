package com.synctra.app

import com.synctra.app.domain.model.AudioDecodeStats
import com.synctra.app.domain.model.CleanedSubtitleSet
import com.synctra.app.domain.model.DriftSeverity
import com.synctra.app.domain.model.ExportVerificationResult
import com.synctra.app.domain.model.SampleWindow
import com.synctra.app.domain.model.SubtitleCue
import com.synctra.app.domain.model.SubtitleFormat
import com.synctra.app.domain.model.SyncResultSource
import com.synctra.app.domain.model.WindowSyncResult
import com.synctra.app.domain.sync.SyncAnalyzer
import com.synctra.app.domain.sync.SyncDiagnosticsFormatter
import com.synctra.app.domain.sync.WindowMatchResult
import com.synctra.app.domain.sync.WindowPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SyncAnalyzerTest {

    private val dummySubtitles = CleanedSubtitleSet(
        format = SubtitleFormat.SRT,
        allCues = List(20) { i ->
            val t = 1_800_000L + i * 4_000L
            SubtitleCue(i + 1, t, t + 2_000L, "Line $i", "Line $i")
        },
        dialogueCues = List(20) { i ->
            val t = 1_800_000L + i * 4_000L
            SubtitleCue(i + 1, t, t + 2_000L, "Line $i", "Line $i")
        },
        filteredAdOrCreditCount = 2,
        filteredSdhCount = 1,
        filteredEdgeCount = 0,
    )

    @Test
    fun rejectsNoisyOutlierWindowAndReturnsAccurateConsensus() {
        val windows = listOf(
            WindowSyncResult(SampleWindow(0, "Awal", 1_000_000L, 90_000L), offsetMs = 2_420L, confidence = 0.88f, peakProminence = 6.2f, speechRatio = 0.42f),
            WindowSyncResult(SampleWindow(1, "Tengah", 2_700_000L, 90_000L), offsetMs = -9_500L, confidence = 0.25f, peakProminence = 1.9f, speechRatio = 0.10f),
            WindowSyncResult(SampleWindow(2, "Akhir", 4_300_000L, 90_000L), offsetMs = 2_380L, confidence = 0.84f, peakProminence = 5.8f, speechRatio = 0.39f),
        )

        val result = SyncAnalyzer.aggregate(
            windowResults = windows,
            cleanedSubtitles = dummySubtitles,
            audioCodecUsed = "AC-3",
            usedFfmpegDecoder = true,
            analysisDurationMs = 4_200L,
        )

        assertTrue("Expected consensus near +2400ms, got ${result.offsetMs}", abs(result.offsetMs - 2_400L) <= 50L)
    }

    @Test
    fun detectsSevereFpsDriftBetween23976And25Fps() {
        // 23.976 vs 25 fps => ~153.7s drift per hour (~42.7ms per second)
        // Over 1 hour (from t=0.3h to t=1.3h), offset shifts by ~153,000 ms
        val windows = listOf(
            WindowSyncResult(SampleWindow(0, "Awal", 1_080_000L, 90_000L), offsetMs = 1_000L, confidence = 0.85f, peakProminence = 5.5f, speechRatio = 0.40f),
            WindowSyncResult(SampleWindow(1, "Tengah", 2_880_000L, 90_000L), offsetMs = 77_500L, confidence = 0.85f, peakProminence = 5.5f, speechRatio = 0.40f),
            WindowSyncResult(SampleWindow(2, "Akhir", 4_680_000L, 90_000L), offsetMs = 154_000L, confidence = 0.85f, peakProminence = 5.5f, speechRatio = 0.40f),
        )

        val result = SyncAnalyzer.aggregate(
            windowResults = windows,
            cleanedSubtitles = dummySubtitles,
            audioCodecUsed = "AAC",
            usedFfmpegDecoder = false,
            analysisDurationMs = 3_800L,
        )

        assertEquals(DriftSeverity.SEVERE, result.drift.severity)
        assertEquals(com.synctra.app.domain.model.DriftCauseKey.FPS_23976_VS_25, result.drift.causeKey)
        assertNotNull(result.drift.suspectedCause)
        assertTrue(result.drift.suspectedCause!!.contains("25") && result.drift.suspectedCause!!.contains("23.976"))
    }

    @Test
    fun disagreeingWindowsTrustStrongestPeakOverWeakMedian() {
        val windows = listOf(
            WindowSyncResult(SampleWindow(0, "Awal", 1_200_000L, 90_000L), offsetMs = -40_000L, confidence = 0.34f, peakProminence = 2.0f, speechRatio = 0.25f),
            WindowSyncResult(SampleWindow(1, "Tengah", 3_000_000L, 90_000L), offsetMs = -18_500L, confidence = 0.36f, peakProminence = 2.1f, speechRatio = 0.28f),
            WindowSyncResult(SampleWindow(2, "Akhir", 4_800_000L, 90_000L), offsetMs = 4_000L, confidence = 0.78f, peakProminence = 6.2f, speechRatio = 0.45f),
        )

        val consensus = SyncAnalyzer.computeConsensusOffset(windows)
        assertEquals("Strongest peak (+4000ms) must win over weak median (-18500ms)", 4_000L, consensus)
    }

    @Test
    fun jointPooledResultSkipsAgreementBoostCapsConfidenceAndFlagsSource() {
        val windows = listOf(
            WindowSyncResult(SampleWindow(0, "Awal", 1_200_000L, 90_000L), offsetMs = 1_500L, confidence = 0.72f, peakProminence = 4.5f, speechRatio = 0.35f),
            WindowSyncResult(SampleWindow(1, "Tengah", 3_000_000L, 90_000L), offsetMs = 1_520L, confidence = 0.70f, peakProminence = 4.4f, speechRatio = 0.38f),
            WindowSyncResult(SampleWindow(2, "Akhir", 4_500_000L, 90_000L), offsetMs = 1_490L, confidence = 0.74f, peakProminence = 4.6f, speechRatio = 0.36f),
        )

        val standard = SyncAnalyzer.aggregate(windows, dummySubtitles, "AAC", false, 1_000L, usedJointPooling = false)
        val pooled = SyncAnalyzer.aggregate(windows, dummySubtitles, "AAC", false, 1_000L, usedJointPooling = true)

        assertEquals(SyncResultSource.STANDARD, standard.source)
        assertEquals(SyncResultSource.JOINT_POOLED, pooled.source)
        assertTrue("Joint pooled confidence must be capped <= 0.75, got ${pooled.confidence}", pooled.confidence <= 0.75f)
        assertTrue("Joint pooled must not receive agreementBoost above standard", pooled.confidence < standard.confidence)
    }

    @Test
    fun adaptiveExtraWindowsTriggerOnlyOnLowConfidenceOrDisagreementAndAvoidOverlap() {
        val movieMs = 5_400_000L // 90 min
        val cues = List(400) { i ->
            val t = 120_000L + i * 12_000L
            SubtitleCue(i + 1, t, t + 3_000L, "Line $i", "Line $i")
        }
        val initial = WindowPlanner.planWindows(movieMs, cues)
        assertEquals(3, initial.size)

        val extra = WindowPlanner.planExtraWindows(movieMs, cues, initial, maxExtra = 2)
        assertEquals(2, extra.size)
        for (e in extra) {
            for (existing in initial) {
                val gap = minOf(abs(e.startMs - existing.endMs), abs(existing.startMs - e.endMs))
                val overlaps = e.startMs < existing.endMs + 60_000L && e.endMs + 60_000L > existing.startMs
                assertFalse("Extra window $e must stay >= 60s away from $existing (gap=$gap)", overlaps)
            }
        }
        // Short clip (< 15 min) should never spawn extra windows
        assertTrue(WindowPlanner.planExtraWindows(600_000L, cues, initial.take(2)).isEmpty())

        // Decision helper: agreeing strong windows -> false; weak or disagreeing -> true
        val strongAgree = WindowMatchResult(
            windowResults = listOf(
                WindowSyncResult(initial[0], 1_000L, 0.80f, 5.5f, 0.4f),
                WindowSyncResult(initial[1], 1_040L, 0.78f, 5.2f, 0.4f),
                WindowSyncResult(initial[2], 980L, 0.75f, 5.0f, 0.4f),
            )
        )
        assertFalse(SyncAnalyzer.shouldSampleExtraWindows(strongAgree, movieMs))

        val weakDisagree = WindowMatchResult(
            windowResults = listOf(
                WindowSyncResult(initial[0], -12_000L, 0.36f, 2.0f, 0.2f),
                WindowSyncResult(initial[1], 8_500L, 0.38f, 2.1f, 0.2f),
                WindowSyncResult(initial[2], 24_000L, 0.32f, 1.8f, 0.2f),
            )
        )
        assertTrue(SyncAnalyzer.shouldSampleExtraWindows(weakDisagree, movieMs))
    }

    @Test
    fun diagnosticsFormatterOutputsCodecWindowsAndVerificationDetails() {
        val windows = listOf(
            WindowSyncResult(SampleWindow(0, "Awal", 1_000_000L, 90_000L), offsetMs = 1_200L, confidence = 0.85f, peakProminence = 5.4f, speechRatio = 0.41f),
        )
        val result = SyncAnalyzer.aggregate(windows, dummySubtitles, "AC-3 · 5.1", true, 2_300L, audioTrackTitle = "Japanese")
        val verify = ExportVerificationResult(residualOffsetMs = -20L, confidence = 0.88f, hasDrift = false, verifiedCuesCount = 812)

        val text = SyncDiagnosticsFormatter.format(
            result = result,
            videoName = "Movie.mkv",
            subtitleName = "Movie.srt",
            encodingName = "Shift_JIS",
            manualNudgeMs = 100L,
            verification = verify,
        )

        assertTrue(text.contains("Movie.mkv"))
        assertTrue(text.contains("Shift_JIS"))
        assertTrue(text.contains("AC-3 · 5.1"))
        assertTrue(text.contains("FFmpeg"))
        assertTrue(text.contains("+1200 ms"))
        assertTrue(text.contains("Export verify: residual=-20ms"))
    }

    @Test
    fun decodeStatsOfSeparateBatchesAreSummedNotCompared() {
        val firstBatch = AudioDecodeStats(packetsFed = 1_500, packetsDropped = 2)
        val secondBatch = AudioDecodeStats(packetsFed = 320, packetsDropped = 5)

        val total = firstBatch + secondBatch

        assertEquals(1_820, total.packetsFed)
        assertEquals(7, total.packetsDropped)
        assertTrue(total.hasDrops)
    }

    @Test
    fun isolatedDecodeDropsDoNotRaiseAWarning() {
        val isolated = AudioDecodeStats(packetsFed = 2_400, packetsDropped = 2)
        val sustained = AudioDecodeStats(packetsFed = 2_400, packetsDropped = 60)

        assertTrue(isolated.hasDrops)
        assertFalse(isolated.hasSignificantDrops)
        assertTrue(sustained.hasSignificantDrops)
    }

    @Test
    fun diagnosticsFormatterReportsDroppedAudioPackets() {
        val windows = listOf(
            WindowSyncResult(SampleWindow(0, "Awal", 1_000_000L, 90_000L), offsetMs = 900L, confidence = 0.8f, peakProminence = 4.0f, speechRatio = 0.4f),
        )
        val clean = SyncAnalyzer.aggregate(windows, dummySubtitles, "AAC", false, 1_500L)
        val lossy = SyncAnalyzer.aggregate(
            windowResults = windows,
            cleanedSubtitles = dummySubtitles,
            audioCodecUsed = "AAC",
            usedFfmpegDecoder = false,
            analysisDurationMs = 1_500L,
            decodeStats = AudioDecodeStats(packetsFed = 1_840, packetsDropped = 60),
        )

        val cleanText = SyncDiagnosticsFormatter.format(clean, "Movie.mp4", "Movie.srt", "UTF-8")
        val lossyText = SyncDiagnosticsFormatter.format(lossy, "Movie.mp4", "Movie.srt", "UTF-8")

        assertTrue(cleanText.contains("Decode: 0 fed | 0 dropped"))
        assertFalse(cleanText.contains("WARNING"))
        assertTrue(lossyText.contains("Decode: 1840 fed | 60 dropped"))
        assertTrue(lossyText.contains("WARNING: audio packets were lost"))
        assertTrue(lossy.decodeStats.hasDrops)
    }

    @Test
    fun pickPreviewTimestampFindsDialogueSpotUsingEffectiveOffset() {
        val window = SampleWindow(0, "Awal", 1_000_000L, 60_000L)
        val wr = WindowSyncResult(window, offsetMs = 2_000L, confidence = 0.85f, peakProminence = 5.0f, speechRatio = 0.4f)
        val effectiveOffsetMs = 17_000L
        // Place cues so they land around t_audio = 1_040_000ms when shifted by effectiveOffsetMs
        val cues = List(4) { i ->
            val s = (1_040_000L - effectiveOffsetMs) + i * 1_800L
            SubtitleCue(i + 1, s, s + 1_200L, "Line $i", "Line $i")
        }
        val picked = SyncAnalyzer.pickPreviewTimestamp(
            window = wr,
            offsetMs = effectiveOffsetMs,
            cues = cues,
        )
        assertTrue("Expected preview timestamp near 1_040_000ms, got $picked", picked in 1_030_000L..1_045_000L)
    }
}
