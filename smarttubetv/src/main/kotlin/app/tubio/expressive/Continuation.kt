package app.tubio.expressive

/** Record only successful responses. A failed request may retry the same cursor. */
internal class Continuation {
    private val seen = HashSet<String>()

    enum class Result { MORE, END, REPEATED }

    fun received(next: String?): Result = when {
        next.isNullOrBlank() -> Result.END
        seen.add(next) -> Result.MORE
        else -> Result.REPEATED
    }

    fun reset() = seen.clear()
}
