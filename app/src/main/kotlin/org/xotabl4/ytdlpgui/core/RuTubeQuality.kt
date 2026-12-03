package org.xotabl4.ytdlpgui.core

import android.content.Context
import android.util.Log
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * RuTube: качества выше 1080p.
 *
 * yt-dlp без параметров плеера видит только 1080p; веб-API (`mq=all`) отдаёт 1440p/2160p.
 * Форматы помечаем `downloadId = "ru:<ширина>"`, ссылку берём заново при скачивании.
 */
object RuTubeQuality {
  private const val TAG = "RuTubeHQ"
  private const val USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
      "Chrome/145.0.0.0 Safari/537.36"

  /** Префикс `downloadId` для «своих» форматов RuTube. */
  const val ID_PREFIX = "ru:"

  private val VIDEO_REGEX = Regex("""rutube\.ru/video/([0-9a-fA-F]{32})""")

  fun matches(url: String): Boolean = VIDEO_REGEX.containsMatchIn(url)

  fun videoId(url: String): String? = VIDEO_REGEX.find(url)?.groupValues?.get(1)

  /** Один вариант из мастер-плейлиста. */
  data class Variant(
    val width: Int,
    val height: Int,
    val bandwidth: Long,
    val codecs: String,
    val fps: Double,
    val url: String,
  )

  /** Форматы по веб-API; `null` — не получилось (тогда работает yt-dlp). */
  suspend fun formats(context: Context, url: String): Formats? =
    withContext(Dispatchers.IO) {
      val id = videoId(url) ?: return@withContext null
      val meta = videoMeta(id) ?: return@withContext null
      val variants = variants(id) ?: return@withContext null
      if (variants.isEmpty()) return@withContext null
      Log.i(TAG, "форматы RuTube: ${variants.size}, максимум ${variants.maxOf { it.width }}x${variants.maxOf { it.height }}")

      val items =
        variants
          .sortedByDescending { it.width }
          .map { variant ->
            val tbr = variant.bandwidth / 1000.0
            val videoCodec = variant.codecs.substringBefore(',').trim().substringBefore('.')
            val audioCodec = variant.codecs.substringAfter(',', "").trim().substringBefore('.')
            FormatItem(
              formatId = ID_PREFIX + variant.width,
              shortDesc =
                "[mp4] ${FormatsParser.resolutionLabel(variant.width, variant.height)} - " +
                  "${tbr.toInt()}k - ? MB",
              tooltip =
                "Кодеки: V: ${videoCodec.ifBlank { "avc1" }} / A: ${audioCodec.ifBlank { "mp4a" }}\n" +
                  "Битрейт: ${tbr.toInt()}k\nРазмер: ? MB",
              ext = "mp4",
              width = variant.width,
              height = variant.height,
              tbr = tbr,
              hasVideo = true,
              hasAudio = true,
              downloadId = ID_PREFIX + variant.width,
              rawFilesize = 0L,
              vcodecShort = videoCodec.ifBlank { "avc1" },
              acodecShort = audioCodec.ifBlank { "mp4a" },
              fps = variant.fps,
            )
          }

      Formats(
        title = meta.title,
        videoAudio = items,
        videoOnly = emptyList(),
        audioOnly = emptyList(),
        thumbnail = meta.thumbnail,
        durationSeconds = meta.duration,
        playlistTitle = "",
        playlistCount = 0,
        isPlaylist = false,
      )
    }

  /** Свежая ссылка на вариант нужной ширины; `null` — не нашли/не получилось. */
  suspend fun streamUrl(context: Context, pageUrl: String, width: Int): String? =
    withContext(Dispatchers.IO) {
      val id = videoId(pageUrl) ?: return@withContext null
      val variants = variants(id) ?: return@withContext null
      val chosen = pickVariant(variants, width) ?: return@withContext null
      Log.i(TAG, "поток RuTube: ${chosen.width}x${chosen.height}")
      chosen.url
    }

  /** Ближайший вариант по ширине: точное совпадение, иначе ближайший снизу. */
  fun pickVariant(variants: List<Variant>, width: Int): Variant? {
    if (variants.isEmpty()) return null
    variants.firstOrNull { it.width == width }?.let {
      return it
    }
    val smaller = variants.filter { it.width < width }.maxByOrNull { it.width }
    return smaller ?: variants.minByOrNull { it.width }
  }

  /** Разбор мастер-плейлиста HLS: `#EXT-X-STREAM-INF` + ссылка на вариант. */
  fun parseMaster(text: String, baseUrl: String): List<Variant> {
    val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
    val result = LinkedHashMap<String, Variant>()
    var index = 0
    while (index < lines.size) {
      val line = lines[index]
      if (!line.startsWith("#EXT-X-STREAM-INF")) {
        index++
        continue
      }
      val next = lines.getOrNull(index + 1)
      index++
      if (next == null || next.startsWith("#")) continue

      val resolution = Regex("""RESOLUTION=(\d+)x(\d+)""").find(line)
      val width = resolution?.groupValues?.get(1)?.toIntOrNull() ?: continue
      val height = resolution.groupValues[2].toIntOrNull() ?: continue
      val bandwidth = Regex("""BANDWIDTH=(\d+)""").find(line)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
      val codecs = Regex("CODECS=\"([^\"]*)\"").find(line)?.groupValues?.get(1).orEmpty()
      val fps = Regex("""FRAME-RATE=([\d.]+)""").find(line)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
      val url = resolve(baseUrl, next) ?: continue

      // Мастер отдаёт каждый вариант дважды (разные CDN-хосты) — оставляем первый.
      val key = "$width|$height|$bandwidth"
      result.putIfAbsent(key, Variant(width, height, bandwidth, codecs, fps, url))
    }
    return result.values.sortedByDescending { it.width }
  }

  private data class Meta(val title: String, val thumbnail: String, val duration: Long)

  private fun videoMeta(id: String): Meta? {
    val body = httpGet("https://rutube.ru/api/video/$id/") ?: return null
    return runCatching {
        val json = JSONObject(body)
        Meta(
          title = json.optString("title").ifBlank { "RuTube" },
          thumbnail = json.optString("thumbnail_url"),
          duration = json.optLong("duration", 0L),
        )
      }
      .getOrNull()
  }

  /** Мастер-плейлист со всеми качествами (веб-параметры плеера). */
  private fun variants(id: String): List<Variant>? {
    val optionsUrl =
      "https://rutube.ru/api/play/options/$id/?no_404=true&client=wdp&pver=v2&mq=all&av1=1" +
        "&player_mode=standard&platform=desktop&referer=https%3A%2F%2Frutube.ru%2Fvideo%2F$id%2F"
    val options = httpGet(optionsUrl) ?: return null
    val masterUrl =
      runCatching {
          JSONObject(options).getJSONObject("video_balancer").optString("default")
        }
        .getOrNull()
        ?.takeIf { it.startsWith("http") }
        ?: return null
    val master = httpGet(masterUrl, referer = "https://rutube.ru/") ?: return null
    return parseMaster(master, masterUrl)
  }

  private fun httpGet(url: String, referer: String = "https://rutube.ru/"): String? =
    try {
      val connection =
        (URL(url).openConnection() as HttpURLConnection).apply {
          connectTimeout = 10_000
          readTimeout = 15_000
          setRequestProperty("User-Agent", USER_AGENT)
          setRequestProperty("Referer", referer)
          setRequestProperty("Accept", "*/*")
        }
      try {
        if (connection.responseCode !in 200..299) {
          Log.w(TAG, "HTTP ${connection.responseCode}: $url")
          null
        } else {
          connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        }
      } finally {
        connection.disconnect()
      }
    } catch (e: IOException) {
      Log.w(TAG, "сеть: ${e.message?.take(160)}")
      null
    } catch (e: SecurityException) {
      Log.w(TAG, "сеть запрещена: ${e.message?.take(160)}")
      null
    }

  private fun resolve(baseUrl: String, address: String): String? =
    runCatching { URI(baseUrl).resolve(address).toString() }.getOrNull()
}

