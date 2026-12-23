package app.tubio.expressive

/**
 * Account linking with a TV code. Pure and clock-driven so every state is unit tested.
 * Holds the code only in memory for the lifetime of the screen: it is never logged,
 * saved, put in a Bundle or sent anywhere except drawn on the TV.
 */
sealed interface SignInState {
    data object Requesting : SignInState
    data class Waiting(
        val code: String,
        val url: String,
        val qrContent: String,
        val expiresAt: Long,
    ) : SignInState {
        val groups: List<String> get() = signInCodeGroups(code)
        // Do not let a data class print the code in a crash report or debugger dump.
        override fun toString() = "Waiting(expiresAt=$expiresAt)"
    }
    data object SignedIn : SignInState
    data object Expired : SignInState
    data class Failed(val offline: Boolean) : SignInState
}

internal class SignInFlow(private val windowMs: Long = SIGN_IN_WINDOW_MS) {
    var state: SignInState = SignInState.Requesting
        private set

    fun request(): SignInState = SignInState.Requesting.also { state = it }

    fun code(code: String, url: String, qrContent: String?, now: Long): SignInState {
        if (state == SignInState.SignedIn) return state
        val clean = code.trim()
        if (clean.isEmpty() || url.isBlank()) return failed(now, online = true)
        state = SignInState.Waiting(clean, signInDisplayUrl(url), qrContent?.takeIf { it.isNotBlank() } ?: url, now + windowMs)
        return state
    }

    /** A poll that ends after the code's window is an expiry, not an error. */
    fun failed(now: Long, online: Boolean): SignInState {
        val current = state
        state = when {
            current == SignInState.SignedIn -> current
            current is SignInState.Waiting && now >= current.expiresAt - EXPIRY_GRACE_MS -> SignInState.Expired
            else -> SignInState.Failed(offline = !online)
        }
        return state
    }

    fun tick(now: Long): SignInState {
        val current = state
        if (current is SignInState.Waiting && now >= current.expiresAt) state = SignInState.Expired
        return state
    }

    fun completed(): SignInState = SignInState.SignedIn.also { state = it }

    companion object {
        /** The account service polls 200 times every 3 s for an approved code. */
        const val SIGN_IN_WINDOW_MS = 600_000L
        const val EXPIRY_GRACE_MS = 15_000L
    }
}

internal fun signInCodeGroups(code: String): List<String> =
    code.trim().split(Regex("[\\s-]+")).filter { it.isNotEmpty() }

internal fun signInDisplayUrl(url: String): String =
    url.trim().replaceFirst(Regex("^https?://", RegexOption.IGNORE_CASE), "")
        .replaceFirst(Regex("^www\\.", RegexOption.IGNORE_CASE), "").trimEnd('/')

internal fun signInRemaining(state: SignInState.Waiting, now: Long): String {
    val seconds = ((state.expiresAt - now).coerceAtLeast(0) + 999) / 1000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}
