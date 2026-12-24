package app.mello.diagnostics

/**
 * Last line of defence for the exported report. The report is built from counts, device facts and
 * codec names only; this pass replaces anything that still looks like a secret or personal data.
 * Pure, unit tested.
 */
object Redaction {
    const val MARK = "[redacted]"

    private val patterns = listOf(
        Regex("""ya29\.[A-Za-z0-9._\-]+"""),                       // OAuth access token
        Regex("""1//[A-Za-z0-9._\-]{10,}"""),                        // OAuth refresh token
        Regex("""(?i)bearer\s+[A-Za-z0-9._\-]+"""),
        Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}"""), // e-mail address
        Regex("""(?i)(SAPISID|__Secure-[0-9A-Za-z\-]+|VISITOR_INFO1_LIVE|LOGIN_INFO|HSID|SSID|SID)=[^;\s"]+"""),
        Regex("""https?://[^\s"]*googlevideo\.com[^\s"]*"""),        // media URLs carry signed parameters
        Regex("""(?i)[?&](v|list|pot|sig|lsig|n)=[^&\s"]+"""),
    )

    private val named = Regex(
        """(?i)("?(?:po_?token|visitorData|visitor_data|refresh_token|access_token|cookie|authorization)"?\s*[:=]\s*)"(?:\\.|[^"\\])*"""",
    )

    @JvmStatic
    fun scrub(text: String): String = patterns.fold(
        named.replace(text) { it.groupValues[1] + "\"" + MARK + "\"" },
    ) { acc, re -> re.replace(acc, MARK) }
}
