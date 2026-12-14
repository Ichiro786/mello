package app.mello.diagnostics

import org.junit.Test

class RedactionTest {
    private fun clean(s: String) = Redaction.scrub(s)

    @Test fun tokensCookiesAndEmailsAreRemoved() {
        val out = clean(
            """{"a":"ya29.a0AfH6SMBx-abc_def","r":"1//0gAbCdEfGhIjKlMnOp","h":"Bearer abc.def",""" +
                """"e":"someone.name+tv@example.co.uk","c":"SAPISID=xyz123; HSID=aaa","poToken":"Mn0abc","visitorData":"Cgt4eXo"}""",
        )
        listOf("ya29.", "1//0g", "abc.def", "example.co.uk", "xyz123", "aaa", "Mn0abc", "Cgt4eXo").forEach {
            check(it !in out) { "$it survived: $out" }
        }
    }

    @Test fun mediaUrlsAndVideoParametersAreRemoved() {
        val out = clean("""src https://rr3---sn-abc.googlevideo.com/videoplayback?expire=1&sig=XYZ and /watch?v=ABCDEFGHIJK&list=PLxyz""")
        check("googlevideo" !in out && "ABCDEFGHIJK" !in out && "PLxyz" !in out) { out }
    }

    @Test fun deviceFactsAndCountsSurvive() {
        val text = """{"decoder":"c2.android.avc.decoder","mime":"video/avc","ttffMs":812,"model":"BRAVIA 2","KEPT_SHORTS":14}"""
        check(clean(text) == text) { clean(text) }
    }
}
