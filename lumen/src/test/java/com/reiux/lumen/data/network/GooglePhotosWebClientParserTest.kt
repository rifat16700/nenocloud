package com.reiux.lumen.data.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GooglePhotosWebClientParserTest {

    private fun sampleVideo(thumb: String = "https://lh3.googleusercontent.com/pw/AP1Test") =
        GooglePhotosWebItem(
            mediaKey = "AF1QipVideoKey123456",
            dedupKey = "dedup123",
            thumbUrl = thumb,
            width = 1920,
            height = 1080,
            timestampMs = 1_700_000_000_000L,
            creationTimestampMs = 1_700_000_000_000L,
            durationMs = 12_500L,
            isFavorite = false,
            isArchived = false,
            isLivePhoto = false,
            geoLocationName = null,
            descriptionShort = null
        )

    @Test
    fun fastVideoStreamUrlsRespectSelectedQualityOrder() {
        val item = sampleVideo()
        assertEquals("=m22", GooglePhotosWebClient.buildFastStreamUrls(item, GPhotosVideoQuality.AUTO).first().takeLast(4))
        assertEquals("=m37", GooglePhotosWebClient.buildFastStreamUrls(item, GPhotosVideoQuality.HD_1080).first().takeLast(4))
        assertEquals("=m22", GooglePhotosWebClient.buildFastStreamUrls(item, GPhotosVideoQuality.HD_720).first().takeLast(4))
        assertEquals("=m18", GooglePhotosWebClient.buildFastStreamUrls(item, GPhotosVideoQuality.SD_360).first().takeLast(4))
        assertEquals("=dv", GooglePhotosWebClient.buildFastStreamUrls(item, GPhotosVideoQuality.ORIGINAL).first().takeLast(3))
    }

    @Test
    fun everyVideoQualityHasAnOrderedFallbackChain() {
        val item = sampleVideo()
        GPhotosVideoQuality.entries.forEach { quality ->
            val urls = GooglePhotosWebClient.buildFastStreamUrls(item, quality)
            assertTrue("$quality should produce candidates", urls.isNotEmpty())
            // The preferred format always comes first, then progressively safer fallbacks.
            assertEquals(item.thumbUrl + quality.formatSuffix, urls.first())
            assertEquals("$quality should end on a fallback", true, urls.size > 1)
        }
    }

    @Test
    fun videoQualityParsesLabelsCaseInsensitivelyWithAutoFallback() {
        assertEquals(GPhotosVideoQuality.HD_1080, GPhotosVideoQuality.fromLabel("1080p"))
        assertEquals(GPhotosVideoQuality.ORIGINAL, GPhotosVideoQuality.fromLabel("original"))
        assertEquals(GPhotosVideoQuality.P144, GPhotosVideoQuality.fromLabel("144p"))
        assertEquals(GPhotosVideoQuality.P240, GPhotosVideoQuality.fromLabel("240P"))
        assertEquals(GPhotosVideoQuality.SD_480, GPhotosVideoQuality.fromLabel("480p"))
        assertEquals(GPhotosVideoQuality.AUTO, GPhotosVideoQuality.fromLabel(null))
        assertEquals(GPhotosVideoQuality.AUTO, GPhotosVideoQuality.fromLabel("unknown"))
    }

    @Test
    fun webItemThumbHelpersHandleEmptyAndNonEmptyUrls() {
        val video = sampleVideo()
        assertTrue(video.isVideo)
        assertEquals("https://lh3.googleusercontent.com/pw/AP1Test=w480-h480-c-no", video.gridThumbUrl(480))
        val empty = sampleVideo(thumb = "")
        assertFalse(GooglePhotosWebClient.buildFastStreamUrls(empty, GPhotosVideoQuality.AUTO).isNotEmpty())
    }
}
