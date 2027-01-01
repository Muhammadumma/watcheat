package com.whatnext.android

import com.whatnext.android.contacts.ContactNameResolver
import com.whatnext.android.contacts.DeviceContactsLookup
import com.whatnext.android.data.MediaPersistenceManager
import com.whatnext.android.data.WhatNextRepository
import com.whatnext.android.model.*
import com.whatnext.android.status.StatusMediaManager
import com.whatnext.android.studio.engine.*
import com.whatnext.android.studio.model.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class StudioAndFeaturesUnitTests {

    @Test
    fun project_creation_and_json_round_trip_persistence() {
        val original = StudioProject(
            id = "proj_01",
            name = "Sofa Promo 9:16",
            type = StudioProjectType.WHATSAPP_STATUS,
            aspectRatio = AspectRatioPreset.PORTRAIT_9_16,
            clips = listOf(
                TimelineClip(
                    id = "c1",
                    trackId = "trk_vid",
                    mediaUri = "content://media/video/1",
                    label = "Intro",
                    isVideo = true,
                    timelineStartMs = 0L,
                    sourceInMs = 500L,
                    sourceOutMs = 4500L,
                    sourceDurationMs = 10_000L,
                    colorGrade = ColorGrade.forPreset(ColorPreset.FURNITURE),
                    keyframes = listOf(
                        KeyframeTrack(
                            KeyframeProperty.SCALE,
                            listOf(Keyframe(0L, 1.0f, EasingType.LINEAR), Keyframe(4000L, 1.3f, EasingType.SMOOTH)),
                        ),
                    ),
                ),
            ),
            subtitles = listOf(SubtitleEntry("s1", 0L, 2000L, "Luxury Sofa Collection")),
        )
        val raw = StudioProjectDb.serializeProject(original)
        val restored = StudioProjectDb.deserializeProject(raw)
        assertEquals(original.id, restored.id)
        assertEquals(original.name, restored.name)
        assertEquals(4000L, restored.totalDurationMs)
        assertEquals(ColorPreset.FURNITURE, restored.clips.single().colorGrade.preset)
        assertEquals("Luxury Sofa Collection", restored.subtitles.single().text)
    }

    @Test
    fun timeline_trim_split_merge_duplicate_freeze_detach_and_undo_redo() {
        var proj = StudioProject(type = StudioProjectType.VIDEO)
        val baseClip = TimelineClip(
            id = "v1",
            trackId = "trk_vid",
            mediaUri = "content://video/10",
            label = "Main",
            isVideo = true,
            sourceInMs = 0L,
            sourceOutMs = 10_000L,
            sourceDurationMs = 10_000L,
        )
        proj = TimelineEngine.addClip(proj, baseClip)
        assertEquals(10_000L, proj.totalDurationMs)

        // Trim
        val trimmed = TimelineEngine.trimClip(proj, "v1", 1000L, 9000L)
        assertEquals(8000L, trimmed.totalDurationMs)

        // Split
        val split = TimelineEngine.splitClip(trimmed, "v1", 4000L)
        assertEquals(2, split.clips.size)
        assertEquals(4000L, split.clips[0].timelineDurationMs)
        assertEquals(4000L, split.clips[1].timelineDurationMs)

        // Merge back
        val merged = TimelineEngine.mergeWithNextClip(split, split.clips[0].id)
        assertEquals(1, merged.clips.size)
        assertEquals(8000L, merged.totalDurationMs)

        // Duplicate
        val dup = TimelineEngine.duplicateClip(merged, merged.clips[0].id)
        assertEquals(2, dup.clips.size)
        assertEquals(16_000L, dup.totalDurationMs)

        // Delete with ripple
        val rippled = TimelineEngine.deleteClip(dup, dup.clips[0].id, ripple = true)
        assertEquals(1, rippled.clips.size)
        assertEquals(0L, rippled.clips[0].timelineStartMs)

        // Freeze frame
        val frozen = TimelineEngine.insertFreezeFrame(rippled, rippled.clips[0].id, 2000L, 2000L)
        assertTrue(frozen.clips.any { it.isFreezeFrame })

        // Detach audio
        val detached = TimelineEngine.detachAudio(rippled, rippled.clips[0].id)
        assertTrue(detached.clips.any { it.isAudio })
        assertTrue(detached.clips.first { it.isVideo }.audio.muted)

        // Undo / Redo stack
        val stack = TimelineEngine.UndoRedoStack<StudioProject>()
        stack.push(proj)
        val undone = stack.undo(trimmed)
        assertEquals(10_000L, undone?.totalDurationMs)
        val redone = stack.redo(undone!!)
        assertEquals(8000L, redone?.totalDurationMs)
    }

    @Test
    fun keyframe_interpolation_supports_all_easings() {
        var clip = TimelineClip(id = "k1", trackId = "trk_vid", sourceOutMs = 4000L, sourceDurationMs = 4000L)
        clip = KeyframeInterpolator.setKeyframe(clip, KeyframeProperty.OPACITY, 0L, 0.0f, EasingType.LINEAR)
        clip = KeyframeInterpolator.setKeyframe(clip, KeyframeProperty.OPACITY, 2000L, 1.0f, EasingType.LINEAR)
        assertEquals(0.0f, KeyframeInterpolator.evaluate(clip, KeyframeProperty.OPACITY, 0L, 1f), 0.01f)
        assertEquals(0.5f, KeyframeInterpolator.evaluate(clip, KeyframeProperty.OPACITY, 1000L, 1f), 0.01f)
        assertEquals(1.0f, KeyframeInterpolator.evaluate(clip, KeyframeProperty.OPACITY, 2000L, 1f), 0.01f)

        val easeIn = KeyframeInterpolator.ease(0.5f, EasingType.EASE_IN)
        val easeOut = KeyframeInterpolator.ease(0.5f, EasingType.EASE_OUT)
        val smooth = KeyframeInterpolator.ease(0.5f, EasingType.SMOOTH)
        assertTrue(easeIn < 0.5f)
        assertTrue(easeOut > 0.5f)
        assertEquals(0.5f, smooth, 0.01f)
    }

    @Test
    fun speed_curve_duration_and_source_mapping() {
        val doubleSpeed = SpeedConfig(constantSpeed = 2.0f)
        assertEquals(5000L, SpeedCurveEngine.effectiveDurationMs(10_000L, doubleSpeed))

        val ramp = SpeedConfig(curvePreset = SpeedCurvePreset.BULLET, curvePoints = SpeedCurveEngine.presetPoints(SpeedCurvePreset.BULLET))
        val rampDur = SpeedCurveEngine.effectiveDurationMs(10_000L, ramp)
        assertTrue("Expected ramp duration > 0, got $rampDur", rampDur > 0L)

        val rev = SpeedConfig(constantSpeed = 1.0f, reversed = true)
        assertEquals(10_000L, SpeedCurveEngine.mapToSourceOffsetMs(10_000L, 10_000L, 0L, rev))
        assertEquals(0L, SpeedCurveEngine.mapToSourceOffsetMs(10_000L, 10_000L, 10_000L, rev))
    }

    @Test
    fun aspect_ratio_and_export_engine_estimates_and_honesty() {
        val (w916, h916) = TimelineEngine.fitDimensions(1080, 1920, 720)
        assertEquals(720, w916)
        assertEquals(1280, h916)

        val (w169, h169) = TimelineEngine.fitDimensions(1920, 1080, 1080)
        assertEquals(1920, w169)
        assertEquals(1080, h169)

        val proj = StudioProject(
            aspectRatio = AspectRatioPreset.PORTRAIT_9_16,
            clips = listOf(
                TimelineClip(
                    trackId = "trk_vid",
                    isVideo = true,
                    sourceOutMs = 10_000L,
                    sourceDurationMs = 10_000L,
                    mediaWidth = 720,
                    mediaHeight = 1280,
                ),
            ),
        )
        val upscaledCfg = ExportConfig(preset = ExportPreset.CUSTOM, resolution = ResolutionPreset.P4K, fps = 30, videoBitrateMbps = 45f)
        val est = ExportEngine.buildEstimate(proj, upscaledCfg)
        assertTrue(est.isUpscaling)
        assertTrue(est.qualityNotice.contains("Upscaling"))
        assertTrue(est.estimatedSizeBytes > 50_000_000L)

        val hevcRate = ExportEngine.recommendedBitrateMbps(1080, 30, ExportPreset.HIGH, VideoCodecOption.H265)
        val h264Rate = ExportEngine.recommendedBitrateMbps(1080, 30, ExportPreset.HIGH, VideoCodecOption.H264)
        assertTrue(hevcRate < h264Rate)
    }

    @Test
    fun srt_parse_and_export_round_trip() {
        val sample = """
            1
            00:00:01,000 --> 00:00:03,500
            Welcome to P Life Studio

            2
            00:00:04,000 --> 00:00:06,250
            Quality edits in 9:16
        """.trimIndent()
        val parsed = SrtCodec.parse(sample)
        assertEquals(2, parsed.size)
        assertEquals(1000L, parsed[0].startMs)
        assertEquals(3500L, parsed[0].endMs)
        val exported = SrtCodec.export(parsed)
        val reparsed = SrtCodec.parse(exported)
        assertEquals(parsed.map { it.text }, reparsed.map { it.text })
    }

    @Test
    fun contact_name_resolver_respects_all_formats() {
        val chat = Chat(
            jid = "2348031234567@s.whatsapp.net",
            title = "Musa (Local)",
            savedContactName = "Musa Local",
            pushName = "Musa Furniture",
            businessName = "Musa Sofas Ltd",
            phoneNumber = "+2348031234567",
        )
        assertEquals("Musa Local", ContactNameResolver.resolve(chat, ContactNameFormat.SAVED_NAME).primary)
        assertEquals("Musa Furniture", ContactNameResolver.resolve(chat, ContactNameFormat.PROFILE_NAME).primary)
        assertEquals("+2348031234567", ContactNameResolver.resolve(chat, ContactNameFormat.PHONE_NUMBER).primary)
        val combo = ContactNameResolver.resolve(chat, ContactNameFormat.SAVED_WITH_PROFILE)
        assertEquals("Musa Local", combo.primary)
        assertEquals("~Musa Furniture", combo.secondary)

        val custom = chat.copy(customDisplayName = "VIP Buyer")
        assertEquals("VIP Buyer", ContactNameResolver.resolve(custom, ContactNameFormat.PHONE_NUMBER).primary)
    }

    @Test
    fun status_filename_and_batch_sync_last_seen_and_status_media_attachment() {
        val status = StatusPost(id = "ST123ABC", authorJid = "123@s.whatsapp.net", authorName = "Aisha / Shop!", isPhoto = true)
        val name = StatusMediaManager.buildSafeFileName(status, "jpg")
        assertTrue(name.startsWith("PLife_") && name.endsWith(".jpg"))
        assertFalse(name.contains('/'))

        val initial = AppState(
            chats = listOf(Chat(jid = "555@s.whatsapp.net", title = "555", timestamp = 10L)),
            statuses = listOf(status),
        )
        val batch = JSONArray()
            .put(
                JSONObject()
                    .put("type", "PresenceReceived")
                    .put("chat_jid", "555@s.whatsapp.net")
                    .put("online", false)
                    .put("last_seen", 1700000000L),
            )
            .put(
                JSONObject()
                    .put("type", "VideoReady")
                    .put("chat_jid", WhatNextRepository.STATUS_BROADCAST_JID)
                    .put("message_id", "ST123ABC")
                    .put("path", "/tmp/status_vid.mp4"),
            )
        val res = WhatNextRepository.applyBridgeEventBatch(initial, batch)
        assertEquals(1700000000L, res.nextState.chats.single().lastSeen)
        assertEquals("/tmp/status_vid.mp4", res.nextState.statuses.single().localPath)
        assertFalse(res.nextState.statuses.single().mediaLoading)
    }

    @Test
    fun device_contact_normalization_and_priority_work() {
        val deviceMap = mapOf(
            "08148413024" to "Second Father",
            "8148413024" to "Second Father",
        )
        assertEquals(
            "Second Father",
            DeviceContactsLookup.lookupNameForJidOrPhone(deviceMap, "2348148413024@s.whatsapp.net", "+2348148413024"),
        )
        val chat = Chat(
            jid = "2348148413024@s.whatsapp.net",
            title = "alyusbm.com",
            deviceContactName = "Second Father",
            pushName = "alyusbm.com",
            phoneNumber = "+2348148413024",
        )
        // Saved/device contact name overrides WhatsApp push name by default
        assertEquals("Second Father", ContactNameResolver.resolve(chat, ContactNameFormat.SAVED_NAME).primary)
        // Custom name overrides device contact name
        val customized = chat.copy(customDisplayName = "Daddy")
        assertEquals("Daddy", ContactNameResolver.resolve(customized, ContactNameFormat.SAVED_NAME).primary)
    }

    @Test
    fun status_fetch_failure_clears_loading_and_falls_back_honestly() {
        val withThumb = StatusPost(
            id = "ST_THUMB",
            authorJid = "111@s.whatsapp.net",
            authorName = "Ali",
            isPhoto = true,
            thumbnailB64 = "AAAA",
            mediaLoading = true,
            mediaState = MediaDownloadState.DOWNLOADING,
        )
        val noThumb = StatusPost(
            id = "ST_EMPTY",
            authorJid = "222@s.whatsapp.net",
            authorName = "Bala",
            isVideo = true,
            mediaLoading = true,
            mediaState = MediaDownloadState.DOWNLOADING,
        )
        val batch = JSONArray()
            .put(
                JSONObject()
                    .put("type", "PhotoFetchFailed")
                    .put("chat_jid", WhatNextRepository.STATUS_BROADCAST_JID)
                    .put("message_id", "ST_THUMB")
                    .put("message", "expired"),
            )
            .put(
                JSONObject()
                    .put("type", "VideoFetchFailed")
                    .put("chat_jid", WhatNextRepository.STATUS_BROADCAST_JID)
                    .put("message_id", "ST_EMPTY")
                    .put("message", "network error"),
            )
        val res = WhatNextRepository.applyBridgeEventBatch(AppState(statuses = listOf(withThumb, noThumb)), batch)
        val s1 = res.nextState.statuses.first { it.id == "ST_THUMB" }
        val s2 = res.nextState.statuses.first { it.id == "ST_EMPTY" }
        assertFalse(s1.mediaLoading)
        assertEquals(MediaDownloadState.PREVIEW_ONLY, s1.mediaState)
        assertFalse(s2.mediaLoading)
        assertEquals(MediaDownloadState.FAILED, s2.mediaState)
        assertEquals("network error", s2.mediaError)
    }

    @Test
    fun media_persistence_sha256_and_stable_filename() {
        val h1 = MediaPersistenceManager.sha256Hex("hello".toByteArray())
        val h2 = MediaPersistenceManager.sha256Hex("hello".toByteArray())
        val h3 = MediaPersistenceManager.sha256Hex("world".toByteArray())
        assertEquals(h1, h2)
        assertNotEquals(h1, h3)
        assertEquals(64, h1.length)
        val fname = MediaPersistenceManager.stableFileName("status@broadcast", "ABC/123:45", ".JPG")
        assertFalse(fname.contains('/'))
        assertFalse(fname.contains('@'))
        assertTrue(fname.endsWith(".jpg"))
    }
}
