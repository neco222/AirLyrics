package jp.neco222.dynamiclyrics.core.model

enum class ButtonStyle(val preferenceValue: String) {
    SOLID("solid"),
    TRANSPARENT("transparent");

    companion object {
        val DEFAULT = TRANSPARENT

        fun fromPreferenceValue(value: String?): ButtonStyle =
            entries.firstOrNull { it.preferenceValue == value } ?: DEFAULT
    }
}
