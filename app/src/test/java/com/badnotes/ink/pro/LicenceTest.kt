package com.badnotes.ink.pro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Licences signed (Python `cryptography`) with a test key from the seed 0,1,…,31. */
class LicenceTest {
    private val key = "A6EHv/POEL4dcN0Y50vAmWfk1jCbpQ1fHdyGZBJVMbg="
    private val email = "ana@example.com"
    // {"email":"ana@example.com","pro":true,"src":"play","iat":1700000000,"exp":1702592000}
    private val good = "eyJlbWFpbCI6ImFuYUBleGFtcGxlLmNvbSIsInBybyI6dHJ1ZSwic3JjIjoicGxheSIsImlhdCI6MTcwMDAwMDAwMCwiZXhwIjoxNzAyNTkyMDAwfQ." +
        "Y2w2pJFbqrQ4-O5b8X3Dw7-MOfsC1Dlpri-bka_CkEdGYQBwgvgi-ZYl_XmFo_AXaQNNBTD0bsLrrw9ajEqfDw"
    // the same but "pro":false
    private val notPro = "eyJlbWFpbCI6ImFuYUBleGFtcGxlLmNvbSIsInBybyI6ZmFsc2UsInNyYyI6InBsYXkiLCJpYXQiOjE3MDAwMDAwMDAsImV4cCI6MTcwMjU5MjAwMH0." +
        "DUT4uBHP6GCicqKubyTqhMJTU72jb7yicJSofSUIJ8XvZV391MO861PWSdLaqx94Pcs1qvuXZX8cKmwy-3rrBQ"
    // the good payload signed by another key
    private val otherKey = "eyJlbWFpbCI6ImFuYUBleGFtcGxlLmNvbSIsInBybyI6dHJ1ZSwic3JjIjoicGxheSIsImlhdCI6MTcwMDAwMDAwMCwiZXhwIjoxNzAyNTkyMDAwfQ." +
        "0IWSTBJhzyqu4F_eFqC5wWXTRpQxkoypeVb6PSuueJUJ1OBD91mPZx3f7XIFsmzOWwBKqljxywS5GaPI_3KmAg"
    private val during = 1_701_000_000_000L

    @Test fun valid_signature_passes() {
        val l = Licence.check(good, email, during, key)
        assertNotNull(l)
        assertEquals(email, l!!.email)
        assertEquals("play", l.source)
        assertEquals(1_702_592_000L, l.expiresSec)
    }

    @Test fun email_is_case_insensitive() {
        assertNotNull(Licence.check(good, " Ana@Example.COM ", during, key))
    }

    @Test fun wrong_email_fails() {
        assertNull(Licence.check(good, "bob@example.com", during, key))
        assertNull(Licence.check(good, "", during, key))
    }

    @Test fun expired_fails_and_works_offline_until_then() {
        // offline grace: still good a moment before exp, gone at exp
        assertNotNull(Licence.check(good, email, 1_702_592_000_000L - 1, key))
        assertNull(Licence.check(good, email, 1_702_592_000_000L, key))
        assertNull(Licence.check(good, email, 1_800_000_000_000L, key))
    }

    @Test fun bad_signature_fails() {
        assertNull(Licence.check(otherKey, email, during, key))
        val tampered = good.replaceFirst("Y2w2", "Y2w3")
        assertNull(Licence.check(tampered, email, during, key))
        // a payload changed after signing (a later exp) with the good signature
        val forged = "eyJlbWFpbCI6ImFuYUBleGFtcGxlLmNvbSIsInBybyI6dHJ1ZSwic3JjIjoicGxheSIsImlhdCI6MTcwMDAwMDAwMCwiZXhwIjoxOTk5OTk5OTk5fQ." + good.substringAfter('.')
        assertNull(Licence.check(forged, email, during, key))
    }

    @Test fun signed_by_the_test_key_fails_with_the_real_key() {
        assertNull(Licence.check(good, email, during))
        assertTrue(Licence.PUBLIC_KEY.isNotEmpty())
    }

    @Test fun not_pro_fails() {
        assertNull(Licence.check(notPro, email, during, key))
    }

    @Test fun garbage_fails() {
        for (g in listOf("", ".", "abc", "a.b", "a.b.c", "!!!.???", good.substringBefore('.'), "$good.x")) {
            assertNull(g, Licence.check(g, email, during, key))
        }
        assertNull(Licence.check(good, email, during, "not a key"))
    }

    @Test fun server_replies() {
        assertEquals(LicenceReply.Granted("x.y"), LicenceApi.parse(200, """{"pro":true,"licence":"x.y"}"""))
        assertEquals(LicenceReply.None, LicenceApi.parse(200, """{"pro":false}"""))
        val refused = LicenceApi.parse(402, """{"error":"refunded","message":"This purchase was cancelled or refunded."}""")
        assertEquals("refunded", (refused as LicenceReply.Refused).code)
        assertEquals(false, refused.retryLater)
        assertEquals("unauthorized", (LicenceApi.parse(401, "") as LicenceReply.Refused).code)
        assertTrue((LicenceApi.parse(503, """{"error":"not_ready","message":"later"}""") as LicenceReply.Refused).retryLater)
        assertTrue((LicenceApi.parse(500, "<html>") as LicenceReply.Refused).retryLater)
    }
}
