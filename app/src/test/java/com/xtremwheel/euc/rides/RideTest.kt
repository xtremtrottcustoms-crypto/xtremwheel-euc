package com.xtremwheel.euc.rides

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.StringWriter

class RideTest {
    /** ~111 m par 0.001° de latitude. */
    private fun pt(i: Int, seg: Int = 0, alt: Double = 100.0, kmh: Float = 20f, t0: Long = 1_700_000_000_000L) =
        RidePoint(t0 + i * 20_000L, 45.0 + i * 0.001, 5.0, alt, kmh, segment = seg)

    @Test
    fun `distance haversine d'un millieme de degre de latitude`() {
        assertThat(RideMath.distance(45.0, 5.0, 45.001, 5.0)).isWithin(0.5).of(111.2)
    }

    @Test
    fun `statistiques distance duree et vitesse moyenne`() {
        val s = RideMath.stats((0..10).map { pt(it) })
        assertThat(s.pointCount).isEqualTo(11)
        assertThat(s.distanceM).isWithin(5.0).of(1112.0)
        assertThat(s.durationMs).isEqualTo(200_000L)
        assertThat(s.movingMs).isEqualTo(200_000L)
        assertThat(s.avgMovingKmh).isWithin(0.5).of(20.0)
        assertThat(s.maxKmh).isEqualTo(20.0)
        assertThat(s.hasTelemetry).isFalse()
    }

    @Test
    fun `pas de distance ni de temps entre deux segments (pause)`() {
        val a = (0..5).map { pt(it, seg = 0) }
        // Reprise 10 minutes plus tard, 5 km plus loin : ne doit pas compter.
        val b = (0..5).map { pt(it, seg = 1, t0 = 1_700_000_600_000L).copy(lat = 45.05 + it * 0.001) }
        val s = RideMath.stats(a + b)
        assertThat(s.distanceM).isWithin(5.0).of(2 * 556.0)
        assertThat(s.durationMs).isEqualTo(200_000L)
    }

    @Test
    fun `denivele filtre le bruit du GPS`() {
        val alts = listOf(100.0, 101.0, 99.5, 100.5, 106.0, 112.0, 111.0, 104.0)
        val s = RideMath.stats(alts.mapIndexed { i, a -> pt(i, alt = a) })
        assertThat(s.elevationGainM).isWithin(0.01).of(12.0)
        assertThat(s.elevationLossM).isWithin(0.01).of(8.0)
        assertThat(s.minAlt).isEqualTo(99.5)
        assertThat(s.maxAlt).isEqualTo(112.0)
    }

    @Test
    fun `fichier relu a l'identique, lignes abimees ignorees`() {
        val p = pt(3).copy(wheelKmh = 21.5f, pwm = 42.0f, battery = 77, voltage = 84.12f)
        val w = RideWaypoint(1_700_000_000_000L, 45.1, 5.2, "Café, pause")
        val lines = sequenceOf(RideCodec.pointLine(pt(1)), RideCodec.pointLine(p), RideCodec.waypointLine(w), "p,17000,45.0")
        val data = RideCodec.parse(lines)
        assertThat(data.points).hasSize(2)
        assertThat(data.points[1].wheelKmh).isEqualTo(21.5f)
        assertThat(data.points[1].battery).isEqualTo(77)
        assertThat(data.points[0].pwm.isNaN()).isTrue()
        assertThat(data.waypoints.single().label).isEqualTo("Café  pause")
        assertThat(RideMath.stats(data.points).hasTelemetry).isTrue()
    }

    @Test
    fun `resume relu a l'identique`() {
        val summary = RideSummary("20261205_143000", "Balade = bords du lac", RideMath.stats((0..4).map { pt(it) }), 2)
        val back = RideCodec.readMeta(summary.id, RideCodec.writeMeta(summary))!!
        assertThat(back.name).isEqualTo(summary.name)
        assertThat(back.waypointCount).isEqualTo(2)
        assertThat(back.stats.pointCount).isEqualTo(5)
        assertThat(back.stats.distanceM).isWithin(0.1).of(summary.stats.distanceM)
        assertThat(RideCodec.readMeta("x", "name=abc")).isNull()
    }

    @Test
    fun `export GPX un segment par portion et repères`() {
        val data = RideData((0..2).map { pt(it) } + (0..1).map { pt(it, seg = 1) },
            listOf(RideWaypoint(1_700_000_000_000L, 45.0, 5.0, "A & B")))
        val out = StringWriter()
        RideGpx.write("Test <1>", data, out)
        val gpx = out.toString()
        assertThat(Regex("<trkseg>").findAll(gpx).count()).isEqualTo(2)
        assertThat(Regex("<trkpt ").findAll(gpx).count()).isEqualTo(5)
        assertThat(gpx).contains("<name>A &amp; B</name>")
        assertThat(gpx).contains("<name>Test &lt;1&gt;</name>")
        assertThat(gpx).contains("<time>2023-11-14T22:13:20Z</time>")
    }

    @Test
    fun `vitesse roue prioritaire pour le temps en mouvement et le max`() {
        // Roue à l'arrêt mais GPS qui dérive de 111 m en 20 s : pas « en mouvement ».
        val stopped = (0..3).map { pt(it).copy(wheelKmh = 0f, gpsKmh = 20f) }
        val s = RideMath.stats(stopped)
        assertThat(s.movingMs).isEqualTo(0L)
        assertThat(s.hasTelemetry).isTrue()
        val rolling = (0..3).map { pt(it).copy(wheelKmh = 31f, gpsKmh = 20f) }
        val r = RideMath.stats(rolling)
        assertThat(r.movingMs).isEqualTo(60_000L)
        assertThat(r.topKmh).isEqualTo(31.0)
        assertThat(RideMath.stats((0..3).map { pt(it) }).topKmh).isEqualTo(20.0)
    }

    @Test
    fun `distance cumulee sans saut entre deux segments`() {
        val pts = (0..2).map { pt(it) } + (0..1).map { pt(it, seg = 1).copy(lat = 46.0 + it * 0.001) }
        val c = RideMath.cumulativeDistance(pts)
        assertThat(c[0]).isEqualTo(0.0)
        assertThat(c[2]).isWithin(1.0).of(222.4)
        assertThat(c[3]).isEqualTo(c[2])
        assertThat(c[4]).isWithin(1.0).of(333.6)
    }

    @Test
    fun `roue et journal relus dans le resume`() {
        val s = RideSummary("id", "Sortie", RideMath.stats((0..2).map { pt(it) }), 0,
            wheel = "Begode Master", logFile = "2026_12_05_10_00_00.csv")
        val back = RideCodec.readMeta(s.id, RideCodec.writeMeta(s))!!
        assertThat(back.wheel).isEqualTo("Begode Master")
        assertThat(back.logFile).isEqualTo("2026_12_05_10_00_00.csv")
        assertThat(RideCodec.readMeta("x", RideCodec.writeMeta(s.copy(wheel = "", logFile = "")))!!.wheel).isEmpty()
    }

    private fun ride(id: String, start: Long, km: Double, wheel: String = "", top: Double = 30.0, gain: Double = 0.0) =
        RideSummary(id, id, RideStats(start, start + 3_600_000, 3_600_000, 3_000_000, km * 1000, top,
            gain, 0.0, 0.0, 0.0, 10, -1.0, -1.0, -1, -1), 0, wheel = wheel)

    @Test
    fun `totaux par periode, records et kilometres par roue`() {
        val utc = java.util.TimeZone.getTimeZone("UTC")
        // Samedi 5 décembre 2026, 12:00 UTC.
        val now = 1_796_472_000_000L
        val monday = RideTotals.periodStart(RidePeriod.WEEK, now, utc)
        assertThat(java.util.Calendar.getInstance(utc).apply { timeInMillis = monday }.get(java.util.Calendar.DAY_OF_WEEK))
            .isEqualTo(java.util.Calendar.MONDAY)
        assertThat(now - monday).isLessThan(7 * 86_400_000L)
        val rides = listOf(
            ride("a", now - 3_600_000, 20.0, "Master", top = 55.0),
            ride("b", now - 20 * 86_400_000L, 50.0, "Master", gain = 300.0),
            ride("c", now - 2 * 86_400_000L, 10.0),
        )
        assertThat(RideTotals.totals(rides, monday).count).isEqualTo(2)
        assertThat(RideTotals.totals(rides).distanceM).isEqualTo(80_000.0)
        val rec = RideTotals.records(rides)
        assertThat(rec.longest!!.id).isEqualTo("b")
        assertThat(rec.fastest!!.id).isEqualTo("a")
        assertThat(rec.mostClimb!!.id).isEqualTo("b")
        val wheels = RideTotals.perWheel(rides)
        assertThat(wheels.first().first).isEqualTo("Master")
        assertThat(wheels.first().second.distanceM).isEqualTo(70_000.0)
        assertThat(RideTotals.distanceFor(rides, "Master")).isEqualTo(70_000.0)
    }

    @Test
    fun `rappels d'entretien relus et echeance`() {
        val items = listOf(MaintenanceItem("1", "Pression | pneus", 200.0, "", 100.0),
            MaintenanceItem("2", "Pneu", 3000.0, "Master", 0.0))
        val back = MaintenanceCodec.decode(MaintenanceCodec.encode(items))
        assertThat(back).isEqualTo(items)
        assertThat(back[0].sinceKm(250.0)).isEqualTo(150.0)
        assertThat(back[0].isDue(250.0)).isFalse()
        assertThat(back[0].isDue(300.0)).isTrue()
        assertThat(MaintenanceCodec.decode("abimé")).isEmpty()
    }

    @Test
    fun `couleur du theme inchangee pour le trace`() {
        assertThat(TrackColors.colorFor(TrackColorMode.THEME, pt(0), 0x12345678)).isEqualTo(0x12345678)
    }
}
