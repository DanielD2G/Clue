package com.clue.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.EnumSet;

public class NativePowerTest {
    private static final String CAPS = "{\"api_version\":1,\"features\":[\"library\",\"wake\",\"power.restart\","
            + "\"power.shutdown\",\"power.hibernate\"],\"permissions\":{\"list\":true,\"view\":true,\"launch\":true,"
            + "\"restart_shutdown\":true,\"sleep\":true}}";
    // Rubylight's fixture client/protocol/native-api/tests/fixtures/power.json
    private static final String BUSY = "{\"restart\":{\"available\":false,\"reason\":\"Living room TV is streaming from this PC.\"},"
            + "\"shutdown\":{\"available\":false,\"reason\":\"Living room TV is streaming from this PC.\"},"
            + "\"hibernate\":{\"available\":false,\"reason\":\"Living room TV is streaming from this PC.\"},"
            + "\"token\":null,\"token_lifetime_s\":30,\"wake_from_off\":true,\"last_refusal\":null,"
            + "\"last_refusal_unconfirmed\":false}";
    private static final String READY = "{\"restart\":{\"available\":true,\"reason\":null},"
            + "\"shutdown\":{\"available\":true,\"reason\":null},\"token\":\"3f9c\",\"token_lifetime_s\":30,"
            + "\"wake_from_off\":false}";

    @Test
    public void offeredWhereListedAndGranted() {
        assertEquals(EnumSet.allOf(NativePower.Action.class), NativePower.offered(CAPS));
        assertEquals(EnumSet.of(NativePower.Action.HIBERNATE),
                NativePower.offered(CAPS.replace("\"restart_shutdown\":true", "\"restart_shutdown\":false")));
        // Older hosts leave restart_shutdown out: not granted
        assertEquals(EnumSet.of(NativePower.Action.HIBERNATE),
                NativePower.offered(CAPS.replace("\"restart_shutdown\":true,", "")));
        assertEquals(EnumSet.of(NativePower.Action.RESTART, NativePower.Action.SHUTDOWN),
                NativePower.offered(CAPS.replace(",\"power.hibernate\"", "")));
        assertTrue(NativePower.offered(null).isEmpty());
        assertTrue(NativePower.offered("{\"features\":[\"power.restart\"]}").isEmpty());
        // A 404 body from ClueHost or Sunshine
        assertTrue(NativePower.offered("<root status_code=\"404\"/>").isEmpty());
    }

    @Test
    public void unavailableActionsSayWhy() {
        NativePower.Status s = NativePower.parseStatus(BUSY);
        assertNotNull(s);
        assertFalse(s.available(NativePower.Action.RESTART));
        assertEquals("Living room TV is streaming from this PC.", s.reason(NativePower.Action.SHUTDOWN));
        assertTrue(s.wakeFromOff);
        assertNull(s.token);
    }

    @Test
    public void availableActionsHaveTheToken() {
        NativePower.Status s = NativePower.parseStatus(READY);
        assertTrue(s.available(NativePower.Action.RESTART));
        assertTrue(s.available(NativePower.Action.SHUTDOWN));
        assertFalse(s.available(NativePower.Action.HIBERNATE)); // not in the answer
        assertNull(s.reason(NativePower.Action.HIBERNATE));
        assertEquals("3f9c", s.token);
        assertFalse(s.wakeFromOff);
        // Available, but no token to spend: not available
        assertFalse(NativePower.parseStatus(READY.replace("\"token\":\"3f9c\",", "")).available(NativePower.Action.RESTART));
    }

    @Test
    public void notAPowerAnswerIsNull() {
        assertNull(NativePower.parseStatus(null));
        assertNull(NativePower.parseStatus("{}"));
        assertNull(NativePower.parseStatus("[]"));
    }

    @Test
    public void bodyEscapesTheToken() {
        assertEquals("{\"token\":\"a\\\"b\"}", NativePower.requestBody("a\"b"));
        assertEquals("power/shutdown", NativePower.Action.SHUTDOWN.path());
    }

    private static NativePower.Result post(int code, String errorCode, String message) {
        String body = errorCode == null ? "{\"action\":\"restart\"}"
                : "{\"error\":{\"code\":\"" + errorCode + "\",\"message\":\"" + message + "\",\"setting\":null,\"retry_after_ms\":null}}";
        return NativePower.result(new HostUpdateFollower.Answer(code, body));
    }

    @Test
    public void readsThePostAnswer() {
        assertEquals(NativePower.Outcome.ACCEPTED, post(202, null, null).outcome);
        assertEquals(NativePower.Outcome.TOKEN_EXPIRED, post(409, "token_expired", "Confirm again.").outcome);
        NativePower.Result inUse = post(409, "host_in_use", "Living room TV is streaming from this PC.");
        assertEquals(NativePower.Outcome.BUSY, inUse.outcome);
        assertEquals("Living room TV is streaming from this PC.", inUse.message);
        assertEquals(NativePower.Outcome.NOT_ALLOWED, post(403, "permission_required", "Turn it on.").outcome);
        assertEquals(NativePower.Outcome.BUSY, post(503, "temporarily_unavailable", "Later.").outcome);
        assertEquals(NativePower.Outcome.FAILED, post(500, "internal", "bug").outcome);
        assertEquals(NativePower.Outcome.FAILED, NativePower.result(new HostUpdateFollower.Answer(500, null)).outcome);
        assertEquals("HTTP 500", NativePower.result(new HostUpdateFollower.Answer(500, null)).message);
        assertEquals(NativePower.Outcome.FAILED, NativePower.result(null).outcome);
    }
}
