package jp.neco222.dynamiclyrics.core.model

enum class ThemeAccent(val preferenceValue: String) {
    PINK("pink"),
    ORANGE("orange"),
    GREEN("green"),
    BLUE("blue"),
    PURPLE("purple");

    companion object {
        val DEFAULT = BLUE

        fun fromPreferenceValue(value: String?): ThemeAccent {
            return entries.firstOrNull { it.preferenceValue == value } ?: DEFAULT
        }
    }
}
