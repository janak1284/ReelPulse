package com.reelpulse.app.service

import com.reelpulse.app.domain.model.DiagnosticTransition
import com.reelpulse.app.domain.model.ServiceDiagnostics
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Opt-in, local-only bounded ring buffer recording the last 200 sanitized engine state
 * transitions (classifier hit/miss reason, cold-start retries, dwell commits, session bounds).
 * Never captures usernames, captions, URLs, or arbitrary screen text.
 */
@Singleton
class ServiceDiagnosticsLog @Inject constructor() {

    private val lock = Any()
    private val buffer = ArrayDeque<DiagnosticTransition>(MAX_ENTRIES)

    @Volatile
    var isEnabled: Boolean = false
        private set

    private val _recentTransitions = MutableStateFlow<List<DiagnosticTransition>>(emptyList())
    val recentTransitions: StateFlow<List<DiagnosticTransition>> = _recentTransitions.asStateFlow()

    fun setEnabled(enabled: Boolean) {
        isEnabled = enabled
        if (!enabled) {
            clear()
        }
    }

    fun record(
        eventType: String,
        detail: String,
        timestampEpochMs: Long = System.currentTimeMillis(),
    ) {
        if (!isEnabled) return
        val sanitizedDetail = detail
            .replace(Regex("[\\r\\n\\t]+"), " ")
            .trim()
            .take(MAX_DETAIL_LENGTH)
        val entry = DiagnosticTransition(
            timestampEpochMs = timestampEpochMs,
            eventType = eventType.take(MAX_TYPE_LENGTH),
            detail = sanitizedDetail,
        )
        synchronized(lock) {
            if (buffer.size >= MAX_ENTRIES) {
                buffer.removeFirst()
            }
            buffer.addLast(entry)
            _recentTransitions.value = buffer.toList()
        }
    }

    fun snapshot(
        accessibilityEnabled: Boolean,
        lastEventEpochMs: Long?,
        trackedEventCountTotal: Long,
        batteryHealth: BatteryHealthStatus,
    ): ServiceDiagnostics = ServiceDiagnostics(
        accessibilityEnabled = accessibilityEnabled,
        lastEventEpochMs = lastEventEpochMs,
        trackedEventCountTotal = trackedEventCountTotal,
        hasInternetPermission = false,
        hasBackgroundSchedulers = false,
        isLoggingEnabled = isEnabled,
        isIgnoringBatteryOptimizations = batteryHealth.isIgnoringBatteryOptimizations,
        oemLabel = batteryHealth.oemLabel,
        recentTransitions = synchronized(lock) { buffer.toList() },
    )

    fun formatSanitizedReport(diagnostics: ServiceDiagnostics): String = buildString {
        appendLine("ReelPulse Sanitized Diagnostic Log")
        appendLine("exported_at=${ISO_FMT.format(Instant.now())}")
        appendLine("accessibility_enabled=${diagnostics.accessibilityEnabled}")
        appendLine("battery_unrestricted=${diagnostics.isIgnoringBatteryOptimizations}")
        appendLine("oem=${diagnostics.oemLabel}")
        appendLine("total_events=${diagnostics.trackedEventCountTotal}")
        appendLine("last_ig_event_ms=${diagnostics.lastEventEpochMs ?: "none"}")
        appendLine("internet_permission=${diagnostics.hasInternetPermission}")
        appendLine("logging_enabled=${diagnostics.isLoggingEnabled}")
        appendLine("transition_count=${diagnostics.recentTransitions.size}")
        appendLine("---")
        diagnostics.recentTransitions.forEach { t ->
            append(ISO_FMT.format(Instant.ofEpochMilli(t.timestampEpochMs)))
            append(" | ")
            append(t.eventType)
            append(" | ")
            appendLine(t.detail)
        }
    }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            _recentTransitions.value = emptyList()
        }
    }

    companion object {
        const val MAX_ENTRIES = 200
        private const val MAX_TYPE_LENGTH = 32
        private const val MAX_DETAIL_LENGTH = 120
        private val ISO_FMT = DateTimeFormatter.ISO_INSTANT.withZone(ZoneOffset.UTC)

        const val EVT_CLASSIFY_HIT = "CLASSIFY_HIT"
        const val EVT_CLASSIFY_MISS = "CLASSIFY_MISS"
        const val EVT_COLD_START_RETRY = "COLD_START_RETRY"
        const val EVT_DWELL_SCHEDULED = "DWELL_SCHEDULED"
        const val EVT_DWELL_COMMIT = "DWELL_COMMIT"
        const val EVT_DWELL_CANCELLED = "DWELL_CANCELLED"
        const val EVT_BACK_SCROLL_DEDUPE = "BACK_SCROLL_DEDUPE"
        const val EVT_SESSION_START = "SESSION_START"
        const val EVT_SESSION_END = "SESSION_END"
        const val EVT_CACHE_INVALIDATED = "CACHE_INVALIDATED"
        const val EVT_DAY_ROLLOVER = "DAY_ROLLOVER"
    }
}
