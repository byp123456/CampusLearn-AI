package com.campuslearn.ai.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 本地 JDK {@link HttpServer} fixture（T2.4：测试不依赖外网/OSS）。
 *
 * <p>仅绑定 127.0.0.1 随机端口；支持预设状态码、延迟、重定向、404 默认行为。
 * 配合 test profile 的 {@code app.ai.rag.ingest.allow-private-addresses=true} 使用，
 * 生产默认（false）的 SSRF 阻断行为另由 {@code SourceDocumentDownloaderTest} 覆盖。
 */
public final class LocalHttpFileServer implements AutoCloseable {

    private final HttpServer server;
    private final ExecutorService executor;
    private final Map<String, Response> responses = new ConcurrentHashMap<>();

    private record Response(int status, byte[] body, long delayMillis, Map<String, String> headers) {
    }

    private LocalHttpFileServer(HttpServer server, ExecutorService executor) {
        this.server = server;
        this.executor = executor;
    }

    public static LocalHttpFileServer start() {
        try {
            HttpServer httpServer = HttpServer.create(
                    new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
            LocalHttpFileServer fixture = new LocalHttpFileServer(httpServer, executor);
            httpServer.createContext("/", fixture::handle);
            httpServer.setExecutor(executor);
            httpServer.start();
            return fixture;
        } catch (IOException e) {
            throw new IllegalStateException("无法启动本地 HttpServer fixture", e);
        }
    }

    public int port() {
        return server.getAddress().getPort();
    }

    public String url(String path) {
        return "http://127.0.0.1:" + port() + path;
    }

    public void serve(String path, String content) {
        serve(path, 200, content.getBytes(StandardCharsets.UTF_8));
    }

    public void serve(String path, byte[] content) {
        serve(path, 200, content);
    }

    public void serve(String path, int status, byte[] content) {
        responses.put(path, new Response(status, content, 0, Map.of()));
    }

    public void serveDelayed(String path, byte[] content, long delayMillis) {
        responses.put(path, new Response(200, content, delayMillis, Map.of()));
    }

    public void serveRedirect(String path, String location) {
        responses.put(path, new Response(302, new byte[0], 0, Map.of("Location", location)));
    }

    public void reset() {
        responses.clear();
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        Response response = responses.get(path);
        if (response == null) {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
            return;
        }
        if (response.delayMillis() > 0) {
            try {
                Thread.sleep(response.delayMillis());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                exchange.close();
                return;
            }
        }
        response.headers().forEach((name, value) ->
                exchange.getResponseHeaders().add(name, value));
        if (response.body().length == 0) {
            exchange.sendResponseHeaders(response.status(), -1);
            exchange.close();
            return;
        }
        exchange.sendResponseHeaders(response.status(), response.body().length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(response.body());
        }
        exchange.close();
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }
}
