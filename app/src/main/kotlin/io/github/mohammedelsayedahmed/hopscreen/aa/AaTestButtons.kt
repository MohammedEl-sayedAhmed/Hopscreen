package io.github.mohammedelsayedahmed.hopscreen.aa

import androidx.annotation.StringRes
import io.github.mohammedelsayedahmed.hopscreen.R

/**
 * The test buttons over Android Auto (#239): do key codes open Android Auto's own pages, and do they
 * answer and end a call? A bar of our own around Android Auto works only if they do. The switch is in
 * the developer tools and off by default.
 *
 * [log] goes into the log, so it never changes.
 */
internal enum class AaTestButton(val log: String, val keycode: Int, @param:StringRes val label: Int) {
    HOME("home", AaKeys.KEYCODE_HOME, R.string.aa_test_home),
    MAPS("maps", AaKeys.KEYCODE_NAVIGATION, R.string.aa_test_maps),
    MUSIC("music", AaKeys.KEYCODE_MEDIA, R.string.aa_test_music),
    PHONE("phone", AaKeys.KEYCODE_TEL, R.string.aa_test_phone),
    ANSWER("answer", AaKeys.KEYCODE_CALL, R.string.aa_test_answer),
    HANG_UP("hang up", AaKeys.KEYCODE_ENDCALL, R.string.aa_test_hang_up);

    /**
     * Sends one press and one release of the key and returns the log line. [send] sends one key event and
     * returns true when it went out. It is null when no session that takes these keys runs.
     */
    fun press(send: ((keycode: Int, down: Boolean) -> Boolean)?): String {
        val result = when {
            send == null -> "not sent, no Android Auto session that takes it"
            send(keycode, true) && send(keycode, false) -> "down+up sent"
            else -> "send failed"
        }
        return "test button $log: key $keycode $result"
    }
}

/**
 * Finds the width of Android Auto's own bar in one picture. The bar is black and stands at the left
 * edge; a map is not black, also not a dark one.
 */
internal object AaBlackBar {

    /** Video is lossy, so black comes out as up to about 8 of 255. The dark grey of Android Auto starts at about 30. */
    private const val BLACK = 8

    /** Android Auto's bar is about 80 dp wide. Less than half of that is only an edge. */
    private const val MIN_DP = 40

    /** The number of black pixels from the left edge of [row], a row of ARGB pixels. */
    fun run(row: IntArray): Int {
        val end = row.indexOfFirst { (it shr 16 and 0xFF) > BLACK || (it shr 8 and 0xFF) > BLACK || (it and 0xFF) > BLACK }
        return if (end < 0) row.size else end
    }

    /**
     * The log line for [rows], which hold the left part of the picture. The width of the bar is the most
     * common run. The longest one is larger than the bar: it is at the round corners of the map. A row
     * that is black to its end says nothing, and an icon on the bar makes a run shorter.
     */
    fun line(rows: List<IntArray>, pictureWidth: Int, density: Int): String {
        val picture = "picture $pictureWidth px wide, density $density"
        val runs = rows.map(::run).filterIndexed { i, run -> run < rows[i].size }
        val longest = runs.maxOrNull() ?: 0
        val (width, count) = runs.filter { it >= MIN_DP * density / 160 }.groupingBy { it }.eachCount().toList()
            .maxWithOrNull(compareBy({ it.second }, { it.first }))
            ?: return "Android Auto's own bar: no black bar at the left edge (longest black run $longest px), $picture"
        return "Android Auto's own bar: $width px ($count of ${rows.size} rows, longest $longest px), $picture"
    }
}
