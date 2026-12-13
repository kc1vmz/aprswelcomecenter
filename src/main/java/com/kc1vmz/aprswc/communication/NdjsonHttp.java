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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Small, bounded HTTP requests. Credentials never appear in URLs or peer error messages. */
public final class NdjsonHttp {
    static final ObjectMapper JSON = new ObjectMapper();
    static final int MAX_BYTES = 65536;

    private NdjsonHttp() {}

    public static URI serverUri(String value) {
        if (value == null || value.length() > 255) throw new IllegalArgumentException("Server URL required");
        URI uri = URI.create(value.strip());
        String host = uri.getHost();
        boolean local = "localhost".equalsIgnoreCase(host)
                || "127.0.0.1".equals(host)
                || "[::1]".equals(host)
                || "::1".equals(host);
        if (host == null
                || uri.getUserInfo() != null
                || uri.getQuery() != null
                || uri.getFragment() != null
                || !("https".equalsIgnoreCase(uri.getScheme()) || (local && "http".equalsIgnoreCase(uri.getScheme())))
                || (uri.getPort() != -1 && (uri.getPort() < 1 || uri.getPort() > 65535))
                || !(uri.getPath().isEmpty() || "/".equals(uri.getPath())))
            throw new IllegalArgumentException("Use an HTTPS server origin (HTTP is allowed only on loopback)");
        return uri.resolve("/");
    }

    static HttpURLConnection open(URI uri, String key, int timeout) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) uri.toURL().openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(timeout);
        connection.setRequestProperty("Accept", "application/json");
        if (key != null) connection.setRequestProperty("Authorization", "Bearer " + key);
        return connection;
    }

    static Reply request(URI uri, String key, Object body) throws IOException {
        HttpURLConnection connection = open(uri, key, 10000);
        try {
            if (body != null) {
                byte[] data = JSON.writeValueAsBytes(body);
                connection.setRequestMethod("POST");
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(data.length);
                try (var output = connection.getOutputStream()) {
                    output.write(data);
                }
            }
            int status = connection.getResponseCode();
            try (InputStream input = status < 400 ? connection.getInputStream() : connection.getErrorStream()) {
                byte[] bytes = input == null ? new byte[0] : input.readNBytes(MAX_BYTES + 1);
                if (bytes.length > MAX_BYTES) throw new IOException("NDJSON response exceeds limit");
                return new Reply(status, bytes.length == 0 ? JSON.createObjectNode() : JSON.readTree(bytes));
            }
        } catch (IOException e) {
            throw new IOException("NDJSON HTTP request failed");
        } finally {
            connection.disconnect();
        }
    }

    public record Feed(String id, String label, String type, boolean active, String health, boolean txEnabled) {}

    record Reply(int status, JsonNode body) {}

    public static List<Feed> discover(String server) throws IOException {
        Reply reply = request(serverUri(server).resolve("api/v1/aprs/feeds"), null, null);
        if (reply.status() != 200 || !reply.body().isArray()) throw new IOException("Cannot discover NDJSON sources");
        List<Feed> result = new ArrayList<>();
        for (JsonNode feed : reply.body()) {
            if ("all".equals(feed.path("id").asText())) continue;
            try {
                UUID.fromString(feed.path("id").asText());
            } catch (IllegalArgumentException invalid) {
                continue;
            }
            result.add(new Feed(
                    feed.path("id").asText(),
                    feed.path("label").asText(),
                    feed.path("type").asText(),
                    feed.path("active").asBoolean(),
                    feed.path("health").asText(),
                    feed.path("txEnabled").asBoolean()));
        }
        return result;
    }
}
