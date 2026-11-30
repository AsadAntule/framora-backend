package com.framora.util;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class UtilTest {

    @Test
    void timestampFormatsLikeTheSrs() {
        assertEquals("00:18.400", TimeFormat.timestamp(18_400));
        assertEquals("1:02:03.004", TimeFormat.timestamp(3_723_004));
        assertEquals("00:00.000", TimeFormat.timestamp(-5));
    }

    @Test
    void sanitizerStripsTagsButKeepsPlainText() {
        assertEquals("hello alert(1)", TextSanitizer.clean("<b>hello</b> <script>alert(1)</script>"));
        assertEquals("a < b", TextSanitizer.clean("  a < b "));
        assertNull(TextSanitizer.clean(null));
    }

    @Test
    void fileNamesAreSafe() {
        assertEquals("mp4", FileNames.extension("Final.MP4"));
        assertEquals("", FileNames.extension("noext"));
        assertFalse(FileNames.safe("../../etc/passwd").contains("/"));
        assertEquals("file", FileNames.safe(null));
    }

    @Test
    void hmacMatchesKnownVector() {
        // RFC 4231 test case 2
        assertEquals("5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843",
                HmacUtil.hmacSha256Hex("Jefe", "what do ya want for nothing?"));
        assertTrue(HmacUtil.constantTimeEquals("abc", "abc"));
        assertFalse(HmacUtil.constantTimeEquals("abc", "abd"));
    }
}
