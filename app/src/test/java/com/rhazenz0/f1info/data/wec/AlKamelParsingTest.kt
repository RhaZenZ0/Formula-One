package com.rhazenz0.f1info.data.wec

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlKamelParsingTest {
    private fun resource(name: String) = javaClass.classLoader!!.getResource("wec/$name")!!.readText()
    private val client = AlKamelClient { _, _ -> null }

    @Test
    fun parsesAlKamelTimes() {
        assertEquals(229.326, WecTime.seconds("3:49.326")!!, 1e-9)
        assertEquals(4083.215, WecTime.seconds("1:08:03.215")!!, 1e-9)
        assertEquals(75.312, WecTime.seconds("0:01:15.312")!!, 1e-9)
        assertEquals(86702.178, WecTime.seconds("24:05:02.178")!!, 1e-9)
        assertEquals(205.155, WecTime.seconds("3'25.155")!!, 1e-9)
        assertEquals(86581.030, WecTime.seconds("24:03'01.030")!!, 1e-9)
        assertEquals(10.913, WecTime.seconds("10.913")!!, 1e-9)
        assertNull(WecTime.seconds("271 Laps"))
        assertNull(WecTime.seconds(""))
    }

    @Test
    fun parsesClassification() {
        val rows = client.parseClassification(resource("classification.csv"))
        assertEquals(5, rows.size)
        val winner = rows.first()
        assertEquals(1, winner.position)
        assertEquals("7", winner.number)
        assertEquals("Toyota Racing", winner.team)
        assertEquals(listOf("Mike CONWAY", "Kamui KOBAYASHI", "Nyck DE VRIES"), winner.drivers)
        assertEquals("HYPERCAR", winner.carClass)
        assertEquals(381, winner.laps)
        assertEquals(205.155, winner.fastestLap!!, 1e-9)
        val last = rows.last()
        assertEquals("Retired", last.status)
        assertEquals("320 Laps", last.gapFirst)
    }

    @Test
    fun parsesLapsWithTimingLoopsAndPitStops() {
        val laps = client.parseLaps(resource("analysis.csv"))
        assertEquals(setOf("7", "20"), laps.keys)
        val car7 = laps.getValue("7")
        assertEquals((1..10).toList(), car7.map { it.lap })
        val lap8 = car7.single { it.lap == 8 }
        assertTrue(lap8.pitIn)
        val lap9 = car7.single { it.lap == 9 }
        assertFalse(lap9.pitIn)
        assertEquals(64.554, lap9.pitTime!!, 1e-9)
        assertEquals("Mike CONWAY", lap9.driverName)
        assertTrue(car7.first().loops.size >= 10)
        assertEquals("FL", car7.first().loops.last().name)
        assertEquals(car7.first().lapTime!!, car7.first().loops.last().elapsed, 1e-6)
        val data = WecSessionData(
            WecSession("2026", "Le Mans", "FIA WEC", "Race", "202606131600", null, null, null),
            client.parseClassification(resource("classification.csv")), laps, emptyList(),
        )
        assertEquals(listOf(WecPitStop("7", 8, "Mike CONWAY", "Mike CONWAY", 64.554)), data.pitStops().filter { it.number == "7" })
    }

    @Test
    fun picksFinalHourFilesFromManifest() {
        val json = """{"folders":[{"id":1,"isFolder":true,"children":[
          {"name":"LE MANS","isFolder":true,"children":[
            {"name":"Event Info","isFolder":true,"children":[{"name":"Map.pdf","url":"wec/x/Map.pdf"}]},
            {"name":"FIA WEC","isFolder":true,"children":[
              {"name":"Race","isFolder":true,"children":[
                {"name":"Hour 1","isFolder":true,"children":[{"name":"Classification_Race_Hour 1.CSV","url":"wec/r/202606131600_Race/01_Hour 1/03_Classification_Race_Hour 1.CSV"}]},
                {"name":"Hour 24","isFolder":true,"children":[
                  {"name":"Classification_Race_Hour 24.CSV","url":"wec/r/202606131600_Race/24_Hour 24/03_Classification_Race_Hour 24.CSV"},
                  {"name":"Analysis_Race_Hour 24.CSV","url":"wec/r/202606131600_Race/24_Hour 24/23_Analysis_Race_Hour 24.CSV"},
                  {"name":"AnalysisEnduranceWithSections_Race_Hour 24.CSV","url":"wec/r/202606131600_Race/24_Hour 24/23_AnalysisEnduranceWithSections_Race_Hour 24.CSV"}]}]}]}]}]}]}"""
        val events = client.parseEvents("2026", json)
        assertEquals(1, events.size)
        assertEquals("Le Mans", events.single().name)
        val race = events.single().sessions.single()
        assertEquals("Race", race.name)
        assertEquals("202606131600", race.startCode)
        assertTrue(race.classificationUrl!!.endsWith("24_Hour%2024/03_Classification_Race_Hour%2024.CSV"))
        assertTrue(race.analysisUrl!!.contains("AnalysisEnduranceWithSections"))
        assertNull(race.weatherUrl)
    }
}

/** Talks to the real WEC results service. Runs only with NETWORK_TESTS=1. */
class AlKamelNetworkTest {
    @Test
    fun listsSeasonsAndEvents() = kotlinx.coroutines.runBlocking {
        org.junit.Assume.assumeTrue(System.getenv("NETWORK_TESTS") == "1")
        val client = AlKamelClient()
        val seasons = client.seasons()
        println("WEC seasons: ${seasons.map { it.name }}")
        assertTrue(seasons.size >= 15)
        val events = client.events(seasons.first { it.name == "2026" }, current = false)
        assertTrue(events.any { it.name == "Le Mans" })
    }
}
