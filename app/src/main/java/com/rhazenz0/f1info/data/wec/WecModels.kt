package com.rhazenz0.f1info.data.wec

data class WecSeason(val id: String, val name: String, val manifestUrl: String)

/** One session of one series at an event, with the result files it published. */
data class WecSession(
    val seasonName: String,
    val event: String,
    val series: String,
    val name: String,
    /** Track-local start, "yyyyMMddHHmm" from the file paths, when present. */
    val startCode: String?,
    val classificationUrl: String?,
    val analysisUrl: String?,
    val weatherUrl: String?,
) {
    val id: String get() = listOf(seasonName, event, series, name).joinToString("|")
    val isRace: Boolean get() = name.contains("Race", ignoreCase = true)
    val hasData: Boolean get() = classificationUrl != null || analysisUrl != null
    /** "Sat 13 Jun 16:00" style label from the start code, in track time. */
    val startLabel: String?
        get() = startCode?.takeIf { it.length == 12 }?.let { c ->
            runCatching {
                val dt = java.time.LocalDateTime.of(
                    c.substring(0, 4).toInt(), c.substring(4, 6).toInt(), c.substring(6, 8).toInt(),
                    c.substring(8, 10).toInt(), c.substring(10, 12).toInt(),
                )
                dt.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM HH:mm", java.util.Locale.getDefault()))
            }.getOrNull()
        }
}

data class WecEvent(val seasonName: String, val name: String, val sessions: List<WecSession>)

data class ClassificationRow(
    val position: Int?,
    val number: String,
    val team: String,
    val drivers: List<String>,
    val vehicle: String,
    val tyres: String,
    val carClass: String,
    val status: String,
    val laps: Int?,
    val totalTime: String,
    val gapFirst: String,
    val gapPrevious: String,
    val fastestLapNumber: Int?,
    val fastestLap: Double?,
    val fastestLapKph: Double?,
)

/** A timing loop passed during a lap, with the time since the lap started. */
data class LoopSplit(val name: String, val elapsed: Double)

data class WecLap(
    val number: String,
    val driverNumber: Int?,
    val driverName: String,
    val lap: Int,
    val lapTime: Double?,
    val sectors: List<Double?>,
    /** The car crossed the line in the pit lane, i.e. this lap ended with a stop. */
    val pitIn: Boolean,
    /** Time spent in the pit lane, reported on the lap that left the pits. */
    val pitTime: Double?,
    /** Race time at the end of this lap, in seconds. */
    val elapsed: Double?,
    /** Time of day at the end of this lap, "HH:mm:ss.SSS" (may exceed 24h). */
    val timeOfDay: String,
    val kph: Double?,
    val topSpeed: Double?,
    val carClass: String,
    val team: String,
    val manufacturer: String,
    val flag: String,
    val loops: List<LoopSplit>,
)

data class WecWeather(
    val epochSeconds: Long?,
    val airTemp: Double?,
    val trackTemp: Double?,
    val humidity: Double?,
    val pressure: Double?,
    val windKph: Double?,
    val windDirection: Int?,
    val rain: Boolean,
)

/** A driver's continuous run in the car. */
data class WecStint(val number: String, val driverName: String, val fromLap: Int, val toLap: Int, val bestLap: Double?)

data class WecPitStop(val number: String, val lap: Int, val driverIn: String, val driverOut: String, val pitTime: Double?)

data class WecSessionData(
    val session: WecSession,
    val classification: List<ClassificationRow>,
    val laps: Map<String, List<WecLap>>,
    val weather: List<WecWeather>,
) {
    val classes: List<String> get() = classification.map { it.carClass }.ifEmpty { laps.values.flatten().map { it.carClass } }.distinct().filter { it.isNotBlank() }

    fun car(number: String): ClassificationRow? = classification.firstOrNull { it.number == number }

    fun classOf(number: String): String = car(number)?.carClass ?: laps[number]?.firstOrNull()?.carClass.orEmpty()

    fun stints(number: String): List<WecStint> {
        val list = laps[number].orEmpty()
        val out = ArrayList<WecStint>()
        var start = 0
        for (i in list.indices) {
            val endsHere = i == list.lastIndex || list[i + 1].driverName != list[i].driverName
            if (endsHere) {
                val run = list.subList(start, i + 1)
                out.add(WecStint(number, list[i].driverName, run.first().lap, run.last().lap, run.mapNotNull { it.lapTime }.minOrNull()))
                start = i + 1
            }
        }
        return out
    }

    fun pitStops(): List<WecPitStop> = laps.flatMap { (number, list) ->
        list.mapIndexedNotNull { i, lap ->
            if (!lap.pitIn) return@mapIndexedNotNull null
            val next = list.getOrNull(i + 1)
            WecPitStop(number, lap.lap, lap.driverName, next?.driverName ?: lap.driverName, next?.pitTime)
        }
    }
}
