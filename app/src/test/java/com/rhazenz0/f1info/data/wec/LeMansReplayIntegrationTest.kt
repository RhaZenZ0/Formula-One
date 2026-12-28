package com.rhazenz0.f1info.data.wec

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.URLDecoder

/**
 * Loads the real 2026 Le Mans 24 Hours files. Runs only when WEC_FEED_DIR holds the season
 * manifest (wec2026.json) and the final-hour race CSVs.
 */
class LeMansReplayIntegrationTest {
    private val dir = System.getenv("WEC_FEED_DIR")?.let(::File)

    private fun client() = AlKamelClient { url, _ ->
        val name = URLDecoder.decode(url.substringAfterLast('/'), "UTF-8").replace(' ', '_')
        File(dir, name).takeIf { it.exists() }?.readText()
    }

    @Test
    fun replaysLeMans() = runBlocking {
        assumeTrue(dir != null && File(dir, "wec2026.json").exists())
        val events = client().parseEvents("2026", File(dir, "wec2026.json").readText())
        println("2026 events: ${events.map { it.name }}")
        assertEquals(8, events.size)
        val leMans = events.single { it.name == "Le Mans" }
        val race = leMans.sessions.single { it.series == "FIA WEC" && it.name == "Race" }
        assertTrue(race.analysisUrl!!.contains("AnalysisEnduranceWithSections"))

        val t0 = System.currentTimeMillis()
        val data = client().load(race, immutable = true)
        println("Loaded ${data.laps.values.sumOf { it.size }} laps in ${System.currentTimeMillis() - t0} ms")
        assertEquals(62, data.classification.size)
        assertEquals(listOf("HYPERCAR", "LMP2", "LMGT3"), data.classes)
        assertEquals(381, data.laps.getValue("7").size)
        assertEquals(20163, data.laps.values.sumOf { it.size })
        assertTrue(data.weather.size > 1000)
        val stints = data.stints("7")
        assertEquals(setOf("Mike CONWAY", "Kamui KOBAYASHI", "Nyck DE VRIES"), stints.map { it.driverName }.toSet())
        assertTrue(data.pitStops().count { it.number == "7" } in 25..40)

        val replay = WecReplay(data)
        // At the finish the replay order must match the official classification.
        val end = replay.at(replay.endSeconds)
        val classified = data.classification.filter { it.status == "Classified" }.take(10).map { it.number }
        assertEquals(classified, end.take(10).map { it.number })

        // Mid-race: everyone running is on track, positions are 1..n and class positions restart per class.
        val mid = replay.at(replay.startSeconds + 12 * 3600)
        println("Hour 12 leader: #${mid.first().number}, cars running ${mid.size}, in pits ${mid.count { it.inPit }}")
        assertEquals((1..mid.size).toList(), mid.map { it.position })
        assertTrue(mid.all { it.lapFraction in 0.0..1.0 })
        assertEquals(1, mid.first { it.carClass == "LMGT3" }.classPosition)

        // Against the official standings published at hours 6, 12 and 18.
        for (hour in listOf(6, 12, 18)) {
            val file = File(dir, "03_Classification_Race_Hour_$hour.CSV")
            if (!file.exists()) continue
            val official = client().parseClassification(file.readText())
            val leaderTime = WecTime.seconds(official.first().totalTime)!!
            val replayed = replay.at(leaderTime + 1.0)
            val top = official.take(10).map { it.number }
            val mine = replayed.take(10).map { it.number }
            val samePlace = top.zip(mine).count { (a, b) -> a == b }
            println("Hour $hour official top 10: $top")
            println("Hour $hour replay   top 10: $mine ($samePlace/10 in the same place)")
            assertEquals("hour $hour top 3", top.take(3), mine.take(3))
            assertTrue("hour $hour: only $samePlace of 10 in the same place", samePlace >= 7)
        }

        // Within a lap the position only moves forward.
        val lap = data.laps.getValue("7")[100]
        var prev = -1.0
        for (s in 0..(lap.lapTime!!.toInt())) {
            val f = replay.fraction(lap, s.toDouble())
            assertTrue("fraction went backwards at $s s", f >= prev)
            prev = f
        }
    }
}
