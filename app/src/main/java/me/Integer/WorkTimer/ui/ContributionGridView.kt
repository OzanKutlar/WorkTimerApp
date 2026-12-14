package me.Integer.WorkTimer.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.core.content.ContextCompat
import me.Integer.WorkTimer.R
import me.Integer.WorkTimer.data.DayRecord
import me.Integer.WorkTimer.data.DayVisualStatus
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/**
 * GitHub-style 7-row (Mon-Sun) contribution grid showing daily Office checks, Remote checks,
 * and scheduled Office days across recent weeks through the end of [displayedMonth].
 */
class ContributionGridView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var onDateClickListener: ((LocalDate) -> Unit)? = null

    private var displayedMonth: YearMonth = YearMonth.now()
    private var today: LocalDate = LocalDate.now()
    private var gridStartDate: LocalDate = computeGridStart(displayedMonth)
    private var monthEndDate: LocalDate = displayedMonth.atEndOfMonth()
    private var records: Map<LocalDate, DayRecord> = emptyMap()

    private val density = resources.displayMetrics.density
    private val cellSizePx = resources.getDimension(R.dimen.grid_cell_size)
    private val cellGapPx = resources.getDimension(R.dimen.grid_cell_gap)
    private val cellCornerPx = resources.getDimension(R.dimen.grid_cell_radius)
    private val leftLabelWidthPx = 22f * density
    private val topLabelHeightPx = 18f * density
    private val padPx = 4f * density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private val cellRect = RectF()
    private var downX = 0f
    private var downY = 0f

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val scheduledStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * density
    }

    private val todayStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
    }

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 10.5f * density
    }

    private val activeMonthLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 10.5f * density
        isFakeBoldText = true
    }

    private val colorEmpty = ContextCompat.getColor(context, R.color.wt_grid_empty)
    private val colorWeekend = ContextCompat.getColor(context, R.color.wt_grid_weekend)
    private val colorOffice1 = ContextCompat.getColor(context, R.color.wt_grid_office_1)
    private val colorOffice2 = ContextCompat.getColor(context, R.color.wt_grid_office_2)
    private val colorOffice3 = ContextCompat.getColor(context, R.color.wt_grid_office_3)
    private val colorRemote = ContextCompat.getColor(context, R.color.wt_grid_remote)
    private val colorScheduledFill = ContextCompat.getColor(context, R.color.wt_grid_scheduled_fill)
    private val colorScheduledStroke = ContextCompat.getColor(context, R.color.wt_grid_scheduled_stroke)
    private val colorTodayStroke = ContextCompat.getColor(context, R.color.wt_text_primary)
    private val colorLabelSecondary = ContextCompat.getColor(context, R.color.wt_text_secondary)
    private val colorLabelPrimary = ContextCompat.getColor(context, R.color.wt_text_primary)

    init {
        scheduledStrokePaint.color = colorScheduledStroke
        todayStrokePaint.color = colorTodayStroke
        labelPaint.color = colorLabelSecondary
        activeMonthLabelPaint.color = colorLabelPrimary
    }

    /**
     * Updates the rendered range and cell records.
     */
    fun submitData(
        displayedMonth: YearMonth,
        today: LocalDate,
        records: Map<LocalDate, DayRecord>
    ) {
        this.displayedMonth = displayedMonth
        this.today = today
        this.monthEndDate = displayedMonth.atEndOfMonth()
        this.gridStartDate = computeGridStart(displayedMonth)
        this.records = records
        invalidate()
    }

    /**
     * Inclusive date range currently displayed by this view.
     */
    fun visibleRangeFor(displayedMonth: YearMonth): Pair<LocalDate, LocalDate> {
        return computeGridStart(displayedMonth) to displayedMonth.atEndOfMonth()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val pitch = cellSizePx + cellGapPx
        val desiredWidth = (padPx * 2f + leftLabelWidthPx + WEEKS * pitch - cellGapPx).toInt()
        val desiredHeight = (padPx * 2f + topLabelHeightPx + DAYS_PER_WEEK * pitch - cellGapPx).toInt()
        setMeasuredDimension(
            resolveSize(desiredWidth, widthMeasureSpec),
            resolveSize(desiredHeight, heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        drawWeekdayLabels(canvas)
        drawMonthLabels(canvas)
        drawCells(canvas)
    }

    private fun drawWeekdayLabels(canvas: Canvas) {
        val pitch = cellSizePx + cellGapPx
        val labels = arrayOf("M", "", "W", "", "F", "", "S")
        val fm = labelPaint.fontMetrics
        val textOffsetY = (cellSizePx - (fm.ascent + fm.descent)) / 2f

        var row = 0
        while (row < DAYS_PER_WEEK) {
            val label = labels[row]
            if (label.isNotEmpty()) {
                val y = padPx + topLabelHeightPx + row * pitch + textOffsetY
                canvas.drawText(label, padPx, y, labelPaint)
            }
            row++
        }
    }

    private fun drawMonthLabels(canvas: Canvas) {
        val pitch = cellSizePx + cellGapPx
        val baselineY = padPx + topLabelHeightPx - 6f * density
        var lastLabelEndX = -1000f

        var col = 0
        while (col < WEEKS) {
            val weekStart = gridStartDate.plusWeeks(col.toLong())
            val monthToShow = monthLabelForColumn(col, weekStart)
            if (monthToShow != null) {
                val x = padPx + leftLabelWidthPx + col * pitch
                if (x >= lastLabelEndX + 4f * density) {
                    val text = monthToShow.format(MONTH_SHORT_FORMAT)
                    val paint = if (monthToShow == displayedMonth) activeMonthLabelPaint else labelPaint
                    canvas.drawText(text, x, baselineY, paint)
                    lastLabelEndX = x + paint.measureText(text)
                }
            }
            col++
        }
    }

    private fun monthLabelForColumn(col: Int, weekStart: LocalDate): YearMonth? {
        if (col == 0) {
            return YearMonth.from(weekStart)
        }
        var offset = 0
        while (offset < DAYS_PER_WEEK) {
            val day = weekStart.plusDays(offset.toLong())
            if (!day.isAfter(monthEndDate) && day.dayOfMonth == 1) {
                return YearMonth.from(day)
            }
            offset++
        }
        return null
    }

    private fun drawCells(canvas: Canvas) {
        val pitch = cellSizePx + cellGapPx
        var col = 0
        while (col < WEEKS) {
            val x = padPx + leftLabelWidthPx + col * pitch
            var row = 0
            while (row < DAYS_PER_WEEK) {
                val date = gridStartDate.plusDays((col * DAYS_PER_WEEK + row).toLong())
                if (!date.isAfter(monthEndDate)) {
                    val y = padPx + topLabelHeightPx + row * pitch
                    cellRect.set(x, y, x + cellSizePx, y + cellSizePx)
                    drawSingleCell(canvas, date, records[date]?.visualStatus)
                }
                row++
            }
            col++
        }
    }

    private fun drawSingleCell(canvas: Canvas, date: LocalDate, status: DayVisualStatus?) {
        val effectiveStatus = status ?: DayVisualStatus.NONE
        fillPaint.color = when (effectiveStatus) {
            DayVisualStatus.OFFICE_COMPLETE -> colorOffice3
            DayVisualStatus.OFFICE_HIGH -> colorOffice2
            DayVisualStatus.OFFICE_LOW -> colorOffice1
            DayVisualStatus.REMOTE -> colorRemote
            DayVisualStatus.SCHEDULED_OFFICE -> colorScheduledFill
            DayVisualStatus.WEEKEND -> colorWeekend
            DayVisualStatus.NONE -> colorEmpty
        }
        canvas.drawRoundRect(cellRect, cellCornerPx, cellCornerPx, fillPaint)

        if (effectiveStatus == DayVisualStatus.SCHEDULED_OFFICE) {
            val inset = scheduledStrokePaint.strokeWidth / 2f
            cellRect.inset(inset, inset)
            canvas.drawRoundRect(cellRect, cellCornerPx, cellCornerPx, scheduledStrokePaint)
            cellRect.inset(-inset, -inset)
        }

        if (date == today) {
            val inset = todayStrokePaint.strokeWidth / 2f
            cellRect.inset(inset, inset)
            canvas.drawRoundRect(cellRect, cellCornerPx, cellCornerPx, todayStrokePaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                return true
            }

            MotionEvent.ACTION_UP -> {
                val movedX = abs(event.x - downX)
                val movedY = abs(event.y - downY)
                if (movedX <= touchSlop && movedY <= touchSlop) {
                    val tappedDate = dateAt(event.x, event.y)
                    if (tappedDate != null) {
                        performClick()
                        onDateClickListener?.invoke(tappedDate)
                    }
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun dateAt(x: Float, y: Float): LocalDate? {
        val gridX = x - (padPx + leftLabelWidthPx)
        val gridY = y - (padPx + topLabelHeightPx)
        if (gridX < 0f || gridY < 0f) return null

        val pitch = cellSizePx + cellGapPx
        val col = (gridX / pitch).toInt()
        val row = (gridY / pitch).toInt()
        if (col !in 0 until WEEKS || row !in 0 until DAYS_PER_WEEK) return null

        val date = gridStartDate.plusDays((col * DAYS_PER_WEEK + row).toLong())
        return if (date.isAfter(monthEndDate)) null else date
    }

    companion object {
        const val WEEKS: Int = 16
        private const val DAYS_PER_WEEK: Int = 7
        private val MONTH_SHORT_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM", Locale.getDefault())

        fun computeGridStart(displayedMonth: YearMonth): LocalDate {
            val monthEnd = displayedMonth.atEndOfMonth()
            val daysUntilSunday = (7 - monthEnd.dayOfWeek.value) % 7
            val gridEndSunday = monthEnd.plusDays(daysUntilSunday.toLong())
            return gridEndSunday.minusDays((WEEKS * DAYS_PER_WEEK - 1).toLong())
        }
    }
}
