package com.reelpulse.app.ui.history

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reelpulse.app.domain.model.CalendarDaySummary
import com.reelpulse.app.domain.model.DayDetail
import com.reelpulse.app.domain.model.DayStatus
import com.reelpulse.app.domain.model.MonthDayBarPoint
import com.reelpulse.app.domain.model.MonthInsights
import com.reelpulse.app.domain.model.MonthSummary
import com.reelpulse.app.domain.model.ReelSurfaceType
import com.reelpulse.app.domain.model.SessionDetailRecord
import com.reelpulse.app.ui.components.HairlineDivider
import com.reelpulse.app.ui.components.SecondaryButton
import com.reelpulse.app.ui.components.UnderlineToggle
import com.reelpulse.app.ui.components.formatDwellCompact
import com.reelpulse.app.ui.theme.DisplayMetricStyle
import com.reelpulse.app.ui.theme.ReelPulseMotion
import com.reelpulse.app.ui.theme.ReelPulseTheme
import com.reelpulse.app.ui.theme.pressScale
import com.reelpulse.app.ui.theme.rememberReducedMotion
import kotlinx.coroutines.flow.distinctUntilChanged
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

private const val HISTORY_PAGE_COUNT = 241
private const val HISTORY_CENTER_PAGE = 120

private enum class HistoryMode { MONTH, YEAR }

/**
 * Combined Calendar + Month & Year Analysis screen.
 * Strictly borderless editorial layout directly on bgCanvas:
 * - Zero box-in-box cards or green/amber/red square backgrounds.
 * - Minimal circular progress rings for each calendar day.
 * - Monochrome ink with single coral accent strictly for over-limit days.
 */
@Composable
fun HistoryScreen(
    today: LocalDate,
    selectedDate: LocalDate,
    displayedMonth: YearMonth,
    displayedYear: Int,
    availableYears: List<Int>,
    selectedDayDetail: DayDetail,
    monthInsights: MonthInsights,
    yearSummaries: List<MonthSummary>,
    yearDays: List<CalendarDaySummary> = emptyList(),
    isLiteMode: Boolean = false,
    monthDaysProvider: @Composable (YearMonth) -> List<CalendarDaySummary>,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onSelectDate: (LocalDate) -> Unit,
    onDisplayedMonthChange: (YearMonth) -> Unit,
    onSelectYear: (Int) -> Unit,
    onExportMonthlyReceipt: (MonthInsights) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ReelPulseTheme.colors
    val reducedMotion = rememberReducedMotion()
    var mode by remember { mutableStateOf(HistoryMode.MONTH) }
    var showMonthPicker by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    LaunchedEffect(mode) {
        listState.scrollToItem(0)
    }

    val monthHeaderFmt = remember { DateTimeFormatter.ofPattern("MMM yyyy") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgCanvas),
    ) {
        // Pinned Borderless Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(start = 4.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(44.dp)
                    .semantics { contentDescription = "Back" },
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = colors.textPrimary,
                    modifier = Modifier.size(21.dp),
                )
            }

            if (mode == HistoryMode.MONTH) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { showMonthPicker = true },
                        )
                        .padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = displayedMonth.format(monthHeaderFmt),
                        style = MaterialTheme.typography.headlineLarge.copy(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Choose month and year",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            } else {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = { onSelectYear(displayedYear - 1) },
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ChevronLeft,
                            contentDescription = "Previous year",
                            tint = colors.textPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Text(
                        text = displayedYear.toString(),
                        style = MaterialTheme.typography.headlineLarge.copy(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = colors.textPrimary,
                    )
                    IconButton(
                        onClick = { onSelectYear(displayedYear + 1) },
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = "Next year",
                            tint = colors.textPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            UnderlineToggle(
                options = listOf(
                    HistoryMode.MONTH to "Month",
                    HistoryMode.YEAR to "Year",
                ),
                selected = mode,
                onSelect = { next ->
                    mode = next
                    if (next == HistoryMode.YEAR) {
                        onSelectYear(displayedMonth.year)
                    }
                },
            )
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(
                bottom = contentPadding.calculateBottomPadding() + 36.dp,
            ),
        ) {
            item {
                Crossfade(
                    targetState = mode,
                    animationSpec = if (reducedMotion) snap() else tween(180),
                    label = "historyModeCrossfade",
                ) { currentMode ->
                    if (currentMode == HistoryMode.MONTH) {
                        MonthHistoryContent(
                            today = today,
                            selectedDate = selectedDate,
                            displayedMonth = displayedMonth,
                            selectedDayDetail = selectedDayDetail,
                            monthInsights = monthInsights,
                            isLiteMode = isLiteMode,
                            monthDaysProvider = monthDaysProvider,
                            onSelectDate = onSelectDate,
                            onDisplayedMonthChange = onDisplayedMonthChange,
                            onExportMonthlyReceipt = { onExportMonthlyReceipt(monthInsights) },
                        )
                    } else {
                        YearHistoryContent(
                            year = displayedYear,
                            summaries = yearSummaries,
                            yearDays = yearDays,
                            isLiteMode = isLiteMode,
                            onOpenMonth = { ym ->
                                onDisplayedMonthChange(ym)
                                mode = HistoryMode.MONTH
                            },
                        )
                    }
                }
            }
        }
    }

    if (showMonthPicker) {
        EditorialMonthYearSheet(
            displayedMonth = displayedMonth,
            availableYears = availableYears,
            onSelectYearMonth = { ym ->
                onDisplayedMonthChange(ym)
                showMonthPicker = false
            },
            onDismiss = { showMonthPicker = false },
        )
    }
}

@Composable
private fun MonthHistoryContent(
    today: LocalDate,
    selectedDate: LocalDate,
    displayedMonth: YearMonth,
    selectedDayDetail: DayDetail,
    monthInsights: MonthInsights,
    isLiteMode: Boolean = false,
    monthDaysProvider: @Composable (YearMonth) -> List<CalendarDaySummary>,
    onSelectDate: (LocalDate) -> Unit,
    onDisplayedMonthChange: (YearMonth) -> Unit,
    onExportMonthlyReceipt: () -> Unit,
) {
    val colors = ReelPulseTheme.colors
    val reducedMotion = rememberReducedMotion()
    val baseMonth = remember { YearMonth.from(today) }
    val initialPage = remember {
        (HISTORY_CENTER_PAGE + monthDiff(baseMonth, displayedMonth)).coerceIn(0, HISTORY_PAGE_COUNT - 1)
    }
    val pagerState = rememberPagerState(
        initialPage = initialPage,
        pageCount = { HISTORY_PAGE_COUNT },
    )

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { page ->
                val ym = baseMonth.plusMonths((page - HISTORY_CENTER_PAGE).toLong())
                if (ym != displayedMonth) {
                    onDisplayedMonthChange(ym)
                }
            }
    }

    LaunchedEffect(displayedMonth) {
        val target = (HISTORY_CENTER_PAGE + monthDiff(baseMonth, displayedMonth))
            .coerceIn(0, HISTORY_PAGE_COUNT - 1)
        if (pagerState.currentPage != target) {
            if (reducedMotion || abs(pagerState.currentPage - target) > 2) {
                pagerState.scrollToPage(target)
            } else {
                pagerState.animateScrollToPage(target)
            }
        }
    }

    var sessionsExpanded by remember(selectedDate) { mutableStateOf(false) }
    var scrubbedDayIdx by remember(monthInsights.yearMonth, monthInsights.dailyBars.size) {
        mutableStateOf(
            monthInsights.dailyBars.indexOfLast { it.reelCount > 0 }
                .takeIf { it >= 0 }
                ?: monthInsights.dailyBars.lastIndex.takeIf { it >= 0 }
        )
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        // 1. Borderless Calendar Grid (directly on canvas)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = 20.dp)
                .animateContentSize(
                    animationSpec = if (reducedMotion) snap() else ReelPulseMotion.smoothSpringSpec(),
                ),
        ) {
            Row(modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                listOf("M", "T", "W", "T", "F", "S", "S").forEach { wd ->
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text(
                            text = wd,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = colors.textMuted,
                        )
                    }
                }
            }
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                beyondViewportPageCount = 0,
            ) { page ->
                val pageMonth = baseMonth.plusMonths((page - HISTORY_CENTER_PAGE).toLong())
                val days = monthDaysProvider(pageMonth)
                RingCalendarGrid(
                    yearMonth = pageMonth,
                    days = days,
                    today = today,
                    selectedDate = selectedDate,
                    onSelectDate = onSelectDate,
                )
            }
        }

        HairlineDivider(modifier = Modifier.padding(horizontal = 20.dp))

        // 2. Tapped Day Detail (compact inline summary + collapsible session rows)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 20.dp)
                .animateContentSize(
                    animationSpec = if (reducedMotion) snap() else ReelPulseMotion.smoothSpringSpec(),
                ),
        ) {
            val dayTitle = selectedDayDetail.date.format(DateTimeFormatter.ofPattern("EEE, MMM d"))
            val isOver = !selectedDayDetail.isUncapped && selectedDayDetail.effectiveLimit > 0 &&
                selectedDayDetail.reelCount >= selectedDayDetail.effectiveLimit
            val rightSummary = when {
                selectedDayDetail.reelCount == 0 -> "No activity"
                isLiteMode -> "${selectedDayDetail.reelCount}m / ${selectedDayDetail.effectiveLimit}m"
                selectedDayDetail.isUncapped -> "${selectedDayDetail.reelCount} reels · ${formatWatchMin(selectedDayDetail.totalDwellMs)}"
                else -> "${selectedDayDetail.reelCount} / ${selectedDayDetail.effectiveLimit} · ${formatWatchMin(selectedDayDetail.totalDwellMs)}"
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = dayTitle,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary,
                )
                Text(
                    text = rightSummary,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isOver) colors.accent else colors.textSecondary,
                )
            }

            if (selectedDayDetail.sessions.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                val visibleSessions = if (sessionsExpanded || selectedDayDetail.sessions.size <= 3) {
                    selectedDayDetail.sessions
                } else {
                    selectedDayDetail.sessions.take(3)
                }
                visibleSessions.forEachIndexed { idx, session ->
                    CompactHistorySessionRow(session = session)
                    if (idx < visibleSessions.lastIndex) {
                        HairlineDivider()
                    }
                }
                if (selectedDayDetail.sessions.size > 3) {
                    val hidden = selectedDayDetail.sessions.size - 3
                    Text(
                        text = if (sessionsExpanded) "Show less" else "Show $hidden more",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary,
                        modifier = Modifier
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { sessionsExpanded = !sessionsExpanded },
                            )
                            .padding(top = 12.dp),
                    )
                }
            }
        }

        HairlineDivider(modifier = Modifier.padding(horizontal = 20.dp))

        // 3. Month Breakdown (3-Column Typographic Stats + Bar Chart + Surfaces + Receipt)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            // 3-Column Typographic Stat Row (zero boxes, zero borders)
            Row(modifier = Modifier.fillMaxWidth()) {
                TypographicStat(
                    value = String.format(java.util.Locale.US, "%.1f", monthInsights.dailyAvg),
                    label = if (isLiteMode) "Avg min/day" else "Daily avg",
                    modifier = Modifier.weight(1f),
                )
                TypographicStat(
                    value = if (isLiteMode) "${monthInsights.totalReels}m" else monthInsights.totalReels.toString(),
                    label = if (isLiteMode) "Total min" else "Total",
                    modifier = Modifier.weight(1f),
                )
                TypographicStat(
                    value = if (isLiteMode) "Lite" else (monthInsights.peakHour?.let { String.format(java.util.Locale.US, "%02d:00", it) } ?: "--"),
                    label = if (isLiteMode) "Usage mode" else "Peak hour",
                    modifier = Modifier.weight(1f),
                )
            }

            // Minimalist Daily Bar Chart
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val monthName = monthInsights.yearMonth.format(DateTimeFormatter.ofPattern("MMMM"))
                val prevName = monthInsights.yearMonth.minusMonths(1).format(DateTimeFormatter.ofPattern("MMM"))
                val delta = monthInsights.deltaPctVsPrevMonth
                val inspected = scrubbedDayIdx?.let { monthInsights.dailyBars.getOrNull(it) }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Column {
                        Text(
                            text = "$monthName daily",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                        )
                        val deltaLine = when {
                            delta == null -> "${monthInsights.daysUnderLimit}/${monthInsights.trackedDays} days under limit"
                            delta > 0 -> "+$delta% vs $prevName"
                            else -> "$delta% vs $prevName"
                        }
                        Text(
                            text = deltaLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (delta != null && delta > 0) colors.accent else colors.textSecondary,
                        )
                    }
                    if (inspected != null) {
                        val isOverBar = inspected.status == DayStatus.OVER_LIMIT
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = if (inspected.limitAtDay <= 0) {
                                    "${inspected.reelCount}"
                                } else {
                                    "${inspected.reelCount} / ${inspected.limitAtDay}"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = if (isOverBar) colors.accent else colors.textPrimary,
                            )
                            Text(
                                text = inspected.date.format(DateTimeFormatter.ofPattern("MMM d")),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                color = colors.textSecondary,
                            )
                        }
                    }
                }

                MinimalDailyBarChart(
                    bars = monthInsights.dailyBars,
                    selectedIndex = scrubbedDayIdx,
                    animKey = monthInsights.yearMonth.toString(),
                    onSelectIndex = { scrubbedDayIdx = it },
                )
            }

            // Hourly Profile & Entry Surfaces
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text(
                        text = "Hourly profile",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = "${monthInsights.lateNightSharePct}% late-night",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (monthInsights.lateNightSharePct >= 30) colors.accent else colors.textSecondary,
                    )
                }
                MinimalHourlyBars(
                    hourlyCounts = monthInsights.hourlyDistribution,
                    animKey = monthInsights.yearMonth.toString(),
                )

                Spacer(modifier = Modifier.height(4.dp))

                val surfaces = monthInsights.surfaceBreakdown
                val total = max(surfaces.values.sum(), 1)
                HairlineSurfaceBar("Reels tab", surfaces[ReelSurfaceType.REELS_TAB] ?: 0, total)
                HairlineSurfaceBar("DM shared", surfaces[ReelSurfaceType.DM_SHARED] ?: 0, total)
                HairlineSurfaceBar("Explore", surfaces[ReelSurfaceType.EXPLORE_OR_FEED] ?: 0, total)
            }

            // Quiet ghost button
            SecondaryButton(
                text = "Share monthly receipt",
                onClick = onExportMonthlyReceipt,
                modifier = Modifier.fillMaxWidth(),
                contentColor = colors.textSecondary,
            )
        }
    }
}

@Composable
private fun YearHistoryContent(
    year: Int,
    summaries: List<MonthSummary>,
    yearDays: List<CalendarDaySummary>,
    isLiteMode: Boolean = false,
    onOpenMonth: (YearMonth) -> Unit,
) {
    val colors = ReelPulseTheme.colors
    val totalReels = summaries.sumOf { it.totalReels }
    val trackedDays = summaries.sumOf { it.trackedDays }
    val daysUnder = summaries.sumOf { it.daysUnderLimit }
    val avg = if (trackedDays > 0) totalReels.toFloat() / trackedDays.toFloat() else 0f

    // Evaluate only months with >= 3 tracked days (fallback to any tracked month if none qualify)
    val qualifiedMonths = summaries.filter { it.trackedDays >= 3 }
    val bestMonth = (if (qualifiedMonths.isNotEmpty()) qualifiedMonths else summaries.filter { it.trackedDays > 0 })
        .minByOrNull { it.dailyAvg }
    val bestMonthLabel = bestMonth?.yearMonth?.month?.getDisplayName(TextStyle.SHORT, Locale.getDefault()) ?: "--"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Column {
            Text(
                text = if (isLiteMode) "${totalReels}m" else totalReels.toString(),
                style = DisplayMetricStyle,
                color = colors.textPrimary,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (isLiteMode) "Minutes watched in $year (Lite Mode)" else "Reels watched in $year",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
            )
        }

        // 3-Column Yearly Typographic Stats (no boxes, no duplicate total)
        Row(modifier = Modifier.fillMaxWidth()) {
            TypographicStat(
                value = bestMonthLabel,
                label = "Best month",
                modifier = Modifier.weight(1f),
            )
            TypographicStat(
                value = String.format(java.util.Locale.US, "%.1f", avg),
                label = if (isLiteMode) "Avg min/day" else "Daily avg",
                modifier = Modifier.weight(1f),
            )
            TypographicStat(
                value = "$daysUnder/$trackedDays",
                label = "Under limit",
                modifier = Modifier.weight(1f),
            )
        }

        HairlineDivider()

        // Part A: 365-Day Discipline Matrix (53-week x 7-day dot / rounded-square grid)
        DisciplineMatrix365(
            year = year,
            yearDays = yearDays,
        )

        HairlineDivider()

        // Part B: 3x4 Monthly Ring Grid (Jan - Dec)
        MonthlyRingGrid(
            year = year,
            summaries = summaries,
            onOpenMonth = onOpenMonth,
        )
    }
}

@Composable
private fun DisciplineMatrix365(
    year: Int,
    yearDays: List<CalendarDaySummary>,
) {
    val colors = ReelPulseTheme.colors
    val density = androidx.compose.ui.platform.LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scrollState = rememberScrollState()

    val jan1 = remember(year) { LocalDate.of(year, 1, 1) }
    val dec31 = remember(year) { LocalDate.of(year, 12, 31) }
    val startOffset = remember(year) { jan1.dayOfWeek.value - DayOfWeek.MONDAY.value } // 0=Mon..6=Sun
    val totalDays = remember(year) { jan1.lengthOfYear() }
    val totalWeeks = remember(year) { (startOffset + totalDays + 6) / 7 }
    val dayLookup = remember(yearDays) { yearDays.associateBy { it.date } }

    // Map each month (1..12) to its starting week column
    val monthStartCols = remember(year) {
        (1..12).map { m ->
            val first = LocalDate.of(year, m, 1)
            val dayOfYearZero = first.dayOfYear - 1
            val col = (startOffset + dayOfYearZero) / 7
            col to Month.of(m).getDisplayName(TextStyle.NARROW, Locale.getDefault())
        }
    }

    val cellSizeDp = 9.dp
    val gapDp = 3.dp
    val pitchDp = cellSizeDp + gapDp
    val pitchPx = with(density) { pitchDp.toPx() }
    val cellPx = with(density) { cellSizeDp.toPx() }
    val dotRadiusPx = with(density) { 1.9.dp.toPx() }
    val cornerPx = with(density) { 2.dp.toPx() }
    val gridWidthDp = pitchDp * totalWeeks
    val gridHeightDp = pitchDp * 7

    // Find latest active day so we auto-scroll straight to recent activity & show it cleanly
    var selectedDay by remember(year, yearDays) {
        mutableStateOf(
            yearDays.lastOrNull { it.reelCount > 0 }
                ?: yearDays.lastOrNull { !it.isFuture }
        )
    }

    // Auto-scroll horizontally to the latest active month on launch / year switch
    LaunchedEffect(year, yearDays.size) {
        val latestActive = yearDays.lastOrNull { it.reelCount > 0 }?.date ?: LocalDate.of(year, 12, 1)
        val col = ((startOffset + latestActive.dayOfYear - 1) / 7).coerceIn(0, totalWeeks - 1)
        val targetPx = (col * pitchPx - with(density) { 180.dp.toPx() }).coerceAtLeast(0f).toInt()
        scrollState.scrollTo(targetPx)
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "365-day rhythm",
            style = MaterialTheme.typography.titleMedium,
            color = colors.textPrimary,
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(scrollState),
        ) {
            // Month initials aligned to exact starting week columns
            Box(
                modifier = Modifier
                    .width(gridWidthDp)
                    .height(16.dp),
            ) {
                monthStartCols.forEach { (col, initial) ->
                    Text(
                        text = initial,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = colors.textMuted,
                        modifier = Modifier.padding(start = pitchDp * col),
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Canvas(
                modifier = Modifier
                    .width(gridWidthDp)
                    .height(gridHeightDp)
                    .semantics { contentDescription = "365-day discipline matrix for $year" }
                    .pointerInput(year, yearDays) {
                        detectTapGestures { offset ->
                            val col = (offset.x / pitchPx).toInt().coerceIn(0, totalWeeks - 1)
                            val row = (offset.y / pitchPx).toInt().coerceIn(0, 6)
                            val dayZero = col * 7 + row - startOffset
                            if (dayZero in 0 until totalDays) {
                                val date = jan1.plusDays(dayZero.toLong())
                                if (!date.isAfter(dec31)) {
                                    val found = dayLookup[date] ?: CalendarDaySummary(
                                        date = date,
                                        reelCount = 0,
                                        totalDwellMs = 0L,
                                        sessionCount = 0,
                                        effectiveLimit = 0,
                                        isUncapped = false,
                                        status = DayStatus.EMPTY,
                                        isFuture = date.isAfter(LocalDate.now()),
                                    )
                                    selectedDay = found
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            }
                        }
                    }
                    .pointerInput(year, yearDays) {
                        detectHorizontalDragGestures { change, _ ->
                            val col = (change.position.x / pitchPx).toInt().coerceIn(0, totalWeeks - 1)
                            // Pick the highest-count (or most recent non-future) day in that week column
                            val weekCandidates = (0..6).mapNotNull { row ->
                                val dayZero = col * 7 + row - startOffset
                                if (dayZero in 0 until totalDays) {
                                    val date = jan1.plusDays(dayZero.toLong())
                                    dayLookup[date]?.takeIf { !it.isFuture }
                                } else null
                            }
                            val best = weekCandidates.maxByOrNull { it.reelCount } ?: weekCandidates.lastOrNull()
                            if (best != null && best.date != selectedDay?.date) {
                                selectedDay = best
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                    },
            ) {
                for (dayZero in 0 until totalDays) {
                    val date = jan1.plusDays(dayZero.toLong())
                    val slot = startOffset + dayZero
                    val col = slot / 7
                    val row = slot % 7
                    val left = col * pitchPx
                    val top = row * pitchPx

                    val summary = dayLookup[date]
                    val count = summary?.reelCount ?: 0
                    val limit = summary?.effectiveLimit ?: 0
                    val isFuture = summary?.isFuture ?: false
                    val isOver = summary?.status == DayStatus.OVER_LIMIT ||
                        (limit > 0 && count > limit)

                    if (isFuture || count <= 0) {
                        drawCircle(
                            color = colors.dividerHairline,
                            radius = dotRadiusPx,
                            center = Offset(left + cellPx / 2f, top + cellPx / 2f),
                        )
                    } else {
                        val color = if (isOver) {
                            colors.accent
                        } else {
                            val ratio = if (limit > 0) count.toFloat() / limit.toFloat() else 0.5f
                            val alpha = when {
                                ratio >= 0.80f -> 1.0f
                                ratio >= 0.45f -> 0.65f
                                else -> 0.35f
                            }
                            colors.textPrimary.copy(alpha = alpha)
                        }
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(left, top),
                            size = Size(cellPx, cellPx),
                            cornerRadius = CornerRadius(cornerPx, cornerPx),
                        )
                    }

                    if (selectedDay?.date == date) {
                        drawRoundRect(
                            color = colors.textPrimary,
                            topLeft = Offset(left - 1.dp.toPx(), top - 1.dp.toPx()),
                            size = Size(cellPx + 2.dp.toPx(), cellPx + 2.dp.toPx()),
                            cornerRadius = CornerRadius(cornerPx + 1.dp.toPx(), cornerPx + 1.dp.toPx()),
                            style = Stroke(width = 1.dp.toPx()),
                        )
                    }
                }
            }
        }

        // Quiet inline caption for tapped/scrubbed day
        val caption = selectedDay?.let { d ->
            val dateStr = d.date.format(DateTimeFormatter.ofPattern("MMM d"))
            val isOver = d.status == DayStatus.OVER_LIMIT || (d.effectiveLimit > 0 && d.reelCount > d.effectiveLimit)
            when {
                d.isFuture -> "$dateStr · upcoming"
                d.reelCount <= 0 -> "$dateStr · no reels"
                isOver -> "$dateStr · ${d.reelCount} reels (over limit)"
                else -> "$dateStr · ${d.reelCount} reels"
            }
        } ?: "Tap a day to inspect"
        val captionIsOver = selectedDay?.let { d ->
            d.status == DayStatus.OVER_LIMIT || (d.effectiveLimit > 0 && d.reelCount > d.effectiveLimit)
        } == true
        Text(
            text = caption,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
            color = if (captionIsOver) colors.accent else colors.textSecondary,
        )
    }
}

@Composable
private fun MonthlyRingGrid(
    year: Int,
    summaries: List<MonthSummary>,
    onOpenMonth: (YearMonth) -> Unit,
) {
    val colors = ReelPulseTheme.colors
    val reducedMotion = rememberReducedMotion()
    val haptics = LocalHapticFeedback.current
    val safeSummaries = remember(year, summaries) {
        (1..12).map { m ->
            summaries.firstOrNull { it.yearMonth.monthValue == m }
                ?: MonthSummary(YearMonth.of(year, m), 0, 0f, 0, 0, 0L)
        }
    }

    var enterKey by remember(year) { mutableIntStateOf(0) }
    LaunchedEffect(year) { enterKey++ }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            text = "Months",
            style = MaterialTheme.typography.titleMedium,
            color = colors.textPrimary,
        )
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            for (row in 0 until 4) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    for (col in 0 until 3) {
                        val idx = row * 3 + col
                        val summary = safeSummaries[idx]
                        var visible by remember(enterKey, idx) { mutableStateOf(reducedMotion) }
                        LaunchedEffect(enterKey, idx) {
                            if (!reducedMotion) {
                                kotlinx.coroutines.delay(idx * 20L)
                                visible = true
                            }
                        }
                        val progress by animateFloatAsState(
                            targetValue = if (visible) 1f else 0f,
                            animationSpec = if (reducedMotion) snap() else tween(320),
                            label = "monthRingAnim_$idx",
                        )
                        MonthlyRingCell(
                            summary = summary,
                            animProgress = progress,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenMonth(summary.yearMonth)
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthlyRingCell(
    summary: MonthSummary,
    animProgress: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ReelPulseTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val shortName = summary.yearMonth.month.getDisplayName(TextStyle.SHORT, Locale.getDefault())
    val hasData = summary.trackedDays > 0
    val underRatio = if (hasData) (summary.daysUnderLimit.toFloat() / summary.trackedDays.toFloat()).coerceIn(0f, 1f) else 0f
    val overRatio = if (hasData) (1f - underRatio).coerceIn(0f, 1f) else 0f

    Column(
        modifier = modifier
            .pressScale(interaction, pressedScale = 0.94f)
            .graphicsLayer {
                alpha = 0.3f + (0.7f * animProgress)
                scaleX = 0.92f + 0.08f * animProgress
                scaleY = 0.92f + 0.08f * animProgress
            }
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .padding(vertical = 4.dp)
            .semantics {
                contentDescription = if (hasData) {
                    "$shortName, ${String.format(java.util.Locale.US, "%.1f", summary.dailyAvg)} per day"
                } else {
                    "$shortName, no data"
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(44.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.size(44.dp)) {
                val strokePx = 2.dp.toPx()
                val inset = strokePx / 2f
                val arcSize = Size(size.width - strokePx, size.height - strokePx)

                // Base faint hairline circle
                drawArc(
                    color = colors.dividerHairline,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokePx),
                )

                if (hasData) {
                    val underSweep = underRatio * 360f * animProgress
                    val overSweep = overRatio * 360f * animProgress
                    if (underSweep > 0f) {
                        drawArc(
                            color = colors.textPrimary,
                            startAngle = -90f,
                            sweepAngle = underSweep,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Butt),
                        )
                    }
                    if (overSweep > 0f) {
                        drawArc(
                            color = colors.accent,
                            startAngle = -90f + underSweep,
                            sweepAngle = overSweep,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Butt),
                        )
                    }
                }
            }

            Text(
                text = shortName,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontWeight = if (hasData) FontWeight.SemiBold else FontWeight.Normal,
                ),
                color = if (hasData) colors.textPrimary else colors.textMuted,
                maxLines = 1,
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = if (hasData) String.format(java.util.Locale.US, "%.1f/d", summary.dailyAvg) else "—",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            color = if (hasData) colors.textSecondary else colors.textMuted,
            maxLines = 1,
        )
    }
}

@Composable
private fun RingCalendarGrid(
    yearMonth: YearMonth,
    days: List<CalendarDaySummary>,
    today: LocalDate,
    selectedDate: LocalDate,
    onSelectDate: (LocalDate) -> Unit,
) {
    val firstDayOfWeek = yearMonth.atDay(1).dayOfWeek
    val leadingBlanks = firstDayOfWeek.value - DayOfWeek.MONDAY.value
    val dayLookup = remember(days) { days.associateBy { it.date } }
    val totalSlots = leadingBlanks + yearMonth.lengthOfMonth()
    val rows = (totalSlots + 6) / 7

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (row in 0 until rows) {
            Row(modifier = Modifier.fillMaxWidth()) {
                for (col in 0 until 7) {
                    val slot = row * 7 + col
                    val dayNum = slot - leadingBlanks + 1
                    if (dayNum in 1..yearMonth.lengthOfMonth()) {
                        val date = yearMonth.atDay(dayNum)
                        RingCalendarDayCell(
                            dayNumber = dayNum,
                            summary = dayLookup[date],
                            isSelected = date == selectedDate,
                            isToday = date == today,
                            isFuture = date.isAfter(today),
                            onClick = { onSelectDate(date) },
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Spacer(modifier = Modifier.weight(1f).height(50.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun RingCalendarDayCell(
    dayNumber: Int,
    summary: CalendarDaySummary?,
    isSelected: Boolean,
    isToday: Boolean,
    isFuture: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ReelPulseTheme.colors
    val haptics = LocalHapticFeedback.current
    val reducedMotion = rememberReducedMotion()

    val count = summary?.reelCount ?: 0
    val limit = summary?.effectiveLimit ?: 0
    val status = summary?.status ?: DayStatus.EMPTY
    val isOver = status == DayStatus.OVER_LIMIT

    var pulse by remember { mutableStateOf(false) }
    LaunchedEffect(isSelected) {
        if (isSelected && !reducedMotion) {
            pulse = true
            kotlinx.coroutines.delay(90L)
            pulse = false
        }
    }
    val scale by animateFloatAsState(
        targetValue = if (pulse) 0.94f else 1f,
        animationSpec = if (reducedMotion) snap() else ReelPulseMotion.SnappySpring,
        label = "ringDayScale",
    )

    val sweepAngle = when {
        count <= 0 || isFuture -> 0f
        limit <= 0 -> 360f
        else -> ((count.toFloat() / limit.toFloat()).coerceIn(0.08f, 1f)) * 360f
    }

    Column(
        modifier = modifier
            .height(50.dp)
            .alpha(if (isFuture) 0.32f else 1f)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = !isFuture,
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .semantics {
                contentDescription = if (count > 0) "Day $dayNumber, $count reels" else "Day $dayNumber"
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Top,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                },
            contentAlignment = Alignment.Center,
        ) {
            if (isSelected) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(colors.textPrimary),
                )
            } else if (count > 0 && !isFuture) {
                Canvas(modifier = Modifier.size(32.dp)) {
                    val strokePx = 1.5.dp.toPx()
                    val inset = strokePx / 2f
                    val arcSize = Size(size.width - strokePx, size.height - strokePx)
                    drawArc(
                        color = colors.dividerHairline,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = strokePx),
                    )
                    drawArc(
                        color = if (isOver) colors.accent else colors.textPrimary,
                        startAngle = -90f,
                        sweepAngle = sweepAngle,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round),
                    )
                }
            }

            Text(
                text = dayNumber.toString(),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 13.sp,
                    fontWeight = if (isSelected || isToday) FontWeight.SemiBold else FontWeight.Normal,
                ),
                color = when {
                    isSelected -> colors.bgCanvas
                    isFuture -> colors.textMuted
                    else -> colors.textPrimary
                },
                maxLines = 1,
            )
        }

        if (count > 0 && !isFuture) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                ),
                color = if (isOver) colors.accent else colors.textMuted,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun CompactHistorySessionRow(session: SessionDetailRecord) {
    val colors = ReelPulseTheme.colors
    val timeFormatter = remember {
        DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
    }
    val startLabel = timeFormatter.format(Instant.ofEpochMilli(session.startedAtEpochMs))
    val reelWord = if (session.reelCount == 1) "reel" else "reels"
    val surfaceLabel = when (session.primarySurface) {
        ReelSurfaceType.REELS_TAB -> "Reels"
        ReelSurfaceType.DM_SHARED -> "DM"
        ReelSurfaceType.EXPLORE_OR_FEED -> "Explore"
        ReelSurfaceType.UNKNOWN -> "Reels"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = startLabel,
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary,
            modifier = Modifier.width(50.dp),
        )
        Text(
            text = "${session.reelCount} $reelWord · $surfaceLabel",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textPrimary,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = formatDwellCompact(session.durationMs),
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary,
        )
    }
}

@Composable
private fun TypographicStat(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    val colors = ReelPulseTheme.colors
    Column(modifier = modifier) {
        Text(
            text = value,
            style = MaterialTheme.typography.headlineMedium.copy(
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = colors.textPrimary,
            maxLines = 1,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
            color = colors.textSecondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun MinimalDailyBarChart(
    bars: List<MonthDayBarPoint>,
    selectedIndex: Int?,
    animKey: String,
    onSelectIndex: (Int) -> Unit,
) {
    if (bars.isEmpty()) return
    val colors = ReelPulseTheme.colors
    val reducedMotion = rememberReducedMotion()
    val haptics = LocalHapticFeedback.current
    val maxVal = max(bars.maxOfOrNull { max(it.reelCount, it.limitAtDay) } ?: 25, 5)

    var started by remember(animKey) { mutableStateOf(reducedMotion) }
    LaunchedEffect(animKey) { started = true }
    val progress by animateFloatAsState(
        targetValue = if (started) 1f else 0f,
        animationSpec = if (reducedMotion) snap() else ReelPulseMotion.ChartTween,
        label = "minDailyBars",
    )

    Column {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(136.dp)
                .semantics { contentDescription = "Monthly daily bars" }
                .pointerInput(bars) {
                    detectTapGestures { offset ->
                        val step = size.width.toFloat() / bars.size.coerceAtLeast(1)
                        val idx = (offset.x / step).toInt().coerceIn(0, bars.lastIndex)
                        if (idx != selectedIndex) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        onSelectIndex(idx)
                    }
                }
                .pointerInput(bars) {
                    detectHorizontalDragGestures { change, _ ->
                        val step = size.width.toFloat() / bars.size.coerceAtLeast(1)
                        val idx = (change.position.x / step).toInt().coerceIn(0, bars.lastIndex)
                        if (idx != selectedIndex) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectIndex(idx)
                        }
                    }
                },
        ) {
            val slotW = size.width / bars.size
            val barW = (slotW * 0.52f).coerceIn(3.dp.toPx(), 6.dp.toPx())
            val chartH = size.height

            val refLimit = bars.lastOrNull { it.limitAtDay > 0 }?.limitAtDay
            if (refLimit != null && refLimit > 0) {
                val y = chartH - (refLimit.toFloat() / maxVal) * chartH
                drawLine(
                    color = colors.borderStrong,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 0.75.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f),
                )
            }

            bars.forEachIndexed { i, bar ->
                val x = i * slotW + (slotW - barW) / 2f
                val ratio = (bar.reelCount.toFloat() / maxVal).coerceIn(0f, 1f) * progress
                val h = max(ratio * chartH, if (bar.reelCount > 0 && progress > 0f) 2.dp.toPx() else 0f)
                if (h > 0f) {
                    val base = if (bar.status == DayStatus.OVER_LIMIT) colors.accent else colors.textPrimary
                    val color = if (selectedIndex == i || selectedIndex == null) base else base.copy(alpha = 0.35f)
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(x, chartH - h),
                        size = Size(barW, h),
                        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            listOf("1", "8", "15", "22", bars.size.toString()).forEach { tick ->
                Text(
                    text = tick,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = colors.textMuted,
                )
            }
        }
    }
}

@Composable
private fun MinimalHourlyBars(
    hourlyCounts: List<Int>,
    animKey: String,
) {
    val colors = ReelPulseTheme.colors
    val reducedMotion = rememberReducedMotion()
    val safeCounts = if (hourlyCounts.size == 24) hourlyCounts else List(24) { hourlyCounts.getOrElse(it) { 0 } }
    val maxVal = max(safeCounts.maxOrNull() ?: 1, 1)

    var started by remember(animKey) { mutableStateOf(reducedMotion) }
    LaunchedEffect(animKey) { started = true }
    val progress by animateFloatAsState(
        targetValue = if (started) 1f else 0f,
        animationSpec = if (reducedMotion) snap() else ReelPulseMotion.ChartTween,
        label = "minHourly",
    )

    Column {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp),
        ) {
            val slotW = size.width / 24f
            val barW = (slotW * 0.48f).coerceAtLeast(2.dp.toPx())
            val chartH = size.height
            safeCounts.forEachIndexed { hour, count ->
                val x = hour * slotW + (slotW - barW) / 2f
                val h = ((count.toFloat() / maxVal) * chartH * progress)
                    .coerceAtLeast(if (count > 0 && progress > 0f) 2.dp.toPx() else 0f)
                if (h > 0f) {
                    val isLate = hour >= 22 || hour <= 3
                    drawRoundRect(
                        color = if (isLate) colors.accent else colors.textPrimary.copy(alpha = 0.75f),
                        topLeft = Offset(x, chartH - h),
                        size = Size(barW, h),
                        cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            listOf("00", "06", "12", "18", "23").forEach { tick ->
                Text(
                    text = tick,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = colors.textMuted,
                )
            }
        }
    }
}

@Composable
private fun MinimalYearBarChart(
    summaries: List<MonthSummary>,
    selectedIndex: Int,
    animKey: String,
    onSelectIndex: (Int) -> Unit,
    onDoubleTapIndex: (Int) -> Unit,
) {
    val colors = ReelPulseTheme.colors
    val reducedMotion = rememberReducedMotion()
    val haptics = LocalHapticFeedback.current
    val maxVal = max(summaries.maxOfOrNull { it.totalReels } ?: 10, 10)
    val letters = listOf("J", "F", "M", "A", "M", "J", "J", "A", "S", "O", "N", "D")

    var started by remember(animKey) { mutableStateOf(reducedMotion) }
    LaunchedEffect(animKey) { started = true }
    val progress by animateFloatAsState(
        targetValue = if (started) 1f else 0f,
        animationSpec = if (reducedMotion) snap() else ReelPulseMotion.ChartTween,
        label = "minYearBars",
    )

    Column {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp)
                .semantics { contentDescription = "12-month yearly bars" }
                .pointerInput(summaries) {
                    detectTapGestures(
                        onTap = { offset ->
                            val step = size.width.toFloat() / 12f
                            val idx = (offset.x / step).toInt().coerceIn(0, summaries.lastIndex)
                            if (idx != selectedIndex) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            onSelectIndex(idx)
                        },
                        onDoubleTap = { offset ->
                            val step = size.width.toFloat() / 12f
                            val idx = (offset.x / step).toInt().coerceIn(0, summaries.lastIndex)
                            onDoubleTapIndex(idx)
                        },
                    )
                },
        ) {
            val slotW = size.width / 12f
            val barW = (slotW * 0.44f).coerceIn(6.dp.toPx(), 12.dp.toPx())
            val chartH = size.height
            summaries.take(12).forEachIndexed { idx, s ->
                val x = idx * slotW + (slotW - barW) / 2f
                // Subtle hairline track
                drawRoundRect(
                    color = colors.dividerHairline,
                    topLeft = Offset(x, 0f),
                    size = Size(barW, chartH),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                )
                val h = ((s.totalReels.toFloat() / maxVal) * chartH * progress)
                    .coerceAtLeast(if (s.totalReels > 0 && progress > 0f) 3.dp.toPx() else 0f)
                if (h > 0f) {
                    val base = if (s.trackedDays > 0 && s.daysUnderLimit < s.trackedDays * 0.5f) {
                        colors.accent
                    } else {
                        colors.textPrimary
                    }
                    val color = if (idx == selectedIndex) base else base.copy(alpha = 0.35f)
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(x, chartH - h),
                        size = Size(barW, h),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            letters.forEachIndexed { idx, letter ->
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        text = letter,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontWeight = if (idx == selectedIndex) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = if (idx == selectedIndex) colors.textPrimary else colors.textMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun HairlineSurfaceBar(
    label: String,
    count: Int,
    total: Int,
) {
    val colors = ReelPulseTheme.colors
    val reducedMotion = rememberReducedMotion()
    val animated by animateFloatAsState(
        targetValue = (count.toFloat() / total.coerceAtLeast(1)).coerceIn(0f, 1f),
        animationSpec = if (reducedMotion) snap() else ReelPulseMotion.ChartTween,
        label = "hairlineSurface_$label",
    )

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textPrimary,
            )
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(colors.dividerHairline),
        ) {
            if (animated > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animated.coerceIn(0.01f, 1f))
                        .height(2.dp)
                        .background(colors.textPrimary),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorialMonthYearSheet(
    displayedMonth: YearMonth,
    availableYears: List<Int>,
    onSelectYearMonth: (YearMonth) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = ReelPulseTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var pickerYear by remember(displayedMonth) { mutableIntStateOf(displayedMonth.year) }
    val allYears = remember(availableYears, pickerYear) {
        val current = LocalDate.now().year
        (availableYears + listOf(current - 1, current, current + 1, pickerYear))
            .distinct()
            .sorted()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surfaceElevated,
        tonalElevation = 0.dp,
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Jump to month",
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.textPrimary,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { pickerYear -= 1 }, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous year", tint = colors.textPrimary)
                    }
                    Text(
                        text = pickerYear.toString(),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                    )
                    IconButton(onClick = { pickerYear += 1 }, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Rounded.ChevronRight, contentDescription = "Next year", tint = colors.textPrimary)
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                allYears.forEach { yr ->
                    val selected = yr == pickerYear
                    Text(
                        text = yr.toString(),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = if (selected) colors.textPrimary else colors.textMuted,
                        modifier = Modifier
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { pickerYear = yr }
                            .padding(vertical = 6.dp),
                    )
                }
            }

            HairlineDivider()

            val months = Month.entries
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (row in 0 until 4) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        for (col in 0 until 3) {
                            val month = months[row * 3 + col]
                            val ym = YearMonth.of(pickerYear, month.value)
                            val isSelected = ym == displayedMonth
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isSelected) colors.textPrimary else Color.Transparent)
                                    .clickable { onSelectYearMonth(ym) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = month.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    ),
                                    color = if (isSelected) colors.bgCanvas else colors.textPrimary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun monthDiff(from: YearMonth, to: YearMonth): Int =
    (to.year - from.year) * 12 + (to.monthValue - from.monthValue)

private fun formatWatchMin(dwellMs: Long): String {
    val secs = (dwellMs / 1000L).coerceAtLeast(0L)
    val mins = secs / 60L
    return if (mins > 0L) "${mins}m watched" else "${secs}s watched"
}
