package jp.neco222.dynamiclyrics.lyrics

/** Matching tags are file metadata. Read older backups, but only write the current tag. */
internal object BatchLyricsIdentity {
    const val KEY = "dynamiclyrics-key"
    const val LEGACY_KEY = "airlyrics-key"

    fun withoutKeys(text: String): String = text.lineSequence().filterNot {
        val line = it.trimStart()
        line.startsWith("[$KEY:", ignoreCase = true) || line.startsWith("[$LEGACY_KEY:", ignoreCase = true)
    }.joinToString("\n")
}
