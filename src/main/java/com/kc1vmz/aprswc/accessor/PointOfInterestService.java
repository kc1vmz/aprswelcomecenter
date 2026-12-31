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

import com.kc1vmz.aprswc.communication.AprsCallsign;
import com.kc1vmz.aprswc.communication.CommunicationScope;
import com.kc1vmz.aprswc.communication.DigiPath;
import com.kc1vmz.aprswc.constants.AprsSymbols;
import com.kc1vmz.aprswc.database.*;
import com.kc1vmz.aprswc.exceptions.ApiFailure;
import com.kc1vmz.aprswc.object.*;
import com.kc1vmz.aprswc.statistics.StatisticsRecorder;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PointOfInterestService {
    public record Edit(
            Long version,
            String name,
            String description,
            String latitude,
            String longitude,
            String symbolCode,
            String symbolTableId,
            boolean temporarilyUnavailable,
            DigiPath pathOverride) {
        public Edit(
                Long version,
                String name,
                String description,
                String latitude,
                String longitude,
                String symbolCode,
                String symbolTableId,
                boolean temporarilyUnavailable) {
            this(
                    version,
                    name,
                    description,
                    latitude,
                    longitude,
                    symbolCode,
                    symbolTableId,
                    temporarilyUnavailable,
                    DigiPath.DEFAULT);
        }
    }

    public record View(
            UUID id,
            long version,
            UUID welcomeCenterId,
            String name,
            String description,
            String latitude,
            String longitude,
            String symbolCode,
            String symbolTableId,
            boolean temporarilyUnavailable,
            String status,
            List<String> downReasons,
            DigiPath pathOverride) {}

    public record Snapshot(
            UUID id,
            long generation,
            String name,
            String description,
            String latitude,
            String longitude,
            String symbolCode,
            String symbolTableId,
            String callsignFrom,
            boolean up,
            CommunicationScope communicationScope,
            DigiPath pathOverride) {
        public Snapshot(
                UUID id,
                long generation,
                String name,
                String description,
                String latitude,
                String longitude,
                String symbolCode,
                String symbolTableId,
                String callsignFrom,
                boolean up,
                CommunicationScope communicationScope) {
            this(
                    id,
                    generation,
                    name,
                    description,
                    latitude,
                    longitude,
                    symbolCode,
                    symbolTableId,
                    callsignFrom,
                    up,
                    communicationScope,
                    DigiPath.DEFAULT);
        }

        public ObjectBeacon beacon(boolean active) {
            var beacon = new ObjectBeacon(
                    name,
                    callsignFrom,
                    longitude,
                    latitude,
                    symbolCode,
                    symbolTableId,
                    description,
                    active,
                    communicationScope,
                    pathOverride);
            return beacon;
        }
    }

    public record Changed(Snapshot previous, Snapshot current) {}

    private final PointOfInterestRepository pois;
    private final WelcomeCenterRepository centers;
    private final JdbcTemplate jdbc;
    private final CoordinateAccessor coordinates;
    private final ApplicationEventPublisher events;

    public PointOfInterestService(
            PointOfInterestRepository pois,
            WelcomeCenterRepository centers,
            JdbcTemplate jdbc,
            CoordinateAccessor coordinates,
            ApplicationEventPublisher events) {
        this.pois = pois;
        this.centers = centers;
        this.jdbc = jdbc;
        this.coordinates = coordinates;
        this.events = events;
    }

    public void lockNames() {
        jdbc.queryForObject("select id from aprs_object_name_lock where id=1 for update", Integer.class);
    }

    public void validateCenterName(String callsign) {
        if (callsign != null
                && pois.findByNameIgnoreCase(callsign.toUpperCase(Locale.ROOT)).isPresent())
            throw new ApiFailure(
                    HttpStatus.CONFLICT,
                    "CALLSIGN_CONFLICTS_WITH_A_POINT_OF_INTEREST_O_70A58D",
                    "Callsign conflicts with a Point of Interest object name");
    }

    public static void validateSender(String callsign) {
        if (!AprsCallsign.isTextAddress(callsign))
            throw new ApiFailure(
                    HttpStatus.BAD_REQUEST,
                    "WELCOME_CENTER_CALLSIGN_MUST_HAVE_1_6_LETTERS_CBE065",
                    "Welcome Center callsign must have at least 3 letters or digits and an optional SSID of 1–2 letters or digits (9 characters maximum)");
    }

    private WelcomeCenter center(UUID id) {
        return centers.findForUpdate(id)
                .orElseThrow(() -> new ApiFailure(
                        HttpStatus.NOT_FOUND,
                        "WELCOME_CENTER_NO_LONGER_EXISTS_4ACFC5",
                        "Welcome Center no longer exists"));
    }

    private PointOfInterest owned(UUID centerId, UUID id) {
        return pois.findById(id)
                .filter(p -> p.getWelcomeCenter().getId().equals(centerId))
                .orElseThrow(() -> new ApiFailure(
                        HttpStatus.NOT_FOUND,
                        "POINT_OF_INTEREST_NO_LONGER_EXISTS_IN_THIS_WE_9593C5",
                        "Point of Interest no longer exists in this Welcome Center"));
    }

    @Transactional(readOnly = true)
    public List<View> list(UUID centerId) {
        if (!centers.existsById(centerId))
            throw new ApiFailure(
                    HttpStatus.NOT_FOUND, "WELCOME_CENTER_NO_LONGER_EXISTS_4ACFC5", "Welcome Center no longer exists");
        return pois.findByWelcomeCenterIdOrderByName(centerId).stream()
                .map(this::view)
                .toList();
    }

    private View view(PointOfInterest p) {
        List<String> reasons = new ArrayList<>();
        if (!p.getWelcomeCenter().isOpen()) reasons.add("Welcome Center closed");
        if (p.isTemporarilyUnavailable()) reasons.add("Temporarily unavailable");
        return new View(
                p.getId(),
                p.getVersion(),
                p.getWelcomeCenter().getId(),
                p.getName(),
                p.getDescription(),
                p.getLatitude(),
                p.getLongitude(),
                p.getSymbolCode(),
                p.getSymbolTableId(),
                p.isTemporarilyUnavailable(),
                reasons.isEmpty() ? "UP" : "DOWN",
                reasons,
                p.getPathOverride());
    }

    public Snapshot snapshot(PointOfInterest p) {
        return new Snapshot(
                p.getId(),
                p.getBeaconGeneration(),
                p.getName(),
                Objects.toString(p.getDescription(), ""),
                p.getLatitude(),
                p.getLongitude(),
                p.getSymbolCode(),
                p.getSymbolTableId(),
                p.getWelcomeCenter().getCallsign().toUpperCase(Locale.ROOT),
                p.getWelcomeCenter().isOpen() && !p.isTemporarilyUnavailable(),
                CommunicationScope.of(p.getWelcomeCenter()),
                p.getPathOverride());
    }

    @Transactional
    public View save(UUID centerId, UUID id, Edit edit) {
        return save(centerId, id, edit, true);
    }

    View save(UUID centerId, UUID id, Edit edit, boolean notify) {
        lockNames();
        var center = center(centerId);
        validateSender(center.getCallsign());
        var p = id == null ? new PointOfInterest(edit.pathOverride()) : owned(centerId, id);
        if (id != null && (edit.version() == null || edit.version() != p.getVersion()))
            throw new ApiFailure(
                    HttpStatus.CONFLICT,
                    "POI_CENTER_CHANGED",
                    "Point of Interest or Welcome Center changed. Refresh and reopen the editor.");
        Snapshot previous = id == null ? null : snapshot(p);
        String name = Objects.toString(edit.name(), "").trim();
        if (name.matches("[A-Za-z0-9]{1,9}") || AprsCallsign.isTextAddress(name)) {
            name = name.toUpperCase(Locale.ROOT);
        } else if (name.length() > 9 || !name.matches("[0-9]{3}\\.[0-9]{1,3}(-[A-Za-z0-9]{0,2})?")) {
            throw new ApiFailure(
                    HttpStatus.BAD_REQUEST,
                    "NAME_MUST_BE_1_9_LETTERS_DIGITS_OR_A_FREQUENC_451954",
                    "Name must be letters or digits, a callsign such as CMARA-LR, or a frequency such as 146.52-ab (9 characters maximum)");
        }
        if (centers.findByCallsignIgnoreCase(name).isPresent()
                || pois.findByNameIgnoreCase(name)
                        .filter(other -> !other.getId().equals(id))
                        .isPresent())
            throw new ApiFailure(
                    HttpStatus.CONFLICT,
                    "OBJECT_NAME_IS_ALREADY_USED_BY_A_POI_OR_WELCO_E5739D",
                    "Object name is already used by a POI or Welcome Center");
        String description = Objects.toString(edit.description(), "");
        if (description.length() > 40 || !description.chars().allMatch(c -> c >= 32 && c <= 126))
            throw new ApiFailure(
                    HttpStatus.BAD_REQUEST,
                    "DESCRIPTION_MUST_BE_AT_MOST_40_PRINTABLE_ASCI_AC4C0D",
                    "Description must be at most 40 printable ASCII characters");
        AprsSymbols.validate(
                edit.symbolTableId(),
                edit.symbolCode(),
                id == null ? null : p.getSymbolTableId(),
                id == null ? null : p.getSymbolCode());
        p.setLatitude(coordinate(edit.latitude(), true));
        p.setLongitude(coordinate(edit.longitude(), false));
        if (id == null) {
            p.setId(UUID.randomUUID());
            p.setWelcomeCenter(center);
        }
        boolean availabilityChanged = p.isTemporarilyUnavailable() != edit.temporarilyUnavailable();
        p.setName(name);
        p.setDescription(description);
        p.setSymbolCode(edit.symbolCode());
        p.setSymbolTableId(edit.symbolTableId());
        p.setTemporarilyUnavailable(edit.temporarilyUnavailable());
        p.setPathOverride(edit.pathOverride());
        p.setBeaconGeneration(p.getBeaconGeneration() + 1);
        p = pois.saveAndFlush(p);
        if (notify
                && center.isStatisticsEnabled()
                && (previous == null || availabilityChanged || !previous.name().equals(name)))
            events.publishEvent(new StatisticsRecorder.Point(
                    centerId,
                    p.getId(),
                    name,
                    previous == null
                            ? "POI_CREATED"
                            : availabilityChanged
                                    ? (p.isTemporarilyUnavailable() ? "POI_UNAVAILABLE" : "POI_AVAILABLE")
                                    : "POI_RENAMED",
                    !center.isOpen() ? "CLOSED" : p.isTemporarilyUnavailable() ? "UNAVAILABLE" : "AVAILABLE"));
        if (notify) events.publishEvent(new Changed(previous, snapshot(p)));
        return view(p);
    }

    @Transactional
    public void delete(UUID centerId, UUID id, long version) {
        lockNames();
        center(centerId);
        var p = owned(centerId, id);
        if (p.getVersion() != version)
            throw new ApiFailure(
                    HttpStatus.CONFLICT, "POI_CHANGED", "Point of Interest changed. Refresh and try again.");
        var previous = snapshot(p);
        if (p.getWelcomeCenter().isStatisticsEnabled())
            events.publishEvent(
                    new StatisticsRecorder.Point(centerId, p.getId(), p.getName(), "POI_DELETED", "DELETED"));
        pois.delete(p);
        pois.flush();
        events.publishEvent(new Changed(previous, null));
    }
    /** Capture before changing parent fields, inside the parent's transaction. */
    public List<Snapshot> beforeCenterChange(WelcomeCenter center) {
        return pois.findByWelcomeCenterIdOrderByName(center.getId()).stream()
                .map(this::snapshot)
                .toList();
    }

    public void afterCenterChange(WelcomeCenter center, List<Snapshot> previous) {
        if (previous.isEmpty()) return;
        validateSender(center.getCallsign());
        for (var old : previous) {
            var p = owned(center.getId(), old.id());
            p.setBeaconGeneration(p.getBeaconGeneration() + 1);
            pois.saveAndFlush(p);
            events.publishEvent(new Changed(old, snapshot(p)));
        }
    }

    public void deleteForCenter(WelcomeCenter center) {
        for (var p : pois.findByWelcomeCenterIdOrderByName(center.getId())) {
            var previous = snapshot(p);
            pois.delete(p);
            events.publishEvent(new Changed(previous, null));
        }
        pois.flush();
    }

    public boolean canSend(Snapshot expected, boolean active) {
        if (active)
            return pois.findById(expected.id())
                    .map(p -> {
                        var now = snapshot(p);
                        return now.up()
                                && now.generation() == expected.generation()
                                && now.callsignFrom().equals(expected.callsignFrom())
                                && now.name().equals(expected.name());
                    })
                    .orElse(false);
        // Do not let an old withdrawal hide a restored POI or a newly reused object name.
        if (pois.findByName(expected.name())
                .map(p -> snapshot(p).up()
                        && (!p.getId().equals(expected.id())
                                || snapshot(p).callsignFrom().equals(expected.callsignFrom())))
                .orElse(false)) return false;
        return centers.findByCallsignIgnoreCase(expected.name())
                .filter(WelcomeCenter::isOpen)
                .isEmpty();
    }

    public List<Snapshot> liveSnapshots() {
        return pois.findAll().stream().map(this::snapshot).filter(Snapshot::up).toList();
    }

    String coordinate(String text, boolean latitude) {
        String value = Objects.toString(text, "").trim().toUpperCase(Locale.ROOT);
        int width = latitude ? 2 : 3, maximum = latitude ? 90 : 180;
        try {
            if (value.matches("[+-]?[0-9]+(\\.[0-9]+)?")) {
                var decimal = new BigDecimal(value);
                if (decimal.abs().compareTo(BigDecimal.valueOf(maximum)) > 0) throw new IllegalArgumentException();
                var result = coordinates.convertToAprsCoordinate(new DecimalCoordinatePair(
                        latitude ? BigDecimal.ZERO : decimal, latitude ? decimal : BigDecimal.ZERO));
                return latitude ? result.getLatitude() : result.getLongitude();
            }
            if (!value.matches(latitude ? "[0-9]{4}\\.[0-9]{2}[NS]" : "[0-9]{5}\\.[0-9]{2}[EW]"))
                throw new IllegalArgumentException();
            int degrees = Integer.parseInt(value.substring(0, width));
            double minutes = Double.parseDouble(value.substring(width, value.length() - 1));
            if (degrees > maximum || minutes >= 60 || (degrees == maximum && minutes != 0))
                throw new IllegalArgumentException();
            return value;
        } catch (RuntimeException failure) {
            throw new ApiFailure(
                    HttpStatus.BAD_REQUEST,
                    latitude ? "INVALID_LATITUDE" : "INVALID_LONGITUDE",
                    (latitude ? "Latitude" : "Longitude") + " must be valid APRS notation or decimal degrees");
        }
    }
}
