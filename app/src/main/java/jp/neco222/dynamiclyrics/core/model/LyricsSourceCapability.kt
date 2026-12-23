package jp.neco222.dynamiclyrics.core.model

internal object LyricsSourceCapability {
    private val spicyKey = Regex("sl_pk_[A-Za-z0-9_-]+")
    fun spicyConfigured(key: String): Boolean = spicyKey.matches(key)
}
