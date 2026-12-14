package app.mello.diagnostics

/**
 * The public reference videos both engines play. One entry per line: `label videoId [mode]`.
 * Modes (Media3 engine): avc, vp9, sabr, hls, dash, captions. The legacy engine plays with the
 * user's own settings; the report records the codec and source each session actually used.
 * Only public videos belong here; the set is editable on the TV.
 */
data class BenchEntry(val label: String, val videoId: String, val mode: String?)

object BenchSet {
    const val DEFAULT = """avc-vod aqz-KE-bpKQ avc
vp9-60fps aqz-KE-bpKQ vp9
sabr-vod aqz-KE-bpKQ sabr
captions dQw4w9WgXcQ captions
live-dash jfKfPfyJRdk dash
live-hls jfKfPfyJRdk hls"""

    private val idPattern = Regex("^[A-Za-z0-9_-]{11}$")

    @JvmStatic
    fun parse(text: String): List<BenchEntry> = text.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .mapNotNull { line ->
            val parts = line.split(Regex("\\s+"))
            if (parts.size < 2 || !idPattern.matches(parts[1])) null
            else BenchEntry(parts[0], parts[1], parts.getOrNull(2)?.lowercase())
        }
        .toList()
}
