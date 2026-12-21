package com.carloj005.awanime

import com.carloj005.awanime.data.cast.AirPlayCastTransport
import com.carloj005.awanime.data.cast.CastMediaRequest
import com.carloj005.awanime.data.cast.CastProtocol
import com.carloj005.awanime.data.cast.CastV2Message
import com.carloj005.awanime.data.cast.CastV2MessageCodec
import com.carloj005.awanime.data.cast.DlnaDiscovery
import com.carloj005.awanime.data.cast.LanNetworkUtils
import com.carloj005.awanime.data.cast.LocalCastMediaServer
import com.carloj005.awanime.data.model.AnimeItem
import com.carloj005.awanime.data.model.EpisodeItem
import com.carloj005.awanime.data.model.EpisodeProgress
import com.carloj005.awanime.data.model.WatchHistoryEntry
import com.carloj005.awanime.data.model.resolveResumeTarget
import com.carloj005.awanime.data.network.AnimeUnityClient
import com.carloj005.awanime.data.network.HttpClients
import com.carloj005.awanime.data.storage.HistoryRepository
import com.carloj005.awanime.ui.PlayerLaunchRequest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedInputStream
import java.io.File
import java.net.Socket
import java.nio.charset.StandardCharsets

@OptIn(ExperimentalCoroutinesApi::class)
class V190CastAndResumeTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sampleAnime(id: String = "4290", title: String = "Solo Leveling", type: String = "TV") =
        AnimeItem(
            id = id,
            slug = "solo-leveling",
            title = title,
            type = type,
            year = 2024,
            totalEpisodes = 12,
            releasedEpisodes = 12,
            status = "Terminato",
        )

    @Test
    fun `issue 12 resume preserves unfinished position across re-entry and normalized episode numbers`() = runTest {
        val dir = tempFolder.newFolder("resume_repo")
        val repo = HistoryRepository(dir)
        repo.awaitLoaded()

        val anime = sampleAnime()
        // Save mid-episode progress at 09:42 (582_000 ms) out of 24:00
        repo.updateProgress(
            anime = anime,
            episodeNum = "3",
            videoId = "v3",
            positionMs = 582_000L,
            durationMs = 1_440_000L,
        )
        repo.flush()

        // Exact and normalized lookup ("03", "3.0") must return saved 582_000 ms
        assertEquals(582_000L, repo.getEpisodeProgress(anime.uniqueKey, "3")?.positionMs)
        assertEquals(582_000L, repo.getEpisodeProgress(anime.uniqueKey, "03")?.positionMs)

        // Legacy entry without episodesProgress map falls back to entry.progressMs
        val legacyEntry = WatchHistoryEntry(
            anime = sampleAnime(id = "9001", title = "Movie Test", type = "Movie"),
            currentEpisodeNum = "1",
            currentVideoId = "mv1",
            progressMs = 1_800_000L,
            durationMs = 5_400_000L,
            completed = false,
            episodesProgress = emptyMap(),
        )
        repo.mergeImport(listOf(legacyEntry))
        assertEquals(1_800_000L, repo.getEpisodeProgress(legacyEntry.uniqueKey, "1")?.positionMs)

        // resolveResumeTarget restores exact timestamp for unfinished episodes & movies
        val eps = listOf(
            EpisodeItem(number = "1", videoId = "v1"),
            EpisodeItem(number = "2", videoId = "v2"),
            EpisodeItem(number = "3", videoId = "v3"),
        )
        val entry = repo.getEntry(anime.uniqueKey)!!
        val target = resolveResumeTarget(eps, entry)
        assertNotNull(target)
        assertEquals(2, target!!.episodeIndex)
        assertEquals(582_000L, target.startPositionMs)

        // Two consecutive launches of the exact same episode get distinct launchIds
        val req1 = PlayerLaunchRequest(anime = anime, episodes = eps, startIndex = 2, startPositionMs = 0L)
        val req2 = PlayerLaunchRequest(anime = anime, episodes = eps, startIndex = 2, startPositionMs = 582_000L)
        assertNotEquals(req1.launchId, req2.launchId)
    }

    @Test
    fun `issue 12 resolveResumeTarget restores saved progress on next episode after previous episode completes`() {
        val anime = sampleAnime()
        val eps = listOf(
            EpisodeItem(number = "1", videoId = "v1"),
            EpisodeItem(number = "2", videoId = "v2"),
        )
        val entry = WatchHistoryEntry(
            anime = anime,
            currentEpisodeNum = "1",
            currentVideoId = "v1",
            progressMs = 0L,
            durationMs = 1_440_000L,
            completed = true,
            episodesProgress = mapOf(
                "1" to EpisodeProgress("1", "v1", 0L, 1_440_000L, completed = true, updatedAt = 100L),
                "2" to EpisodeProgress("2", "v2", 310_000L, 1_440_000L, completed = false, updatedAt = 200L),
            ),
        )
        val target = resolveResumeTarget(eps, entry)!!
        assertEquals(1, target.episodeIndex)
        assertEquals(310_000L, target.startPositionMs)
    }

    @Test
    fun `lan network utils allows only RFC1918 private LAN IPv4 addresses`() {
        assertTrue(LanNetworkUtils.isPrivateLanIpv4("192.168.1.42"))
        assertTrue(LanNetworkUtils.isPrivateLanIpv4("10.0.0.15"))
        assertTrue(LanNetworkUtils.isPrivateLanIpv4("172.16.0.5"))
        assertTrue(LanNetworkUtils.isPrivateLanIpv4("172.31.255.254"))

        // Reject loopback, link-local metadata, public IPs, and hostnames
        assertFalse(LanNetworkUtils.isPrivateLanIpv4("127.0.0.1"))
        assertFalse(LanNetworkUtils.isPrivateLanIpv4("169.254.169.254"))
        assertFalse(LanNetworkUtils.isPrivateLanIpv4("8.8.8.8"))
        assertFalse(LanNetworkUtils.isPrivateLanIpv4("172.32.0.1"))
        assertFalse(LanNetworkUtils.isPrivateLanIpv4("animeunity.cv"))
        assertFalse(LanNetworkUtils.isPrivateLanIpv4("::1"))
    }

    @Test
    fun `chromecast CastV2MessageCodec round-trips protobuf framing accurately`() {
        val original = CastV2Message(
            sourceId = "sender-awanime",
            destinationId = "web-42",
            namespace = "urn:x-cast:com.google.cast.media",
            payloadUtf8 = """{"type":"LOAD","requestId":2,"autoplay":true,"currentTime":582.0}""",
        )
        val wire = CastV2MessageCodec.encode(original)
        val decoded = CastV2MessageCodec.decode(wire)
        assertNotNull(decoded)
        assertEquals(original, decoded)
    }

    @Test
    fun `dlna discovery parses SSDP location, Samsung TV XML, DIDL-Lite and time format`() {
        val ssdp = """
            HTTP/1.1 200 OK
            CACHE-CONTROL: max-age=1800
            LOCATION: http://192.168.1.88:9197/dmr
            ST: urn:schemas-upnp-org:device:MediaRenderer:1
        """.trimIndent()
        assertEquals("http://192.168.1.88:9197/dmr", DlnaDiscovery.parseSsdpLocation(ssdp))

        // Public IP SSDP location must be rejected (anti-SSRF)
        val maliciousSsdp = "HTTP/1.1 200 OK\r\nLOCATION: http://169.254.169.254/latest/meta-data\r\n"
        assertNull(DlnaDiscovery.parseSsdpLocation(maliciousSsdp))

        val samsungXml = """
            <?xml version="1.0"?>
            <root xmlns="urn:schemas-upnp-org:device-1-0">
              <device>
                <friendlyName>[TV] Samsung QLED 55</friendlyName>
                <manufacturer>Samsung Electronics</manufacturer>
                <modelName>QE55Q80B</modelName>
                <UDN>uuid:samsung-1234</UDN>
                <serviceList>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
                    <controlURL>/upnp/control/AVTransport1</controlURL>
                  </service>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
                    <controlURL>/upnp/control/RenderingControl1</controlURL>
                  </service>
                </serviceList>
              </device>
            </root>
        """.trimIndent()

        val device = DlnaDiscovery.parseDeviceXml(samsungXml, host = "192.168.1.88", port = 9197)
        assertNotNull(device)
        assertEquals("[TV] Samsung QLED 55", device!!.name)
        assertEquals(CastProtocol.DLNA, device.protocol)
        assertEquals("/upnp/control/AVTransport1", device.controlUrl)
        assertEquals("/upnp/control/RenderingControl1", device.renderingControlUrl)
        assertTrue(device.supportsRemoteVolume)

        assertEquals("01:02:03", DlnaDiscovery.formatDlnaTime(3_723_000L))
        assertEquals(3_723_000L, DlnaDiscovery.parseDlnaTimeMs("01:02:03"))
        val didl = DlnaDiscovery.buildDidlLiteMetadata(
            title = "Solo Leveling",
            subtitle = "Ep. 3",
            posterUrl = "https://img.animeunity.cv/anime/test.jpg",
            mediaUrl = "http://192.168.1.10:45000/s/tok/video.mp4",
            mimeType = "video/mp4",
        )
        assertTrue(didl.contains("Solo Leveling — Ep. 3"))
        assertTrue(didl.contains("DLNA.ORG_OP=01"))
    }

    @Test
    fun `airplay parses scrub position and playback-info rate`() {
        val scrubBody = "duration: 1440.500000\nposition: 325.250000\n"
        val parsed = AirPlayCastTransport.parseScrubResponse(scrubBody)
        assertEquals(325_250L to 1_440_500L, parsed)

        val plist = """
            <?xml version="1.0" encoding="UTF-8"?>
            <plist version="1.0"><dict><key>rate</key><real>1.000000</real></dict></plist>
        """.trimIndent()
        assertEquals(1.0, AirPlayCastTransport.parsePlaybackInfoRate(plist)!!, 0.001)
    }

    @Test
    fun `local cast media server serves offline MP4 with HTTP 206 range, rejects invalid tokens and rewrites HLS`() {
        val clients = HttpClients()
        val server = LocalCastMediaServer(
            mediaHttpClient = clients.mediaClient,
            bindAddressOverride = "127.0.0.1",
        )
        try {
            val mp4 = File(tempFolder.newFolder("cast_mp4"), "ep1.mp4").apply {
                writeBytes("0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ".toByteArray(StandardCharsets.US_ASCII))
            }
            server.ensureStarted()
            server.updateMedia(
                CastMediaRequest(
                    title = "Frieren",
                    subtitle = "Episodio 1",
                    localFilePath = mp4.absolutePath,
                )
            )

            // 1. Valid tokenized Range request returns 206 Partial Content with exact slice + DLNA/CORS headers
            val mp4Path = server.mp4RelayUrl().substringAfter("127.0.0.1:${server.port}")
            val rangeResp = rawLoopbackGet(server.port, mp4Path, "Range: bytes=10-19\r\n")
            assertEquals(206, rangeResp.statusCode)
            assertEquals("ABCDEFGHIJ", rangeResp.body)
            assertEquals("bytes 10-19/36", rangeResp.headers["content-range"])
            assertEquals("*", rangeResp.headers["access-control-allow-origin"])
            assertEquals("Streaming", rangeResp.headers["transfermode.dlna.org"])

            // 2. Wrong token path is rejected with 403 Forbidden
            val badResp = rawLoopbackGet(server.port, "/s/wrongtoken/video.mp4")
            assertEquals(403, badResp.statusCode)

            // 3. HLS playlist rewriting converts upstream URLs into indexed internal relay tokens
            // while preserving Apple TV AVPlayer-friendly extensions (.m3u8, .ts, .m4s, .mp4, .vtt)
            val rawM3u8 = """
                #EXTM3U
                #EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1920x1080
                https://vixcloud.cc/playlist/804748/1080p.m3u8?token=abc
            """.trimIndent()
            val rewritten = server.rewriteM3u8Playlist(rawM3u8, "https://vixcloud.cc/playlist/804748")
            assertTrue(rewritten.contains("/seg.m3u8?i=1&p=1"))
            assertFalse(rewritten.contains("vixcloud.cc"))

            val mediaM3u8 = """
                #EXTM3U
                #EXT-X-KEY:METHOD=AES-128,URI="https://vixcloud.cc/keys/ep1.key"
                #EXT-X-MAP:URI="https://vixcloud.cc/seg/init.mp4"
                #EXTINF:4.0,
                https://vixcloud.cc/seg/chunk_000.ts?token=xyz
                #EXTINF:4.0,
                https://vixcloud.cc/seg/chunk_001.m4s?token=xyz
            """.trimIndent()
            val rewrittenMedia = server.rewriteM3u8Playlist(mediaM3u8, "https://vixcloud.cc/playlist/804748/1080p.m3u8")
            assertTrue(rewrittenMedia.contains("""URI="/s/"""))
            assertTrue(rewrittenMedia.contains("/seg.key?i="))
            assertTrue(rewrittenMedia.contains("/seg.mp4?i="))
            assertTrue(rewrittenMedia.contains("/seg.ts?i="))
            assertTrue(rewrittenMedia.contains("/seg.m4s?i="))
            assertFalse(rewrittenMedia.contains("vixcloud.cc"))
        } finally {
            server.stop()
        }
    }

    private fun rawLoopbackGet(port: Int, path: String, extraHeaders: String = "") =
        Socket("127.0.0.1", port).use { sock ->
            sock.soTimeout = 3_000
            val req = "GET $path HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n${extraHeaders}Connection: close\r\n\r\n"
            sock.getOutputStream().write(req.toByteArray(StandardCharsets.ISO_8859_1))
            sock.getOutputStream().flush()
            LanNetworkUtils.readHttpResponse(BufferedInputStream(sock.getInputStream()))
        }
}
