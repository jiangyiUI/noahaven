package dev.anilbeesetti.nextplayer.core.model

/**
 * 自然排序比较器：把字符串切成「数字段 / 非数字段」交替比较——
 * 数字段按数值比较（使 "2" < "10"），非数字段按字典序比较。
 * 大小写不敏感由调用方保证（先 lowercase 再比较）。
 *
 * 长度相同的数字段按首个数位差异比较，因此 "001" 与 "01"、"0001" 都视为等长序列，
 * 靠前的数位先决出大小；纯数字文件名（0001/001/01 混用）也能稳定按数值排。
 */
val naturalStringComparator: Comparator<String> = Comparator { str1, str2 ->
    var str1Marker = 0
    var str2Marker = 0
    val str1Length = str1.length
    val str2Length = str2.length

    while (str1Marker < str1Length && str2Marker < str2Length) {
        val thisChunk = getChunk(str1, str1Length, str1Marker)
        str1Marker += thisChunk.length

        val thatChunk = getChunk(str2, str2Length, str2Marker)
        str2Marker += thatChunk.length

        val result = if (thisChunk[0].isAsciiDigit() && thatChunk[0].isAsciiDigit()) {
            val lengthDiff = thisChunk.length - thatChunk.length
            if (lengthDiff == 0) {
                var diff = 0
                for (i in thisChunk.indices) {
                    diff = thisChunk[i] - thatChunk[i]
                    if (diff != 0) break
                }
                diff
            } else {
                lengthDiff
            }
        } else {
            thisChunk.compareTo(thatChunk)
        }
        if (result != 0) return@Comparator result
    }

    str1Length - str2Length
}

private fun getChunk(string: String, length: Int, marker: Int): String {
    var current = marker
    val chunk = StringBuilder()
    var c = string[current]
    chunk.append(c)
    current++
    if (c.isAsciiDigit()) {
        while (current < length) {
            c = string[current]
            if (!c.isAsciiDigit()) break
            chunk.append(c)
            current++
        }
    } else {
        while (current < length) {
            c = string[current]
            if (c.isAsciiDigit()) break
            chunk.append(c)
            current++
        }
    }
    return chunk.toString()
}

// 只依赖连续 ASCII 数字范围，不本地化，避免土耳其语等 locale 的 digit 判定差异。
private fun Char.isAsciiDigit(): Boolean = this in '0'..'9'
