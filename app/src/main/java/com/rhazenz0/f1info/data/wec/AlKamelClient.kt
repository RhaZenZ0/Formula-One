package com.rhazenz0.f1info.data.wec

import com.rhazenz0.f1info.data.net.Http
import com.rhazenz0.f1info.data.timing.FeedCodec
import com.rhazenz0.f1info.util.at
import com.rhazenz0.f1info.util.elements
import com.rhazenz0.f1info.util.text
import com.rhazenz0.f1info.util.textOrNull
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * Reads the FIA WEC timing results published by Al Kamel Systems, the championship's official
 * timekeeper, at files.alkamelcloud.com. The WEC results site marks this data as free to use.
 */
class AlKamelClient(
    private val client: String = "wec",
    private val fetch: suspend (url: String, immutable: Boolean) -> String? = { url, immutable ->
        Http.getString(url, missingIsNull = true, immutable = immutable)
    },
) {
    companion object {
        const val FILES = "https://files.alkamelcloud.com/"

        fun fileUrl(path: String): String =
            FILES.toHttpUrl().newBuilder().addPathSegments(path.trimStart('/')).build().toString()

        private val START = Regex("""/(\d{12})_[^/]*/""")
        private val HOUR = Regex("""(?i)hour\s*(\d+)""")
    }

    suspend fun seasons(): List<WecSeason> {
        val text = fetch(fileUrl("$client/manifests/results.json"), false) ?: return emptyList()
        return FeedCodec.parseJson(text).at("seasons").elements().mapNotNull { s ->
            WecSeason(
                id = s.at("id").textOrNull() ?: return@mapNotNull null,
                name = s.at("name").textOrNull() ?: return@mapNotNull null,
                manifestUrl = s.at("manifestUrl").textOrNull() ?: return@mapNotNull null,
            )
        }.sortedByDescending { it.id }
    }

    suspend fun events(season: WecSeason, current: Boolean): List<WecEvent> {
        val text = fetch(fileUrl(season.manifestUrl), !current) ?: return emptyList()
        return parseEvents(season.name, text)
    }

    internal fun parseEvents(seasonName: String, text: String): List<WecEvent> {
        val root = FeedCodec.parseJson(text).at("folders").elements().firstOrNull() ?: return emptyList()
        return root.at("children").elements().mapNotNull { event ->
            val eventName = event.at("name").text().orEmpty()
            val sessions = event.at("children").elements().flatMap { series ->
                val seriesName = series.at("name").text().orEmpty()
                series.at("children").elements().filter { it.isFolder() }.mapNotNull { session ->
                    parseSession(seasonName, eventName, seriesName, session)
                }
            }.filter { it.hasData }
            if (sessions.isEmpty()) null else WecEvent(seasonName, prettify(eventName), sessions)
        }
    }

    private fun JsonElement.isFolder() = at("isFolder").text() == "true"

    private fun parseSession(seasonName: String, event: String, series: String, node: JsonElement): WecSession? {
        val direct = node.at("children").elements().filter { !it.isFolder() }
        // Long races publish a cumulative set of files every hour; the last hour holds the whole race.
        val lastHour = node.at("children").elements()
            .filter { it.isFolder() }
            .mapNotNull { f -> HOUR.find(f.at("name").text().orEmpty())?.groupValues?.get(1)?.toIntOrNull()?.let { it to f } }
            .maxByOrNull { it.first }?.second
        val files = (direct + (lastHour?.at("children").elements() ?: emptyList()))
            .mapNotNull { f -> f.at("url").textOrNull()?.let { (f.at("name").text().orEmpty()) to it } }

        fun pick(vararg prefixes: String): String? {
            for (p in prefixes) {
                files.firstOrNull { (name, url) -> name.startsWith(p) && url.endsWith(".csv", ignoreCase = true) }?.let { return it.second }
            }
            return null
        }

        val classification = pick("Classification_")
        val analysis = pick("AnalysisEnduranceWithSections_", "Analysis_")
        val weather = pick("Weather_")
        val any = classification ?: analysis ?: files.firstOrNull()?.second ?: return null
        return WecSession(
            seasonName = seasonName,
            event = prettify(event),
            series = series,
            name = node.at("name").text().orEmpty().trim(),
            startCode = START.find(any)?.groupValues?.get(1),
            classificationUrl = classification?.let(::fileUrl),
            analysisUrl = analysis?.let(::fileUrl),
            weatherUrl = weather?.let(::fileUrl),
        )
    }

    /** "SPA FRANCORCHAMPS" -> "Spa Francorchamps". */
    private fun prettify(name: String): String =
        name.trim().lowercase().split(' ').joinToString(" ") { word ->
            word.split('-').joinToString("-") { part -> part.replaceFirstChar { it.titlecase() } }
        }.replace("Of The", "of the").replace(" Di ", " di ")

    suspend fun load(session: WecSession, immutable: Boolean): WecSessionData = coroutineScope {
        val c = async { session.classificationUrl?.let { fetch(it, immutable) } }
        val a = async { session.analysisUrl?.let { fetch(it, immutable) } }
        val w = async { session.weatherUrl?.let { fetch(it, immutable) } }
        val classification = c.await()?.let { parseClassification(it) }.orEmpty()
        val laps = a.await()?.let { parseLaps(it) }.orEmpty()
        val weather = w.await()?.let { parseWeather(it) }.orEmpty()
        if (classification.isEmpty() && laps.isEmpty()) throw IllegalStateException("No timing data was published for this session.")
        WecSessionData(session, classification, laps, weather)
    }

    internal fun parseClassification(text: String): List<ClassificationRow> =
        Csv.parse(text).rows.mapNotNull { r ->
            val number = r["NUMBER"].ifBlank { return@mapNotNull null }
            ClassificationRow(
                position = r["POSITION"].toIntOrNull(),
                number = number,
                team = r["TEAM"],
                drivers = (1..6).map { r["DRIVER_$it"] }.filter { it.isNotBlank() },
                vehicle = r["VEHICLE"],
                tyres = r["TYRES"],
                carClass = r["CLASS"],
                status = r["STATUS"],
                laps = r["LAPS"].toIntOrNull(),
                totalTime = r["TOTAL_TIME"],
                gapFirst = r["GAP_FIRST"],
                gapPrevious = r["GAP_PREVIOUS"],
                fastestLapNumber = r["FL_LAPNUM"].toIntOrNull(),
                fastestLap = WecTime.seconds(r["FL_TIME"]),
                fastestLapKph = r["FL_KPH"].toDoubleOrNull(),
            )
        }

    internal fun parseLaps(text: String): Map<String, List<WecLap>> {
        val table = Csv.parse(text)
        // Timing loops appear as "<NAME>_elapsed" columns, in track order, in the detailed files.
        val loopNames = table.columns.filter { it.endsWith("_elapsed") }.map { it.removeSuffix("_elapsed") }
        return table.rows.mapNotNull { r ->
            val number = r["NUMBER"].ifBlank { return@mapNotNull null }
            val lap = r["LAP_NUMBER"].toIntOrNull() ?: return@mapNotNull null
            WecLap(
                number = number,
                driverNumber = r["DRIVER_NUMBER"].toIntOrNull(),
                driverName = r["DRIVER_NAME"],
                lap = lap,
                lapTime = WecTime.seconds(r["LAP_TIME"]),
                sectors = listOf("S1", "S2", "S3").map { WecTime.seconds(r[it]) },
                pitIn = r["CROSSING_FINISH_LINE_IN_PIT"].equals("B", ignoreCase = true),
                pitTime = WecTime.seconds(r["PIT_TIME"]),
                elapsed = WecTime.seconds(r["ELAPSED"]),
                timeOfDay = r["HOUR"],
                kph = r["KPH"].toDoubleOrNull(),
                topSpeed = r["TOP_SPEED"].toDoubleOrNull(),
                carClass = r["CLASS"],
                team = r["TEAM"],
                manufacturer = r["MANUFACTURER"],
                flag = r["FLAG_AT_FL"],
                loops = loopNames.mapNotNull { name -> WecTime.seconds(r["${name}_elapsed"])?.let { LoopSplit(name, it) } },
            )
        }.groupBy { it.number }.mapValues { (_, v) -> v.sortedBy { it.lap } }
    }

    internal fun parseWeather(text: String): List<WecWeather> =
        Csv.parse(text).rows.map { r ->
            WecWeather(
                epochSeconds = r["TIME_UTC_SECONDS"].toLongOrNull(),
                airTemp = r["AIR_TEMP"].toDoubleOrNull(),
                trackTemp = r["TRACK_TEMP"].toDoubleOrNull(),
                humidity = r["HUMIDITY"].toDoubleOrNull(),
                pressure = r["PRESSURE"].toDoubleOrNull(),
                windKph = r["WIND_SPEED"].toDoubleOrNull(),
                windDirection = r["WIND_DIRECTION"].toIntOrNull(),
                rain = (r["RAIN"].toDoubleOrNull() ?: 0.0) > 0.0,
            )
        }.filter { it.epochSeconds != null }
}
