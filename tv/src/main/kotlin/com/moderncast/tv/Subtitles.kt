package com.moderncast.tv

/** Minimal SRT reader, so size, colour and timing can all be changed from the phone. */
class Subtitles(srt: String) {
    private class Cue(val from: Long, val to: Long, val text: String)
    private val cues = ArrayList<Cue>()

    init {
        val time = Regex("(\\d+):(\\d\\d):(\\d\\d)[,.](\\d{1,3})\\s*-->\\s*(\\d+):(\\d\\d):(\\d\\d)[,.](\\d{1,3})")
        val lines = srt.replace("\r", "").split("\n")
        var i = 0
        while (i < lines.size) {
            val match = time.find(lines[i])
            if (match != null) {
                val g = match.groupValues
                fun ms(at: Int) = g[at].toLong() * 3600000 + g[at + 1].toLong() * 60000 +
                    g[at + 2].toLong() * 1000 + g[at + 3].padEnd(3, '0').toLong()
                val text = ArrayList<String>()
                while (i + 1 < lines.size && lines[i + 1].isNotBlank())
                    text.add(lines[++i].replace(Regex("<[^>]*>|\\{[^}]*\\}"), ""))
                cues.add(Cue(ms(1), ms(5), text.joinToString("\n")))
            }
            i++
        }
    }

    fun at(position: Long) = cues.firstOrNull { position in it.from..it.to }?.text ?: ""
}
