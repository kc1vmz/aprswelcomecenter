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

import com.kc1vmz.aprswc.accessor.StationPacketAccessor;
import com.kc1vmz.aprswc.database.CommunicationInstanceRepository;
import com.kc1vmz.aprswc.object.*;
import com.kc1vmz.aprswc.processor.StationPacketQueue;
import com.kc1vmz.aprswc.processor.aprs.is.*;
import com.kc1vmz.aprswc.processor.aprs.kiss.*;
import com.kc1vmz.aprswc.processor.aprs.tnc2.*;
import jakarta.annotation.PreDestroy;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class CommunicationInstanceManager {
    private final CenterCommunicationRouting routing;
    private final NdjsonTransmissionStore ndjsonTransmissions;

    public record Health(String status, String lastError, LocalDateTime lastPacketTime) {}

    private final StationPacketAccessor history;
    private final MessageDeliveryService deliveries;
    private final CommunicationInstanceRepository repository;
    private final StationPacketQueue packets;
    private final APRSUtilityAccessor utility;
    private final Map<UUID, ManagedPacketListener> workers = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler =
            Executors.newScheduledThreadPool(2, r -> new Thread(r, "Communication-maintenance"));
    private volatile boolean running;

    public CommunicationInstanceManager(
            CommunicationInstanceRepository repository, StationPacketQueue packets, APRSUtilityAccessor utility) {
        this(repository, packets, utility, null, null);
    }

    public CommunicationInstanceManager(
            CommunicationInstanceRepository repository,
            StationPacketQueue packets,
            APRSUtilityAccessor utility,
            MessageDeliveryService deliveries,
            CenterCommunicationRouting routing) {
        this(repository, packets, utility, deliveries, routing, null);
    }

    public CommunicationInstanceManager(
            CommunicationInstanceRepository repository,
            StationPacketQueue packets,
            APRSUtilityAccessor utility,
            MessageDeliveryService deliveries,
            CenterCommunicationRouting routing,
            StationPacketAccessor history) {
        this(repository, packets, utility, deliveries, routing, history, null);
    }

    @Autowired
    public CommunicationInstanceManager(
            CommunicationInstanceRepository repository,
            StationPacketQueue packets,
            APRSUtilityAccessor utility,
            MessageDeliveryService deliveries,
            CenterCommunicationRouting routing,
            StationPacketAccessor history,
            NdjsonTransmissionStore ndjsonTransmissions) {
        this.ndjsonTransmissions = ndjsonTransmissions;
        this.history = history;
        this.routing = routing;
        this.deliveries = deliveries;
        this.repository = repository;
        this.packets = packets;
        this.utility = utility;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        running = true;
        reconcile();
        scheduler.scheduleWithFixedDelay(
                () -> workers.values().forEach(ManagedPacketListener::checkWriteTimeout), 1, 1, TimeUnit.SECONDS);
        scheduler.scheduleWithFixedDelay(
                () -> {
                    try {
                        reconcile();
                    } catch (RuntimeException e) {
                        LoggerFactory.getLogger(getClass()).error("Communication reconciliation failed", e);
                    }
                },
                1,
                1,
                TimeUnit.SECONDS);
    }

    public synchronized void reconcile() {
        if (!running) return;
        Map<UUID, CommunicationInstance> desired = new HashMap<>();
        repository.findAll().forEach(c -> desired.put(c.getId(), c));
        for (var entry : workers.entrySet()) {
            var c = desired.get(entry.getKey());
            var w = entry.getValue();
            if (c == null || !"ACTIVE".equals(c.getState()) || c.getVersion() != w.config.version()) {
                if (w.stop()) workers.remove(entry.getKey(), w);
            }
        }
        for (var c : desired.values()) {
            if (!"ACTIVE".equals(c.getState()) || workers.containsKey(c.getId())) continue;
            // A failed stop must retain exclusive ownership of the serial device.
            if (c.getType().endsWith("_SERIAL")
                    && c.getSerialDevice() != null
                    && workers.values().stream()
                            .anyMatch(w -> w.config.type().endsWith("_SERIAL")
                                    && SerialDeviceIdentity.identity(c.getSerialDevice())
                                            .equals(SerialDeviceIdentity.identity(w.config.serialDevice())))) continue;
            var config = CommunicationConfig.from(c);
            ManagedPacketListener worker = null;
            if ("NDJSON".equals(c.getType())) {
                var cursor = new NdjsonTransport.Cursor();
                worker = new ManagedPacketListener(
                        config,
                        packets,
                        () -> new NdjsonTransport(config, ndjsonTransmissions, cursor, packet -> {
                            if (history != null) history.recordRecovered(packet);
                        }));
            } else if ("APRS_IS".equals(c.getType())) {
                worker = new PacketListenerInternetServer(config, packets, utility);
            } else if ("TNC2_TCP".equals(c.getType())) {
                worker = new PacketListenerTNC2(config, packets);
            } else if ("TNC2_SERIAL".equals(c.getType())) {
                worker = new PacketListenerTNC2(config, packets);
            } else if ("KENWOOD_SERIAL".equals(c.getType())) {
                worker = new ManagedPacketListener(config, packets, () -> new KenwoodSerialTransport(config));
            } else {
                worker = new PacketListenerKISS(config, packets);
            }
            if (history != null)
                worker.setPacketLogger(raw -> {
                    int separator = raw.indexOf('>');
                    history.recordTransmitted(new StationPacket(
                            UUID.randomUUID(),
                            config.id().toString(),
                            separator < 0 ? null : raw.substring(0, separator),
                            LocalDateTime.now(),
                            raw,
                            null,
                            "TX"));
                });
            workers.put(c.getId(), worker);
            worker.start();
        }
    }

    public Health health(UUID id) {
        var w = workers.get(id);
        return w == null
                ? new Health("STOPPED", null, null)
                : new Health(w.health(), w.lastError(), w.lastPacketTime());
    }

    public boolean sendMessage(String id, String from, String to, String content, Runnable onSent) {
        return sendMessage(id, from, to, content, () -> true, onSent);
    }

    public boolean sendMessage(
            String id, String from, String to, String content, BooleanSupplier permitted, Runnable onSent) {
        if (deliveries != null) return deliveries.send(id, from, to, content, permitted, onSent);
        return sendUntracked(id, from, to, content, permitted, onSent);
    }

    public boolean sendUntracked(
            String id, String from, String to, String content, BooleanSupplier permitted, Runnable onSent) {
        return sendUntracked(id, from, to, content, permitted, onSent, false);
    }

    public boolean sendUntracked(
            String id,
            String from,
            String to,
            String content,
            BooleanSupplier permitted,
            Runnable onSent,
            boolean standalone) {
        return sendWithPath(id, from, to, content, permitted, onSent, standalone, null);
    }

    public boolean sendWithPath(
            String id,
            String from,
            String to,
            String content,
            BooleanSupplier permitted,
            Runnable onSent,
            boolean standalone,
            String frozen) {
        if (id == null) return false;
        try {
            var w = workers.get(UUID.fromString(id));
            UUID owner = routing.senderCenter(from);
            if (w == null) return false;
            String path = frozen != null
                    ? frozen
                    : DigiPath.resolve(
                            to != null && to.startsWith("BLN") ? routing.centerPath(owner) : routing.stationPath(to),
                            w.config.digiPath());
            return DigiPath.supported(w.config.type(), path)
                    && (owner == null || AprsCallsign.supportsSource(w.config.type(), from))
                    && w.send(
                            t -> t.sendMessage(from, to, content, path),
                            () -> permitted.getAsBoolean()
                                    && (standalone ? "CONNECTED".equals(w.health()) : routing.permits(owner, id)),
                            onSent);
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    public boolean isNdjson(String route) {
        try {
            var worker = workers.get(UUID.fromString(route));
            return worker != null && "NDJSON".equals(worker.config.type());
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    public boolean sendRemotePolicy(
            String route,
            String from,
            String to,
            String content,
            boolean status,
            BooleanSupplier permitted,
            Runnable onSent,
            String requestId,
            Consumer<NdjsonSendException> onFailure) {
        var worker = workers.get(UUID.fromString(route));
        UUID owner = routing.senderCenter(from);
        if (worker == null) return false;
        String path = DigiPath.resolve(routing.centerPath(owner), worker.config.digiPath());
        return worker.send(
                t -> {
                    if (status) t.sendStatus(from, content, path);
                    else t.sendMessage(from, to, content, path);
                },
                () -> routing.permits(owner, route) && permitted.getAsBoolean(),
                onSent,
                requestId,
                onFailure);
    }

    public boolean sendRemoteTracked(
            String id,
            String from,
            String to,
            String content,
            BooleanSupplier permitted,
            Runnable onSent,
            boolean standalone,
            String requestId,
            Consumer<NdjsonSendException> onFailure,
            String path) {
        if (id == null) return false;
        var worker = workers.get(UUID.fromString(id));
        UUID owner = routing.senderCenter(from);
        return worker != null
                && worker.send(
                        t -> t.sendMessage(from, to, content, path),
                        () -> permitted.getAsBoolean() && (standalone || routing.permits(owner, id)),
                        onSent,
                        requestId,
                        onFailure);
    }

    public boolean sendStatus(String id, String from, String content, BooleanSupplier permitted, Runnable onSent) {
        if (id == null) return false;
        try {
            var worker = workers.get(UUID.fromString(id));
            UUID owner = routing.senderCenter(from);
            if (worker == null) return false;
            String path = DigiPath.resolve(routing.centerPath(owner), worker.config.digiPath());
            return DigiPath.supported(worker.config.type(), path)
                    && (owner == null || AprsCallsign.supportsSource(worker.config.type(), from))
                    && worker.send(
                            t -> t.sendStatus(from, content, path),
                            () -> permitted.getAsBoolean() && routing.permits(owner, id),
                            onSent);
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    public void sendBulletin(String from, String to, String content) {
        sendBulletin(null, from, to, content, () -> true);
    }

    public List<String> connectedRoutes(UUID centerId) {
        return workers.entrySet().stream()
                .filter(entry -> "CONNECTED".equals(entry.getValue().health()))
                .map(entry -> entry.getKey().toString())
                .filter(id -> routing.permits(centerId, id))
                .toList();
    }

    public boolean isEligible(UUID centerId, String instanceId) {
        return routing.permits(centerId, instanceId);
    }

    public UUID centerIdForSender(String callsign) {
        return routing.senderCenter(callsign);
    }

    public void sendBulletin(UUID centerId, String from, String to, String content, BooleanSupplier permitted) {
        UUID owner = centerId == null ? routing.senderCenter(from) : centerId;
        var override = routing.centerPath(owner);
        workers.forEach((id, w) -> {
            if (owner != null && !AprsCallsign.supportsSource(w.config.type(), from)) return;
            String path = DigiPath.resolve(override, w.config.digiPath());
            if (!DigiPath.supported(w.config.type(), path)) return;
            w.send(
                    t -> t.sendMessage(from, to, content, path),
                    () -> permitted.getAsBoolean() && routing.permits(owner, id.toString()),
                    () -> routing.bulletinSent(owner, id.toString(), path));
        });
    }

    public void sendObject(ObjectBeacon beacon) {
        workers.forEach((id, w) -> {
            if (beacon.getTargetInstanceIds() != null
                    && !beacon.getTargetInstanceIds().contains(id)) return;
            if (!AprsCallsign.supportsSource(w.config.type(), beacon.getCallsignFrom())) return;
            String path = DigiPath.resolve(beacon.getPathOverride(), w.config.digiPath());
            if (!DigiPath.supported(w.config.type(), path)) return;
            w.send(
                    t -> t.sendObject(beacon, path),
                    () -> beacon.isTransmissionPermitted()
                            && routing.permits(beacon.getCommunicationScope(), id.toString(), !beacon.isActive()),
                    () -> {});
        });
    }

    @PreDestroy
    public synchronized void stop() {
        running = false;
        scheduler.shutdownNow();
        workers.values().forEach(ManagedPacketListener::stop);
    }
}
