package me.Integer.WorkTimer.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.HorizontalScrollView
import android.view.animation.OvershootInterpolator
import androidx.core.content.ContextCompat
import androidx.core.view.doOnPreDraw
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import me.Integer.WorkTimer.R
import me.Integer.WorkTimer.data.DayRecord
import me.Integer.WorkTimer.data.DayVisualStatus
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Dual-mode daily checks view:
 * - [DisplayMode.MONTH_CALENDAR] (default): shows only [displayedMonth] with weekdays across the
 *   top and circular status orbs containing day numbers.
 * - [DisplayMode.GITHUB_HEATMAP]: shows a 7-row (Mon-Sun) x 16-week GitHub-style contribution grid
 *   ending on [displayedMonth].
 *
 * Switching between modes runs a smooth, interruptible morph animation where the current month's
 * orbs resize and glide into their target slots while prior weeks' orbs stagger-spawn (or shrink
 * away in reverse).
 */
class ContributionGridView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class DisplayMode {
        MONTH_CALENDAR,
        GITHUB_HEATMAP
    }

    var onDateClickListener: ((LocalDate) -> Unit)? = null

    var displayMode: DisplayMode = DisplayMode.MONTH_CALENDAR
        private set

    private var displayedMonth: YearMonth = YearMonth.now()
    private var today: LocalDate = LocalDate.now()
    private var gridStartDate: LocalDate = computeGridStart(displayedMonth)
    private var monthEndDate: LocalDate = displayedMonth.atEndOfMonth()
    private var firstMonthCol: Int = computeFirstMonthColumn(gridStartDate, displayedMonth)
    private var records: Map<LocalDate, DayRecord> = emptyMap()

    /** 0f = Month orb calendar, 1f = 16-week GitHub grid. */
    private var morphProgress: Float = 0f
    private var useExpandedWidth: Boolean = false
    private var monthOriginX: Float = 0f
    private var morphAnimator: ValueAnimator? = null
    private var cachedViewportWidth: Int = 0

    private var pressedDate: LocalDate? = null
    private var pressScale: Float = 1f
    private var pressAnimator: ValueAnimator? = null

    private var pulsedDate: LocalDate? = null
    private var pulseScale: Float = 1f
    private var pulseAnimator: ValueAnimator? = null

    private val density = resources.displayMetrics.density
    private val ghCellSizePx = resources.getDimension(R.dimen.grid_cell_size)
    private val ghCellGapPx = resources.getDimension(R.dimen.grid_cell_gap)
    private val ghCornerPx = resources.getDimension(R.dimen.grid_cell_radius)
    private val maxOrbSizePx = resources.getDimension(R.dimen.grid_month_orb_size)
    private val monthRowGapPx = resources.getDimension(R.dimen.grid_month_row_gap)
    private val ghLeftLabelWidthPx = 22f * density
    private val ghTopLabelHeightPx = 18f * density
    private val monthTopLabelHeightPx = 24f * density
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
        strokeWidth = 1.75f * density
    }

    private val todayStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.9f * density
    }

    private val ghLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 10.5f * density
    }

    private val ghActiveMonthLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 10.5f * density
        isFakeBoldText = true
    }

    private val monthHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 12f * density
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
    }

    private val dayNumberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 13f * density
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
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
    private val colorOnSolid = ContextCompat.getColor(context, R.color.wt_accent_on)

    init {
        scheduledStrokePaint.color = colorScheduledStroke
        todayStrokePaint.color = colorTodayStroke
        ghLabelPaint.color = colorLabelSecondary
        ghActiveMonthLabelPaint.color = colorLabelPrimary
        monthHeaderPaint.color = colorLabelSecondary
    }

    /**
     * Updates the rendered range and cell records for both Month and GitHub modes.
     */
    fun submitData(
        displayedMonth: YearMonth,
        today: LocalDate,
        records: Map<LocalDate, DayRecord>
    ) {
        val monthChanged = this.displayedMonth != displayedMonth
        this.displayedMonth = displayedMonth
        this.today = today
        this.monthEndDate = displayedMonth.atEndOfMonth()
        this.gridStartDate = computeGridStart(displayedMonth)
        this.firstMonthCol = computeFirstMonthColumn(gridStartDate, displayedMonth)
        this.records = records
        if (monthChanged) {
            cancelActiveAnimationSnapToMode()
            requestLayout()
        }
        invalidate()
    }

    /**
     * Toggles between [DisplayMode.MONTH_CALENDAR] and [DisplayMode.GITHUB_HEATMAP] with a
     * synchronized orb morphing animation.
     */
    fun toggleDisplayMode(scrollHost: HorizontalScrollView?): DisplayMode {
        val target = if (displayMode == DisplayMode.MONTH_CALENDAR) {
            DisplayMode.GITHUB_HEATMAP
        } else {
            DisplayMode.MONTH_CALENDAR
        }
        setDisplayModeAnimated(target, scrollHost)
        return target
    }

    fun setDisplayModeAnimated(target: DisplayMode, scrollHost: HorizontalScrollView?) {
        if (displayMode == target && morphAnimator == null) return
        displayMode = target
        val targetProgress = if (target == DisplayMode.GITHUB_HEATMAP) 1f else 0f

        val animEnabled = ValueAnimator.areAnimatorsEnabled()
        if (!animEnabled) {
            morphAnimator?.cancel()
            morphAnimator = null
            morphProgress = targetProgress
            useExpandedWidth = (target == DisplayMode.GITHUB_HEATMAP)
            monthOriginX = 0f
            requestLayout()
            doOnPreDraw {
                if (target == DisplayMode.GITHUB_HEATMAP) {
                    scrollHost?.scrollTo(maxScrollX(scrollHost), 0)
                } else {
                    scrollHost?.scrollTo(0, 0)
                }
            }
            invalidate()
            return
        }

        val wasAnimating = morphAnimator?.isRunning == true
        morphAnimator?.cancel()
        morphAnimator = null

        if (target == DisplayMode.GITHUB_HEATMAP) {
            val expandedW = expandedWidthPx(scrollHost)
            val viewportW = viewportWidthPx(scrollHost)
            val rightEdgeScroll = (expandedW - viewportW).coerceAtLeast(0)

            if (!useExpandedWidth) {
                useExpandedWidth = true
                monthOriginX = rightEdgeScroll.toFloat()
                requestLayout()
                doOnPreDraw {
                    scrollHost?.scrollTo(rightEdgeScroll, 0)
                    startMorphAnimator(targetProgress, scrollHost)
                }
            } else {
                if (!wasAnimating) {
                    monthOriginX = (scrollHost?.scrollX ?: rightEdgeScroll).toFloat()
                }
                startMorphAnimator(targetProgress, scrollHost)
            }
        } else {
            if (!wasAnimating) {
                monthOriginX = (scrollHost?.scrollX ?: 0).toFloat()
            }
            startMorphAnimator(targetProgress, scrollHost)
        }
    }

    /**
     * Inclusive 16-week date range displayed in GitHub mode (superset of Month mode).
     */
    fun visibleRangeFor(displayedMonth: YearMonth): Pair<LocalDate, LocalDate> {
        return computeGridStart(displayedMonth) to displayedMonth.atEndOfMonth()
    }

    /**
     * Plays a crisp elastic pop on [date]'s orb/cell to acknowledge a check or session update.
     */
    fun pulseDate(date: LocalDate) {
        if (!ValueAnimator.areAnimatorsEnabled()) return
        pulseAnimator?.cancel()
        pulsedDate = date
        pulseAnimator = ValueAnimator.ofFloat(0.76f, 1.14f, 1f).apply {
            duration = 320L
            interpolator = FastOutSlowInInterpolator()
            addUpdateListener { anim ->
                pulseScale = anim.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    pulseScale = 1f
                    pulsedDate = null
                    pulseAnimator = null
                    invalidate()
                }
            })
            start()
        }
    }

    override fun onDetachedFromWindow() {
        morphAnimator?.cancel()
        morphAnimator = null
        pressAnimator?.cancel()
        pressAnimator = null
        pulseAnimator?.cancel()
        pulseAnimator = null
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val viewportW = resolveViewportWidth(widthMeasureSpec)
        cachedViewportWidth = viewportW
        val ghWidth = githubContentWidthPx().roundToInt()
        val desiredWidth = if (useExpandedWidth) maxOf(viewportW, ghWidth) else viewportW

        val monthH = monthContentHeightPx(viewportW)
        val ghH = githubContentHeightPx()
        val desiredHeight = lerp(monthH, ghH, morphProgress).roundToInt()

        setMeasuredDimension(
            resolveSize(desiredWidth, widthMeasureSpec),
            resolveSize(desiredHeight, heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val viewportW = if (cachedViewportWidth > 0) cachedViewportWidth else width
        if (viewportW <= 0) return

        val t = morphProgress.coerceIn(0f, 1f)
        drawMonthWeekdayHeaders(canvas, viewportW, t)
        drawGitHubAxisLabels(canvas, t)
        drawPriorWeekOrbs(canvas, t)
        drawDisplayedMonthOrbs(canvas, viewportW, t)
    }

    private fun startMorphAnimator(targetProgress: Float, scrollHost: HorizontalScrollView?) {
        val startProgress = morphProgress
        val distance = abs(targetProgress - startProgress)
        val duration = (ANIM_DURATION_MS * distance).toLong().coerceAtLeast(120L)

        var lastMeasuredHeight = height
        var wasCancelled = false

        val animator = ValueAnimator.ofFloat(startProgress, targetProgress).apply {
            this.duration = duration
            interpolator = FastOutSlowInInterpolator()
            addUpdateListener { anim ->
                morphProgress = anim.animatedValue as Float
                val viewportW = viewportWidthPx(scrollHost)
                val targetHeight = lerp(monthContentHeightPx(viewportW), githubContentHeightPx(), morphProgress).roundToInt()
                if (abs(targetHeight - lastMeasuredHeight) >= 1) {
                    lastMeasuredHeight = targetHeight
                    requestLayout()
                }
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationCancel(animation: Animator) {
                    wasCancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    morphAnimator = null
                    if (wasCancelled) return
                    morphProgress = targetProgress
                    if (displayMode == DisplayMode.MONTH_CALENDAR) {
                        useExpandedWidth = false
                        monthOriginX = 0f
                        requestLayout()
                        doOnPreDraw {
                            scrollHost?.scrollTo(0, 0)
                        }
                    } else {
                        requestLayout()
                    }
                    invalidate()
                }
            })
        }
        morphAnimator = animator
        animator.start()
    }

    private fun cancelActiveAnimationSnapToMode() {
        morphAnimator?.cancel()
        morphAnimator = null
        val isGitHub = displayMode == DisplayMode.GITHUB_HEATMAP
        morphProgress = if (isGitHub) 1f else 0f
        useExpandedWidth = isGitHub
        monthOriginX = 0f
    }

    // ------------------------------------------------------------- drawing

    private fun drawMonthWeekdayHeaders(canvas: Canvas, viewportW: Int, t: Float) {
        val headerAlpha = (1f - t * 2.5f).coerceIn(0f, 1f)
        if (headerAlpha <= 0.01f) return

        monthHeaderPaint.alpha = (headerAlpha * 255f).roundToInt()
        val colWidth = monthColumnWidthPx(viewportW)
        val fm = monthHeaderPaint.fontMetrics
        val baselineY = padPx + (monthTopLabelHeightPx - (fm.ascent + fm.descent)) / 2f
        val headers = arrayOf("M", "T", "W", "T", "F", "S", "S")

        var col = 0
        while (col < DAYS_PER_WEEK) {
            val cx = monthOriginX + padPx + (col + 0.5f) * colWidth
            canvas.drawText(headers[col], cx, baselineY, monthHeaderPaint)
            col++
        }
    }

    private fun drawGitHubAxisLabels(canvas: Canvas, t: Float) {
        val labelAlpha = ((t - 0.45f) / 0.55f).coerceIn(0f, 1f)
        if (labelAlpha <= 0.01f) return

        val alphaInt = (labelAlpha * 255f).roundToInt()
        ghLabelPaint.alpha = alphaInt
        ghActiveMonthLabelPaint.alpha = alphaInt

        val pitch = ghCellSizePx + ghCellGapPx
        val dayLabels = arrayOf("M", "", "W", "", "F", "", "S")
        val fm = ghLabelPaint.fontMetrics
        val textOffsetY = (ghCellSizePx - (fm.ascent + fm.descent)) / 2f

        var row = 0
        while (row < DAYS_PER_WEEK) {
            val label = dayLabels[row]
            if (label.isNotEmpty()) {
                val y = padPx + ghTopLabelHeightPx + row * pitch + textOffsetY
                canvas.drawText(label, padPx, y, ghLabelPaint)
            }
            row++
        }

        val baselineY = padPx + ghTopLabelHeightPx - 6f * density
        var lastLabelEndX = -1000f
        var col = 0
        while (col < WEEKS) {
            val weekStart = gridStartDate.plusWeeks(col.toLong())
            val monthToShow = monthLabelForColumn(col, weekStart)
            if (monthToShow != null) {
                val x = padPx + ghLeftLabelWidthPx + col * pitch
                if (x >= lastLabelEndX + 4f * density) {
                    val text = monthToShow.format(MONTH_SHORT_FORMAT)
                    val paint = if (monthToShow == displayedMonth) ghActiveMonthLabelPaint else ghLabelPaint
                    canvas.drawText(text, x, baselineY, paint)
                    lastLabelEndX = x + paint.measureText(text)
                }
            }
            col++
        }
    }

    private fun drawPriorWeekOrbs(canvas: Canvas, t: Float) {
        if (t <= 0.02f) return

        val pitch = ghCellSizePx + ghCellGapPx
        val maxDist = maxOf(1, firstMonthCol)

        var col = 0
        while (col < WEEKS) {
            var row = 0
            while (row < DAYS_PER_WEEK) {
                val date = gridStartDate.plusDays((col * DAYS_PER_WEEK + row).toLong())
                if (!date.isAfter(monthEndDate) && YearMonth.from(date) != displayedMonth) {
                    val dist = (firstMonthCol - col).coerceAtLeast(1)
                    val normDist = (dist.toFloat() / maxDist.toFloat()).coerceIn(0f, 1f)
                    val spawnStart = 0.20f + normDist * 0.32f
                    val localT = ((t - spawnStart) / (1f - spawnStart)).coerceIn(0f, 1f)
                    if (localT > 0.01f) {
                        val inv = 1f - localT
                        val easedScale = 1f - inv * inv * inv
                        val size = ghCellSizePx * easedScale
                        val cx = padPx + ghLeftLabelWidthPx + col * pitch + ghCellSizePx / 2f
                        val cy = padPx + ghTopLabelHeightPx + row * pitch + ghCellSizePx / 2f
                        val radius = lerp(size / 2f, ghCornerPx, localT)
                        drawOrb(
                            canvas = canvas,
                            date = date,
                            status = records[date]?.visualStatus,
                            cx = cx,
                            cy = cy,
                            size = size,
                            cornerRadius = radius,
                            alpha = localT,
                            dayNumberAlpha = 0f
                        )
                    }
                }
                row++
            }
            col++
        }
    }

    private fun drawDisplayedMonthOrbs(canvas: Canvas, viewportW: Int, t: Float) {
        val pitch = ghCellSizePx + ghCellGapPx
        val colWidth = monthColumnWidthPx(viewportW)
        val orbSize = monthOrbSizePx(viewportW)
        val firstDayOffset = displayedMonth.atDay(1).dayOfWeek.value - 1
        val dayNumberAlpha = (1f - t * 2.5f).coerceIn(0f, 1f)

        var col = 0
        while (col < WEEKS) {
            var row = 0
            while (row < DAYS_PER_WEEK) {
                val date = gridStartDate.plusDays((col * DAYS_PER_WEEK + row).toLong())
                if (!date.isAfter(monthEndDate) && YearMonth.from(date) == displayedMonth) {
                    val slot = firstDayOffset + (date.dayOfMonth - 1)
                    val mCol = slot % DAYS_PER_WEEK
                    val mRow = slot / DAYS_PER_WEEK

                    val mCx = monthOriginX + padPx + (mCol + 0.5f) * colWidth
                    val mCy = padPx + monthTopLabelHeightPx + mRow * (orbSize + monthRowGapPx) + orbSize / 2f

                    val ghCx = padPx + ghLeftLabelWidthPx + col * pitch + ghCellSizePx / 2f
                    val ghCy = padPx + ghTopLabelHeightPx + row * pitch + ghCellSizePx / 2f

                    val cx = lerp(mCx, ghCx, t)
                    val cy = lerp(mCy, ghCy, t)
                    val size = lerp(orbSize, ghCellSizePx, t)
                    val radius = lerp(orbSize / 2f, ghCornerPx, t)

                    drawOrb(
                        canvas = canvas,
                        date = date,
                        status = records[date]?.visualStatus,
                        cx = cx,
                        cy = cy,
                        size = size,
                        cornerRadius = radius,
                        alpha = 1f,
                        dayNumberAlpha = dayNumberAlpha
                    )
                }
                row++
            }
            col++
        }
    }

    private fun drawOrb(
        canvas: Canvas,
        date: LocalDate,
        status: DayVisualStatus?,
        cx: Float,
        cy: Float,
        size: Float,
        cornerRadius: Float,
        alpha: Float,
        dayNumberAlpha: Float
    ) {
        val effectiveStatus = status ?: DayVisualStatus.NONE
        var scaleMultiplier = 1f
        if (date == pressedDate) scaleMultiplier *= pressScale
        if (date == pulsedDate) scaleMultiplier *= pulseScale
        val scaledSize = size * scaleMultiplier
        val scaledRadius = cornerRadius * scaleMultiplier
        val half = scaledSize / 2f
        cellRect.set(cx - half, cy - half, cx + half, cy + half)

        val baseColor = when (effectiveStatus) {
            DayVisualStatus.OFFICE_COMPLETE -> colorOffice3
            DayVisualStatus.OFFICE_HIGH -> colorOffice2
            DayVisualStatus.OFFICE_LOW -> colorOffice1
            DayVisualStatus.REMOTE -> colorRemote
            DayVisualStatus.SCHEDULED_OFFICE -> colorScheduledFill
            DayVisualStatus.WEEKEND -> colorWeekend
            DayVisualStatus.NONE -> colorEmpty
        }
        fillPaint.color = scaleAlpha(baseColor, alpha)
        canvas.drawRoundRect(cellRect, scaledRadius, scaledRadius, fillPaint)

        if (effectiveStatus == DayVisualStatus.SCHEDULED_OFFICE) {
            scheduledStrokePaint.color = scaleAlpha(colorScheduledStroke, alpha)
            val inset = scheduledStrokePaint.strokeWidth / 2f
            cellRect.inset(inset, inset)
            canvas.drawRoundRect(cellRect, scaledRadius, scaledRadius, scheduledStrokePaint)
            cellRect.inset(-inset, -inset)
        }

        if (date == today) {
            todayStrokePaint.color = scaleAlpha(colorTodayStroke, alpha)
            val inset = todayStrokePaint.strokeWidth / 2f
            cellRect.inset(inset, inset)
            canvas.drawRoundRect(cellRect, scaledRadius, scaledRadius, todayStrokePaint)
            cellRect.inset(-inset, -inset)
        }

        if (dayNumberAlpha > 0.01f) {
            val textColor = when (effectiveStatus) {
                DayVisualStatus.OFFICE_COMPLETE,
                DayVisualStatus.OFFICE_HIGH,
                DayVisualStatus.REMOTE -> colorOnSolid
                DayVisualStatus.WEEKEND -> colorLabelSecondary
                else -> colorLabelPrimary
            }
            dayNumberPaint.color = scaleAlpha(textColor, dayNumberAlpha * alpha)
            dayNumberPaint.textSize = (scaledSize * 0.38f).coerceIn(8f * density, 15f * density)
            val fm = dayNumberPaint.fontMetrics
            val textY = cy - (fm.ascent + fm.descent) / 2f
            canvas.drawText(date.dayOfMonth.toString(), cx, textY, dayNumberPaint)
        }
    }

    // ------------------------------------------------------------- touch

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                val hit = dateAt(event.x, event.y)
                if (hit != null) {
                    animatePress(hit, pressed = true)
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (pressedDate != null && (abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop)) {
                    animatePress(pressedDate, pressed = false)
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                if (pressedDate != null) {
                    animatePress(pressedDate, pressed = false)
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                val movedX = abs(event.x - downX)
                val movedY = abs(event.y - downY)
                if (pressedDate != null) {
                    animatePress(pressedDate, pressed = false)
                }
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

    private fun animatePress(target: LocalDate?, pressed: Boolean) {
        if (target == null) return
        pressAnimator?.cancel()
        if (!ValueAnimator.areAnimatorsEnabled()) {
            pressedDate = if (pressed) target else null
            pressScale = if (pressed) 0.86f else 1f
            invalidate()
            return
        }
        if (pressed) {
            pressedDate = target
        }
        val endScale = if (pressed) 0.85f else 1f
        pressAnimator = ValueAnimator.ofFloat(pressScale, endScale).apply {
            duration = if (pressed) 85L else 200L
            interpolator = if (pressed) FastOutSlowInInterpolator() else OvershootInterpolator(2.0f)
            addUpdateListener { anim ->
                pressScale = anim.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (!pressed) {
                        pressedDate = null
                        pressScale = 1f
                    }
                    pressAnimator = null
                    invalidate()
                }
            })
            start()
        }
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun dateAt(x: Float, y: Float): LocalDate? {
        return if (morphProgress < 0.5f) {
            dateAtMonthMode(x, y)
        } else {
            dateAtGitHubMode(x, y)
        }
    }

    private fun dateAtMonthMode(x: Float, y: Float): LocalDate? {
        val viewportW = if (cachedViewportWidth > 0) cachedViewportWidth else width
        val localX = x - monthOriginX - padPx
        val localY = y - padPx - monthTopLabelHeightPx
        if (localX < 0f || localY < 0f) return null

        val colWidth = monthColumnWidthPx(viewportW)
        val orbSize = monthOrbSizePx(viewportW)
        val rowPitch = orbSize + monthRowGapPx

        val mCol = (localX / colWidth).toInt()
        val mRow = (localY / rowPitch).toInt()
        val rowCount = computeMonthWeekRowCount(displayedMonth)
        if (mCol !in 0 until DAYS_PER_WEEK || mRow !in 0 until rowCount) return null

        val firstDayOffset = displayedMonth.atDay(1).dayOfWeek.value - 1
        val dayOfMonth = mRow * DAYS_PER_WEEK + mCol - firstDayOffset + 1
        return if (dayOfMonth in 1..displayedMonth.lengthOfMonth()) {
            displayedMonth.atDay(dayOfMonth)
        } else {
            null
        }
    }

    private fun dateAtGitHubMode(x: Float, y: Float): LocalDate? {
        val gridX = x - (padPx + ghLeftLabelWidthPx)
        val gridY = y - (padPx + ghTopLabelHeightPx)
        if (gridX < 0f || gridY < 0f) return null

        val pitch = ghCellSizePx + ghCellGapPx
        val col = (gridX / pitch).toInt()
        val row = (gridY / pitch).toInt()
        if (col !in 0 until WEEKS || row !in 0 until DAYS_PER_WEEK) return null

        val date = gridStartDate.plusDays((col * DAYS_PER_WEEK + row).toLong())
        return if (date.isAfter(monthEndDate)) null else date
    }

    // ------------------------------------------------------------- metrics

    private fun resolveViewportWidth(widthMeasureSpec: Int): Int {
        val parentView = parent as? View
        val parentAvailable = parentView?.let {
            val w = if (it.width > 0) it.width else it.measuredWidth
            (w - it.paddingLeft - it.paddingRight).coerceAtLeast(0)
        } ?: 0
        if (parentAvailable > 0) return parentAvailable

        val specSize = MeasureSpec.getSize(widthMeasureSpec)
        if (specSize > 0) return specSize

        return (resources.displayMetrics.widthPixels - (72f * density).roundToInt()).coerceAtLeast(240)
    }

    private fun viewportWidthPx(scrollHost: HorizontalScrollView?): Int {
        val hostWidth = scrollHost?.let { (it.width - it.paddingLeft - it.paddingRight).coerceAtLeast(0) } ?: 0
        return when {
            hostWidth > 0 -> hostWidth
            cachedViewportWidth > 0 -> cachedViewportWidth
            else -> width.coerceAtLeast(1)
        }
    }

    private fun expandedWidthPx(scrollHost: HorizontalScrollView?): Int {
        return maxOf(viewportWidthPx(scrollHost), githubContentWidthPx().roundToInt())
    }

    private fun maxScrollX(scrollHost: HorizontalScrollView?): Int {
        return (expandedWidthPx(scrollHost) - viewportWidthPx(scrollHost)).coerceAtLeast(0)
    }

    private fun githubContentWidthPx(): Float {
        val pitch = ghCellSizePx + ghCellGapPx
        return padPx * 2f + ghLeftLabelWidthPx + WEEKS * pitch - ghCellGapPx
    }

    private fun githubContentHeightPx(): Float {
        val pitch = ghCellSizePx + ghCellGapPx
        return padPx * 2f + ghTopLabelHeightPx + DAYS_PER_WEEK * pitch - ghCellGapPx
    }

    private fun monthColumnWidthPx(viewportW: Int): Float {
        return ((viewportW - padPx * 2f) / DAYS_PER_WEEK.toFloat()).coerceAtLeast(28f * density)
    }

    private fun monthOrbSizePx(viewportW: Int): Float {
        val colW = monthColumnWidthPx(viewportW)
        return minOf(colW - 6f * density, maxOrbSizePx).coerceAtLeast(24f * density)
    }

    private fun monthContentHeightPx(viewportW: Int): Float {
        val rows = computeMonthWeekRowCount(displayedMonth)
        val orb = monthOrbSizePx(viewportW)
        return padPx * 2f + monthTopLabelHeightPx + rows * orb + (rows - 1).coerceAtLeast(0) * monthRowGapPx
    }

    private fun monthLabelForColumn(col: Int, weekStart: LocalDate): YearMonth? {
        if (col == 0) return YearMonth.from(weekStart)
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

    private fun scaleAlpha(color: Int, factor: Float): Int {
        val combined = (Color.alpha(color) * factor.coerceIn(0f, 1f)).roundToInt().coerceIn(0, 255)
        return Color.argb(combined, Color.red(color), Color.green(color), Color.blue(color))
    }

    private fun lerp(start: Float, end: Float, fraction: Float): Float {
        return start + (end - start) * fraction
    }

    companion object {
        const val WEEKS: Int = 16
        private const val DAYS_PER_WEEK: Int = 7
        private const val ANIM_DURATION_MS: Long = 480L
        private val MONTH_SHORT_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM", Locale.getDefault())

        fun computeGridStart(displayedMonth: YearMonth): LocalDate {
            val monthEnd = displayedMonth.atEndOfMonth()
            val daysUntilSunday = (7 - monthEnd.dayOfWeek.value) % 7
            val gridEndSunday = monthEnd.plusDays(daysUntilSunday.toLong())
            return gridEndSunday.minusDays((WEEKS * DAYS_PER_WEEK - 1).toLong())
        }

        fun computeMonthWeekRowCount(yearMonth: YearMonth): Int {
            val firstDayOffset = yearMonth.atDay(1).dayOfWeek.value - 1
            return ((firstDayOffset + yearMonth.lengthOfMonth() + 6) / 7).coerceIn(4, 6)
        }

        fun computeFirstMonthColumn(gridStart: LocalDate, displayedMonth: YearMonth): Int {
            val monthStart = displayedMonth.atDay(1)
            val daysBetween = java.time.temporal.ChronoUnit.DAYS.between(gridStart, monthStart).toInt()
            return (daysBetween / DAYS_PER_WEEK).coerceIn(0, WEEKS - 1)
        }
    }
}
