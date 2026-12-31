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
package com.kc1vmz.aprswc.processor;

import static org.assertj.core.api.Assertions.assertThat;

import com.kc1vmz.aprswc.accessor.*;
import com.kc1vmz.aprswc.enumeration.*;
import com.kc1vmz.aprswc.object.*;
import com.kc1vmz.aprswc.statistics.StatisticsRecorder;
import com.kc1vmz.aprswc.utils.GeoFenceUtils;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
class CenterStatisticsTest {
    @Test
    void combinedCoverage() {
        var a = new WelcomeRegion(
                null,
                "A",
                null,
                RegionType.RECTANGLE,
                "07400.00W",
                "4400.00N",
                "07200.00W",
                "4200.00N",
                null,
                null,
                null,
                null);
        var b = new WelcomeRegion(
                null,
                "B",
                null,
                RegionType.RECTANGLE,
                "07300.00W",
                "4400.00N",
                "07100.00W",
                "4200.00N",
                null,
                null,
                null,
                null);
        var center = new WelcomeCenter(
                null, "Test", null, "W1STA", null, null, null, null, null, null, null, null, "c", "/", List.of(a, b));
        var fences = new GeoFenceUtils();
        var outside = new StationPosition(null, "W1STA", "07500.00W", "4300.00N", null);
        var left = new StationPosition(null, "W1STA", "07330.00W", "4300.00N", null);
        var both = new StationPosition(null, "W1STA", "07230.00W", "4300.00N", null);
        var right = new StationPosition(null, "W1STA", "07130.00W", "4300.00N", null);
        assertThat(StationPacketProcessor.crossing(
                        List.of(right, both, left, outside), p -> fences.isInWelcomeCenter(center, p)))
                .isOne();
        assertThat(StationPacketProcessor.crossing(
                        List.of(right, right, right, both), p -> fences.isInWelcomeCenter(center, p)))
                .isZero();
        assertThat(StationPacketProcessor.crossing(
                        List.of(outside, outside, outside, right), p -> fences.isInWelcomeCenter(center, p)))
                .isEqualTo(-1);
    }

    @Test
    void history(
            @Autowired WelcomeCenterAccessor centers,
            @Autowired StatisticsRecorder recorder,
            @Autowired WebTestClient client,
            @Autowired JdbcTemplate jdbc,
            @Autowired PointOfInterestService pois) {
        var c = new WelcomeCenter(
                null, "Statistics", null, "W1STA", null, null, null, null, null, null, null, null, "c", "/", List.of());
        c.setStatisticsEnabled(true);
        var saved = centers.create(c).block();
        var id = saved.getId();
        String base = "/api/v1/welcome-centers/" + id + "/statistics";
        try {
            for (int i = 0; i < 2; i++) recorder.station(id, "STATION_FIRST_HEARD", "W1ABC-1", "test", null, null);
            recorder.station(id, "COMMAND_RECEIVED", "W1ABC-1", "test", null, "HELP");
            for (int i = 0; i < 2; i++) recorder.received(id, "HELP{12", "W1ABC-1", "test");
            for (String type : List.of("WELCOME_CENTER_ENTERED", "WELCOME_CENTER_EXITED", "WELCOME_CENTER_ENTERED"))
                recorder.station(id, type, "W1ABC-1", "test", null, null);
            client.get()
                    .uri(base + "/visits")
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody()
                    .jsonPath("$.rows[0].COMPLETED_VISITS")
                    .isEqualTo(1)
                    .jsonPath("$.rows[0].INCOMPLETE_VISITS")
                    .isEqualTo(1);
            recorder.bulletin(id, "test", "BULLETIN_SENT", null, null);
            var point = pois.save(
                    id, null, new PointOfInterestService.Edit(null, "STATSPOI", "", "42", "-71", "c", "/", false));
            pois.delete(id, point.id(), point.version());
            client.get()
                    .uri(base)
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody()
                    .jsonPath("$.rows[0].FIRST_HEARD")
                    .isEqualTo(1)
                    .jsonPath("$.rows[0].BULLETINS")
                    .isEqualTo(1)
                    .jsonPath("$.rows[0].RECEIVED")
                    .isEqualTo(1)
                    .jsonPath("$.since")
                    .isNotEmpty();
            for (String tab :
                    List.of("stations", "commands", "activity", "messages", "events", "delivery", "points-of-interest"))
                client.get()
                        .uri(base + "/" + tab)
                        .exchange()
                        .expectStatus()
                        .isOk()
                        .expectBody()
                        .jsonPath("$.rows[0]")
                        .exists()
                        .jsonPath("$.rows[0].ORIGIN")
                        .doesNotHaveJsonPath()
                        .jsonPath("$.rows[0].POLICY_ID")
                        .doesNotHaveJsonPath()
                        .jsonPath("$.rows[0].ROUTE")
                        .doesNotHaveJsonPath();
            client.get().uri(base + "/regions").exchange().expectStatus().isOk();
            saved.setStatisticsEnabled(false);
            centers.replace(id, saved).block();
            for (int i = 0; i < 2; i++) recorder.received(id, "HELP{12", "W1ABC-1", "test");
            for (String type : List.of("WELCOME_CENTER_ENTERED", "WELCOME_CENTER_EXITED", "WELCOME_CENTER_ENTERED"))
                recorder.station(id, type, "W1ABC-1", "test", null, null);
            client.get()
                    .uri(base + "/visits")
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody()
                    .jsonPath("$.rows[0].COMPLETED_VISITS")
                    .isEqualTo(1)
                    .jsonPath("$.rows[0].INCOMPLETE_VISITS")
                    .isEqualTo(1);
            client.get()
                    .uri(base)
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody()
                    .jsonPath("$.enabled")
                    .isEqualTo(false)
                    .jsonPath("$.rows[0].RECEIVED")
                    .isEqualTo(1);
        } finally {
            centers.delete(id).block();
        }
        assertThat(jdbc.queryForObject(
                        "select count(*) from welcome_center_events where center_id=?", Integer.class, id))
                .isZero();
    }
}
