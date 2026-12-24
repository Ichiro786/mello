package com.liskovsoft.sharedutils.mylogger;

import java.util.Locale;

/** Drop the whole line so fragments of a signed URL or a multi-line header cannot escape. */
final class LogPrivacy {
    private LogPrivacy() {}

    static String clean(String message) {
        if (message == null) return null;
        String text = message.toLowerCase(Locale.ROOT);
        if (text.contains("https://") || text.contains("http://") ||
                text.contains("authorization") || text.contains("bearer ") ||
                text.contains("access_token") || text.contains("refresh_token") ||
                text.contains("accesstoken") || text.contains("refreshtoken") ||
                text.contains("cookie") || text.contains("sapisid") ||
                text.contains("visitor_data") || text.contains("visitordata") ||
                text.contains("potoken") || text.contains("po_token") ||
                text.contains("token=") || text.contains("ya29.") || text.contains("1//")) {
            return "[redacted]";
        }
        return message;
    }
}
