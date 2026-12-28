package io.github.mohammedelsayedahmed.hopscreen.video

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.text.Layout
import android.text.TextPaint
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog
import io.github.mohammedelsayedahmed.hopscreen.ui.theme.DarkHop
import java.time.LocalDateTime
import kotlin.math.roundToInt

/**
 * The car status page: the clock and the date in one half, the title and what to do in the other.
 * It is drawn from views because a car display has no activity to host a Compose tree.
 *
 * [show] changes the state in place, so the clock stays still. Both halves start on the same row. Each
 * text stands on a baseline of [CarStatusLayout], so another font does not move a row. Arabic mirrors the page.
 * Sizes are in dp and ignore the phone's font size. A text that is too wide for its place, as some
 * phone makers' fonts are, gets smaller first and then a second line, so no text is cut.
 */
// Only built in code, never inflated from XML, so it needs no XML constructor.
@SuppressLint("ViewConstructor")
class CarStatusView(
    context: Context,
    screen: CarScreen,
    private val onOpenAa: () -> Unit,
) : ViewGroup(context) {

    private var layout: CarStatusLayout? = null
    private val density = resources.displayMetrics.density
    private val rtl = resources.configuration.layoutDirection == LAYOUT_DIRECTION_RTL
    private val phoneLocale = resources.configuration.locales[0]
    private val regular = Typeface.create("sans-serif", Typeface.NORMAL)

    // Android's Arabic font has no medium weight. The Latin words next to it would look bolder.
    private val medium = if (phoneLocale.language == "ar") regular else Typeface.create("sans-serif-medium", Typeface.NORMAL)

    private val mark = ImageView(context).apply {
        setImageResource(R.drawable.ic_hop_mark)
        imageTintList = ColorStateList.valueOf(DarkHop.text.toArgb())
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val name = label(regular, SECOND_TEXT).apply { setText(R.string.app_name) }
    private val clock = CarClockView(context, DarkHop.text.toArgb())
    private val date = label(regular, SECOND_TEXT)
    private val title = label(medium, DarkHop.text.toArgb())
    private val lead = label(regular, SECOND_TEXT).apply { setText(R.string.car_lead) }
    private val startLine = CarStartLine(context, DarkHop.text.toArgb(), rtl)
    private val button = label(medium, DarkHop.text.toArgb()).apply {
        setText(R.string.car_open_aa)
        gravity = Gravity.CENTER
        // The Arabic font needs more room below the line, and with it the text would stand too high in the outline.
        isFallbackLineSpacing = false
        setSingleLine()
        // A tap on the car screen, not on the phone.
        setOnClickListener { ActivityLog.tap("car.open_android_auto"); onOpenAa() }
    }
    private val drawing = CarMenuDrawing(context, DarkHop.text.toArgb(), rtl)

    private val tick = object : Runnable {
        override fun run() {
            // Before the text: when the minute changes in between, the next run comes at once and not a minute later.
            val wait = CarClock.msToNextMinute(System.currentTimeMillis())
            showTime()
            // Not the system's TIME_TICK: Android can hold it back for minutes while the phone's screen is off.
            postDelayed(this, wait)
        }
    }

    // A new time, a new time zone, or a change between 12 and 24 hours.
    private val timeChanged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = restartClock()
    }

    init {
        setBackgroundColor(DarkHop.background.toArgb())
        clipChildren = false
        for (child in listOf(mark, name, clock, date, title, lead, startLine, button, drawing)) addView(child)
        showTime()
        show(screen)
    }

    /** Shows the state [screen]. Only the second half changes. */
    fun show(screen: CarScreen) {
        title.setText(
            when (screen) {
                CarScreen.WAITING -> R.string.car_waiting_title
                CarScreen.STARTING -> R.string.car_starting
                CarScreen.NOT_RESPONDING -> R.string.car_not_responding_title
                CarScreen.CLOSED -> R.string.car_closed_title
            },
        )
        val menu = when (screen) {
            CarScreen.WAITING -> listOf(R.string.menu_start_server)
            CarScreen.NOT_RESPONDING -> listOf(R.string.menu_stop_server, R.string.menu_start_server)
            CarScreen.STARTING, CarScreen.CLOSED -> emptyList()
        }
        drawing.items = menu.map { context.getString(it) }
        drawing.visibility = if (menu.isEmpty()) GONE else VISIBLE
        lead.visibility = drawing.visibility
        startLine.visibility = if (screen == CarScreen.STARTING) VISIBLE else GONE
        button.visibility = if (screen == CarScreen.CLOSED) VISIBLE else GONE
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val filter = IntentFilter(Intent.ACTION_TIME_CHANGED).apply { addAction(Intent.ACTION_TIMEZONE_CHANGED) }
        ContextCompat.registerReceiver(context, timeChanged, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        restartClock()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        context.unregisterReceiver(timeChanged)
        super.onDetachedFromWindow()
    }

    private fun restartClock() {
        removeCallbacks(tick)
        tick.run()
    }

    private fun showTime() {
        val locale = CarClock.dateLocale(phoneLocale)
        val pattern = DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM")
        val now = CarClock.of(LocalDateTime.now(), DateFormat.is24HourFormat(context), locale, pattern)
        clock.text = now.time
        if (date.text.toString() != now.date) date.text = now.date
    }

    private fun label(face: Typeface, color: Int) = TextView(context).apply {
        typeface = face
        setTextColor(color)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val page = CarStatusLayout.of(w / density, h / density)
        val unit = page.scale * density
        if (page != layout) {
            layout = page
            button.background = outline(unit)
            val pad = (BUTTON_PAD * unit).roundToInt()
            button.setPadding(pad, 0, pad, 0)
        }
        val clockRoom = page.clockRoom * density
        val titleRoom = page.titleRoom * density

        val markSize = exactly(MARK * unit)
        mark.measure(markSize, markSize)
        fit(name, CarStatusLayout.NAME * unit, CarStatusLayout.TEXT_LINE * unit, clockRoom)
        clock.fit(page.clockSize * density, clockRoom)
        clock.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
        fit(date, CarStatusLayout.TEXT * unit, CarStatusLayout.TEXT_LINE * unit, clockRoom)
        fit(title, CarStatusLayout.TITLE * unit, CarStatusLayout.TITLE_LINE * unit, titleRoom)
        if (lead.visibility != GONE) fit(lead, CarStatusLayout.TEXT * unit, CarStatusLayout.TEXT_LINE * unit, titleRoom)
        startLine.measure(exactly(START_LINE_WIDTH * unit), exactly(START_LINE_HEIGHT * unit))
        if (button.visibility != GONE) {
            // One line only, so the text of the button shrinks as far as it must.
            val textRoom = titleRoom - 2 * BUTTON_PAD * unit
            fit(button, BUTTON_TEXT * unit, CarStatusLayout.TEXT_LINE * unit, textRoom, smallest = 0f, height = exactly(touchHeight()))
        }
        drawing.unit = unit
        drawing.measure(exactly(CarStatusLayout.DRAWING_WIDTH * unit), exactly(page.drawingHeight * density))
        setMeasuredDimension(w, h)
    }

    /** Gives [view] the text size [size], or a smaller one down to [smallest] of it, so that the text fits in [room]. In px. */
    private fun fit(
        view: TextView, size: Float, line: Float, room: Float,
        smallest: Float = SMALLEST_TEXT, height: Int = MeasureSpec.UNSPECIFIED,
    ) {
        val full = TextPaint(view.paint).apply { textSize = size }
        val width = Layout.getDesiredWidth(view.text, full)
        // One pixel to spare: a text that fits exactly can still wrap.
        val share = if (width + 1 > room) ((room - 1) / width).coerceIn(smallest, 1f) else 1f
        // Only a real change, or each measure would ask for the next one.
        if (view.textSize != size * share) {
            view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * share)
            view.lineHeight = (line * share).roundToInt()
        }
        view.measure(MeasureSpec.makeMeasureSpec((room + view.paddingLeft + view.paddingRight).toInt().coerceAtLeast(0), MeasureSpec.AT_MOST), height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val page = layout ?: return
        val unit = page.scale * density
        val side = page.side * density

        // The mark is always left of the name, as in the logo.
        val besideMark = (MARK_WIDTH + MARK_GAP) * unit
        val markSpare = (MARK - MARK_WIDTH) / 2 * unit
        onBaseline(name, if (rtl) side else side + besideMark, page.nameBaseline)
        place(mark, (if (rtl) side + name.measuredWidth + MARK_GAP * unit else side) - markSpare, MARK_TOP * unit)

        onBaseline(clock, side - clock.spare, page.clockBaseline)
        onBaseline(date, side, page.dateBaseline)

        val start = page.titleStart * density
        onBaseline(title, start, page.titleBaseline)
        // A title or a lead with a second line moves the parts under it down.
        val titleMore = moreLines(title)
        onBaseline(lead, start, page.leadBaseline, titleMore)
        place(startLine, start, page.actionTop * density + titleMore)
        place(button, start, page.actionTop * density + titleMore - (touchHeight() - BUTTON_HEIGHT * unit) / 2)
        place(drawing, start, page.drawingTop * density + titleMore + moreLines(lead))
    }

    private fun moreLines(view: TextView) = if (view.visibility == GONE) 0 else (view.lineCount - 1).coerceAtLeast(0) * view.lineHeight

    private fun onBaseline(child: View, start: Float, baselineDp: Float, moreDown: Int = 0) =
        place(child, start, baselineDp * density + moreDown - child.baseline)

    /** Puts [child] at [start] px from the start edge: the right edge in Arabic. */
    private fun place(child: View, start: Float, top: Float) {
        if (child.visibility == GONE) return
        val x = (if (rtl) width - start - child.measuredWidth else start).roundToInt()
        val y = top.roundToInt()
        child.layout(x, y, x + child.measuredWidth, y + child.measuredHeight)
    }

    // The driver's finger needs the same room on a small screen, so this does not shrink.
    private fun touchHeight() = TOUCH_HEIGHT * density

    /** The outline is less high than the touch area, so it stands in the middle of it. */
    private fun outline(unit: Float): InsetDrawable {
        val shape = GradientDrawable().apply {
            cornerRadius = BUTTON_CORNER * unit
            setStroke((STROKE * unit).roundToInt().coerceAtLeast(1), DarkHop.text.toArgb())
            color = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_pressed), intArrayOf()), intArrayOf(PANEL, Color.TRANSPARENT))
        }
        val inset = ((touchHeight() - BUTTON_HEIGHT * unit) / 2).roundToInt()
        return InsetDrawable(shape, 0, inset, 0, inset)
    }

    private fun exactly(px: Float) = MeasureSpec.makeMeasureSpec(px.roundToInt(), MeasureSpec.EXACTLY)

    internal companion object {
        // The page's own quiet colours, next to the background and the main text of the dark theme.
        const val SECOND_TEXT = 0xFFA3A5AB.toInt()
        const val PANEL = 0xFF1E2024.toInt()
        const val TRACK = 0xFF2B2D32.toInt()
        const val MENU_BAR = 0xFF3A3D43.toInt()
        const val PHONE_OUTLINE = 0xFF4A4D54.toInt()

        const val STROKE = 1.5f

        /** A text gets at most this much smaller. When it still does not fit, it takes a second line. */
        private const val SMALLEST_TEXT = 0.8f

        // The mark's drawable has an empty edge: the mark itself is MARK_WIDTH wide.
        private const val MARK = 26.3f
        private const val MARK_WIDTH = 24f
        private const val MARK_GAP = 10.5f
        private const val MARK_TOP = 41f

        private const val START_LINE_WIDTH = 240f
        private const val START_LINE_HEIGHT = 3f

        private const val BUTTON_HEIGHT = 60f
        private const val BUTTON_PAD = 30f
        private const val BUTTON_TEXT = 24f
        private const val BUTTON_CORNER = 12f
        private const val TOUCH_HEIGHT = 72f
    }
}
