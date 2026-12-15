package com.clue.net;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * A plain HTTP/1.1 server on the loopback for JVM tests of the host calls (the unit tests compile
 * against android.jar, which has no com.sun.net.httpserver). One request per connection; the
 * handler answers each.
 */
final class TinyHttpServer implements AutoCloseable {
    static final class Request {
        String method, path, query;
        final Map<String, String> headers = new HashMap<>();
        byte[] body;

        String header(String name) {
            return headers.get(name.toLowerCase(Locale.ROOT));
        }
    }

    static final class Reply {
        final int status;
        final byte[] body;
        final String contentType;

        Reply(int status, byte[] body, String contentType) {
            this.status = status;
            this.body = body != null ? body : new byte[0];
            this.contentType = contentType;
        }

        static Reply json(int status, String json) {
            return new Reply(status, json.getBytes(StandardCharsets.UTF_8), "application/json");
        }
    }

    interface Handler {
        Reply handle(Request r);
    }

    private final ServerSocket socket;
    private final Thread thread;
    volatile Request last;

    TinyHttpServer(Handler handler) throws IOException {
        socket = new ServerSocket(0, 8, InetAddress.getLoopbackAddress());
        thread = new Thread(() -> {
            while (!socket.isClosed()) {
                try (Socket s = socket.accept()) {
                    Request r = read(s.getInputStream());
                    last = r;
                    write(s.getOutputStream(), handler.handle(r));
                } catch (IOException e) {
                    // closed, or a client that went away
                }
            }
        }, "tiny http");
        thread.setDaemon(true);
        thread.start();
    }

    String base() {
        return "http://127.0.0.1:" + socket.getLocalPort() + "/";
    }

    private static String line(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != -1 && c != '\n') {
            if (c != '\r') {
                b.write(c);
            }
        }
        return b.toString("UTF-8");
    }

    private static Request read(InputStream in) throws IOException {
        Request r = new Request();
        String[] first = line(in).split(" ");
        r.method = first[0];
        String target = first.length > 1 ? first[1] : "/";
        int q = target.indexOf('?');
        r.path = q < 0 ? target : target.substring(0, q);
        r.query = q < 0 ? null : target.substring(q + 1);
        String h;
        while (!(h = line(in)).isEmpty()) {
            int colon = h.indexOf(':');
            if (colon > 0) {
                r.headers.put(h.substring(0, colon).trim().toLowerCase(Locale.ROOT), h.substring(colon + 1).trim());
            }
        }
        String length = r.header("content-length");
        int n = length != null ? Integer.parseInt(length) : 0;
        byte[] body = new byte[n];
        int got = 0;
        while (got < n) {
            int k = in.read(body, got, n - got);
            if (k < 0) {
                break;
            }
            got += k;
        }
        r.body = body;
        return r;
    }

    private static void write(OutputStream out, Reply reply) throws IOException {
        StringBuilder sb = new StringBuilder("HTTP/1.1 ").append(reply.status).append(" X\r\n");
        sb.append("Content-Length: ").append(reply.body.length).append("\r\n");
        if (reply.contentType != null) {
            sb.append("Content-Type: ").append(reply.contentType).append("\r\n");
        }
        sb.append("Connection: close\r\n\r\n");
        out.write(sb.toString().getBytes(StandardCharsets.US_ASCII));
        out.write(reply.body);
        out.flush();
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }
}
