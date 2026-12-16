package com.clue.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HostMetricsTest {
    // The example of docs/hardware-metrics.md (an AMD GPU without usage or encoder readings)
    private static final String DOC_SAMPLE = "{\"version\":1,\"sampled_at_unix_ms\":1791712800000,\"interval_ms\":1000,"
            + "\"cpu\":{\"cpu_usage_percent\":41.6},\"gpus\":[{\"id\":11520,\"name\":\"AMD Radeon RX 7900 XT\","
            + "\"metrics\":{\"gpu_temperature_c\":47.0,\"gpu_hotspot_temperature_c\":51.0,\"gpu_board_power_w\":28.0,"
            + "\"gpu_fan_rpm\":0.0,\"gpu_vram_used_mb\":2679.0,\"gpu_vram_usage_percent\":13.09}}]}";

    @Test
    public void gatedOnHardwareMetricsVersionOne() {
        assertTrue(HostMetrics.supported("<root><HardwareMetricsVersion>1</HardwareMetricsVersion></root>"));
        // 0: no View permission or the setting is off; missing: not Rubylight (ClueHost, Sunshine)
        assertFalse(HostMetrics.supported("<root><HardwareMetricsVersion>0</HardwareMetricsVersion></root>"));
        assertFalse(HostMetrics.supported("<root><HardwareMetricsVersion>2</HardwareMetricsVersion></root>"));
        assertFalse(HostMetrics.supported("<root><hostname>PC</hostname></root>"));
        assertFalse(HostMetrics.supported(null));
    }

    @Test
    public void readsTheDocumentedSample() {
        HostMetrics m = HostMetrics.parse(DOC_SAMPLE);
        assertNotNull(m);
        assertEquals(41.6f, m.cpuPercent, 0.001f);
        assertEquals(47f, m.gpuTemperatureC, 0.001f);
        assertTrue(Float.isNaN(m.gpuPercent));
        assertTrue(Float.isNaN(m.encoderPercent));
        assertEquals(1000, m.intervalMs);
    }

    @Test
    public void showsTheBusiestGpu() {
        // An idle iGPU listed first and the gaming GPU second (Windows counters: no temperature)
        HostMetrics m = HostMetrics.parse("{\"version\":1,\"sampled_at_unix_ms\":1,\"interval_ms\":2000,\"cpu\":{},"
                + "\"gpus\":[{\"id\":1,\"name\":\"iGPU\",\"metrics\":{\"gpu_usage_percent\":2.0,\"gpu_encoder_percent\":0}},"
                + "{\"id\":2,\"name\":\"RTX\",\"metrics\":{\"gpu_usage_percent\":87.4,\"gpu_encoder_percent\":31.0}}]}");
        assertNotNull(m);
        assertTrue(Float.isNaN(m.cpuPercent)); // absent in the first sample: unavailable, not 0
        assertEquals(87.4f, m.gpuPercent, 0.001f);
        assertEquals(31f, m.encoderPercent, 0.001f);
        assertTrue(Float.isNaN(m.gpuTemperatureC));
        assertEquals(2000, m.intervalMs);
    }

    @Test
    public void noGpusLeavesGpuReadingsUnavailable() {
        HostMetrics m = HostMetrics.parse("{\"version\":1,\"sampled_at_unix_ms\":1,\"interval_ms\":1000,"
                + "\"cpu\":{\"cpu_usage_percent\":5},\"gpus\":[]}");
        assertNotNull(m);
        assertEquals(5f, m.cpuPercent, 0);
        assertTrue(Float.isNaN(m.gpuPercent));
    }

    @Test
    public void badReadingsAreUnavailable() {
        HostMetrics m = HostMetrics.parse("{\"version\":1,\"sampled_at_unix_ms\":1,\"interval_ms\":1000,"
                + "\"cpu\":{\"cpu_usage_percent\":-1},\"gpus\":[{\"id\":1,\"name\":\"\",\"metrics\":"
                + "{\"gpu_usage_percent\":\"50\",\"gpu_temperature_c\":null}}]}");
        assertNotNull(m);
        assertTrue(Float.isNaN(m.cpuPercent));
        assertTrue(Float.isNaN(m.gpuPercent));
        assertTrue(Float.isNaN(m.gpuTemperatureC));
    }

    @Test
    public void rejectsWhatIsNotAVersionOneSample() {
        assertNull(HostMetrics.parse(null));
        assertNull(HostMetrics.parse("not json"));
        assertNull(HostMetrics.parse("{\"error\":\"An active video stream is required\"}"));
        assertNull(HostMetrics.parse(DOC_SAMPLE.replace("\"version\":1", "\"version\":2")));
        assertNull(HostMetrics.parse(DOC_SAMPLE.replace("\"interval_ms\":1000", "\"interval_ms\":100")));
        assertNull(HostMetrics.parse(DOC_SAMPLE.replace("\"interval_ms\":1000", "\"interval_ms\":1000.5")));
        assertNull(HostMetrics.parse(DOC_SAMPLE.replace("\"gpus\":[", "\"gpus\":{\"x\":[").replace("}}]}", "}}]}}")));
    }

    @Test
    public void pollsAtTheHostIntervalButNotFasterThanOnceASecond() {
        HostMetrics m = HostMetrics.parse(DOC_SAMPLE);
        assertEquals(1000, HostMetrics.nextDelayMs(200, m, 0));
        HostMetrics slow = HostMetrics.parse(DOC_SAMPLE.replace("\"interval_ms\":1000", "\"interval_ms\":5000"));
        assertEquals(5000, HostMetrics.nextDelayMs(200, slow, 0));
        HostMetrics fast = HostMetrics.parse(DOC_SAMPLE.replace("\"interval_ms\":1000", "\"interval_ms\":500"));
        assertEquals(HostMetrics.MIN_POLL_MS, HostMetrics.nextDelayMs(200, fast, 0));
    }

    @Test
    public void backsOffOnBusyAndStopsWhenTheHostSaysSo() {
        assertEquals(1000, HostMetrics.nextDelayMs(503, null, 1));
        assertEquals(2000, HostMetrics.nextDelayMs(503, null, 2));
        assertEquals(8000, HostMetrics.nextDelayMs(0, null, 4));
        assertEquals(HostMetrics.MAX_POLL_MS, HostMetrics.nextDelayMs(503, null, 9));
        assertEquals(HostMetrics.STOP, HostMetrics.nextDelayMs(403, null, 1));
        assertEquals(HostMetrics.STOP, HostMetrics.nextDelayMs(404, null, 1));
        assertEquals(HostMetrics.STOP, HostMetrics.nextDelayMs(409, null, 1));
        // A 200 that is not a version 1 sample: stop consuming it
        assertEquals(HostMetrics.STOP, HostMetrics.nextDelayMs(200, null, 1));
    }
}
