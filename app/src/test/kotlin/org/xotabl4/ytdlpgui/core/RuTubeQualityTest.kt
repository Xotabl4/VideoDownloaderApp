package org.xotabl4.ytdlpgui.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Тесты разбора RuTube-качеств (4K доступно только через веб-параметры плеера). */
class RuTubeQualityTest {
  private val master =
    """
    #EXTM3U
    #EXT-X-STREAM-INF:PROGRAM-ID=1,BANDWIDTH=7753177,FRAME-RATE=25,CODECS="avc1.640033, mp4a.40.2",RESOLUTION=3840x1920
    https://cdn.example/4k.m3u8?i=3840
    #EXT-X-STREAM-INF:PROGRAM-ID=1,BANDWIDTH=2756987,FRAME-RATE=25,CODECS="avc1.640029, mp4a.40.2",RESOLUTION=1920x960
    /hls/1080.m3u8
    #EXT-X-STREAM-INF:PROGRAM-ID=1,BANDWIDTH=7753177,RESOLUTION=3840x1920
    https://cdn.example/4k-dup.m3u8
    #EXT-X-STREAM-INF:PROGRAM-ID=1,BANDWIDTH=197156,RESOLUTION=256x128
    https://cdn.example/144.m3u8
    """.trimIndent()

  @Test
  fun `matches only single video pages`() {
    assertTrue(RuTubeQuality.matches("https://rutube.ru/video/6babbfbe5b123f5824168348baac1676/"))
    assertEquals("6babbfbe5b123f5824168348baac1676", RuTubeQuality.videoId("https://rutube.ru/video/6babbfbe5b123f5824168348baac1676/"))
    assertTrue(!RuTubeQuality.matches("https://rutube.ru/plst/525046"))
  }

  @Test
  fun `master playlist keeps one variant per quality`() {
    val variants = RuTubeQuality.parseMaster(master, "https://bl.rutube.ru/route/x.m3u8?guids=1")

    assertEquals(3, variants.size)
    assertEquals(3840, variants[0].width)
    assertEquals(1920, variants[0].height)
    assertEquals(7753177L, variants[0].bandwidth)
    assertEquals(25.0, variants[0].fps, 0.001)
    assertEquals("avc1.640033, mp4a.40.2", variants[0].codecs)
    assertEquals("https://cdn.example/4k.m3u8?i=3840", variants[0].url)
    // Относительная ссылка достраивается от мастер-плейлиста.
    assertEquals("https://bl.rutube.ru/hls/1080.m3u8", variants[1].url)
  }

  @Test
  fun `variant is chosen by exact width then nearest smaller`() {
    val variants = RuTubeQuality.parseMaster(master, "https://bl.rutube.ru/route/x.m3u8")

    assertEquals(3840, RuTubeQuality.pickVariant(variants, 3840)?.width)
    assertEquals(1920, RuTubeQuality.pickVariant(variants, 3000)?.width)
    assertEquals(256, RuTubeQuality.pickVariant(variants, 100)?.width)
    assertNull(RuTubeQuality.pickVariant(emptyList(), 1080))
  }

  @Test
  fun `broken lines are ignored`() {
    val broken =
      """
      #EXTM3U
      #EXT-X-STREAM-INF:BANDWIDTH=1
      https://cdn/no-resolution.m3u8
      #EXT-X-STREAM-INF:RESOLUTION=1280x720
      #EXT-X-ENDLIST
      """.trimIndent()

    assertTrue(RuTubeQuality.parseMaster(broken, "https://bl.rutube.ru/route/x.m3u8").isEmpty())
  }
}
