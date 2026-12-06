package com.vishal22s.tvtouch;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Tiny HTTP server (plain Java, so it can be tested off-device). Serves the iPad page and takes cursor/tap commands. */
public class Server implements Runnable {
    public interface Handler {
        /** x,y in 0..1 of the TV screen (x < 0 hides the cursor), p = hold progress 0..1, t = calibration target 0..3 or -1. */
        void state(float x, float y, float p, int t);
        void tap(float x, float y);
        /** Gesture action: back, home, up, down, left, right, volup, voldown. Returns false for an unknown name. */
        boolean key(String action);
        /** Banner text at the top of the TV (tutorial); empty hides it. */
        void message(String text);
    }

    private final ServerSocket socket;
    private final byte[] page;
    private final Handler handler;

    public Server(ServerSocket socket, byte[] page, Handler handler) {
        this.socket = socket;
        this.page = page;
        this.handler = handler;
    }

    @Override public void run() {
        while (!socket.isClosed()) {
            try {
                Socket s = socket.accept();
                new Thread(() -> serve(s)).start();
            } catch (IOException e) {
                // socket closed on shutdown, or one bad handshake: keep going unless closed
            }
        }
    }

    private void serve(Socket s) {
        try (Socket c = s) {
            c.setSoTimeout(60000);
            c.setTcpNoDelay(true);
            InputStream in = c.getInputStream();
            OutputStream out = c.getOutputStream();
            String line;
            while ((line = readLine(in)) != null) {  // keep-alive: many requests per connection
                String header;
                while ((header = readLine(in)) != null && !header.isEmpty()) { /* headers ignored: GET only */ }
                String[] parts = line.split(" ");
                if (parts.length < 2) return;
                respond(out, route(parts[1]));
            }
        } catch (Exception ignored) {  // one bad connection must never crash the TV app
        }
    }

    /** Returns {status, contentType, body}. */
    Object[] route(String target) {
        int q = target.indexOf('?');
        String path = q < 0 ? target : target.substring(0, q);
        Map<String, String> a = query(q < 0 ? "" : target.substring(q + 1));
        try {
            switch (path) {
                case "/":
                    return new Object[]{200, "text/html; charset=utf-8", page};
                case "/s":
                    handler.state(f(a, "x"), f(a, "y"), f(a, "p"), (int) f(a, "t"));
                    return new Object[]{204, null, new byte[0]};
                case "/c":
                    handler.tap(clamp(f(a, "x")), clamp(f(a, "y")));
                    return new Object[]{204, null, new byte[0]};
                case "/m":
                    try { handler.message(java.net.URLDecoder.decode(a.getOrDefault("m", ""), "UTF-8")); }
                    catch (java.io.UnsupportedEncodingException e) { throw new IllegalArgumentException(e); }
                    return new Object[]{204, null, new byte[0]};
                case "/k":
                    if (a.get("a") == null || !handler.key(a.get("a"))) throw new IllegalArgumentException("a");
                    return new Object[]{204, null, new byte[0]};
                default:
                    return new Object[]{404, "text/plain", "not found".getBytes(StandardCharsets.UTF_8)};
            }
        } catch (RuntimeException e) {  // missing or bad numbers from the client
            return new Object[]{400, "text/plain", "bad request".getBytes(StandardCharsets.UTF_8)};
        }
    }

    private static float f(Map<String, String> a, String k) {
        String v = a.get(k);
        if (v == null) throw new IllegalArgumentException(k);
        float x = Float.parseFloat(v);
        if (Float.isNaN(x) || Float.isInfinite(x)) throw new IllegalArgumentException(k);
        return x;
    }

    private static float clamp(float v) { return Math.max(0f, Math.min(1f, v)); }

    private static Map<String, String> query(String q) {
        Map<String, String> m = new HashMap<>();
        for (String kv : q.split("&")) {
            int i = kv.indexOf('=');
            if (i > 0) m.put(kv.substring(0, i), kv.substring(i + 1));
        }
        return m;
    }

    private static void respond(OutputStream out, Object[] r) throws IOException {
        int status = (int) r[0];
        byte[] body = (byte[]) r[2];
        StringBuilder h = new StringBuilder("HTTP/1.1 ").append(status).append(status == 200 ? " OK" : status == 204 ? " No Content" : " Error").append("\r\n");
        if (r[1] != null) h.append("Content-Type: ").append(r[1]).append("\r\n");
        h.append("Content-Length: ").append(body.length).append("\r\nCache-Control: no-store\r\nConnection: keep-alive\r\n\r\n");
        out.write(h.toString().getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r') b.write(c);
            if (b.size() > 8192) throw new IOException("line too long");
        }
        if (c == -1 && b.size() == 0) return null;
        return b.toString("US-ASCII");
    }
}
