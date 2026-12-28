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
package com.kc1vmz.aprswc.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.kc1vmz.aprswc.accessor.ContainmentDeletionService;
import com.kc1vmz.aprswc.database.PointOfInterestRepository;
import com.kc1vmz.aprswc.database.WelcomeCenterRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
class WelcomeCenterMigrationTest {
    private static final String BASE = "/api/v1/welcome-centers/";
    private static final String DATA =
            """
{"format":"APRSWelcomeCenter","formatVersion":1,"welcomeCenter":{"name":"Migration","callsign":"W1MIG","latitude":"42","longitude":"-71"},
"regions":[{"type":"RECTANGLE","name":"Area","topLeftLongitude":"-72","topLeftLatitude":"43","bottomRightLongitude":"-70","bottomRightLatitude":"41"}],
"pointsOfInterest":[{"name":"MIGPOI","latitude":"42","longitude":"-71","symbolTableId":"/","symbolCode":"-"}],
"communicationPolicies":[{"communicationEventType":"ENTER_REGION","messageText":"Hello","contentSource":"TEXT","topicParameters":{}},
{"communicationEventType":"SCHEDULED_ONCE","automation":{"timeZone":"UTC","scheduledAt":"2000-01-01T12:00:00"},"messageText":"Past","contentSource":"TEXT","topicParameters":{}}]}
""";

    private WebTestClient.ResponseSpec send(WebTestClient client, String suffix, String body) {
        return client.post()
                .uri(BASE + "exportData" + suffix)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange();
    }

    @Test
    void migrate(
            @Autowired WebTestClient client,
            @Autowired WelcomeCenterRepository centers,
            @Autowired PointOfInterestRepository points,
            @Autowired ContainmentDeletionService deletions) {
        try {
            send(client, "/validation", DATA)
                    .expectStatus()
                    .isOk()
                    .expectBody()
                    .jsonPath("$.expired")
                    .isEqualTo(1);
            assertThat(centers.findByCallsignIgnoreCase("W1MIG")).isEmpty();
            send(client, "", DATA.replace("Hello", "")).expectStatus().isBadRequest();
            assertThat(points.findByName("MIGPOI")).isEmpty();
            send(client, "", DATA).expectStatus().isCreated();
            var center = centers.findByCallsignIgnoreCase("W1MIG").orElseThrow();
            assertThat(center.isOpen()).isFalse();
            assertThat(center.getCommunicationMode()).isEqualTo("ALL");
            assertThat(points.findByName("MIGPOI").orElseThrow().isTemporarilyUnavailable())
                    .isTrue();
            send(client, "", DATA).expectStatus().isEqualTo(409);
            var json = client.get()
                    .uri(BASE + center.getId() + "/exportData")
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody(String.class)
                    .returnResult()
                    .getResponseBody();
            assertThat(json)
                    .contains("MIGPOI", "Hello", "Area")
                    .doesNotContain(
                            "Past",
                            "temporarilyUnavailable",
                            "pathOverride",
                            "communicationMode",
                            "communicationInstanceIds",
                            "\"status\"",
                            "\"id\"");
            deletions.deleteWelcomeCenter(center.getId());
            send(client, "", json).expectStatus().isCreated();
            assertThat(centers.findByCallsignIgnoreCase("W1MIG").orElseThrow().getId())
                    .isNotEqualTo(center.getId());
        } finally {
            centers.findByCallsignIgnoreCase("W1MIG").ifPresent(c -> deletions.deleteWelcomeCenter(c.getId()));
        }
    }
}
