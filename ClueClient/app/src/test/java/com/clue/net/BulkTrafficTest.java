package com.clue.net;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InterruptedIOException;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;

public class BulkTrafficTest {
    /** A clock that only moves when the pacer sleeps on it. */
    private static final class FakeClock implements BulkTraffic.Clock {
        long now = 1_000;
        final List<Long> sleeps = new ArrayList<>();

        @Override
        public long nanos() {
            return now;
        }

        @Override
        public void sleepNanos(long nanos) {
            sleeps.add(nanos);
            now += nanos;
        }
    }

    @Test
    public void socketsAreMarkedLowPriorityNotInputOrAudio() throws Exception {
        // The JVM on Windows ignores the traffic class, so the factory is checked by what it asks for
        final int[] asked = {-1};
        javax.net.SocketFactory base = new javax.net.SocketFactory() {
            @Override
            public Socket createSocket() {
                return new Socket() {
                    @Override
                    public void setTrafficClass(int tc) {
                        asked[0] = tc;
                    }
                };
            }

            @Override
            public Socket createSocket(String h, int p) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Socket createSocket(String h, int p, java.net.InetAddress l, int lp) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Socket createSocket(java.net.InetAddress h, int p) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Socket createSocket(java.net.InetAddress h, int p, java.net.InetAddress l, int lp) {
                throw new UnsupportedOperationException();
            }
        };
        new BulkTraffic.Sockets(base).createSocket().close();
        assertEquals(0x20, asked[0]);
        // CS1 is precedence 1, WMM AC_BK: below best effort, never AC_VO (6-7) or AC_VI (4-5)
        assertEquals(1, BulkTraffic.TRAFFIC_CLASS >> 5);
    }

    @Test
    public void thePacerHoldsTheRate() throws Exception {
        FakeClock clock = new FakeClock();
        BulkTraffic.Pacer p = new BulkTraffic.Pacer(1_000_000, clock);
        p.moved(500_000);
        p.moved(500_000);
        // One million bytes at a million a second end one second after the start
        assertEquals(1_000 + 1_000_000_000L, clock.now);
    }

    @Test
    public void anUncappedPacerNeverSleeps() throws Exception {
        FakeClock clock = new FakeClock();
        BulkTraffic.Pacer p = new BulkTraffic.Pacer(0, clock);
        p.moved(1L << 40);
        assertTrue(clock.sleeps.isEmpty());
    }

    @Test
    public void theStreamCapIsBelowRubylightsOwnPacing() {
        assertTrue(BulkTraffic.STREAM_CAP_BYTES_PER_S * 8 <= 50_000_000L);
    }

    @Test
    public void copyMovesEverythingAndReportsProgress() throws Exception {
        byte[] data = new byte[200_000];
        for (int i = 0; i < data.length; i++) {
            data[i] = (byte) i;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        List<Long> seen = new ArrayList<>();
        long n = BulkTraffic.copy(new ByteArrayInputStream(data), out, new BulkTraffic.Pacer(0), seen::add);
        assertEquals(data.length, n);
        assertArrayEquals(data, out.toByteArray());
        assertEquals(Long.valueOf(data.length), seen.get(seen.size() - 1));
    }

    @Test
    public void anInterruptedCopyStops() throws Exception {
        Thread.currentThread().interrupt();
        try {
            BulkTraffic.copy(new ByteArrayInputStream(new byte[10]), new ByteArrayOutputStream(), new BulkTraffic.Pacer(0), null);
            fail();
        } catch (InterruptedIOException expected) {
            // cancelled
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    public void urlsCarryTheCallsArgumentsThenTheClientIds() {
        PairedHttps http = new PairedHttps(new OkHttpClient(), HttpUrl.get("https://10.0.0.2:47984/"), "0123456789ABCDEF");
        HttpUrl url = http.withIds(http.url("api/native/v1/files").addQueryParameter("name", "a b+c.txt"));
        assertEquals("/api/native/v1/files", url.encodedPath());
        // RFC 3986 as the host decodes it: a space is %20 and a plus stays a plus
        assertTrue(url.encodedQuery(), url.encodedQuery().startsWith("name=a%20b%2Bc.txt&uniqueid=0123456789ABCDEF&uuid="));
    }
}
