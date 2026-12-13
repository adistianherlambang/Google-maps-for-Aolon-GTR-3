package com.aolon.gtr3maps.maps

import com.aolon.gtr3maps.data.TriggerReason
import com.aolon.gtr3maps.protocol.Gtr3Protocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapsNavigationParserTest {

    private fun navNotification(
        title: String? = null,
        text: String? = null,
        subText: String? = null,
        isOngoing: Boolean = true,
        category: String? = "navigation",
        packageName: String = "com.google.android.apps.maps",
        isGroupSummary: Boolean = false
    ) = RawMapsNotification(
        packageName = packageName,
        category = category,
        isOngoing = isOngoing,
        title = title,
        text = text,
        subText = subText,
        isGroupSummary = isGroupSummary
    )

    @Test
    fun `parses indonesian and english directions to verified watch arrows`() {
        val cases = listOf(
            navNotification(title = "200 m", text = "Belok kanan ke Jl. Sudirman") to Gtr3Protocol.ARROW_RIGHT,
            navNotification(title = "150 m", text = "Serong kanan menuju Tol") to Gtr3Protocol.ARROW_RIGHT,
            navNotification(title = "100 m", text = "Keep left on Exit 4") to Gtr3Protocol.ARROW_LEFT,
            navNotification(title = "50 m", text = "Ambil kiri") to Gtr3Protocol.ARROW_LEFT,
            navNotification(title = "300 m", text = "Putar balik di depan") to Gtr3Protocol.ARROW_UTURN,
            navNotification(title = "250 m", text = "Make a U-turn") to Gtr3Protocol.ARROW_UTURN,
            navNotification(title = "1.2 km", text = "Lurus terus") to Gtr3Protocol.ARROW_STRAIGHT,
            navNotification(title = "800 m", text = "Continue straight on Main St") to Gtr3Protocol.ARROW_STRAIGHT,
            navNotification(title = "Tiba di tujuan", text = "Tujuan di sebelah kanan") to Gtr3Protocol.ARROW_ARRIVED,
            navNotification(title = "Arrived at destination", text = "Your destination is on the left") to Gtr3Protocol.ARROW_ARRIVED
        )

        for ((raw, expectedArrow) in cases) {
            val parsed = MapsNavigationParser.parse(raw)
            assertNotNull("Expected valid parse for ${raw.text}", parsed)
            assertEquals(expectedArrow, parsed!!.arrow)
        }
    }

    @Test
    fun `parses metric and imperial distances and normalizes nbsp`() {
        val nbspKm = MapsNavigationParser.parse(
            navNotification(title = "1,2\u00A0km", text = "Lurus di Jl. Thamrin")
        )!!
        assertEquals(1200, nbspKm.distanceMeters)
        assertEquals("1.2 km", nbspKm.distanceDisplay)
        assertEquals("↑ 1.2 km Lurus di Jl. Thamrin", nbspKm.watchText)

        val feet = MapsNavigationParser.parse(
            navNotification(title = "500 ft", text = "Turn right onto Broadway")
        )!!
        assertEquals(152, feet.distanceMeters)
        assertEquals("500 ft", feet.distanceDisplay)
        assertTrue(feet.watchText.startsWith("→ 500 ft"))
    }

    @Test
    fun `ignores non navigation and offline download notifications`() {
        assertNull(
            MapsNavigationParser.parse(
                navNotification(packageName = "com.whatsapp", title = "Turn right", text = "50 m")
            )
        )
        assertNull(
            MapsNavigationParser.parse(
                navNotification(isOngoing = false, category = null, title = "Traffic nearby", text = "10 min")
            )
        )
        assertNull(
            MapsNavigationParser.parse(
                navNotification(isGroupSummary = true, title = "200 m", text = "Turn right")
            )
        )
        assertNull(
            MapsNavigationParser.parse(
                navNotification(title = "Downloading offline map", text = "45%", category = null)
            )
        )
    }

    @Test
    fun `eta changes in subText do not trigger 0x04 vibration`() {
        var nowMs = 10_000L
        val engine = BridgeTriggerEngine(clockMs = { nowMs })

        val first = MapsNavigationParser.parse(
            navNotification(title = "1.5 km", text = "Lurus di Jl. Sudirman", subText = "15 mnt (5,2 km)")
        )!!
        val d1 = engine.onNavigationUpdate(first)
        assertNotNull(d1)
        assertEquals(0x04, d1!!.appId)
        assertEquals(TriggerReason.TURN, d1.reason)

        nowMs += 60_000L
        val etaTick = MapsNavigationParser.parse(
            navNotification(title = "1.1 km", text = "Lurus di Jl. Sudirman", subText = "14 mnt (4,8 km)")
        )!!
        assertNull(engine.onNavigationUpdate(etaTick))
    }

    @Test
    fun `triggers 0x04 on 200m and 50m thresholds without jitter re-buzz and 0xA6 after 2 minutes`() {
        var nowMs = 1_000L
        val engine = BridgeTriggerEngine(clockMs = { nowMs })

        // 1. Initial maneuver at 500m -> 0x04 TURN
        val p500 = MapsNavigationParser.parse(navNotification("500 m", "Belok kanan ke Jl. Asia"))!!
        val d1 = engine.onNavigationUpdate(p500)!!
        assertEquals(0x04, d1.appId)
        assertEquals(TriggerReason.TURN, d1.reason)

        // 2. 300m still >200m -> no send
        nowMs += 5_000L
        assertNull(
            engine.onNavigationUpdate(
                MapsNavigationParser.parse(navNotification("300 m", "Belok kanan ke Jl. Asia"))!!
            )
        )

        // 3. Cross <= 200m -> 0x04 NEAR_200M
        nowMs += 5_000L
        val d2 = engine.onNavigationUpdate(
            MapsNavigationParser.parse(navNotification("190 m", "Belok kanan ke Jl. Asia"))!!
        )!!
        assertEquals(0x04, d2.appId)
        assertEquals(TriggerReason.NEAR_200M, d2.reason)

        // 4. GPS bounce back to 210m then 185m -> no double-buzz
        nowMs += 3_000L
        assertNull(
            engine.onNavigationUpdate(
                MapsNavigationParser.parse(navNotification("210 m", "Belok kanan ke Jl. Asia"))!!
            )
        )
        nowMs += 3_000L
        assertNull(
            engine.onNavigationUpdate(
                MapsNavigationParser.parse(navNotification("185 m", "Belok kanan ke Jl. Asia"))!!
            )
        )

        // 5. Cross <= 50m -> 0x04 NEAR_50M
        nowMs += 5_000L
        val d3 = engine.onNavigationUpdate(
            MapsNavigationParser.parse(navNotification("45 m", "Belok kanan ke Jl. Asia"))!!
        )!!
        assertEquals(0x04, d3.appId)
        assertEquals(TriggerReason.NEAR_50M, d3.reason)

        // 6. New straight segment at 3.2 km -> 0x04 TURN
        nowMs += 5_000L
        val straight32 = MapsNavigationParser.parse(navNotification("3.2 km", "Lurus di Tol"))!!
        val d4 = engine.onNavigationUpdate(straight32)!!
        assertEquals(0x04, d4.appId)
        assertEquals(TriggerReason.TURN, d4.reason)

        // 7. Debounce identical callback within 2s
        nowMs += 500L
        assertNull(engine.onNavigationUpdate(straight32))

        // 8. Distance shrinks silently on highway; 119s is too early for 2-min update
        nowMs += 118_500L // total 119_000ms since d4
        val straight18 = MapsNavigationParser.parse(navNotification("1.8 km", "Lurus di Tol"))!!
        assertNull(engine.onNavigationUpdate(straight18))
        assertNull(engine.onRoutineTimerTick())

        // 9. At 120s elapsed -> 0xA6 ROUTINE_2M with latest text
        nowMs += 1_500L
        val d5 = engine.onRoutineTimerTick()!!
        assertEquals(0xA6, d5.appId)
        assertEquals(TriggerReason.ROUTINE_2M, d5.reason)
        assertEquals("↑ 1.8 km Lurus di Tol", d5.text)

        // 10. Arrived stops further 2-minute 0xA6 repeats
        nowMs += 10_000L
        val arrived = MapsNavigationParser.parse(navNotification("Tiba di tujuan", "Sampai"))!!
        val d6 = engine.onNavigationUpdate(arrived)!!
        assertEquals(0x04, d6.appId)
        assertEquals('✓', arrived.arrow)
        nowMs += 130_000L
        assertNull(engine.onRoutineTimerTick())
    }
}
