package com.huseyin.taskhub.e2e;

import com.google.protobuf.ByteString;
import com.google.protobuf.UnknownFieldSet;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Receives spans over OTLP/HTTP, like Tempo does. Reads the few protobuf fields it needs by number
 * (opentelemetry/proto/trace/v1/trace.proto), which saves a dependency on the generated classes.
 */
final class FakeCollector {

    record Span(String service, String traceId, String spanId, String parentSpanId, String name) {}

    private final List<Span> spans = new CopyOnWriteArrayList<>();
    private final HttpServer server;

    FakeCollector() {
        try {
            server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/v1/traces", this::receive);
        server.start();
    }

    String endpoint() {
        return "http://localhost:" + server.getAddress().getPort() + "/v1/traces";
    }

    List<Span> spans() {
        return spans;
    }

    void stop() {
        server.stop(0);
    }

    private void receive(HttpExchange exchange) throws IOException {
        try (exchange) {
            UnknownFieldSet request =
                    UnknownFieldSet.parseFrom(exchange.getRequestBody().readAllBytes());
            for (UnknownFieldSet resourceSpans : messages(request, 1)) {
                String service = serviceName(messages(resourceSpans, 1).getFirst());
                for (UnknownFieldSet scopeSpans : messages(resourceSpans, 2)) {
                    for (UnknownFieldSet span : messages(scopeSpans, 2)) {
                        spans.add(new Span(service, hex(span, 1), hex(span, 2), hex(span, 4), text(span, 5)));
                    }
                }
            }
            exchange.sendResponseHeaders(200, -1);
        }
    }

    private static String serviceName(UnknownFieldSet resource) throws IOException {
        for (UnknownFieldSet attribute : messages(resource, 1)) {
            if (text(attribute, 1).equals("service.name")) {
                return text(messages(attribute, 2).getFirst(), 1);
            }
        }
        return "";
    }

    private static List<UnknownFieldSet> messages(UnknownFieldSet parent, int field) throws IOException {
        List<UnknownFieldSet> result = new CopyOnWriteArrayList<>();
        for (ByteString bytes : parent.getField(field).getLengthDelimitedList()) {
            result.add(UnknownFieldSet.parseFrom(bytes));
        }
        return result;
    }

    private static String text(UnknownFieldSet parent, int field) {
        return first(parent, field).toStringUtf8();
    }

    private static String hex(UnknownFieldSet parent, int field) {
        return HexFormat.of().formatHex(first(parent, field).toByteArray());
    }

    private static ByteString first(UnknownFieldSet parent, int field) {
        List<ByteString> values = parent.getField(field).getLengthDelimitedList();
        return values.isEmpty() ? ByteString.EMPTY : values.getFirst();
    }
}
