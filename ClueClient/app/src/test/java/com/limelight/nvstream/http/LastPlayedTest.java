package com.limelight.nvstream.http;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.Map;

import org.junit.Test;

public class LastPlayedTest {
    @Test
    public void playedGamesAreKeyedByLowerCaseUuidInMilliseconds() {
        String body = "{\"revision\":\"r\",\"games\":["
                + "{\"install_id\":\"C6F1A9A4-0000-4000-8000-000000000001\",\"app_id\":1,\"title\":\"A\",\"last_played\":1788025796},"
                + "{\"install_id\":\"b\",\"app_id\":2,\"title\":\"B\",\"last_played\":0},"
                + "{\"install_id\":\"c\",\"app_id\":3,\"title\":\"C\"},"
                + "{\"install_id\":\"d\",\"app_id\":4,\"title\":\"D\",\"last_played\":\"soon\"},"
                + "{\"app_id\":5,\"title\":\"E\",\"last_played\":1700000000}]}";
        Map<String, Long> played = NvHTTP.parseLastPlayed(body);
        assertEquals(1, played.size());
        assertEquals(Long.valueOf(1788025796000L), played.get("c6f1a9a4-0000-4000-8000-000000000001"));
    }

    @Test
    public void aBodyWithoutGamesIsNoHistory() {
        assertNull(NvHTTP.parseLastPlayed("{\"error\":{\"code\":\"not_found\"}}"));
        assertNull(NvHTTP.parseLastPlayed("<root status_code=\"404\"/>"));
        assertEquals(0, NvHTTP.parseLastPlayed("{\"revision\":\"r\",\"games\":[]}").size());
    }
}
