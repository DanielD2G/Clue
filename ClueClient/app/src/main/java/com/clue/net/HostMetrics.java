package com.clue.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * The host's CPU and GPU readings for the frame meter: Rubylight's {@code GET /api/hardware-metrics}
 * (version 1, docs/hardware-metrics.md in RamazanKara/Rubylight), advertised by
 * {@code <HardwareMetricsVersion>1</HardwareMetricsVersion>} in a paired serverinfo answer. Hosts
 * without the field (ClueHost, Sunshine) are never asked.
 *
 * <p>One sample keeps the CPU usage and, of the GPUs the host lists, the busiest one's usage,
 * temperature and video encoder load. The list is hardware-wide and does not say which GPU encodes
 * the stream, so the busiest one is shown. A reading the host left out is {@link Float#NaN}
 * (absent means unavailable, not zero). Also the polling rules: when to ask again, and when to
 * stop. Pure logic; {@code HostMetricsPoller} runs it.
 */
public final class HostMetrics {
    /** Never poll faster than this, whatever the host's interval. */
    public static final long MIN_POLL_MS = 1000;
    /** The longest wait between attempts, and the longest interval believed. */
    public static final long MAX_POLL_MS = 10_000;
    /** A next delay meaning "stop polling for this stream". */
    public static final long STOP = -1;
    /** The largest answer read; the host's own limit for a sample is far below it. */
    static final int MAX_BYTES = 64 * 1024;

    public final float cpuPercent;
    public final float gpuPercent;
    public final float gpuTemperatureC;
    public final float encoderPercent;
    /** How often the host samples, in ms (500 to 10000). */
    public final int intervalMs;

    HostMetrics(float cpuPercent, float gpuPercent, float gpuTemperatureC, float encoderPercent, int intervalMs) {
        this.cpuPercent = cpuPercent;
        this.gpuPercent = gpuPercent;
        this.gpuTemperatureC = gpuTemperatureC;
        this.encoderPercent = encoderPercent;
        this.intervalMs = intervalMs;
    }

    /** Whether the host offers readings to this device: serverinfo {@code HardwareMetricsVersion} is 1. */
    public static boolean supported(String serverInfo) {
        return "1".equals(ServerInfoXml.field(serverInfo, "HardwareMetricsVersion"));
    }

    /** A sample, or null when the body is not a version 1 sample. */
    public static HostMetrics parse(String json) {
        if (json == null || json.length() > MAX_BYTES) {
            return null;
        }
        JsonObject root;
        try {
            JsonElement e = JsonParser.parseString(json);
            if (!e.isJsonObject()) {
                return null;
            }
            root = e.getAsJsonObject();
        } catch (RuntimeException e) {
            return null;
        }
        long version = integer(root.get("version"));
        long interval = integer(root.get("interval_ms"));
        JsonElement cpu = root.get("cpu");
        JsonElement gpus = root.get("gpus");
        if (version != 1 || interval < 500 || interval > MAX_POLL_MS || cpu == null || !cpu.isJsonObject()
                || gpus == null || !gpus.isJsonArray()) {
            return null;
        }
        float cpuPercent = reading(cpu.getAsJsonObject(), "cpu_usage_percent");
        // The busiest GPU, by usage, then by encoder load; the first when none says
        JsonObject busiest = null;
        float busiestLoad = -1;
        for (JsonElement g : (JsonArray) gpus) {
            if (!g.isJsonObject()) {
                continue;
            }
            JsonElement m = g.getAsJsonObject().get("metrics");
            if (m == null || !m.isJsonObject()) {
                continue;
            }
            JsonObject metrics = m.getAsJsonObject();
            float usage = reading(metrics, "gpu_usage_percent");
            float load = !Float.isNaN(usage) ? usage : reading(metrics, "gpu_encoder_percent");
            float rank = Float.isNaN(load) ? 0 : load;
            if (busiest == null || rank > busiestLoad) {
                busiest = metrics;
                busiestLoad = rank;
            }
        }
        float gpu = Float.NaN, temperature = Float.NaN, encoder = Float.NaN;
        if (busiest != null) {
            gpu = reading(busiest, "gpu_usage_percent");
            temperature = reading(busiest, "gpu_temperature_c");
            encoder = reading(busiest, "gpu_encoder_percent");
        }
        return new HostMetrics(cpuPercent, gpu, temperature, encoder, (int) interval);
    }

    /**
     * How long to wait before the next request, in ms, or {@link #STOP}. Per the host's rules:
     * after a sample, at least its interval (and never under {@link #MIN_POLL_MS}); a 503 or a
     * request that failed backs off, doubling up to {@link #MAX_POLL_MS}; 403 (no View permission,
     * or the setting is off), 404 (no route) and 409 (no active stream for this device) stop.
     *
     * @param httpCode  the answer's status, or 0 when the host could not be asked
     * @param sample    the parsed sample of a 200, or null
     * @param failures  failed attempts in a row, this one included (0 after a sample)
     */
    public static long nextDelayMs(int httpCode, HostMetrics sample, int failures) {
        if (httpCode == 200 && sample != null) {
            return Math.max(MIN_POLL_MS, sample.intervalMs);
        }
        if (httpCode == 403 || httpCode == 404 || httpCode == 409 || (httpCode == 200 && sample == null)) {
            return STOP;
        }
        long delay = MIN_POLL_MS << Math.min(Math.max(failures, 1) - 1, 4);
        return Math.min(MAX_POLL_MS, delay);
    }

    private static long integer(JsonElement e) {
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
            return Long.MIN_VALUE;
        }
        double d = e.getAsDouble();
        return d == Math.rint(d) && Math.abs(d) < 1e15 ? (long) d : Long.MIN_VALUE;
    }

    /** A reading: a finite number of at least 0, else NaN. */
    private static float reading(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
            return Float.NaN;
        }
        double d = e.getAsDouble();
        return Double.isFinite(d) && d >= 0 ? (float) d : Float.NaN;
    }
}
