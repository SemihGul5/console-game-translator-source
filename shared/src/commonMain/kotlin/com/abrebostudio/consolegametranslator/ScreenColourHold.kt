package com.abrebostudio.consolegametranslator

import kotlin.math.abs
import kotlin.math.min

/**
 * When the covers of the map's page take the colours behind them anew. The map moves under its buttons and cards while
 * the player drags it: colours that followed it would flicker all the time. They stay as they are until what lies
 * behind has clearly changed and then stood still for [SETTLE_MILLIS]; then the covers with another ground change
 * together, once. The others stay: the list on the dark panel at the left looks the same wherever the map is.
 */
class ScreenColourHold {
    private var before: Map<Int, TextColours> = emptyMap()
    private var stillSince = 0L

    /**
     * Takes one read's colours, [latest] by cover id, into [shown]. A new cover gets its colour at once. Returns whether
     * the colours of covers already shown changed: they have to be sent again. [cramped]: covers whose text is small
     * because the map's lines behind them, or a card just fading in, cut their room short; they keep their colour but get
     * the wider room as soon as two reads in a row saw it (22 Dec log: a job's name stayed at two thirds for 1.6 s).
     */
    fun update(shown: MutableMap<Int, TextColours>, latest: Map<Int, TextColours>, now: Long, cramped: Set<Int> = emptySet()): Boolean {
        for ((id, colours) in latest) if (id !in shown) shown[id] = colours
        // Dragged on since the last read: the wait starts again. A cover missed by a read says nothing.
        if (latest.any { (id, colours) -> before[id]?.let { !sameGround(it, colours) } == true }) stillSince = now
        if (before.isEmpty()) stillSince = now
        val last = before
        before = before.filterKeys { it in shown } + latest
        val changed = latest.filter { (id, colours) -> !sameGround(shown.getValue(id), colours) }
        val wider = latest.filter { (id, colours) -> id in cramped && id !in changed &&
            listOf(colours, last[id]).all { seen ->
                seen?.free.let { it != null && it.right > (shown.getValue(id).free?.right ?: 1f) + WIDER } } }
        for ((id, colours) in wider) shown.getValue(id).run {
            free = free?.copy(right = min(colours.free!!.right, last.getValue(id).free!!.right)) }
        if (changed.isEmpty() || now - stillSince < SETTLE_MILLIS) return wider.isNotEmpty()
        shown.putAll(changed)
        return true
    }

    fun clear() {
        before = emptyMap()
        stillSince = 0L
    }

    private fun sameGround(a: TextColours, b: TextColours) = (0..16 step 8).all { shift ->
        abs(((a.background shr shift) and 0xff) - ((b.background shr shift) and 0xff)) <= GROUND_SLACK
    }

    companion object {
        const val SETTLE_MILLIS = 1_500L
        /** Per channel (0-255): the video's noise and the map's own shimmer. */
        private const val GROUND_SLACK = 18
        /** Of the screen's width. */
        private const val WIDER = 0.01f
    }
}
