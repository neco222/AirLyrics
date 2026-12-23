package jp.neco222.dynamiclyrics.lyrics.importer

import jp.neco222.dynamiclyrics.lyrics.parser.LrcParser
import jp.neco222.dynamiclyrics.lyrics.parser.ParsedWordByWordLyrics
import jp.neco222.dynamiclyrics.lyrics.parser.TtmlParseResult
import jp.neco222.dynamiclyrics.lyrics.parser.TtmlParser
import jp.neco222.dynamiclyrics.lyrics.parser.WordByWordLrcParser
import jp.neco222.dynamiclyrics.lyrics.parser.toParsedWordByWordLyrics
import jp.neco222.dynamiclyrics.lyrics.parser.toLineLrc

internal sealed interface LyricsTextParseResult<out T> {
    data class Success<T>(val value: T) : LyricsTextParseResult<T>

    data class InvalidFormat(
        val invalidLineNumbers: List<Int> = emptyList()
    ) : LyricsTextParseResult<Nothing>
}

internal object LyricsImportParsers {
    fun parseLyricsText(
        format: LyricsDocumentFormat,
        text: String
    ): LyricsTextParseResult<String> {
        return when (format) {
            LyricsDocumentFormat.LRC -> parseLineLrc(text)
            LyricsDocumentFormat.TXT -> if (text.isNotBlank() && '\u0000' !in text)
                LyricsTextParseResult.Success(text.removePrefix("\uFEFF")) else LyricsTextParseResult.InvalidFormat()
            LyricsDocumentFormat.TTML -> when (val result = TtmlParser.parse(text)) {
                is TtmlParseResult.Success -> result.document.toLineLrc()
                    .takeIf { it.isNotBlank() }
                    ?.let { LyricsTextParseResult.Success(it) }
                    ?: LyricsTextParseResult.InvalidFormat()

                is TtmlParseResult.Failure -> {
                    LyricsTextParseResult.InvalidFormat(result.invalidLineNumbers)
                }
            }
            LyricsDocumentFormat.UNKNOWN -> LyricsTextParseResult.InvalidFormat()
        }
    }

    fun parseWordByWord(
        format: LyricsDocumentFormat,
        text: String
    ): LyricsTextParseResult<ParsedWordByWordLyrics> {
        return when (format) {
            LyricsDocumentFormat.LRC -> parseWordByWordLrc(text)
            LyricsDocumentFormat.TXT -> LyricsTextParseResult.InvalidFormat()
            LyricsDocumentFormat.TTML -> when (val result = TtmlParser.parse(text)) {
                is TtmlParseResult.Success -> result.document.toParsedWordByWordLyrics()
                    .takeIf { it.wordByWordLines.isNotEmpty() }
                    ?.let { LyricsTextParseResult.Success(it) }
                    ?: LyricsTextParseResult.InvalidFormat()

                is TtmlParseResult.Failure -> {
                    LyricsTextParseResult.InvalidFormat(result.invalidLineNumbers)
                }
            }
            LyricsDocumentFormat.UNKNOWN -> LyricsTextParseResult.InvalidFormat()
        }
    }

    private fun parseLineLrc(text: String): LyricsTextParseResult<String> {
        val validation = LrcParser.validateForStorage(text)
        if (!validation.isValid) {
            return LyricsTextParseResult.InvalidFormat(validation.invalidLineNumbers)
        }

        val normalized = LrcParser.normalizeForStorage(text)
        return if (normalized.isBlank()) {
            LyricsTextParseResult.InvalidFormat()
        } else {
            LyricsTextParseResult.Success(normalized)
        }
    }

    private fun parseWordByWordLrc(
        text: String
    ): LyricsTextParseResult<ParsedWordByWordLyrics> {
        val validation = WordByWordLrcParser.validateForStorage(text)
        if (!validation.isValid) {
            return LyricsTextParseResult.InvalidFormat(validation.invalidLineNumbers)
        }

        val parsed = WordByWordLrcParser.parseImport(text)
        return if (parsed.wordByWordLines.isEmpty()) {
            LyricsTextParseResult.InvalidFormat()
        } else {
            LyricsTextParseResult.Success(parsed)
        }
    }
}
