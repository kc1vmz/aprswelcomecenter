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
package com.kc1vmz.aprswc.accessor;

import com.kc1vmz.aprswc.database.*;
import com.kc1vmz.aprswc.enumeration.*;
import com.kc1vmz.aprswc.exceptions.ApiFailure;
import com.kc1vmz.aprswc.object.CommunicationCategory;
import com.kc1vmz.aprswc.object.WelcomeRegion;
import java.time.Instant;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public record WelcomeCenterMigration(
        WelcomeCenterRepository centers,
        WelcomeCenterAccessor centerWriter,
        CommunicationPolicyRepository policies,
        CommunicationPolicyAccessor policyWriter,
        CommunicationCategoryRepository categories,
        PointOfInterestRepository points,
        PointOfInterestService pointWriter,
        TransactionTemplate transactions,
        @Value("${aprswc.application-version.version}") String version) {
    public record Result(
            UUID id, String name, String callsign, int regions, int policies, int points, int expired, int topics) {}

    public ExportData exportData(UUID id) {
        return transactions.execute(tx -> {
            pointWriter.lockNames();
            var c = centers.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
            return new ExportData(
                    ExportData.FORMAT,
                    ExportData.VERSION,
                    version,
                    Instant.now(),
                    ExportData.Center.from(c),
                    c.getRegions().stream().map(ExportData.Region::from).toList(),
                    policies.findByWelcomeCenterId(id).stream()
                            .map(ExportData.Policy::from)
                            .toList(),
                    points.findByWelcomeCenterIdOrderByName(id).stream()
                            .map(ExportData.Point::from)
                            .toList());
        });
    }

    private static void check(boolean valid) {
        if (!valid)
            throw new ApiFailure(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_MIGRATION",
                    "Invalid or unsupported Welcome Center migration file");
    }

    private void location(String latitude, String longitude) {
        pointWriter.coordinate(latitude, true);
        pointWriter.coordinate(longitude, false);
    }

    private WelcomeRegion region(ExportData.Region r) {
        check(r != null && r.type() != null);
        switch (r.type()) {
            case CIRCLE -> {
                location(r.centerLatitude(), r.centerLongitude());
                check(r.diameter() != null && r.diameter() > 0 && r.unit() != null);
            }
            case RECTANGLE -> {
                location(r.topLeftLatitude(), r.topLeftLongitude());
                location(r.bottomRightLatitude(), r.bottomRightLongitude());
            }
            case POLYGON -> check(r.vertices() != null
                    && r.vertices().stream()
                            .allMatch(v -> v != null && v.getLatitude() != null && v.getLongitude() != null));
        }
        return r.build();
    }

    public Result receive(ExportData data, boolean preview) {
        check(ExportData.FORMAT.equals(data.format())
                && data.formatVersion() == ExportData.VERSION
                && data.welcomeCenter() != null
                && data.regions() != null
                && data.communicationPolicies() != null
                && data.pointsOfInterest() != null);
        return transactions.execute(tx -> {
            if (preview) tx.setRollbackOnly();
            pointWriter.lockNames();
            var input = data.welcomeCenter();
            PointOfInterestService.validateSender(input.callsign());
            if (centers.findByCallsignIgnoreCase(input.callsign().trim()).isPresent())
                throw new ApiFailure(
                        HttpStatus.CONFLICT,
                        "MIGRATION_DUPLICATE",
                        "A Welcome Center already uses this callsign",
                        input.callsign());
            if (input.latitude() != null || input.longitude() != null) location(input.latitude(), input.longitude());
            var center = centerWriter.createInTransaction(
                    input.build(data.regions().stream().map(this::region).toList()));
            for (var p : data.pointsOfInterest()) {
                check(p != null);
                pointWriter.save(center.getId(), null, p.edit(), false);
            }
            int expired = 0, topics = 0;
            for (var p : data.communicationPolicies()) {
                check(p != null && p.topicParameters() != null && p.communicationEventType() != null);
                CommunicationCategory category = null;
                if (p.communicationEventType() == CommunicationEventType.ON_REQUEST) {
                    check(p.command() != null);
                    category = categories.findAll().stream()
                            .filter(c -> p.command().equals(c.getCommand()))
                            .findFirst()
                            .orElse(null);
                    check(category != null);
                }
                try {
                    policyWriter.saveInTransaction(null, p.build(center, category));
                    if (p.contentSource() == PolicyContentSource.TINYTOPICS) topics++;
                } catch (ApiFailure ex) {
                    if (!"ONE_TIME_SCHEDULE_MUST_BE_IN_THE_FUTURE_5DD08C".equals(ex.getCode())) throw ex;
                    expired++;
                }
            }
            return new Result(
                    preview ? null : center.getId(),
                    center.getName(),
                    center.getCallsign(),
                    data.regions().size(),
                    data.communicationPolicies().size() - expired,
                    data.pointsOfInterest().size(),
                    expired,
                    topics);
        });
    }
}
