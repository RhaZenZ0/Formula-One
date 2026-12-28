package com.rhazenz0.f1info.data.wec

/** Reads Al Kamel's semicolon-separated result files (UTF-8 with BOM, CRLF, padded headers). */
object Csv {
    class Row(private val index: Map<String, Int>, private val cells: List<String>) {
        operator fun get(column: String): String = index[column]?.let { cells.getOrNull(it) }.orEmpty()
        fun has(column: String) = index.containsKey(column)
    }

    class Table(val columns: List<String>, val rows: List<Row>)

    fun parse(text: String): Table {
        val lines = text.removePrefix("\uFEFF").split('\n').map { it.trimEnd('\r') }.filter { it.isNotBlank() }
        if (lines.isEmpty()) return Table(emptyList(), emptyList())
        val columns = lines.first().split(';').map { it.trim().removePrefix("\uFEFF") }
        val index = HashMap<String, Int>()
        columns.forEachIndexed { i, c -> if (c.isNotEmpty() && c !in index) index[c] = i }
        val rows = lines.drop(1).map { line -> Row(index, line.split(';').map { it.trim() }) }
        return Table(columns, rows)
    }
}

object WecTime {
    /**
     * Parses Al Kamel times: "3:49.326", "1:08:03.215", "0:01:15.312", "24:05:02.178",
     * "3'25.155" and "24:03'01.030". Returns seconds, or null when empty or not a time.
     */
    fun seconds(text: String?): Double? {
        val t = text?.trim()?.replace('\'', ':') ?: return null
        if (t.isEmpty() || t.any { it.isLetter() }) return null
        val parts = t.split(':')
        var total = 0.0
        for (p in parts) {
            val v = p.toDoubleOrNull() ?: return null
            total = total * 60 + v
        }
        return total
    }
}
