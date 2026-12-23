package jp.neco222.dynamiclyrics.lyrics.importer

import org.junit.Assert.*
import org.junit.Test

class BatchLyricsDocumentReaderTest {
    @Test fun readsLegacyLrcKeysAndPrefersTheCurrentKeyWithoutDisplayingEitherTag() {
        val old = "[airlyrics-key:old%20track]\n[00:01.00]hello"
        val legacy = BatchLyricsDocumentReader.parse("old.lrc", old, LyricsDocumentFormat.LRC).document!!
        assertEquals("old track", legacy.targetKey)
        assertFalse(legacy.lineLrc.contains("lyrics-key"))
        val both = "[dynamiclyrics-key:new%20track]\n$old"
        val current = BatchLyricsDocumentReader.parse("new.lrc", both, LyricsDocumentFormat.LRC).document!!
        assertEquals("new track", current.targetKey)
        assertFalse(current.lineLrc.contains("lyrics-key"))
        assertTrue(current.lineLrc.contains("hello"))
    }

    @Test fun ordinaryLrcPreservesMetadataForMatching() {
        val result = BatchLyricsDocumentReader.parse("file.lrc", "[ti:Song]\n[ar:Artist]\n[00:01.00]hello", LyricsDocumentFormat.LRC)
        assertNull(result.failure)
        assertEquals("Song", result.document?.title)
        assertEquals("Artist", result.document?.artist)
        assertTrue(result.document!!.words.isEmpty())
    }

    @Test fun enhancedLrcAutomaticallyProducesWordsAndPlainFallback() {
        val result = BatchLyricsDocumentReader.parse("file.lrc", "[00:01.00]<00:01.00>hello <00:02.00>world", LyricsDocumentFormat.LRC)
        assertNull(result.failure)
        assertEquals(2, result.document!!.words.single().segments.size)
        assertTrue(result.document.lineLrc.contains("hello world"))
        assertFalse(result.document.lineLrc.contains("<00:"))
    }

    @Test fun malformedWordTimingIsNotImportedAsOrdinaryText() {
        val result = BatchLyricsDocumentReader.parse("file.lrc", "[00:01.00]<00:bad>hello", LyricsDocumentFormat.LRC)
        assertEquals(BatchLyricsDocumentReader.Failure.INVALID, result.failure)
    }

    @Test fun emptyAndUntimedFilesAreRejected() {
        for (text in listOf("", "hello", "[ti:Song]")) {
            assertEquals(BatchLyricsDocumentReader.Failure.INVALID,
                BatchLyricsDocumentReader.parse("file.lrc", text, LyricsDocumentFormat.LRC).failure)
        }
    }

    @Test fun ttmlDetectsLineAndWordTiming() {
        val plain = """<tt xmlns="http://www.w3.org/ns/ttml"><body><div><p begin="1s" end="3s">hello</p></div></body></tt>"""
        val words = plain.replace("hello", "<span begin=\"1s\" end=\"2s\">hello</span><span begin=\"2s\" end=\"3s\">world</span>")
        assertTrue(BatchLyricsDocumentReader.parse("file.ttml", plain, LyricsDocumentFormat.TTML).document!!.words.isEmpty())
        assertEquals(2, BatchLyricsDocumentReader.parse("file.ttml", words, LyricsDocumentFormat.TTML).document!!.words.single().segments.size)
    }
    @Test fun verbatimLrcUsesSameWordParserAsSingleImport() {
        val text = "[ti:Song]\n[00:01.00]你[00:01.50]好[00:02.00]"
        val single = LyricsImportParsers.parseWordByWord(LyricsDocumentFormat.LRC, text)
            as LyricsTextParseResult.Success
        val batch = BatchLyricsDocumentReader.parse("Song.lrc", text, LyricsDocumentFormat.LRC).document!!
        assertEquals(single.value.wordByWordLines, batch.words)
        assertEquals(single.value.lineLrc, batch.lineLrc)
        assertEquals(2000L, batch.words.single().endMs)
    }

    @Test fun ordinaryMultipleTagsRemainPlainAndBrokenVerbatimIsRejected() {
        for (text in listOf("[00:01.00][00:03.00]chorus", "[00:01.00]first[00:03.00]second")) {
            assertTrue(BatchLyricsDocumentReader.parse("Song.lrc", text, LyricsDocumentFormat.LRC).document!!.words.isEmpty())
        }
        assertEquals(BatchLyricsDocumentReader.Failure.INVALID,
            BatchLyricsDocumentReader.parse("Song.lrc", "[00:02.00]bad[00:01.00]", LyricsDocumentFormat.LRC).failure)
    }

}
