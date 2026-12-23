package jp.neco222.dynamiclyrics.ui.pages.media

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import jp.neco222.dynamiclyrics.R
import jp.neco222.dynamiclyrics.ui.model.MainUiHost
import jp.neco222.dynamiclyrics.ui.model.MediaPageState
import jp.neco222.dynamiclyrics.ui.model.NowPlayingUi
import jp.neco222.dynamiclyrics.ui.theme.bindAppearance
import jp.neco222.dynamiclyrics.ui.theme.colorAccent
import jp.neco222.dynamiclyrics.ui.theme.colorAccentText
import jp.neco222.dynamiclyrics.ui.theme.colorStroke
import jp.neco222.dynamiclyrics.ui.theme.colorSurface
import jp.neco222.dynamiclyrics.ui.theme.colorTextMuted
import jp.neco222.dynamiclyrics.ui.theme.colorTextStrong
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** A read-only timeline. A seek from the real player immediately selects the matching line. */
@SuppressLint("ViewConstructor") // Created only from the media page, which supplies a MainUiHost.
internal class NowPlayingSection(private val host: MainUiHost) : LinearLayout(host) {
    private var subscription: Job? = null
    private var source: String? = null
    private var track: String? = null
    private var artist = ""
    private var album = ""
    private var durationMs = 0L
    private var rendered: NowPlayingUi? = null
    private val progress = ProgressBar(host, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 10_000
        isIndeterminate = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        host.bindAppearance(this) {
            it.progressTintList = ColorStateList.valueOf(host.colorAccentText)
            it.progressBackgroundTintList = ColorStateList.valueOf(host.colorStroke)
        }
    }
    private val elapsed = caption()
    private val total = caption()
    private val status = caption().apply {
        gravity = Gravity.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        host.bindAppearance(this) { it.setTextColor(host.colorAccentText) }
    }
    private val above = lyric()
    private val line = lyric(primary = true)
    private val below = lyric()
    private val credit = caption().apply {
        gravity = Gravity.CENTER
        setPadding(0, host.dp(6), 0, 0)
        maxLines = 3
    }

    init {
        orientation = VERTICAL
        layoutParams = LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        setTag(R.id.interaction_anchor, "media.timeline")
        setPadding(0, host.dp(10), 0, 0)
        addView(progress, LayoutParams(MATCH_PARENT, host.dp(12)))
        addView(LinearLayout(host).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(elapsed, LayoutParams(0, WRAP_CONTENT, 1f))
            addView(status, LayoutParams(0, WRAP_CONTENT, 2f))
            addView(total.apply { gravity = Gravity.END }, LayoutParams(0, WRAP_CONTENT, 1f))
        })
        addView(LinearLayout(host).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            setPadding(host.dp(14), host.dp(11), host.dp(14), host.dp(11))
            background = GradientDrawable().apply { cornerRadius = host.dp(18).toFloat() }
            host.bindAppearance(this) { box ->
                (box.background as GradientDrawable).setColor(
                    androidx.core.graphics.ColorUtils.blendARGB(host.colorSurface, host.colorAccent, 0.055f)
                )
            }
            addView(above)
            addView(line)
            addView(below)
            addView(credit)
        }, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = host.dp(12) })
        render(NowPlayingUi(loading = true))
    }

    fun bind(state: MediaPageState) {
        source = state.selectedController?.packageName
        track = state.selectedTitle?.trim()
        artist = state.selectedArtist.orEmpty()
        album = state.selectedAlbum
        durationMs = state.selectedDurationMs
        accept(host.nowPlaying?.value)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val playback = host.nowPlaying ?: return
        subscription = host.activity.lifecycleScope.launch {
            host.activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                playback.collect { accept(it) }
            }
        }
    }

    override fun onDetachedFromWindow() {
        subscription?.cancel()
        subscription = null
        super.onDetachedFromWindow()
    }

    private fun accept(state: NowPlayingUi?) {
        render(state?.takeIf {
            it.source == source && it.title == track && it.artist == artist &&
                it.album == album && it.durationMs == durationMs
        }
            ?: NowPlayingUi(loading = !track.isNullOrBlank()))
    }

    private fun render(state: NowPlayingUi) {
        val old = rendered
        if (old == state) return
        rendered = state
        val hasDuration = state.durationMs > 0
        progress.progress = if (hasDuration) ((state.positionMs.toDouble() / state.durationMs) * progress.max)
            .toInt().coerceIn(0, progress.max) else 0
        if (old == null || old.positionMs / 1000 != state.positionMs / 1000) elapsed.text = playbackTime(state.positionMs)
        if (old?.durationMs != state.durationMs) total.text = if (hasDuration) playbackTime(state.durationMs) else "—"
        if (old?.playing != state.playing || old?.source != state.source) {
            status.text = when {
                state.source.isEmpty() -> ""
                state.playing -> host.getString(R.string.ui_playing)
                else -> host.getString(R.string.ui_paused)
            }
        }
        if (old != null && old.previous == state.previous && old.current == state.current &&
            old.next == state.next && old.credit == state.credit && old.loading == state.loading) return
        val hasLines = state.previous != null || state.next != null || state.current != null
        above.isVisible = hasLines
        above.text = state.previous
        below.isVisible = hasLines
        below.text = state.next
        credit.isVisible = !state.credit.isNullOrBlank()
        credit.text = state.credit
        line.text = when {
            hasLines -> state.current.orEmpty()
            state.loading -> host.getString(R.string.ui_loading)
            else -> host.getString(R.string.ui_lyrics_not_found)
        }
    }

    private fun caption() = TextView(host).apply {
        textSize = 12f
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        host.bindAppearance(this) { it.setTextColor(host.colorTextMuted) }
    }

    private fun lyric(primary: Boolean = false) = TextView(host).apply {
        textSize = if (primary) 19f else 14f
        typeface = if (primary) Typeface.create("sans-serif-medium", Typeface.NORMAL) else Typeface.DEFAULT
        gravity = Gravity.CENTER
        minLines = 1
        maxLines = if (primary) 5 else 2
        ellipsize = TextUtils.TruncateAt.END
        setPadding(0, host.dp(if (primary) 6 else 2), 0, host.dp(if (primary) 6 else 2))
        host.bindAppearance(this) { it.setTextColor(if (primary) host.colorTextStrong else host.colorTextMuted) }
    }
}

internal fun playbackTime(milliseconds: Long): String {
    val seconds = milliseconds.coerceAtLeast(0) / 1000
    val minutes = seconds / 60
    fun two(n: Long) = n.toString().padStart(2, '0')
    val prefix = if (minutes < 60) minutes.toString() else "${minutes / 60}:${two(minutes % 60)}"
    return "$prefix:${two(seconds % 60)}"
}
