package com.reelpulse.app.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import com.reelpulse.app.R
import com.reelpulse.app.domain.model.IslandCalibration
import com.reelpulse.app.domain.model.QuotaLevel
import kotlin.math.abs

data class IslandOverlayState(
    val watchedCount: Int,
    val effectiveLimit: Int,
    val level: QuotaLevel,
    val is80PercentWarning: Boolean,
    val isUncapped: Boolean = false,
    val baselineDayIndex: Int? = null,
    val runningBaselineAvg: Int? = null,
    val taperWeekIndex: Int? = null,
    val goalFloorLimit: Int = 15,
    val sessionReelCount: Int = 0,
    val sessionDurationMs: Long = 0L,
    val hasOtherAppIsland: Boolean = false,
    val calibration: IslandCalibration = IslandCalibration(),
    val isDarkTheme: Boolean = true,
)

/**
 * Zero-permission Accessibility overlay controller (`TYPE_ACCESSIBILITY_OVERLAY`).
 * - Pure monochrome + single coral accent (#E5484D / #D9383E) editorial visuals matching DESIGN.md.
 * - Collapsed pill ALWAYS uses FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCH_MODAL | FLAG_LAYOUT_IN_SCREEN | FLAG_LAYOUT_NO_LIMITS.
 * - All WindowManager mutations execute strictly on the Main thread with isAttachedToWindow guards
 *   and safe IllegalArgumentException / BadTokenException recovery so overlays can never leak or orphan.
 */
class AccessibilityOverlayController(
    private val context: Context,
    private val windowManager: WindowManager,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val interRegularTypeface: Typeface =
        runCatching { ResourcesCompat.getFont(context, R.font.inter_regular) }.getOrNull() ?: Typeface.DEFAULT
    private val interSemiBoldTypeface: Typeface =
        runCatching { ResourcesCompat.getFont(context, R.font.inter_semibold) }.getOrNull() ?: Typeface.DEFAULT_BOLD
    private val interBoldTypeface: Typeface =
        runCatching { ResourcesCompat.getFont(context, R.font.inter_bold) }.getOrNull() ?: Typeface.DEFAULT_BOLD
    private val islandTransitionInterpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
    private val touchSlop: Int = ViewConfiguration.get(context).scaledTouchSlop

    private var islandContainer: FrameLayout? = null
    private var islandCapsule: LinearLayout? = null
    private var expandedCardView: LinearLayout? = null
    private var islandLayoutParams: WindowManager.LayoutParams? = null
    private var islandLeftCountView: TextView? = null
    private var islandRightWordView: TextView? = null
    private var islandBgDrawable: GradientDrawable? = null
    private var islandGeometry: CutoutIslandGeometry? = null

    private var latestState: IslandOverlayState? = null
    private var latestOnOpenAnalytics: () -> Unit = {}
    private var latestOnExitReels: () -> Unit = {}
    private var latestOnSwipeDismiss: (Boolean) -> Unit = {}
    private var isExpanded: Boolean = false
    private var isCalibrationPreview: Boolean = false

    private var blockView: View? = null
    private var islandHideRunnable: Runnable? = null
    private var expandedAutoCollapseRunnable: Runnable? = null

    private fun runOnMainImmediate(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            handler.post(action)
        }
    }

    private fun safeAddView(view: View, params: WindowManager.LayoutParams): Boolean = try {
        windowManager.addView(view, params)
        true
    } catch (_: WindowManager.BadTokenException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private fun safeUpdateViewLayout(view: View, params: WindowManager.LayoutParams) {
        if (!view.isAttachedToWindow) return
        try {
            windowManager.updateViewLayout(view, params)
        } catch (_: WindowManager.BadTokenException) {
            dismissAllInternal()
        } catch (_: IllegalArgumentException) {
            dismissAllInternal()
        }
    }

    private fun safeRemoveViewImmediate(view: View) {
        try {
            if (view.isAttachedToWindow || view.parent != null) {
                windowManager.removeViewImmediate(view)
            }
        } catch (_: IllegalArgumentException) {
            // Already detached
        } catch (_: WindowManager.BadTokenException) {
            // Token expired
        }
    }

    fun showCutoutIsland(
        watchedCount: Int,
        effectiveLimit: Int,
        level: QuotaLevel,
        is80PercentWarning: Boolean,
        isUncapped: Boolean = false,
        baselineDayIndex: Int? = null,
        animateIncrement: Boolean = true,
        persistentWhileInReels: Boolean = true,
        runningBaselineAvg: Int? = null,
        taperWeekIndex: Int? = null,
        goalFloorLimit: Int = 15,
        sessionReelCount: Int = 0,
        sessionDurationMs: Long = 0L,
        hasOtherAppIsland: Boolean = false,
        calibration: IslandCalibration = IslandCalibration(),
        onOpenAnalytics: () -> Unit = {},
        onExitReels: () -> Unit = {},
        onSwipeDismiss: (Boolean) -> Unit = {},
    ) {
        showCutoutIsland(
            state = IslandOverlayState(
                watchedCount = watchedCount,
                effectiveLimit = effectiveLimit,
                level = level,
                is80PercentWarning = is80PercentWarning,
                isUncapped = isUncapped,
                baselineDayIndex = baselineDayIndex,
                runningBaselineAvg = runningBaselineAvg,
                taperWeekIndex = taperWeekIndex,
                goalFloorLimit = goalFloorLimit,
                sessionReelCount = sessionReelCount,
                sessionDurationMs = sessionDurationMs,
                hasOtherAppIsland = hasOtherAppIsland,
                calibration = calibration,
            ),
            animateIncrement = animateIncrement,
            persistentWhileInReels = persistentWhileInReels,
            onOpenAnalytics = onOpenAnalytics,
            onExitReels = onExitReels,
            onSwipeDismiss = onSwipeDismiss,
        )
    }

    fun showCalibrationPreview(state: IslandOverlayState) {
        runOnMainImmediate {
            isCalibrationPreview = true
            showCutoutIsland(
                state = state,
                animateIncrement = false,
                persistentWhileInReels = true,
            )
        }
    }

    fun hideCalibrationPreview() {
        runOnMainImmediate {
            if (isCalibrationPreview) {
                isCalibrationPreview = false
                dismissIslandInternal()
            }
        }
    }

    fun showCutoutIsland(
        state: IslandOverlayState,
        animateIncrement: Boolean = true,
        persistentWhileInReels: Boolean = true,
        onOpenAnalytics: () -> Unit = {},
        onExitReels: () -> Unit = {},
        onSwipeDismiss: (Boolean) -> Unit = {},
    ) {
        runOnMainImmediate {
            if (blockView != null) return@runOnMainImmediate

            latestState = state
            latestOnOpenAnalytics = onOpenAnalytics
            latestOnExitReels = onExitReels
            latestOnSwipeDismiss = onSwipeDismiss

            val geometry = CutoutGeometryResolver.resolve(context, windowManager, state.calibration)
            if (isExpanded && islandContainer != null) {
                renderExpandedIntoHost(state, geometry)
                return@runOnMainImmediate
            }

            val existingHost = islandContainer
            val existingCapsule = islandCapsule
            val existingParams = islandLayoutParams
            val leftView = islandLeftCountView
            val rightView = islandRightWordView
            if (existingHost != null &&
                existingCapsule != null &&
                existingParams != null &&
                leftView != null &&
                rightView != null &&
                islandGeometry == geometry
            ) {
                islandHideRunnable?.let { handler.removeCallbacks(it) }
                islandHideRunnable = null

                updatePillText(leftView, rightView, state, geometry.hasTopCutout)
                islandBgDrawable?.setStroke(dp(1), COLOR_PILL_BORDER)

                existingCapsule.measure(
                    View.MeasureSpec.makeMeasureSpec(geometry.screenWidthPx, View.MeasureSpec.AT_MOST),
                    View.MeasureSpec.makeMeasureSpec(geometry.islandHeightPx, View.MeasureSpec.EXACTLY),
                )
                val measuredWidth = existingCapsule.measuredWidth.coerceAtLeast(dp(MIN_PILL_WIDTH_DP))
                val startX = computePillStartX(geometry, measuredWidth, context.resources.displayMetrics.density)
                if (existingParams.x != startX || existingParams.width != measuredWidth || existingParams.y != geometry.islandTopPx) {
                    existingParams.x = startX
                    existingParams.y = geometry.islandTopPx
                    existingParams.width = measuredWidth
                    safeUpdateViewLayout(existingHost, existingParams)
                }

                if (animateIncrement) {
                    existingCapsule.animate().cancel()
                    existingCapsule.pivotX = measuredWidth / 2f
                    existingCapsule.pivotY = geometry.islandHeightPx / 2f
                    existingCapsule.animate()
                        .scaleX(1.06f)
                        .scaleY(1.06f)
                        .setDuration(110L)
                        .setInterpolator(OvershootInterpolator(1.35f))
                        .withEndAction {
                            existingCapsule.animate()
                                .scaleX(1f)
                                .scaleY(1f)
                                .setDuration(110L)
                                .setInterpolator(OvershootInterpolator(1.35f))
                                .start()
                        }
                        .start()
                }
                scheduleAutoHideIfNeeded(existingCapsule, persistentWhileInReels, state.is80PercentWarning)
                return@runOnMainImmediate
            }

            dismissIslandInternal()

            val host = FrameLayout(context)
            val capsule = buildCompactPillView(state, geometry)
            capsule.measure(
                View.MeasureSpec.makeMeasureSpec(geometry.screenWidthPx, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(geometry.islandHeightPx, View.MeasureSpec.EXACTLY),
            )
            val measuredWidth = capsule.measuredWidth.coerceAtLeast(dp(MIN_PILL_WIDTH_DP))
            val startX = computePillStartX(geometry, measuredWidth, context.resources.displayMetrics.density)

            host.addView(
                capsule,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    geometry.islandHeightPx,
                ),
            )

            val params = WindowManager.LayoutParams(
                measuredWidth,
                geometry.islandHeightPx,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                COLLAPSED_PILL_FLAGS,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = startX
                y = geometry.islandTopPx
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    fitInsetsTypes = 0
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }

            attachTouchInteraction(host, capsule)

            if (safeAddView(host, params)) {
                islandContainer = host
                islandCapsule = capsule
                islandLayoutParams = params
                islandGeometry = geometry
                isExpanded = false

                capsule.pivotX = measuredWidth / 2f
                capsule.pivotY = geometry.islandHeightPx / 2f
                capsule.scaleX = 0.55f
                capsule.scaleY = 0.8f
                capsule.alpha = 0f
                capsule.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .setDuration(220L)
                    .setInterpolator(OvershootInterpolator(1.06f))
                    .start()

                scheduleAutoHideIfNeeded(capsule, persistentWhileInReels, state.is80PercentWarning)
            }
        }
    }

    private fun buildCompactPillView(
        state: IslandOverlayState,
        geometry: CutoutIslandGeometry,
    ): LinearLayout {
        val parts = createCompactPillParts(
            context = context,
            state = state,
            geometry = geometry,
            boldTypeface = interBoldTypeface,
        )
        islandBgDrawable = parts.bgDrawable
        islandLeftCountView = parts.leftCountView
        islandRightWordView = parts.rightWordView
        return parts.capsule
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachTouchInteraction(host: FrameLayout, capsule: LinearLayout) {
        var downRawX = 0f
        var downRawY = 0f
        var isDragging = false
        var velocityTracker: VelocityTracker? = null

        host.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                if (isExpanded) {
                    collapseExpandedSemiScreen()
                }
                return@setOnTouchListener false
            }

            if (isExpanded) {
                return@setOnTouchListener false
            }

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    isDragging = false
                    velocityTracker?.recycle()
                    velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    velocityTracker?.addMovement(event)
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!isDragging && abs(dx) > touchSlop && abs(dx) > abs(dy)) {
                        isDragging = true
                    }
                    if (isDragging) {
                        capsule.translationX = dx
                        val fadeRange = dp(96).toFloat().coerceAtLeast(1f)
                        capsule.alpha = (1f - abs(dx) / fadeRange).coerceIn(0.28f, 1f)
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    velocityTracker?.addMovement(event)
                    velocityTracker?.computeCurrentVelocity(1000)
                    val vx = velocityTracker?.xVelocity ?: 0f
                    velocityTracker?.recycle()
                    velocityTracker = null

                    val dx = event.rawX - downRawX
                    val swipeDistanceThreshold = dp(48)
                    val flingSpeedThreshold = dp(420)
                    if (isDragging && (abs(dx) >= swipeDistanceThreshold || abs(vx) >= flingSpeedThreshold)) {
                        val direction = if (dx >= 0f) 1f else -1f
                        val wasOtherActive = latestState?.hasOtherAppIsland == true
                        capsule.animate()
                            .translationX(direction * dp(180))
                            .alpha(0f)
                            .setDuration(170L)
                            .setInterpolator(AccelerateInterpolator())
                            .withEndAction {
                                dismissIslandInternal()
                                latestOnSwipeDismiss(wasOtherActive)
                            }
                            .start()
                    } else if (isDragging) {
                        capsule.animate()
                            .translationX(0f)
                            .alpha(1f)
                            .setDuration(200L)
                            .setInterpolator(OvershootInterpolator(1.05f))
                            .start()
                    } else {
                        expandToSemiScreen()
                    }
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    velocityTracker?.recycle()
                    velocityTracker = null
                    capsule.animate()
                        .translationX(0f)
                        .alpha(1f)
                        .setDuration(180L)
                        .start()
                    true
                }

                else -> false
            }
        }
    }

    fun expandToSemiScreen() {
        runOnMainImmediate {
            val state = latestState ?: return@runOnMainImmediate
            val geometry = islandGeometry ?: CutoutGeometryResolver.resolve(context, windowManager, state.calibration)
            val host = islandContainer ?: return@runOnMainImmediate
            val params = islandLayoutParams ?: return@runOnMainImmediate
            if (blockView != null) return@runOnMainImmediate

            islandHideRunnable?.let { handler.removeCallbacks(it) }
            islandHideRunnable = null
            isExpanded = true

            val cardWidth = (geometry.screenWidthPx - dp(28)).coerceIn(dp(260), dp(352))
            val startX = (geometry.islandCenterX - cardWidth / 2)
                .coerceIn(dp(10), (geometry.screenWidthPx - cardWidth - dp(10)).coerceAtLeast(dp(10)))

            renderExpandedIntoHost(state, geometry)

            params.width = cardWidth
            params.height = WindowManager.LayoutParams.WRAP_CONTENT
            params.x = startX
            params.y = geometry.islandTopPx
            safeUpdateViewLayout(host, params)

            expandedCardView?.let { card ->
                card.pivotX = cardWidth / 2f
                card.pivotY = 0f
                card.scaleX = 0.72f
                card.scaleY = 0.62f
                card.alpha = 0f
                card.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .setDuration(220L)
                    .setInterpolator(islandTransitionInterpolator)
                    .start()
            }

            scheduleExpandedAutoCollapse()
        }
    }

    fun collapseExpandedSemiScreen() {
        runOnMainImmediate {
            expandedAutoCollapseRunnable?.let { handler.removeCallbacks(it) }
            expandedAutoCollapseRunnable = null
            val state = latestState
            val host = islandContainer
            val params = islandLayoutParams
            val geometry = islandGeometry ?: CutoutGeometryResolver.resolve(
                context,
                windowManager,
                state?.calibration ?: IslandCalibration(),
            )
            if (!isExpanded || state == null || host == null || params == null) {
                isExpanded = false
                return@runOnMainImmediate
            }

            isExpanded = false
            host.removeAllViews()
            expandedCardView = null

            val capsule = buildCompactPillView(state, geometry)
            capsule.measure(
                View.MeasureSpec.makeMeasureSpec(geometry.screenWidthPx, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(geometry.islandHeightPx, View.MeasureSpec.EXACTLY),
            )
            val measuredWidth = capsule.measuredWidth.coerceAtLeast(dp(MIN_PILL_WIDTH_DP))
            val startX = computePillStartX(geometry, measuredWidth, context.resources.displayMetrics.density)

            host.addView(
                capsule,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    geometry.islandHeightPx,
                ),
            )
            islandCapsule = capsule
            params.width = measuredWidth
            params.height = geometry.islandHeightPx
            params.x = startX
            params.y = geometry.islandTopPx
            attachTouchInteraction(host, capsule)
            safeUpdateViewLayout(host, params)

            capsule.pivotX = measuredWidth / 2f
            capsule.pivotY = geometry.islandHeightPx / 2f
            capsule.scaleX = 1.12f
            capsule.scaleY = 1.16f
            capsule.alpha = 0.75f
            capsule.animate()
                .scaleX(1f)
                .scaleY(1f)
                .alpha(1f)
                .setDuration(220L)
                .setInterpolator(OvershootInterpolator(1.04f))
                .start()
        }
    }

    private fun renderExpandedIntoHost(
        state: IslandOverlayState,
        geometry: CutoutIslandGeometry,
    ) {
        val host = islandContainer ?: return
        host.removeAllViews()
        islandCapsule = null

        val isCautionOrLimit = !state.isUncapped &&
            (state.is80PercentWarning || state.level == QuotaLevel.APPROACHING_WARNING || state.level == QuotaLevel.LIMIT_REACHED)
        val fillColor = if (isCautionOrLimit) COLOR_ACCENT_DARK else COLOR_TEXT_PRIMARY_DARK

        val cutoutBottomOffset = if (geometry.hasTopCutout) {
            (geometry.cutoutBottomPx - geometry.islandTopPx).coerceAtLeast(dp(26))
        } else {
            dp(8)
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), cutoutBottomOffset + dp(10), dp(20), dp(18))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(COLOR_SURFACE_DARK)
            }
            elevation = 0f
        }

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val countSummary = TextView(context).apply {
            text = if (state.isUncapped) {
                "${state.watchedCount} reels"
            } else {
                "${state.watchedCount} / ${state.effectiveLimit} reels"
            }
            setTextColor(if (isCautionOrLimit) COLOR_ACCENT_DARK else COLOR_TEXT_PRIMARY_DARK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = interBoldTypeface
            fontFeatureSettings = "tnum"
        }
        val collapseText = TextView(context).apply {
            text = "Close"
            setTextColor(COLOR_TEXT_SECONDARY_DARK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = interSemiBoldTypeface
            setPadding(dp(12), dp(6), dp(2), dp(6))
            setOnClickListener { collapseExpandedSemiScreen() }
        }
        headerRow.addView(countSummary, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        headerRow.addView(collapseText)
        card.addView(headerRow)

        val detailLine = TextView(context).apply {
            val sessionDur = formatShortDuration(state.sessionDurationMs)
            text = if (state.isUncapped) {
                val avgStr = state.runningBaselineAvg?.let { "$it/day avg" } ?: "calibrating"
                "Baseline day ${state.baselineDayIndex ?: 1}/7 · ${state.sessionReelCount} in session ($sessionDur) · $avgStr"
            } else {
                "${state.sessionReelCount} in session ($sessionDur) · Goal ${state.goalFloorLimit}/day"
            }
            setTextColor(COLOR_TEXT_SECONDARY_DARK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = interRegularTypeface
            fontFeatureSettings = "tnum"
        }
        card.addView(detailLine, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(4) })

        // Razor-thin 2dp monochrome/coral progress track
        val track = FrameLayout(context).apply {
            setBackgroundColor(COLOR_HAIRLINE_DARK)
        }
        val fraction = if (state.isUncapped) {
            ((state.baselineDayIndex ?: 1).toFloat() / 7f).coerceIn(0f, 1f)
        } else {
            (state.watchedCount.toFloat() / state.effectiveLimit.coerceAtLeast(1)).coerceIn(0f, 1f)
        }
        val fill = View(context).apply {
            setBackgroundColor(fillColor)
        }
        track.addView(
            fill,
            FrameLayout.LayoutParams(
                (dp(280) * fraction).toInt().coerceAtLeast(dp(8)),
                dp(2),
            ),
        )
        card.addView(track, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(2),
        ).apply { topMargin = dp(14) })

        // Hairline divider
        card.addView(View(context).apply { setBackgroundColor(COLOR_HAIRLINE_DARK) }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            1,
        ).apply { topMargin = dp(14) })

        val actionsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val analyticsBtn = Button(context).apply {
            text = "Open Analytics"
            isAllCaps = false
            setTextColor(COLOR_TEXT_PRIMARY_DARK)
            typeface = interSemiBoldTypeface
            background = null
            elevation = 0f
            minimumHeight = dp(44)
            setOnClickListener {
                collapseExpandedSemiScreen()
                latestOnOpenAnalytics()
            }
        }
        val exitBtn = Button(context).apply {
            text = "Exit Reels"
            isAllCaps = false
            setTextColor(COLOR_TEXT_SECONDARY_DARK)
            typeface = interSemiBoldTypeface
            background = null
            elevation = 0f
            minimumHeight = dp(44)
            setOnClickListener {
                dismissIslandInternal()
                latestOnExitReels()
            }
        }
        actionsRow.addView(analyticsBtn, LinearLayout.LayoutParams(0, dp(44), 1f))
        actionsRow.addView(exitBtn, LinearLayout.LayoutParams(0, dp(44), 1f))
        card.addView(actionsRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(4) })

        expandedCardView = card
        host.addView(
            card,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    private fun scheduleExpandedAutoCollapse() {
        expandedAutoCollapseRunnable?.let { handler.removeCallbacks(it) }
        val task = Runnable {
            if (isExpanded) {
                collapseExpandedSemiScreen()
            }
        }
        expandedAutoCollapseRunnable = task
        handler.postDelayed(task, 6000L)
    }

    private fun updatePillText(
        leftView: TextView,
        rightView: TextView,
        state: IslandOverlayState,
        hasTopCutout: Boolean,
    ) {
        updateCompactPillText(leftView, rightView, state, hasTopCutout)
    }

    private fun scheduleAutoHideIfNeeded(
        capsule: View,
        persistentWhileInReels: Boolean,
        is80PercentWarning: Boolean,
    ) {
        if (persistentWhileInReels) return
        val durationMs = if (is80PercentWarning) 3400L else 2400L
        val hideTask = Runnable {
            capsule.animate()
                .scaleX(0.55f)
                .scaleY(0.8f)
                .alpha(0f)
                .setDuration(180L)
                .setInterpolator(AccelerateInterpolator())
                .withEndAction { dismissIslandInternal() }
                .start()
        }
        islandHideRunnable = hideTask
        handler.postDelayed(hideTask, durationMs)
    }

    private fun formatShortDuration(durationMs: Long): String {
        val totalSec = (durationMs / 1000L).coerceAtLeast(0L)
        val mins = totalSec / 60L
        val secs = totalSec % 60L
        return if (mins > 0L) "${mins}m ${secs}s" else "${secs}s"
    }

    fun showReelsBlockedOverlay(
        watchedCount: Int,
        effectiveLimit: Int,
        snoozeUsedToday: Boolean,
        resetTimeFormatted: String,
        onBackToDms: () -> Unit,
        onOpenApp: () -> Unit,
        onOpenSnooze: () -> Unit,
        isDarkTheme: Boolean = true,
    ) {
        runOnMainImmediate {
            dismissIslandInternal()
            if (blockView != null) return@runOnMainImmediate

            val bgColor = if (isDarkTheme) COLOR_CANVAS_DARK else COLOR_CANVAS_LIGHT
            val textPrimary = if (isDarkTheme) COLOR_TEXT_PRIMARY_DARK else COLOR_TEXT_PRIMARY_LIGHT
            val textSecondary = if (isDarkTheme) COLOR_TEXT_SECONDARY_DARK else COLOR_TEXT_SECONDARY_LIGHT
            val hairline = if (isDarkTheme) COLOR_HAIRLINE_DARK else COLOR_HAIRLINE_LIGHT
            val accent = if (isDarkTheme) COLOR_ACCENT_DARK else COLOR_ACCENT_LIGHT
            val onPrimary = if (isDarkTheme) COLOR_CANVAS_DARK else COLOR_CANVAS_LIGHT

            val root = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundColor(bgColor)
                setPadding(dp(28), dp(40), dp(28), dp(40))
            }

            val heroCount = TextView(context).apply {
                text = "$watchedCount / $effectiveLimit"
                setTextColor(accent)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 48f)
                typeface = interBoldTypeface
                fontFeatureSettings = "tnum"
            }
            val title = TextView(context).apply {
                text = "Daily Reels limit reached"
                setTextColor(textPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
                typeface = interSemiBoldTypeface
                setPadding(0, dp(12), 0, dp(8))
            }
            val subtitle = TextView(context).apply {
                text = "DMs, Feed, and Stories remain open until $resetTimeFormatted."
                setTextColor(textSecondary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = interRegularTypeface
                fontFeatureSettings = "tnum"
                setPadding(0, 0, 0, dp(28))
            }

            val exitReelsBtn = Button(context).apply {
                text = "Exit Reels"
                isAllCaps = false
                setTextColor(onPrimary)
                typeface = interSemiBoldTypeface
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(10).toFloat()
                    setColor(textPrimary)
                }
                elevation = 0f
                minimumHeight = dp(52)
                setOnClickListener {
                    dismissBlockInternal()
                    onBackToDms()
                }
            }

            val openAppBtn = Button(context).apply {
                text = "Open History"
                isAllCaps = false
                setTextColor(textPrimary)
                typeface = interSemiBoldTypeface
                background = null
                elevation = 0f
                minimumHeight = dp(48)
                setOnClickListener {
                    dismissBlockInternal()
                    onOpenApp()
                }
            }

            root.addView(heroCount)
            root.addView(title)
            root.addView(subtitle)
            root.addView(View(context).apply { setBackgroundColor(hairline) }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                1,
            ).apply { bottomMargin = dp(24) })
            root.addView(
                exitReelsBtn,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = dp(8) },
            )
            root.addView(
                openAppBtn,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )

            if (!snoozeUsedToday) {
                val snoozeBtn = Button(context).apply {
                    text = "Emergency +5 Snooze →"
                    isAllCaps = false
                    setTextColor(accent)
                    typeface = interSemiBoldTypeface
                    background = null
                    elevation = 0f
                    minimumHeight = dp(48)
                    setOnClickListener {
                        dismissBlockInternal()
                        onOpenSnooze()
                    }
                }
                root.addView(
                    snoozeBtn,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT,
            )

            if (safeAddView(root, params)) {
                blockView = root
            }
        }
    }

    fun clearIsland() {
        runOnMainImmediate { dismissIslandInternal() }
    }

    fun clearAll() {
        runOnMainImmediate { dismissAllInternal() }
    }

    private fun dismissAllInternal() {
        dismissIslandInternal()
        dismissBlockInternal()
    }

    private fun dismissIslandInternal() {
        islandHideRunnable?.let { handler.removeCallbacks(it) }
        islandHideRunnable = null
        expandedAutoCollapseRunnable?.let { handler.removeCallbacks(it) }
        expandedAutoCollapseRunnable = null
        islandContainer?.let { view ->
            safeRemoveViewImmediate(view)
        }
        islandContainer = null
        islandCapsule = null
        expandedCardView = null
        islandLayoutParams = null
        islandLeftCountView = null
        islandRightWordView = null
        islandBgDrawable = null
        islandGeometry = null
        isExpanded = false
        isCalibrationPreview = false
    }

    private fun dismissBlockInternal() {
        blockView?.let { view ->
            safeRemoveViewImmediate(view)
        }
        blockView = null
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics,
        ).toInt()

    companion object {
        const val COLLAPSED_PILL_FLAGS =
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

        internal const val MIN_PILL_WIDTH_DP = 84
        internal const val EDGE_MARGIN_DP = 8
        internal const val PILL_TEXT_SIZE_SP = 12.5f
        internal const val CUTOUT_WING_OUTER_PAD_DP = 13
        internal const val CUTOUT_WING_INNER_PAD_DP = 5
        internal const val NO_CUTOUT_PAD_H_DP = 15

        internal data class PillViewParts(
            val capsule: LinearLayout,
            val bgDrawable: GradientDrawable,
            val leftCountView: TextView,
            val rightWordView: TextView,
        )

        /** Single source of truth for collapsed Dynamic Island horizontal placement. */
        fun computePillStartX(
            geometry: CutoutIslandGeometry,
            measuredWidthPx: Int,
            density: Float,
        ): Int {
            val edgePx = (EDGE_MARGIN_DP * density.coerceAtLeast(1f)).toInt()
            val maxStart = (geometry.screenWidthPx - measuredWidthPx - edgePx).coerceAtLeast(edgePx)
            return (geometry.islandCenterX - measuredWidthPx / 2).coerceIn(edgePx, maxStart)
        }

        fun isCautionOrLimit(state: IslandOverlayState): Boolean =
            !state.isUncapped &&
                (state.is80PercentWarning ||
                    state.level == QuotaLevel.APPROACHING_WARNING ||
                    state.level == QuotaLevel.LIMIT_REACHED)

        fun updateCompactPillText(
            leftView: TextView,
            rightView: TextView,
            state: IslandOverlayState,
            hasTopCutout: Boolean,
        ) {
            leftView.setTextColor(if (isCautionOrLimit(state)) COLOR_ACCENT_DARK else COLOR_PILL_TEXT)
            if (hasTopCutout) {
                leftView.text = state.watchedCount.toString()
                rightView.text = "reels"
            } else {
                leftView.text = "${state.watchedCount}   "
                rightView.text = "reels"
            }
        }

        /**
         * Single shared pill view factory used by both the live `TYPE_ACCESSIBILITY_OVERLAY`
         * and the in-app Calibration preview fallback so both render pixel-identically.
         */
        internal fun createCompactPillParts(
            context: Context,
            state: IslandOverlayState,
            geometry: CutoutIslandGeometry,
            boldTypeface: Typeface? = null,
        ): PillViewParts {
            fun dpPx(value: Int): Int = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                value.toFloat(),
                context.resources.displayMetrics,
            ).toInt()

            val resolvedBold = boldTypeface
                ?: runCatching { ResourcesCompat.getFont(context, R.font.inter_bold) }.getOrNull()
                ?: Typeface.DEFAULT_BOLD

            val pillBg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpPx(999).toFloat()
                setColor(COLOR_PILL_BG)
                setStroke(dpPx(1), COLOR_PILL_BORDER)
            }

            val capsule = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = pillBg
                elevation = 0f
            }

            val leftCountView = TextView(context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, PILL_TEXT_SIZE_SP)
                typeface = resolvedBold
                fontFeatureSettings = "tnum"
                includeFontPadding = false
                isSingleLine = true
            }
            val rightWordView = TextView(context).apply {
                setTextColor(COLOR_PILL_TEXT)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, PILL_TEXT_SIZE_SP)
                typeface = resolvedBold
                includeFontPadding = false
                isSingleLine = true
            }
            updateCompactPillText(leftCountView, rightWordView, state, geometry.hasTopCutout)

            if (geometry.hasTopCutout) {
                val leftWing = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL or Gravity.END
                    setPadding(dpPx(CUTOUT_WING_OUTER_PAD_DP), 0, dpPx(CUTOUT_WING_INNER_PAD_DP), 0)
                }
                leftWing.addView(leftCountView)
                capsule.addView(
                    leftWing,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        geometry.islandHeightPx,
                    ),
                )

                val bridge = View(context)
                capsule.addView(bridge, LinearLayout.LayoutParams(geometry.bridgeWidthPx, geometry.islandHeightPx))

                val rightWing = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL or Gravity.START
                    setPadding(dpPx(CUTOUT_WING_INNER_PAD_DP), 0, dpPx(CUTOUT_WING_OUTER_PAD_DP), 0)
                }
                rightWing.addView(rightWordView)
                capsule.addView(
                    rightWing,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        geometry.islandHeightPx,
                    ),
                )
            } else {
                capsule.setPadding(dpPx(NO_CUTOUT_PAD_H_DP), 0, dpPx(NO_CUTOUT_PAD_H_DP), 0)
                capsule.addView(leftCountView)
                capsule.addView(rightWordView)
            }

            return PillViewParts(
                capsule = capsule,
                bgDrawable = pillBg,
                leftCountView = leftCountView,
                rightWordView = rightWordView,
            )
        }

        internal val COLOR_PILL_BG = Color.parseColor("#09090B")
        internal val COLOR_PILL_BORDER = Color.parseColor("#222226")
        internal val COLOR_PILL_TEXT = Color.parseColor("#F4F4F5")
        internal val COLOR_CANVAS_DARK = Color.parseColor("#09090B")
        internal val COLOR_SURFACE_DARK = Color.parseColor("#141417")
        internal val COLOR_HAIRLINE_DARK = Color.parseColor("#222226")
        internal val COLOR_TEXT_PRIMARY_DARK = Color.parseColor("#F4F4F5")
        internal val COLOR_TEXT_SECONDARY_DARK = Color.parseColor("#8E8E93")
        internal val COLOR_ACCENT_DARK = Color.parseColor("#E5484D")

        internal val COLOR_CANVAS_LIGHT = Color.parseColor("#FAF9F7")
        internal val COLOR_HAIRLINE_LIGHT = Color.parseColor("#E5E5E0")
        internal val COLOR_TEXT_PRIMARY_LIGHT = Color.parseColor("#111113")
        internal val COLOR_TEXT_SECONDARY_LIGHT = Color.parseColor("#6E6E73")
        internal val COLOR_ACCENT_LIGHT = Color.parseColor("#D9383E")
    }
}
