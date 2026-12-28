package com.rhazenz0.f1info.data.wec

import com.rhazenz0.f1info.data.timing.TrackOutline
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Where every car was at any moment of a session, rebuilt from lap and timing-loop times.
 * Each lap's line-crossing time is exact; inside a lap, cars move between the timing loops.
 */
class WecReplay(private val data: WecSessionData) {

    data class Car(
        val number: String,
        val carClass: String,
        /** Laps completed plus the fraction of the current lap. */
        val distance: Double,
        val lapFraction: Double,
        val position: Int,
        val classPosition: Int,
        val inPit: Boolean,
        val driver: String,
    )

    /** Typical share of a lap (by time) at which each timing loop is reached. */
    private val loopFractions: Map<String, Double> = run {
        val samples = HashMap<String, MutableList<Double>>()
        data.laps.values.flatten().filter { it.lapTime != null && !it.pitIn && it.flag == "GF" && it.pitTime == null }
            .forEach { lap -> lap.loops.forEach { l -> samples.getOrPut(l.name) { mutableListOf() }.add(l.elapsed / lap.lapTime!!) } }
        samples.mapValues { (_, v) -> v.sorted()[v.size / 2].coerceIn(0.0, 1.0) }
    }

    /** Race start: the end of each car's first lap minus that lap's time. */
    val startSeconds: Double = data.laps.values.mapNotNull { l -> l.firstOrNull()?.let { f -> f.elapsed?.minus(f.lapTime ?: 0.0) } }
        .minOrNull()?.coerceAtLeast(0.0) ?: 0.0

    val endSeconds: Double = data.laps.values.mapNotNull { it.lastOrNull()?.elapsed }.maxOrNull() ?: 0.0

    private val ends: Map<String, DoubleArray> = data.laps.mapValues { (_, l) -> l.map { it.elapsed ?: Double.NaN }.toDoubleArray() }

    /** [timeOnLap] orders cars on the same distance: whoever got there first is ahead. */
    private class Raw(val number: String, val distance: Double, val lap: WecLap, val inPit: Boolean, val timeOnLap: Double)

    fun at(t: Double): List<Car> {
        val raw = data.laps.mapNotNull { (number, laps) ->
            val e = ends.getValue(number)
            val done = e.count { !it.isNaN() && it <= t }
            val first = laps.firstOrNull() ?: return@mapNotNull null
            if (done == 0 && t < (first.elapsed ?: 0.0) - (first.lapTime ?: 0.0)) return@mapNotNull null
            if (done >= laps.size) {
                // Finished or retired: shown at the line for a few minutes, then dropped.
                if (t - (laps.last().elapsed ?: 0.0) > 300) return@mapNotNull null
                return@mapNotNull Raw(number, laps.size.toDouble(), laps.last(), false, laps.last().elapsed ?: 0.0)
            }
            val lap = laps[done]
            val start = if (done == 0) (lap.elapsed ?: 0.0) - (lap.lapTime ?: 0.0) else (laps[done - 1].elapsed ?: 0.0)
            val inLap = t - start
            // A lap that follows a stop carries the time spent in the pit lane at its start.
            val inPit = lap.pitTime != null && inLap < lap.pitTime
            Raw(number, done + fraction(lap, inLap), lap, inPit, 0.0)
        }.sortedWith(compareByDescending<Raw> { it.distance }.thenBy { it.timeOnLap })

        val classCounter = HashMap<String, Int>()
        return raw.mapIndexed { i, r ->
            val cls = data.classOf(r.number)
            val classPos = (classCounter[cls] ?: 0) + 1
            classCounter[cls] = classPos
            Car(
                number = r.number,
                carClass = cls,
                distance = r.distance,
                lapFraction = r.distance - kotlin.math.floor(r.distance),
                position = i + 1,
                classPosition = classPos,
                inPit = r.inPit,
                driver = r.lap.driverName,
            )
        }
    }

    /**
     * Official-style order at race time [t]: by laps completed, then by who completed their
     * last lap first. This is how hourly classifications are drawn up, and it does not jump
     * around while cars are in the middle of a lap.
     */
    fun standings(t: Double): List<String> =
        data.laps.mapNotNull { (number, laps) ->
            val e = ends.getValue(number)
            val done = e.count { !it.isNaN() && it <= t }
            if (done == 0) null else Triple(number, done, e[done - 1])
        }.sortedWith(compareByDescending<Triple<String, Int, Double>> { it.second }.thenBy { it.third }).map { it.first }

    /** Lap fraction reached [seconds] into [lap], using its timing loops where available. */
    internal fun fraction(lap: WecLap, seconds: Double): Double {
        val total = lap.lapTime ?: return 0.0
        if (total <= 0) return 0.0
        var prevT = 0.0
        var prevF = 0.0
        for (loop in lap.loops) {
            val f = loopFractions[loop.name] ?: continue
            if (loop.elapsed <= prevT || f < prevF) continue
            if (seconds <= loop.elapsed) {
                return (prevF + (f - prevF) * ((seconds - prevT) / (loop.elapsed - prevT))).coerceIn(0.0, 0.999)
            }
            prevT = loop.elapsed
            prevF = f
        }
        val rest = total - prevT
        val tail = if (rest > 0) (seconds - prevT) / rest else 1.0
        return (prevF + (1.0 - prevF) * tail).coerceIn(0.0, 0.999)
    }

    companion object {
        /** F1 circuit outlines that match WEC venues, by circuit key in the outline service. */
        fun circuitKeyFor(event: String): Int? {
            val e = event.uppercase()
            return when {
                "IMOLA" in e -> 6
                "SPA" in e -> 7
                "AMERICAS" in e || "AUSTIN" in e -> 9
                "SAO PAULO" in e || "INTERLAGOS" in e || "SÃO PAULO" in e -> 14
                "BARCELONA" in e || "CATALUNYA" in e -> 15
                "MONZA" in e -> 39
                "BAHRAIN" in e || "SAKHIR" in e -> 63
                "QATAR" in e || "LUSAIL" in e || "LOSAIL" in e -> 150
                "SILVERSTONE" in e -> 2
                "SHANGHAI" in e -> 49
                "MEXICO" in e -> 65
                else -> null
            }
        }

        /** A stadium-shaped ring, for circuits without an outline (such as Le Mans). */
        fun ringOutline(): TrackOutline {
            val xs = ArrayList<Float>(); val ys = ArrayList<Float>()
            val straight = 600f; val r = 300f
            // Start/finish on the right of the bottom straight, running clockwise in screen terms.
            for (i in 0..40) { xs += straight / 2 - straight * i / 40; ys += -r }
            for (i in 1..40) { val a = -PI / 2 - PI * i / 40; xs += (-straight / 2 + r * cos(a)).toFloat(); ys += (r * sin(a)).toFloat() }
            for (i in 1..40) { xs += -straight / 2 + straight * i / 40; ys += r }
            for (i in 1..39) { val a = PI / 2 - PI * i / 40; xs += (straight / 2 + r * cos(a)).toFloat(); ys += (r * sin(a)).toFloat() }
            return TrackOutline(xs.toFloatArray(), ys.toFloatArray())
        }
    }
}
