package com.archnemesis007.tapelens;

import android.content.Context;

import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;

/**
 * A tiny loopback-only HTTP server that serves the bundled measuring screen.
 *
 * Why this exists: Chrome only exposes WebXR on a <em>secure context</em>.
 * {@code https://} and {@code localhost} / {@code 127.0.0.1} qualify; {@code file://}
 * does not reliably, and a WebView cannot run WebXR at all. So the app carries its own
 * HTML and hands it to Chrome over a loopback socket: nothing ever leaves the phone and
 * no hosting is involved.
 */
final class LocalServer {

    private static final int FIRST_PORT = 8731;
    private static final int LAST_PORT = 8791;

    private final Context context;
    private ServerSocket serverSocket;
    private volatile byte[] page;
    private volatile int port;

    LocalServer(Context context) {
        this.context = context.getApplicationContext();
    }

    /** Binds and starts serving. Returns true when the port is open. */
    boolean start() {
        stop();
        for (int candidate = FIRST_PORT; candidate <= LAST_PORT; candidate++) {
            try {
                ServerSocket socket = new ServerSocket();
                socket.setReuseAddress(true);
                socket.bind(new InetSocketAddress("127.0.0.1", candidate));
                serverSocket = socket;
                port = candidate;
                break;
            } catch (Exception ignored) {
                // port busy — try the next one
            }
        }
        if (port == 0) {
            return false;
        }

        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                acceptLoop();
            }
        }, "tapelens-http");
        thread.setDaemon(true);
        thread.start();
        return true;
    }

    void stop() {
        ServerSocket socket = serverSocket;
        serverSocket = null;
        port = 0;
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    boolean isRunning() {
        return port != 0 && serverSocket != null && !serverSocket.isClosed();
    }

    String url() {
        return "http://127.0.0.1:" + port + "/";
    }

    private void acceptLoop() {
        while (true) {
            ServerSocket socket = serverSocket;
            if (socket == null || socket.isClosed()) {
                return;
            }
            Socket client;
            try {
                client = socket.accept();
            } catch (IOException e) {
                return;
            }
            Thread worker = new Thread(new Runnable() {
                @Override
                public void run() {
                    respond(client);
                }
            }, "tapelens-http-client");
            worker.setDaemon(true);
            worker.start();
        }
    }

    private void respond(Socket client) {
        try {
            client.setSoTimeout(5000);
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(client.getInputStream(), "UTF-8"));
            String requestLine = reader.readLine();
            if (requestLine == null) {
                return;
            }
            // Drain headers: this server only ever sends one resource.
            String line;
            while ((line = reader.readLine()) != null && !line.isEmpty()) {
                // nothing to do
            }

            boolean isGet = requestLine.startsWith("GET ");
            byte[] body = isGet ? loadPage() : new byte[0];
            String status = isGet ? "200 OK" : "405 Method Not Allowed";

            StringBuilder header = new StringBuilder();
            header.append("HTTP/1.1 ").append(status).append("\r\n");
            header.append("Content-Type: text/html; charset=utf-8\r\n");
            header.append("Content-Length: ").append(body.length).append("\r\n");
            header.append("Cache-Control: no-store\r\n");
            header.append("Connection: close\r\n");
            header.append("\r\n");

            OutputStream out = new BufferedOutputStream(client.getOutputStream());
            out.write(header.toString().getBytes("US-ASCII"));
            if (body.length > 0) {
                out.write(body);
            }
            out.flush();
        } catch (Exception ignored) {
            // A browser closing a connection early is not worth reporting.
        } finally {
            try {
                client.close();
            } catch (IOException ignored) {
            }
        }
    }

    private byte[] loadPage() throws IOException {
        byte[] cached = page;
        if (cached != null) {
            return cached;
        }
        InputStream in = context.getAssets().open("index.html");
        try {
            byte[] buffer = new byte[8192];
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            byte[] bytes = out.toByteArray();
            page = bytes;
            return bytes;
        } finally {
            in.close();
        }
    }
}
