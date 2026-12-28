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

import com.kc1vmz.aprswc.exceptions.ApiFailure;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.util.Locale;
import java.util.Objects;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;

@Embeddable
public record DigiPath(
        @Column(name = "digi_path_mode", nullable = false, length = 10) String mode,
        @Column(name = "digi_path", length = 80) String path) {
    public static final DigiPath DEFAULT = new DigiPath("DEFAULT", null);

    public DigiPath {
        if ("DEFAULT".equals(mode) || "DIRECT".equals(mode)) path = null;
        else {
            if (!"CUSTOM".equals(mode) || path == null || path.chars().anyMatch(c -> c < 32 || c > 126))
                throw invalid();
            String[] parts = path.toUpperCase(Locale.ROOT).split(",", -1);
            if (parts.length > 8) throw invalid();
            for (int i = 0; i < parts.length; i++) {
                String part = parts[i].trim();
                if (part.isEmpty() || part.matches(".*[ *:><].*") || part.matches("QA[A-Z]|TCPIP|TCPXX"))
                    throw invalid();
                parts[i] = part;
            }
            path = String.join(",", parts);
            if (path.length() > 80) throw invalid();
        }
    }

    private static ApiFailure invalid() {
        return new ApiFailure(HttpStatus.BAD_REQUEST, "INVALID_DIGI_PATH", "Invalid digipeater path");
    }

    public static String resolve(DigiPath override, String fallback) {
        if (override == null || "DEFAULT".equals(override.mode)) return Objects.toString(fallback, "");
        return Objects.toString(override.path, "");
    }

    public static boolean supported(String type, String path) {
        if (path == null || path.isBlank()) return true;
        for (String part : path.split(",", -1))
            if (!AprsCallsign.supportsSource(type, part.trim())) {
                LoggerFactory.getLogger(DigiPath.class)
                        .warn("Skipping transmission: {} cannot encode digipeater path {}", type, path);
                return false;
            }
        return true;
    }

    public static String suffix(String path) {
        return path == null || path.isBlank() ? "" : "," + path;
    }

    static DigiPath station(JdbcTemplate jdbc, String to) {
        return jdbc
                .query(
                        "select digi_path_mode,digi_path from stations where upper(callsign)=upper(?)",
                        (rs, i) -> new DigiPath(rs.getString(1), rs.getString(2)),
                        to)
                .stream()
                .findFirst()
                .orElse(DEFAULT);
    }
}
