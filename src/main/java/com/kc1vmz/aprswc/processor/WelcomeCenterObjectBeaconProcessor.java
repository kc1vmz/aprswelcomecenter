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

import com.kc1vmz.aprswc.accessor.PointOfInterestService;
import com.kc1vmz.aprswc.accessor.WelcomeCenterAccessor;
import com.kc1vmz.aprswc.communication.CommunicationScope;
import com.kc1vmz.aprswc.constants.ObjectSymbolTableConstants;
import com.kc1vmz.aprswc.database.CommunicationInstanceRepository;
import com.kc1vmz.aprswc.object.CommunicationInstance;
import com.kc1vmz.aprswc.object.ObjectBeacon;
import com.kc1vmz.aprswc.object.WelcomeCenter;
import jakarta.annotation.PreDestroy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class WelcomeCenterObjectBeaconProcessor {
    private static final Logger log = LoggerFactory.getLogger(WelcomeCenterObjectBeaconProcessor.class);
    private static final String STATUS_MESSAGE = "Welcome Center - %s - %s";

    private final WelcomeCenterAccessor welcomeCenterAccessor;
    private final PointOfInterestService pois;
    private final CommunicationInstanceRepository instances;
    private final ObjectBeaconQueue objectBeaconQueue;
    private final ScheduledThreadPoolExecutor worker;
    private final Map<UUID, Cycle> cycles;

    private record Cycle(long version, long startedAt, List<ScheduledFuture<?>> pending) {
        void cancel() {
            pending.forEach(task -> task.cancel(false));
        }
    }

    public WelcomeCenterObjectBeaconProcessor(
            WelcomeCenterAccessor welcomeCenterAccessor,
            PointOfInterestService pois,
            CommunicationInstanceRepository instances,
            ObjectBeaconQueue objectBeaconQueue) {
        this.welcomeCenterAccessor = welcomeCenterAccessor;
        this.pois = pois;
        this.instances = instances;
        this.objectBeaconQueue = objectBeaconQueue;
        cycles = new HashMap<>();
        worker = new ScheduledThreadPoolExecutor(1, runnable -> new Thread(runnable, "PeriodicObjectBeacons"));
        worker.setRemoveOnCancelPolicy(true);
    }

    @EventListener(ApplicationReadyEvent.class)
    void start() {
        worker.scheduleWithFixedDelay(this::tick, 60, 5, TimeUnit.SECONDS);
    }

    private void tick() {
        try {
            queueDueBeacons(System.nanoTime());
        } catch (RuntimeException exception) {
            log.error("Periodic object beacon cycle failed", exception);
        }
    }

    void queueDueBeacons(long now) {
        var routes = new HashMap<UUID, CommunicationInstance>();
        for (var route : instances.findAll())
            if ("ACTIVE".equals(route.getState()) && route.getObjectBeaconIntervalMinutes() > 0)
                routes.put(route.getId(), route);
        cycles.entrySet().removeIf(entry -> {
            var route = routes.get(entry.getKey());
            if (route != null && route.getVersion() == entry.getValue().version()) return false;
            entry.getValue().cancel();
            return true;
        });
        var due = routes.values().stream()
                .filter(route -> {
                    var last = cycles.get(route.getId());
                    return last == null
                            || now - last.startedAt()
                                    >= TimeUnit.MINUTES.toNanos(route.getObjectBeaconIntervalMinutes());
                })
                .toList();
        if (due.isEmpty()) return;

        var centers = welcomeCenterAccessor.findAll().collectList().block();
        var snapshots = pois.liveSnapshots();
        for (var route : due) {
            var previous = cycles.get(route.getId());
            if (previous != null) previous.cancel();
            for (var center : centers) beaconWelcomeCenterObject(center, route);
            var eligible = snapshots.stream()
                    .filter(snapshot ->
                            snapshot.communicationScope().allows(route.getId().toString()))
                    .toList();
            var pending = new ArrayList<ScheduledFuture<?>>();
            long interval = TimeUnit.MINUTES.toMillis(route.getObjectBeaconIntervalMinutes());
            for (int i = 0; i < eligible.size(); i++) {
                var snapshot = eligible.get(i);
                pending.add(worker.schedule(
                        () -> {
                            var beacon = snapshot.beacon(true);
                            offerPeriodic(beacon, route, () -> pois.canSend(snapshot, true));
                        },
                        (long) (interval * ((double) i / eligible.size())),
                        TimeUnit.MILLISECONDS));
            }
            cycles.put(route.getId(), new Cycle(route.getVersion(), now, pending));
        }
    }

    void beaconWelcomeCenterObject(WelcomeCenter welcomeCenter, CommunicationInstance route) {
        if (welcomeCenter.isOpen()
                && welcomeCenter.getLatitude() != null
                && welcomeCenter.getLongitude() != null
                && CommunicationScope.of(welcomeCenter).allows(route.getId().toString())) {
            String statusMessage = String.format(
                    STATUS_MESSAGE,
                    welcomeCenter.getName(),
                    (welcomeCenter.getDescription() != null) ? welcomeCenter.getDescription() : "");
            String symbolCode = welcomeCenter.getSymbolCode();
            String symbolId = welcomeCenter.getSymbolId();

            if (symbolCode == null) {
                symbolCode = ObjectSymbolTableConstants.DEFAULT_SYMBOL_TABLE_CODE;
            }
            if (symbolId == null) {
                symbolId = ObjectSymbolTableConstants.DEFAULT_SYMBOL_TABLE_ID;
            }

            ObjectBeacon objectBeacon = new ObjectBeacon(
                    welcomeCenter.getCallsign(),
                    welcomeCenter.getCallsign(),
                    welcomeCenter.getLongitude(),
                    welcomeCenter.getLatitude(),
                    symbolCode,
                    symbolId,
                    statusMessage,
                    true,
                    CommunicationScope.of(welcomeCenter),
                    welcomeCenter.getPathOverride());
            offerPeriodic(objectBeacon, route, () -> welcomeCenterAccessor
                    .findOpenById(welcomeCenter.getId())
                    .filter(current -> Objects.equals(current.getCallsign(), welcomeCenter.getCallsign()))
                    .hasElement()
                    .block());
        }
    }

    private void offerPeriodic(ObjectBeacon beacon, CommunicationInstance route, BooleanSupplier objectPermitted) {
        beacon.setTargetInstanceIds(Set.of(route.getId()));
        beacon.setTransmissionPermitted(() -> instances
                        .findById(route.getId())
                        .filter(current -> "ACTIVE".equals(current.getState()))
                        .filter(current -> current.getVersion() == route.getVersion())
                        .filter(current -> current.getObjectBeaconIntervalMinutes() > 0)
                        .isPresent()
                && objectPermitted.getAsBoolean());
        objectBeaconQueue.offer(beacon);
    }

    @PreDestroy
    void stop() {
        worker.shutdownNow();
    }
}
