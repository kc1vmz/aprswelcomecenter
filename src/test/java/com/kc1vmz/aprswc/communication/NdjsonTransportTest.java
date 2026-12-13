/*
 *
 * APRSWelcomeCenter
 * Copyright (c) 2026 John Rokicki KC1VMZ
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU General Public
 * License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later
 * version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied
 * warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with this program. If not, see
 * https://www.gnu.org/licenses/.
 *
 * http://www.kc1vmz.com
 */
package com.kc1vmz.aprswc.communication;

import static org.assertj.core.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.kc1vmz.aprswc.object.StationPacket;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class NdjsonTransportTest {
    HttpServer server;
    ExecutorService serverThreads;
    final CountDownLatch releaseStream = new CountDownLatch(1);
    boolean keepStreamOpen;
    JdbcTemplate jdbc;
    NdjsonTransmissionStore store;
    CommunicationConfig config;
    final String source = UUID.randomUUID().toString();
    final String boot = UUID.randomUUID().toString();
    final String key = "a".repeat(43);
    final AtomicInteger posts = new AtomicInteger();
    final Map<String, String> results = new ConcurrentHashMap<>();
    final List<String> authorization = new ArrayList<>();
    String records;
    String after;
    String result = "sent";
    boolean available = true;
    boolean losePostResponse;
    JsonNode submission;

    @BeforeEach
    void setup() throws Exception {
        jdbc = new JdbcTemplate(new DriverManagerDataSource(
                "jdbc:h2:mem:ndjson_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", ""));
        jdbc.execute(
                "create table ndjson_transmissions(request_id varchar(128) primary key, instance_id uuid, endpoint varchar(512), packet_hash varchar(64), state varchar(20), created_at timestamp with time zone, updated_at timestamp with time zone)");
        store = new NdjsonTransmissionStore(jdbc);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        serverThreads = Executors.newCachedThreadPool();
        server.setExecutor(serverThreads);
        server.createContext("/api/v1/aprs/feeds", exchange -> {
            if (exchange.getRequestURI().getPath().endsWith("/stream")) {
                after = exchange.getRequestURI().getQuery();
                exchange.getResponseHeaders().set("Content-Type", "application/x-ndjson");
                byte[] data = records.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, keepStreamOpen ? 0 : data.length);
                exchange.getResponseBody().write(data);
                exchange.getResponseBody().flush();
                if (keepStreamOpen)
                    try {
                        releaseStream.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                exchange.close();
            } else
                respond(
                        exchange,
                        200,
                        List.of(Map.of(
                                "id",
                                source,
                                "label",
                                "Test radio",
                                "type",
                                "KISS_TCP",
                                "active",
                                true,
                                "health",
                                available ? "CONNECTED" : "RECONNECTING",
                                "txEnabled",
                                true)));
        });
        server.createContext("/api/v1/aprs/tx", exchange -> {
            authorization.add(exchange.getRequestHeaders().getFirst("Authorization"));
            if ("POST".equals(exchange.getRequestMethod())) {
                posts.incrementAndGet();
                submission = NdjsonHttp.JSON.readTree(exchange.getRequestBody());
                String id = submission.path("request_id").asText();
                results.put(id, result);
                if (losePostResponse) {
                    exchange.close();
                    return;
                }
                respond(exchange, result.equals("rejected") ? 422 : 202, tx(id, "queued"));
            } else {
                String path = exchange.getRequestURI().getPath();
                String id = path.substring(path.lastIndexOf('/') + 1);
                if (!results.containsKey(id)) respond(exchange, 404, Map.of("message", "unknown"));
                else respond(exchange, 200, tx(id, results.get(id)));
            }
        });
        server.start();
        config = new CommunicationConfig(
                UUID.randomUUID(),
                0,
                "NDJSON",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                "WIDE1-1",
                1000,
                "http://127.0.0.1:" + server.getAddress().getPort() + "/",
                source,
                key);
        records = hello(0);
    }

    @AfterEach
    void stop() {
        releaseStream.countDown();
        server.stop(0);
        serverThreads.shutdownNow();
    }

    private void respond(HttpExchange exchange, int status, Object body) throws IOException {
        byte[] bytes = NdjsonHttp.JSON.writeValueAsBytes(body);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private Map<String, Object> envelope(String event) {
        Map<String, Object> map = new HashMap<>();
        map.put("protocol", "lora-aprs-json");
        map.put("protocol_version", "1");
        map.put("schema_version", "1.0");
        map.put("event", event);
        map.put("boot_id", boot);
        return map;
    }

    private String hello(int latest) throws Exception {
        var map = envelope("hello");
        map.put("latest_sequence", latest);
        map.put("capabilities", Map.of("features", List.of("history_resume", "tx")));
        return NdjsonHttp.JSON.writeValueAsString(map) + "\n";
    }

    private String rx(int sequence, String raw) throws Exception {
        var map = envelope("rx");
        map.put("sequence", sequence);
        map.put("event_id", source + ":" + boot + ":" + sequence);
        map.put("created_at", Instant.now().minusSeconds(30).toString());
        map.put("receiver", Map.of("interface", source));
        map.put(
                "packet",
                Map.of(
                        "raw_tnc2_base64",
                        Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.ISO_8859_1))));
        return NdjsonHttp.JSON.writeValueAsString(map) + "\n";
    }

    private Map<String, Object> tx(String id, String state) {
        var map = envelope("tx_result");
        map.put("request_id", id);
        map.put("status", state);
        return map;
    }

    private NdjsonTransport transport(NdjsonTransport.Cursor cursor, List<StationPacket> recovery) {
        return new NdjsonTransport(config, store, cursor, recovery::add);
    }

    @Test
    void recoveredCommandsAcksAndPositionsAreHistoryOnlyAndLiveBytesArePreserved() throws Exception {
        var cursor = new NdjsonTransport.Cursor();
        var recovery = new ArrayList<StationPacket>();
        records = hello(0) + rx(1, "N1ABC>APRS:>first");
        try (var first = transport(cursor, recovery)) {
            first.connect();
            assertThat(first.read().getDirection()).isEqualTo("RX");
        }
        String mice = "N1ABC>TR2R8X:`cU9l\u00a0\u001c6/13.78V";
        records = hello(4)
                + rx(2, "N1ABC>APRS::WC1      :H{1")
                + rx(3, "N1ABC>APRS::WC1      :ack2")
                + rx(4, "N1ABC>APRS:=4222.88N/07157.29W6")
                + rx(5, mice);
        try (var next = transport(cursor, recovery)) {
            next.connect();
            assertThat(after).contains("after=");
            assertThat(next.read()).isNull();
            assertThat(next.read()).isNull();
            assertThat(next.read()).isNull();
            assertThat(recovery).hasSize(3).allMatch(p -> p.getDirection().equals("RP"));
            assertThat(next.read().getCommand()).isEqualTo(mice);
        }
    }

    @Test
    void queuedSubmissionIsConfirmedBeforeSendReturnsAndKeyIsHeaderOnly() throws Exception {
        try (var transport = transport(new NdjsonTransport.Cursor(), new ArrayList<>())) {
            transport.connect();
            var transmitted = new ArrayList<String>();
            transport.setPacketLogger(transmitted::add);
            transport.requestId("delivery-1");
            transport.sendMessage("WC1", "N1ABC", "Hello{1");
            assertThat(posts.get()).isEqualTo(1);
            assertThat(submission.path("connection_id").asText()).isEqualTo(source);
            assertThat(submission.toString()).doesNotContain(key);
            assertThat(authorization).allMatch(value -> value.equals("Bearer " + key));
            assertThat(transmitted).containsExactly("WC1>APANC2,WIDE1-1::N1ABC    :Hello{1");
            assertThat(store.warning(config.id())).isNull();
            // Reconciliation after a local restart must not submit again, even if the server lost its history.
            results.clear();
            transport.requestId("delivery-1");
            transport.sendMessage("WC1", "N1ABC", "Hello{1");
            assertThat(posts.get()).isEqualTo(1);
        }
    }

    @Test
    void lostPostResponseIsResolvedByStatusWithoutResubmission() throws Exception {
        losePostResponse = true;
        try (var transport = transport(new NdjsonTransport.Cursor(), new ArrayList<>())) {
            transport.connect();
            transport.requestId("lost-response");
            transport.sendStatus("WC1", "Open");
            assertThat(posts.get()).isEqualTo(1);
            assertThat(store.warning(config.id())).isNull();
        }
    }

    @Test
    void unknownRequestAfterRestartIsTerminalUncertainNotResent() throws Exception {
        String packet = "WC1>APANC2,WIDE1-1:>Open";
        store.prepare("restarted", config.id(), config.serverUrl() + "api/v1/aprs/tx#" + source, packet);
        try (var transport = transport(new NdjsonTransport.Cursor(), new ArrayList<>())) {
            transport.connect();
            transport.requestId("restarted");
            assertThatThrownBy(() -> transport.sendStatus("WC1", "Open"))
                    .isInstanceOf(NdjsonSendException.class)
                    .hasMessageContaining("uncertain");
            assertThat(posts.get()).isZero();
            assertThat(store.warning(config.id())).contains("uncertain");
        }
    }

    @Test
    void failedRemoteWriteAndRejectedPacketAreNotReportedSent() throws Exception {
        for (String outcome : List.of("failed", "rejected")) {
            result = outcome;
            try (var transport = transport(new NdjsonTransport.Cursor(), new ArrayList<>())) {
                var sent = new ArrayList<String>();
                transport.setPacketLogger(sent::add);
                transport.connect();
                transport.requestId(outcome);
                assertThatThrownBy(() -> transport.sendStatus("WC1", "Open")).isInstanceOf(NdjsonSendException.class);
                assertThat(sent).isEmpty();
            }
        }
    }

    @Test
    void openStreamDoesNotImplyUpstreamTransmitAvailability() throws Exception {
        available = false;
        try (var transport = transport(new NdjsonTransport.Cursor(), new ArrayList<>())) {
            transport.connect();
            assertThat(transport.readiness()).isEqualTo("TX_UNAVAILABLE");
            assertThat(transport.diagnostic()).contains("upstream");
        }
    }

    @Test
    void stoppingAnIdleStreamUnblocksReaderPromptly() throws Exception {
        keepStreamOpen = true;
        var transport = transport(new NdjsonTransport.Cursor(), new ArrayList<>());
        transport.connect();
        var reading = CompletableFuture.supplyAsync(() -> {
            try {
                transport.read();
                return false;
            } catch (IOException stopped) {
                return true;
            }
        });
        transport.close();
        assertThat(reading.get(2, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void aHistoryGapResetsCursorAndStillAllowsSubsequentLivePackets() throws Exception {
        var cursor = new NdjsonTransport.Cursor();
        cursor.boot = boot;
        cursor.event = source + ":" + boot + ":1";
        cursor.sequence = 1;
        var gap = envelope("gap");
        gap.put("reason", "history_expired");
        records = hello(10) + NdjsonHttp.JSON.writeValueAsString(gap) + "\n" + rx(11, "N1ABC>APRS:>live");
        var recovery = new ArrayList<StationPacket>();
        try (var transport = transport(cursor, recovery)) {
            transport.connect();
            assertThat(transport.read()).isNull();
            assertThat(transport.read().getCommand()).endsWith(":>live");
            assertThat(transport.diagnostic()).contains("history gap");
            assertThat(recovery).isEmpty();
        }
    }

    @Test
    void serverUrlsRequireTlsExceptLiteralLoopbackAndRejectCredentials() {
        for (String url : List.of(
                "http://192.168.1.5:8181", "https://key@example.org", "https://example.org/path", "ftp://localhost"))
            assertThatThrownBy(() -> NdjsonHttp.serverUri(url)).isInstanceOf(IllegalArgumentException.class);
        assertThat(NdjsonHttp.serverUri("http://127.0.0.1:8181").toString()).isEqualTo("http://127.0.0.1:8181/");
    }
}
