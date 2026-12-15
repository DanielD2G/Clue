package com.clue.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

public class WakeTargetsTest {
    // Rubylight's fixture client/protocol/native-api/tests/fixtures/wake.json
    private static final String FIXTURE = "{\"revision\":1,\"primary\":\"02:7C:16:B4:13:4F\",\"targets\":["
            + "{\"mac\":\"02:7C:16:B4:13:4F\",\"kind\":\"ethernet\",\"connected\":true,\"route\":true,"
            + "\"broadcasts\":[\"192.168.4.255\"],\"state\":\"ready\",\"checks\":[{\"id\":\"wake_enabled\",\"state\":\"ok\"}]},"
            + "{\"mac\":\"02:E0:4C:68:00:01\",\"kind\":\"wifi\",\"connected\":false,\"route\":false,"
            + "\"broadcasts\":[],\"state\":\"experimental\",\"checks\":[]}],"
            + "\"system\":{\"sleep\":\"s3\",\"modern_standby\":false,\"hibernate\":false,"
            + "\"fast_startup\":\"inactive\",\"shutdown_wake\":\"firmware_unknown\"},"
            + "\"idle_sleep\":{\"state\":\"off\",\"minutes\":0,\"reason\":null}}";

    @Test
    public void readsEveryAdapterAndBroadcast() {
        WakeTargets t = WakeTargets.parse(FIXTURE);
        assertEquals(Arrays.asList("02:7c:16:b4:13:4f", "02:e0:4c:68:00:01"), t.macs);
        assertEquals(Collections.singletonList("192.168.4.255"), t.broadcasts);
    }

    @Test
    public void skipsWhatIsNotAMacOrAnAddress() {
        WakeTargets t = WakeTargets.parse("{\"targets\":[{\"mac\":\"00:00:00:00:00:00\",\"broadcasts\":"
                + "[\"300.1.1.1\",\"host.example\",\"10.0.0.255\",\"10.0.0.255\",7]},{\"mac\":\"nonsense\"},"
                + "{\"mac\":\"AA-BB-CC-DD-EE-FF\"},\"x\"]}");
        assertEquals(Collections.singletonList("aa:bb:cc:dd:ee:ff"), t.macs);
        assertEquals(Collections.singletonList("10.0.0.255"), t.broadcasts);
    }

    @Test
    public void notAWakeAnswerIsNull() {
        assertNull(WakeTargets.parse(null));
        assertNull(WakeTargets.parse("{}"));
        assertNull(WakeTargets.parse("<root/>"));
        assertNull(WakeTargets.parse("{\"error\":{\"code\":\"not_found\"}}"));
    }

    @Test
    public void keepsAtMostSixteenOfEach() {
        StringBuilder sb = new StringBuilder("{\"targets\":[");
        for (int i = 0; i < 40; i++) {
            if (i > 0) sb.append(',');
            sb.append(String.format("{\"mac\":\"02:00:00:00:00:%02x\",\"broadcasts\":[\"10.0.%d.255\"]}", i, i));
        }
        WakeTargets t = WakeTargets.parse(sb.append("]}").toString());
        assertEquals(WakeTargets.MAX_ENTRIES, t.macs.size());
        assertEquals(WakeTargets.MAX_ENTRIES, t.broadcasts.size());
    }

    @Test
    public void storageRoundTrip() {
        WakeTargets t = WakeTargets.parse(FIXTURE);
        WakeTargets back = WakeTargets.decode(t.encode());
        assertEquals(t.macs, back.macs);
        assertEquals(t.broadcasts, back.broadcasts);
        assertTrue(WakeTargets.decode(null).isEmpty());
        assertTrue(WakeTargets.decode("garbage").isEmpty());
        assertTrue(WakeTargets.decode("|").isEmpty());
    }

    @Test
    public void theServerinfoMacComesFirstOnce() {
        WakeTargets t = WakeTargets.parse(FIXTURE);
        assertEquals(Arrays.asList("02:7c:16:b4:13:4f", "02:e0:4c:68:00:01"), t.macsWith("02:7C:16:B4:13:4F"));
        assertEquals(Arrays.asList("11:22:33:44:55:66", "02:7c:16:b4:13:4f", "02:e0:4c:68:00:01"),
                t.macsWith("11:22:33:44:55:66"));
        assertEquals(t.macs, t.macsWith(null));
        assertEquals(Collections.singletonList("11:22:33:44:55:66"), WakeTargets.NONE.macsWith("11:22:33:44:55:66"));
    }

    @Test
    public void gatedOnTheWakeFeature() {
        assertTrue(WakeTargets.offered("{\"api_version\":1,\"features\":[\"library\",\"wake\"]}"));
        assertFalse(WakeTargets.offered("{\"api_version\":1,\"features\":[\"wake.relay\"]}"));
        assertFalse(WakeTargets.offered(null));
        assertFalse(WakeTargets.offered("not json"));
    }
}
