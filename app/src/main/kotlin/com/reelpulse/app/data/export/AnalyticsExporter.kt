package com.reelpulse.app.data.export

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import com.reelpulse.app.R
import com.reelpulse.app.data.local.ReelDao
import com.reelpulse.app.domain.model.DayStatus
import com.reelpulse.app.domain.model.MonthInsights
import com.reelpulse.app.domain.model.ServiceDiagnostics
import com.reelpulse.app.service.ServiceDiagnosticsLog
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

enum class ExportFormat { JSON, CSV }

@Serializable
data class ExportPayload(
    val exportedAtIso: String,
    val totalEvents: Int,
    val totalSessions: Int,
    val sessions: List<ExportSession>,
    val events: List<ExportEvent>,
)

@Serializable
data class ExportSession(
    val sessionId: String,
    val logicalDay: String,
    val startedAtEpochMs: Long,
    val endedAtEpochMs: Long,
    val reelCount: Int,
)

@Serializable
data class ExportEvent(
    val id: Long,
    val logicalDay: String,
    val hourOfDay: Int,
    val dayOfWeekIso: Int,
    val timestampEpochMs: Long,
    val dwellMs: Long,
    val sessionId: String,
    val surfaceType: String,
)

@Singleton
class AnalyticsExporter @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val dao: ReelDao,
    private val diagnosticsLog: ServiceDiagnosticsLog = ServiceDiagnosticsLog(),
) {
    private val json = Json { prettyPrint = true }

    suspend fun buildShareIntent(format: ExportFormat): Intent = withContext(Dispatchers.IO) {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        // Retain only the most recent 2 exports so slow share targets don't race with cleanup
        exportDir.listFiles()
            ?.sortedByDescending { it.lastModified() }
            ?.drop(2)
            ?.forEach { it.delete() }

        val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
            .withZone(ZoneOffset.UTC)
            .format(Instant.now())

        val events = dao.getAllEventsForExport()
        val sessions = dao.getAllSessionsForExport()

        val (file, mimeType) = when (format) {
            ExportFormat.JSON -> {
                val payload = ExportPayload(
                    exportedAtIso = Instant.now().toString(),
                    totalEvents = events.size,
                    totalSessions = sessions.size,
                    sessions = sessions.map {
                        ExportSession(
                            sessionId = it.sessionId,
                            logicalDay = it.logicalDay,
                            startedAtEpochMs = it.startedAtEpochMs,
                            endedAtEpochMs = it.endedAtEpochMs,
                            reelCount = it.reelCount,
                        )
                    },
                    events = events.map {
                        ExportEvent(
                            id = it.id,
                            logicalDay = it.logicalDay,
                            hourOfDay = it.hourOfDay,
                            dayOfWeekIso = it.dayOfWeekIso,
                            timestampEpochMs = it.timestampEpochMs,
                            dwellMs = it.dwellMs,
                            sessionId = it.sessionId,
                            surfaceType = it.surfaceType,
                        )
                    },
                )
                val out = File(exportDir, "reelpulse-$stamp.json")
                out.writeText(json.encodeToString(payload))
                out to "application/json"
            }
            ExportFormat.CSV -> {
                val out = File(exportDir, "reelpulse-$stamp.csv")
                val sb = StringBuilder()
                sb.appendLine("id,logicalDay,hourOfDay,dayOfWeekIso,timestampEpochMs,dwellMs,sessionId,surfaceType")
                for (e in events) {
                    sb.append(e.id).append(',')
                        .append(e.logicalDay).append(',')
                        .append(e.hourOfDay).append(',')
                        .append(e.dayOfWeekIso).append(',')
                        .append(e.timestampEpochMs).append(',')
                        .append(e.dwellMs).append(',')
                        .append(e.sessionId).append(',')
                        .append(e.surfaceType).appendLine()
                }
                out.writeText(sb.toString())
                out to "text/csv"
            }
        }

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "ReelPulse Analytics Export")
            clipData = ClipData.newRawUri("ReelPulse Analytics Export", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    suspend fun buildDiagnosticsShareIntent(diagnostics: ServiceDiagnostics): Intent = withContext(Dispatchers.IO) {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
            .withZone(ZoneOffset.UTC)
            .format(Instant.now())
        val out = File(exportDir, "reelpulse-diagnostics-$stamp.txt")
        out.writeText(diagnosticsLog.formatSanitizedReport(diagnostics))
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            out,
        )
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "ReelPulse Sanitized Diagnostic Log")
            clipData = ClipData.newRawUri("ReelPulse Sanitized Diagnostic Log", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /**
     * Renders a crisp flat Monthly Attention Receipt PNG for the selected YearMonth
     * using the bundled Inter font and returns a FileProvider ACTION_SEND share intent.
     */
    suspend fun buildMonthlyReceiptShareIntent(
        insights: MonthInsights,
        isDarkTheme: Boolean,
    ): Intent = withContext(Dispatchers.IO) {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
            .withZone(ZoneOffset.UTC)
            .format(Instant.now())
        val monthSlug = insights.yearMonth.toString()
        val out = File(exportDir, "reelpulse-$monthSlug-receipt-$stamp.png")

        val totalMins = (insights.totalDwellMs / 60_000L).coerceAtLeast(0L)
        val prevLabel = insights.yearMonth.minusMonths(1).format(DateTimeFormatter.ofPattern("MMM"))
        val monthLabel = insights.yearMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
        val delta = insights.deltaPctVsPrevMonth
        val deltaText = when {
            delta == null -> "No prior month"
            delta <= 0 -> "$delta% vs $prevLabel"
            else -> "+$delta% vs $prevLabel"
        }
        val peakHourText = insights.peakHour?.let { String.format(java.util.Locale.US, "%02d:00", it) } ?: "None"

        val width = 1080
        val height = 1350
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val bgCanvas = if (isDarkTheme) Color.parseColor("#09090B") else Color.parseColor("#FAF9F7")
        val dividerColor = if (isDarkTheme) Color.parseColor("#222226") else Color.parseColor("#E5E5E0")
        val textPrimary = if (isDarkTheme) Color.parseColor("#F4F4F5") else Color.parseColor("#111113")
        val textSecondary = if (isDarkTheme) Color.parseColor("#8E8E93") else Color.parseColor("#6E6E73")
        val accent = if (isDarkTheme) Color.parseColor("#E5484D") else Color.parseColor("#D9383E")

        val interRegular = ResourcesCompat.getFont(context, R.font.inter_regular) ?: Typeface.DEFAULT
        val interSemiBold = ResourcesCompat.getFont(context, R.font.inter_semibold) ?: Typeface.DEFAULT_BOLD
        val interBold = ResourcesCompat.getFont(context, R.font.inter_bold) ?: Typeface.DEFAULT_BOLD

        canvas.drawColor(bgCanvas)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textPrimary
            typeface = interSemiBold
            textSize = 44f
        }
        canvas.drawText(monthLabel, 96f, 170f, textPaint)

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textSecondary
            typeface = interRegular
            textSize = 30f
            fontFeatureSettings = "tnum"
        }
        canvas.drawText("ReelPulse Monthly Receipt", 96f, 224f, subPaint)

        val heroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textPrimary
            typeface = interBold
            textSize = 156f
            fontFeatureSettings = "tnum"
        }
        canvas.drawText(insights.totalReels.toString(), 96f, 440f, heroPaint)
        canvas.drawText("Total reels · ${String.format(java.util.Locale.US, "%.1f", insights.dailyAvg)}/day · ${totalMins}m watched", 96f, 502f, subPaint)

        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = dividerColor
            strokeWidth = 2f
        }
        canvas.drawLine(96f, 564f, width - 96f, 564f, dividerPaint)

        fun drawRow(y: Float, value: String, label: String, valueColor: Int = textPrimary) {
            val vPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = valueColor
                typeface = interSemiBold
                textSize = 56f
                fontFeatureSettings = "tnum"
            }
            canvas.drawText(value, 96f, y, vPaint)
            canvas.drawText(label, 96f, y + 42f, subPaint)
        }

        drawRow(668f, deltaText, "Change vs previous month", if (delta != null && delta > 0) accent else textPrimary)
        drawRow(812f, peakHourText, "Peak hour · ${insights.lateNightSharePct}% late-night (22:00–03:59)")
        drawRow(956f, "${insights.daysUnderLimit} / ${insights.trackedDays}", "Tracked days under limit")

        canvas.drawLine(96f, 1038f, width - 96f, 1038f, dividerPaint)

        val barAreaTop = 1084f
        val barAreaBottom = 1200f
        val bars = insights.dailyBars
        val maxVal = (bars.maxOfOrNull { it.reelCount } ?: 1).coerceAtLeast(1)
        val slotW = (width - 192f) / bars.size.coerceAtLeast(1)
        val barW = (slotW * 0.52f).coerceAtLeast(6f)
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        bars.forEachIndexed { idx, pt ->
            val x = 96f + idx * slotW + (slotW - barW) / 2f
            val h = ((pt.reelCount.toFloat() / maxVal) * (barAreaBottom - barAreaTop))
                .coerceAtLeast(if (pt.reelCount > 0) 6f else 0f)
            if (h > 0f) {
                barPaint.color = if (pt.status == DayStatus.OVER_LIMIT) accent else textPrimary
                canvas.drawRoundRect(RectF(x, barAreaBottom - h, x + barW, barAreaBottom), 4f, 4f, barPaint)
            }
        }

        val footPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textSecondary
            typeface = interRegular
            textSize = 26f
        }
        canvas.drawText("ReelPulse · Offline & open source", 96f, 1272f, footPaint)

        out.outputStream().use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        }
        bitmap.recycle()

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            out,
        )
        Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "ReelPulse Monthly Receipt · $monthLabel")
            clipData = ClipData.newRawUri("ReelPulse Monthly Receipt", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
