package com.liskovsoft.sharedutils.mylogger;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class LogPrivacyTest {
    @Test public void dropWholeHeaderOrRequest() {
        for (String message : new String[] {
                "Get https://media.invalid/item?sig=example",
                "Headers\nAuthorization: Bearer example", "COOKIE: session=example",
                "poToken: example", "visitorData=example", "refresh_token=example",
                "failed ya29.example", "1//example"
        }) {
            assertEquals("[redacted]", LogPrivacy.clean(message));
        }
    }

    @Test public void preserveCountersAndNulls() {
        assertEquals("Retry 3", LogPrivacy.clean("Retry 3"));
        assertNull(LogPrivacy.clean(null));
    }
}
