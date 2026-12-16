package com.clue.net;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketException;

import javax.net.SocketFactory;

/**
 * CLUE: how bulk transfers to and from the host (the image clipboard, files) stay out of the
 * stream's way. A transfer during a stream shares the Wi-Fi link with video, audio and input, so:
 *
 * <ul>
 *   <li>its sockets carry DSCP CS1 ({@link #TRAFFIC_CLASS}), which Wi-Fi maps to WMM AC_BK, below
 *       the best-effort default and far below audio (AC_VO) and video (AC_VI);</li>
 *   <li>it runs on its own thread at background priority ({@link #start});</li>
 *   <li>while a stream runs, its copy loop moves at most {@link #STREAM_CAP_BYTES_PER_S}
 *       ({@link Pacer}). Rubylight also paces transfers during a stream
 *       ({@code file_transfer_stream_mbps}, 50 Mbit/s by default), so this is the lower of the two.</li>
 * </ul>
 *
 * None of it runs on a stream's hot path: a transfer only starts on a user action.
 */
public final class BulkTraffic {
    /** IP TOS byte for DSCP CS1 (8 << 2): low-priority data, WMM AC_BK. */
    public static final int TRAFFIC_CLASS = 0x20;
    /** 25 Mbit/s: what a transfer may use while a stream runs. */
    public static final long STREAM_CAP_BYTES_PER_S = 25_000_000L / 8;
    /** Bytes moved per read or write in a copy loop. */
    public static final int CHUNK = 64 * 1024;

    private BulkTraffic() {
    }

    /** Plain sockets marked {@link #TRAFFIC_CLASS}; OkHttp layers TLS over them. */
    public static final class Sockets extends SocketFactory {
        private final SocketFactory base;

        public Sockets() {
            this(SocketFactory.getDefault());
        }

        Sockets(SocketFactory base) {
            this.base = base;
        }

        static Socket mark(Socket s) throws SocketException {
            s.setTrafficClass(TRAFFIC_CLASS);
            return s;
        }

        @Override
        public Socket createSocket() throws IOException {
            return mark(base.createSocket());
        }

        @Override
        public Socket createSocket(String host, int port) throws IOException {
            return mark(base.createSocket(host, port));
        }

        @Override
        public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
            return mark(base.createSocket(host, port, localHost, localPort));
        }

        @Override
        public Socket createSocket(InetAddress host, int port) throws IOException {
            return mark(base.createSocket(host, port));
        }

        @Override
        public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
            return mark(base.createSocket(address, port, localAddress, localPort));
        }
    }

    /** The clock a {@link Pacer} reads and sleeps on, so tests can run it without waiting. */
    public interface Clock {
        long nanos();

        void sleepNanos(long nanos) throws InterruptedException;
    }

    static final Clock SYSTEM = new Clock() {
        @Override
        public long nanos() {
            return System.nanoTime();
        }

        @Override
        public void sleepNanos(long nanos) throws InterruptedException {
            Thread.sleep(nanos / 1_000_000L, (int) (nanos % 1_000_000L));
        }
    };

    /**
     * Holds a copy loop to a rate: after each chunk it sleeps until the bytes so far fit the
     * rate since the start. A rate of 0 or less never sleeps.
     */
    public static final class Pacer {
        private final long bytesPerSecond;
        private final Clock clock;
        private long start = -1;
        private long moved;

        public Pacer(long bytesPerSecond) {
            this(bytesPerSecond, SYSTEM);
        }

        Pacer(long bytesPerSecond, Clock clock) {
            this.bytesPerSecond = bytesPerSecond;
            this.clock = clock;
        }

        /** The pacer a transfer uses: capped while {@code streaming}, full speed otherwise. */
        public static Pacer forStream(boolean streaming) {
            return new Pacer(streaming ? STREAM_CAP_BYTES_PER_S : 0);
        }

        /** Counts {@code bytes} as moved and waits until they fit the rate. */
        public void moved(long bytes) throws InterruptedException {
            if (bytesPerSecond <= 0) {
                return;
            }
            long now = clock.nanos();
            if (start < 0) {
                start = now;
            }
            moved += bytes;
            long due = start + moved * 1_000_000_000L / bytesPerSecond;
            if (due > now) {
                clock.sleepNanos(due - now);
            }
        }
    }

    /** Told how far a copy got, after each chunk. */
    public interface Progress {
        void at(long bytes);
    }

    /**
     * Copies {@code in} to {@code out} in {@link #CHUNK}s at the pacer's rate, stopping with an
     * {@link java.io.InterruptedIOException} when the thread is interrupted (cancel). Returns the
     * bytes copied.
     */
    public static long copy(InputStream in, OutputStream out, Pacer pacer, Progress progress) throws IOException {
        byte[] buffer = new byte[CHUNK];
        long total = 0;
        int n;
        while ((n = in.read(buffer)) != -1) {
            out.write(buffer, 0, n);
            total += n;
            if (progress != null) {
                progress.at(total);
            }
            try {
                pacer.moved(n);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new java.io.InterruptedIOException("Transfer cancelled");
            }
            if (Thread.currentThread().isInterrupted()) {
                throw new java.io.InterruptedIOException("Transfer cancelled");
            }
        }
        return total;
    }

    /** Starts {@code work} on a new thread at Android's background priority. */
    public static Thread start(String name, Runnable work) {
        Thread t = new Thread(() -> {
            try {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            } catch (RuntimeException ignored) {
                // Not on Android (JVM tests): the default priority is fine
            }
            work.run();
        }, name);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
        return t;
    }
}
