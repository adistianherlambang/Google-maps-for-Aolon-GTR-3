package com.aolon.gtr3maps.maps

import com.aolon.gtr3maps.data.TriggerReason
import com.aolon.gtr3maps.protocol.Gtr3Protocol

enum class DistanceBucket(val order: Int) {
    FAR(0),
    NEAR_200(1),
    NEAR_50(2)
}

data class TriggerDecision(
    val appId: Int,
    val reason: TriggerReason,
    val text: String
)

class BridgeTriggerEngine(
    private val clockMs: () -> Long,
    private val debounceMs: Long = DEFAULT_DEBOUNCE_MS,
    private val routineIntervalMs: Long = DEFAULT_ROUTINE_INTERVAL_MS
) {
    private var activeNav: ParsedNavigation? = null
    private var lastSentManeuver: String? = null
    private var lastSentBucket: DistanceBucket? = null
    private var lastSentText: String? = null
    private var lastSendElapsedMs: Long? = null
    private var arrivedSentForTrip: Boolean = false

    @Synchronized
    fun onNavigationUpdate(nav: ParsedNavigation): TriggerDecision? {
        val now = clockMs()
        val bucket = bucketFor(nav.distanceMeters)
        activeNav = nav

        val maneuverChanged = lastSentManeuver == null || nav.normalizedManeuver != lastSentManeuver
        if (maneuverChanged) {
            if (isRapidDuplicate(nav.watchText, now)) {
                return null
            }
            return commitDecision(
                appId = Gtr3Protocol.APP_ID_OTHERS_VIBRATE,
                reason = TriggerReason.TURN,
                nav = nav,
                bucket = bucket,
                now = now
            )
        }

        val previousBucket = lastSentBucket ?: DistanceBucket.FAR
        // Monotonic bucket progression prevents GPS distance jitter around 200m/50m from re-buzzing.
        if (bucket.order > previousBucket.order) {
            if (isRapidDuplicate(nav.watchText, now)) {
                return null
            }
            val reason = when (bucket) {
                DistanceBucket.NEAR_50 -> TriggerReason.NEAR_50M
                DistanceBucket.NEAR_200 -> TriggerReason.NEAR_200M
                DistanceBucket.FAR -> TriggerReason.TURN
            }
            return commitDecision(
                appId = Gtr3Protocol.APP_ID_OTHERS_VIBRATE,
                reason = reason,
                nav = nav,
                bucket = bucket,
                now = now
            )
        }

        val lastSent = lastSendElapsedMs
        if (!arrivedSentForTrip && lastSent != null && now - lastSent >= routineIntervalMs) {
            lastSendElapsedMs = now
            lastSentText = nav.watchText
            return TriggerDecision(
                appId = Gtr3Protocol.APP_ID_GOOGLE_MAPS_SILENT,
                reason = TriggerReason.ROUTINE_2M,
                text = nav.watchText
            )
        }

        return null
    }

    @Synchronized
    fun onRoutineTimerTick(): TriggerDecision? {
        val nav = activeNav ?: return null
        if (arrivedSentForTrip) return null
        val lastSent = lastSendElapsedMs ?: return null
        val now = clockMs()
        if (now - lastSent < routineIntervalMs) return null

        lastSendElapsedMs = now
        lastSentText = nav.watchText
        return TriggerDecision(
            appId = Gtr3Protocol.APP_ID_GOOGLE_MAPS_SILENT,
            reason = TriggerReason.ROUTINE_2M,
            text = nav.watchText
        )
    }

    @Synchronized
    fun onBleReconnected(): TriggerDecision? {
        val nav = activeNav ?: return null
        val now = clockMs()
        val bucket = bucketFor(nav.distanceMeters)
        val missedAlert = lastSentManeuver != nav.normalizedManeuver ||
            (lastSentBucket != null && bucket.order > lastSentBucket!!.order)

        if (missedAlert) {
            return commitDecision(
                appId = Gtr3Protocol.APP_ID_OTHERS_VIBRATE,
                reason = TriggerReason.RECONNECT_SYNC,
                nav = nav,
                bucket = bucket,
                now = now
            )
        }

        if (arrivedSentForTrip) return null
        lastSendElapsedMs = now
        lastSentText = nav.watchText
        return TriggerDecision(
            appId = Gtr3Protocol.APP_ID_GOOGLE_MAPS_SILENT,
            reason = TriggerReason.RECONNECT_SYNC,
            text = nav.watchText
        )
    }

    @Synchronized
    fun onNavigationRemoved() {
        activeNav = null
        lastSentManeuver = null
        lastSentBucket = null
        lastSentText = null
        lastSendElapsedMs = null
        arrivedSentForTrip = false
    }

    @Synchronized
    fun hasActiveNavigation(): Boolean = activeNav != null && !arrivedSentForTrip

    @Synchronized
    fun currentPreview(): String? = activeNav?.watchText

    private fun isRapidDuplicate(watchText: String, now: Long): Boolean {
        val last = lastSendElapsedMs ?: return false
        return lastSentText == watchText && (now - last) < debounceMs
    }

    private fun commitDecision(
        appId: Int,
        reason: TriggerReason,
        nav: ParsedNavigation,
        bucket: DistanceBucket,
        now: Long
    ): TriggerDecision {
        lastSentManeuver = nav.normalizedManeuver
        lastSentBucket = bucket
        lastSentText = nav.watchText
        lastSendElapsedMs = now
        arrivedSentForTrip = nav.arrow == Gtr3Protocol.ARROW_ARRIVED
        return TriggerDecision(appId = appId, reason = reason, text = nav.watchText)
    }

    companion object {
        const val DEFAULT_DEBOUNCE_MS = 2_000L
        const val DEFAULT_ROUTINE_INTERVAL_MS = 120_000L

        fun bucketFor(distanceMeters: Int?): DistanceBucket {
            return when {
                distanceMeters == null -> DistanceBucket.FAR
                distanceMeters <= 50 -> DistanceBucket.NEAR_50
                distanceMeters <= 200 -> DistanceBucket.NEAR_200
                else -> DistanceBucket.FAR
            }
        }
    }
}
