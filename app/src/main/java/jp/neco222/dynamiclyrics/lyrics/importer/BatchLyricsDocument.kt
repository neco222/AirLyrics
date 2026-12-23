package jp.neco222.dynamiclyrics.lyrics.importer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.net.URLDecoder
import jp.neco222.dynamiclyrics.lyrics.WordByWordLine
import jp.neco222.dynamiclyrics.lyrics.parser.TtmlParseResult
import jp.neco222.dynamiclyrics.lyrics.parser.WordByWordLrcParser
import jp.neco222.dynamiclyrics.lyrics.parser.TtmlParser
import jp.neco222.dynamiclyrics.lyrics.parser.TtmlTimingMode
import jp.neco222.dynamiclyrics.lyrics.parser.toParsedWordByWordLyrics
import jp.neco222.dynamiclyrics.lyrics.storage.LyricsFileStore

internal data class BatchLyricsDocument(
    val name: String,
    val lineLrc: String,
    val words: List<WordByWordLine> = emptyList(),
    val metadata: List<String> = emptyList(),
    val title: String = "",
    val artist: String = "",
    val targetKey: String = "",
    val isUntimed: Boolean = false
) {
    val matchInfo get() = BatchLyricsMatcher.Document(name, title, artist, targetKey)
}

internal object BatchLyricsDocumentReader {
    enum class Failure { READ, TOO_LARGE, INVALID }
    data class Result(val name: String, val document: BatchLyricsDocument? = null, val failure: Failure? = null, val fingerprint: String = "")

    fun read(context: Context, uri: Uri, maxBytes: Int = LyricsFileStore.MAX_IMPORTED_LYRICS_BYTES): Result {
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment.orEmpty()
        return runCatching {
            when (val read = LyricsFileStore.readTextFromUriWithResult(context, uri, maxBytes)) {
                LyricsFileStore.ReadTextResult.TooLarge -> Result(name, failure = Failure.TOO_LARGE)
                LyricsFileStore.ReadTextResult.Failed -> Result(name, failure = Failure.READ)
                is LyricsFileStore.ReadTextResult.Success -> parse(name, read.text, LyricsFormatDetector.detect(context, uri, read.text)).copy(
                    fingerprint = java.security.MessageDigest.getInstance("SHA-256").digest(read.text.toByteArray()).joinToString("") { "%02x".format(it) }
                )
            }
        }.getOrElse { Result(name, failure = Failure.READ) }
    }

    fun parse(name: String, text: String, format: LyricsDocumentFormat): Result {
        val content = if (format == LyricsDocumentFormat.LRC) text.lineSequence().filterNot {
            val line = it.trimStart()
            line.startsWith("[dynamiclyrics-key:", ignoreCase = true) ||
                line.startsWith("[airlyrics-key:", ignoreCase = true)
        }.joinToString("\n") else text
        val parsed = when (format) {
            LyricsDocumentFormat.TTML -> {
                val ttml = (TtmlParser.parse(text) as? TtmlParseResult.Success)?.document
                    ?: return Result(name, failure = Failure.INVALID)
                val lyrics = ttml.toParsedWordByWordLyrics()
                if (ttml.timingMode == TtmlTimingMode.WORD && lyrics.wordByWordLines.isEmpty()) {
                    return Result(name, failure = Failure.INVALID)
                }
                BatchLyricsDocument(name, lyrics.lineLrc, lyrics.wordByWordLines)
            }
            LyricsDocumentFormat.LRC -> {
                val hasWordTags = WordByWordLrcParser.hasWordTiming(content)
                if (hasWordTags) {
                    val words = (LyricsImportParsers.parseWordByWord(format, content) as? LyricsTextParseResult.Success)?.value
                        ?: return Result(name, failure = Failure.INVALID)
                    BatchLyricsDocument(name, words.lineLrc, words.wordByWordLines, words.metadataLines)
                } else {
                    val plain = (LyricsImportParsers.parseLyricsText(format, content) as? LyricsTextParseResult.Success)?.value
                        ?: return Result(name, failure = Failure.INVALID)
                    BatchLyricsDocument(name, plain)
                }
            }
            LyricsDocumentFormat.TXT -> {
                val plain = (LyricsImportParsers.parseLyricsText(format, text) as? LyricsTextParseResult.Success)?.value
                    ?: return Result(name, failure = Failure.INVALID)
                BatchLyricsDocument(name, plain, isUntimed = true)
            }
            LyricsDocumentFormat.UNKNOWN -> return Result(name, failure = Failure.INVALID)
        }
        if (parsed.lineLrc.isBlank()) return Result(name, failure = Failure.INVALID)
        fun tag(key: String): String = if (format == LyricsDocumentFormat.LRC) {
            Regex("(?im)^\\s*\\[$key:([^]\\r\\n]*)]\\s*$").find(text)?.groupValues?.get(1)?.trim().orEmpty()
        } else ""
        // Existing AirLyrics exports may be the only copy of a user's saved lyrics.
        val key = tag("dynamiclyrics-key").ifEmpty { tag("airlyrics-key") }
        val decoded = runCatching { URLDecoder.decode(key, "UTF-8") }.getOrDefault(key)
        return Result(name, document = parsed.copy(title = tag("ti"), artist = tag("ar"), targetKey = decoded))
    }
}
