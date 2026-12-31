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

import com.kc1vmz.aprswc.accessor.CommunicationPolicyAccessor;
import com.kc1vmz.aprswc.accessor.IgnoreStationAccessor;
import com.kc1vmz.aprswc.accessor.StationAccessor;
import com.kc1vmz.aprswc.accessor.StationPacketAccessor;
import com.kc1vmz.aprswc.accessor.WelcomeCenterAccessor;
import com.kc1vmz.aprswc.accessor.WelcomeCenterWeatherReportAccessor;
import com.kc1vmz.aprswc.communication.AprsMessageProtocol;
import com.kc1vmz.aprswc.communication.CommunicationScope;
import com.kc1vmz.aprswc.communication.IncomingCommandService;
import com.kc1vmz.aprswc.communication.MessageDeliveryService;
import com.kc1vmz.aprswc.enumeration.CommunicationEventType;
import com.kc1vmz.aprswc.enumeration.DistanceUnit;
import com.kc1vmz.aprswc.enumeration.MessageType;
import com.kc1vmz.aprswc.enumeration.PacketType;
import com.kc1vmz.aprswc.enumeration.StationCommandType;
import com.kc1vmz.aprswc.enumeration.StationState;
import com.kc1vmz.aprswc.object.CommunicationEvent;
import com.kc1vmz.aprswc.object.CommunicationPolicy;
import com.kc1vmz.aprswc.object.Station;
import com.kc1vmz.aprswc.object.StationCommand;
import com.kc1vmz.aprswc.object.StationMessage;
import com.kc1vmz.aprswc.object.StationPacket;
import com.kc1vmz.aprswc.object.StationPosition;
import com.kc1vmz.aprswc.object.WelcomeCenter;
import com.kc1vmz.aprswc.object.WelcomeCenterWeatherReport;
import com.kc1vmz.aprswc.parser.LocationPacketParser;
import com.kc1vmz.aprswc.parser.MicEPacketParser;
import com.kc1vmz.aprswc.parser.PacketParser;
import com.kc1vmz.aprswc.parser.WeatherPacketParser;
import com.kc1vmz.aprswc.statistics.StatisticsRecorder;
import com.kc1vmz.aprswc.utils.GeoFenceUtils;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class StationPacketProcessor {
    private static final Logger objectLog = LoggerFactory.getLogger("ProcessorObjectLog");

    private final StatisticsRecorder statistics;
    private final PolicyAutomationProcessor automation;
    private final MessageDeliveryService deliveries;
    private final IncomingCommandService incomingCommands;

    public StationPacketProcessor(PolicyAutomationProcessor automation) {
        this(
                automation,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null);
    }

    @Autowired
    public StationPacketProcessor(
            PolicyAutomationProcessor automation,
            StationPacketQueue queue,
            StationPacketAccessor stationPacketAccessor,
            IgnoreStationAccessor ignoreStationAccessor,
            StationAccessor stationAccessor,
            PacketParser packetParser,
            StationCommandProcessor stationCommandProcessor,
            StationCommandQueue stationCommandQueue,
            WelcomeCenterAccessor welcomeCenterAccessor,
            CommunicationPolicyAccessor communicationPolicyAccessor,
            CommunicationEventQueue communicationEventQueue,
            WeatherPacketParser weatherPacketParser,
            MicEPacketParser micEPacketParser,
            LocationPacketParser locationPacketParser,
            GeoFenceUtils geoFenceUtils,
            StationMessageQueue stationMessageQueue,
            WelcomeCenterWeatherReportAccessor welcomeCenterWeatherReportAccessor,
            MessageDeliveryService deliveries,
            IncomingCommandService incomingCommands,
            StatisticsRecorder statistics) {
        this.statistics = statistics;
        this.incomingCommands = incomingCommands;
        this.deliveries = deliveries;
        this.automation = automation;
        this.queue = queue;
        this.stationPacketAccessor = stationPacketAccessor;
        this.ignoreStationAccessor = ignoreStationAccessor;
        this.stationAccessor = stationAccessor;
        this.packetParser = packetParser;
        this.stationCommandProcessor = stationCommandProcessor;
        this.stationCommandQueue = stationCommandQueue;
        this.welcomeCenterAccessor = welcomeCenterAccessor;
        this.communicationPolicyAccessor = communicationPolicyAccessor;
        this.communicationEventQueue = communicationEventQueue;
        this.weatherPacketParser = weatherPacketParser;
        this.micEPacketParser = micEPacketParser;
        this.locationPacketParser = locationPacketParser;
        this.geoFenceUtils = geoFenceUtils;
        this.stationMessageQueue = stationMessageQueue;
        this.welcomeCenterWeatherReportAccessor = welcomeCenterWeatherReportAccessor;
    }

    private final StationPacketQueue queue;

    private final StationPacketAccessor stationPacketAccessor;

    private final IgnoreStationAccessor ignoreStationAccessor;

    private final StationAccessor stationAccessor;

    private final PacketParser packetParser;

    private final StationCommandProcessor stationCommandProcessor;

    private final StationCommandQueue stationCommandQueue;

    private final WelcomeCenterAccessor welcomeCenterAccessor;

    private final CommunicationPolicyAccessor communicationPolicyAccessor;

    private final CommunicationEventQueue communicationEventQueue;

    private final WeatherPacketParser weatherPacketParser;

    private final MicEPacketParser micEPacketParser;

    private final LocationPacketParser locationPacketParser;

    private final GeoFenceUtils geoFenceUtils;

    private final StationMessageQueue stationMessageQueue;

    private final WelcomeCenterWeatherReportAccessor welcomeCenterWeatherReportAccessor;

    private final ExecutorService worker =
            Executors.newSingleThreadExecutor(runnable -> new Thread(runnable, "StationPacketProcessor"));

    @PostConstruct
    void start() {
        worker.submit(this::process);
    }

    private void process() {
        while (!Thread.currentThread().isInterrupted()) {
            try {
                StationPacket value = queue.take();
                processPacket(value);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException exception) {
                objectLog.error("StationPacketProcessor failed", exception);
            }
        }
    }

    void processPacket(StationPacket originalPacket) {
        StationPacket packet = new StationPacket(originalPacket);

        PacketType packetType = parsePacket(packet);
        originalPacket.setCallsign(packet.getCallsign());

        if (packetType == PacketType.UNKNOWN) {
            objectLog.debug(
                    "Unknown StationPacket[packetProcessorId={}, callsign={}, receivedTime={}, command={}]",
                    packet.getPacketProcessorId(),
                    packet.getCallsign(),
                    packet.getReceivedTime(),
                    packet.getCommand());
            return;
        }

        if ((isIgnoreStation(packet.getCallsign())) && (packetType != PacketType.MESSAGE)) {
            // ignore it
            return;
        }

        savePacket(originalPacket);

        Station station = null;

        try {
            station = stationAccessor.findByCallsign(packet.getCallsign()).block();
        } catch (Exception e) {
            objectLog.warn("Exception caught", e);
        }
        if (station == null) {
            station = new Station(UUID.randomUUID(), packet.getCallsign(), StationState.UNKNOWN, null);
            stationAccessor.create(station).block();
        }

        switch (packetType) {
            case PacketType.STATUS:
                automation.statusHeard(packet, station);
                break;
            case PacketType.MESSAGE:
                processMessagePacket(packet, station);
                break;
            case PacketType.MICE:
                processMicEPacket(packet, station);
                break;
            case PacketType.WEATHER:
                processWeatherPacket(packet, station);
                break;
            case PacketType.LOCATION:
                WelcomeCenterWeatherReport report = processWeatherPacket(packet, station);
                processLocationPacket(packet, station, report);
                break;
            default:
                break;
        }
    }

    private void processStationPosition(
            Station station, StationPosition stationPosition, String packetProcessorId, boolean privatePacket) {
        if ((station == null) || (stationPosition == null)) {
            return;
        }

        List<StationPosition> lastPositions = determineLastStationPositions(station);
        lastPositions.addFirst(stationPosition);

        // persist this new packet
        stationAccessor.addPosition(station.getId(), stationPosition).block();

        List<WelcomeCenter> allWelcomeCenters =
                welcomeCenterAccessor.findAll().collectList().block();
        if (allWelcomeCenters != null)
            for (var center : allWelcomeCenters)
                crossings(center, station, lastPositions, packetProcessorId, privatePacket);
    }

    static int crossing(List<StationPosition> positions, Predicate<StationPosition> inside) {
        if (positions.size() < 4) return 0;
        boolean current = inside.test(positions.getFirst());
        if (inside.test(positions.get(1)) != current
                || inside.test(positions.get(2)) != current
                || inside.test(positions.get(3)) == current) return 0;
        return current ? 1 : -1;
    }

    void crossings(
            WelcomeCenter center,
            Station station,
            List<StationPosition> positions,
            String route,
            boolean privatePacket) {
        if (!center.isOpen() || !CommunicationScope.of(center).allows(route)) return;
        Predicate<StationPosition> inside = p -> geoFenceUtils.isInWelcomeCenter(center, p);
        int transition = crossing(positions, inside);
        if (center.isStatisticsEnabled() && !privatePacket) {
            var call = station.getCallsign();
            if (inside.test(positions.getFirst()))
                statistics.station(center.getId(), "STATION_FIRST_HEARD", call, route, null, null);
            if (transition != 0)
                statistics.station(
                        center.getId(),
                        transition > 0 ? "WELCOME_CENTER_ENTERED" : "WELCOME_CENTER_EXITED",
                        call,
                        route,
                        null,
                        null);
            for (var region : center.getRegions()) {
                int change = crossing(positions, p -> geoFenceUtils.isInGeoFenceRegion(region, p));
                if (change != 0)
                    statistics.station(
                            center.getId(), change > 0 ? "REGION_ENTERED" : "REGION_EXITED", call, route, region, null);
            }
        }
        if (transition != 0)
            triggerEvents(
                    center,
                    station,
                    transition > 0 ? CommunicationEventType.ENTER_REGION : CommunicationEventType.EXIT_REGION,
                    route,
                    privatePacket);
    }

    private void processLocationPacket(
            StationPacket packet, Station station, WelcomeCenterWeatherReport weatherReport) {
        StationPosition stationPosition = null;
        if ((weatherReport == null)
                || (weatherReport.getLatitude() == null)
                || (weatherReport.getLongitude() == null)) {
            // no position in the weather report
            stationPosition = determineStationPosition(packet, station);
        } else {
            stationPosition = new StationPosition(
                    UUID.randomUUID(),
                    station.getCallsign(),
                    weatherReport.getLongitude(),
                    weatherReport.getLatitude(),
                    weatherReport.getReportTime());
        }
        processStationPosition(
                station,
                stationPosition,
                packet.getPacketProcessorId(),
                packet.getCommand() != null && packet.getCommand().contains("!x!"));
        if (stationPosition != null) automation.positionCommentHeard(packet, station);
    }

    void triggerEvents(
            WelcomeCenter welcomeCenter, Station station, CommunicationEventType eventType, String packetProcessorId) {
        triggerEvents(welcomeCenter, station, eventType, packetProcessorId, false);
    }

    private void triggerEvents(
            WelcomeCenter welcomeCenter,
            Station station,
            CommunicationEventType eventType,
            String packetProcessorId,
            boolean privatePacket) {
        if (!welcomeCenter.isOpen() || !CommunicationScope.of(welcomeCenter).allows(packetProcessorId)) {
            return;
        }
        // determine the communication policies and execute them
        try {
            List<CommunicationPolicy> policies = communicationPolicyAccessor
                    .findByWelcomeCenterId(welcomeCenter.getId())
                    .collectList()
                    .block();
            if ((policies == null) || (policies.isEmpty())) {
                return;
            }
            for (CommunicationPolicy policy : policies) {
                if (policy.getCommunicationEventType().equals(eventType)) {
                    // trigger this event to occur
                    CommunicationEvent communicationEvent = new CommunicationEvent(
                            UUID.randomUUID(),
                            welcomeCenter,
                            eventType,
                            policy.getId(),
                            station.getCallsign(),
                            packetProcessorId,
                            privatePacket);
                    communicationEventQueue.offer(communicationEvent);
                }
            }
        } catch (Exception e) {
            objectLog.error("Exception caught triggering welcome center enter events", e);
        }
    }

    void triggerEnterEvents(WelcomeCenter welcomeCenter, Station station, String packetProcessorId) {
        triggerEvents(welcomeCenter, station, CommunicationEventType.ENTER_REGION, packetProcessorId);
    }

    void triggerExitEvents(WelcomeCenter welcomeCenter, Station station, String packetProcessorId) {
        triggerEvents(welcomeCenter, station, CommunicationEventType.EXIT_REGION, packetProcessorId);
    }

    private void savePacket(StationPacket packet) {
        stationPacketAccessor.save(packet).block();
    }

    boolean essentiallyStopped(StationPosition positionFirst, StationPosition positionSecond) {
        if ((positionFirst == null) || (positionSecond == null)) {
            return true;
        }
        // are these points within 50 feet of each other
        return geoFenceUtils.isInGeofenceCircle(
                positionFirst.getLongitude(), positionFirst.getLatitude(), 50, DistanceUnit.FEET, positionSecond);
    }

    List<StationPosition> determineLastStationPositions(Station station) {
        return stationAccessor.findPositions(station.getId(), 5).collectList().block();
    }

    StationPosition determineStationPosition(StationPacket packet, Station station) {
        return locationPacketParser.parseLocationPacket(packet, station);
    }

    public WelcomeCenterWeatherReport processWeatherPacket(StationPacket packet, Station station) {
        WelcomeCenterWeatherReport report = weatherPacketParser.parseWeatherPacket(packet);
        if (report != null) {
            welcomeCenterWeatherReportAccessor.create(report).block();
        }
        return report;
    }

    void processMicEPacket(StationPacket packet, Station station) {
        StationPosition stationPosition = micEPacketParser.parseMicEPacket(packet, station);
        processStationPosition(
                station,
                stationPosition,
                packet.getPacketProcessorId(),
                packet.getCommand() != null && packet.getCommand().contains("!x!"));
    }

    private void processMessagePacket(StationPacket packet, Station station) {
        determineCallsignTo(packet);
        if (deliveries != null
                && deliveries.acknowledge(packet.getCallsign(), packet.getCallsignTo(), packet.getCommand())) return;
        var center =
                welcomeCenterAccessor.findOpenByCallsign(packet.getCallsignTo()).block();
        if (center == null || !CommunicationScope.of(center).allows(packet.getPacketProcessorId())) {
            // not ours
            return;
        }
        // handle ack and rej
        if (isAckOrRej(packet)) {
            // Unmatched protocol response; do not interpret as an application command.
            return;
        }
        boolean recognized = isWelcomeCenterCommand(packet);
        boolean first = !recognized
                || incomingCommands == null
                || incomingCommands.claim(center.getId(), packet.getCallsign(), packet.getCommand());
        if (first
                && center.isStatisticsEnabled()
                && packet.getCommand() != null
                && !packet.getCommand().contains("!x!")
                && !isIgnoreStation(packet.getCallsign())) {
            statistics.received(
                    center.getId(), packet.getCommand(), packet.getCallsign(), packet.getPacketProcessorId());
            if (recognized)
                statistics.station(
                        center.getId(),
                        "COMMAND_RECEIVED",
                        packet.getCallsign(),
                        packet.getPacketProcessorId(),
                        null,
                        stationCommandProcessor.recognizedCommand(packet.getCommand()));
        }
        if (recognized) {
            ackPacket(packet, center);
            if (first) processWelcomeCenterCommand(packet);
        } else {
            rejectPacket(packet, center);
        }
    }

    private void rejectPacket(StationPacket packet, WelcomeCenter center) {
        String ackId = getPacketAckId(packet);
        if (ackId != null) {
            StationMessage stationMessage = new StationMessage(
                    UUID.randomUUID(),
                    packet.getCallsign(),
                    packet.getCallsignTo(),
                    center,
                    null,
                    "rej" + ackId,
                    packet.getPacketProcessorId(),
                    MessageType.MESSAGE);
            stationMessage.setRequiresOpenCenter(true);
            stationMessageQueue.offer(stationMessage);
        }
    }

    private void ackPacket(StationPacket packet, WelcomeCenter center) {
        String ackId = getPacketAckId(packet);
        if (ackId != null) {
            StationMessage stationMessage = new StationMessage(
                    UUID.randomUUID(),
                    packet.getCallsign(),
                    packet.getCallsignTo(),
                    center,
                    null,
                    "ack" + ackId,
                    packet.getPacketProcessorId(),
                    MessageType.MESSAGE);
            stationMessage.setRequiresOpenCenter(true);
            stationMessageQueue.offer(stationMessage);
        }
    }

    private String getPacketAckId(StationPacket packet) {
        return AprsMessageProtocol.identifier(packet.getCommand());
    }

    void processWelcomeCenterCommand(StationPacket packet) {
        StationCommandType type = StationCommandType.UNKNOWN; // will get filled in later
        WelcomeCenter welcomeCenter =
                welcomeCenterAccessor.findOpenByCallsign(packet.getCallsignTo()).block();
        if (welcomeCenter == null || !CommunicationScope.of(welcomeCenter).allows(packet.getPacketProcessorId()))
            return;
        StationCommand command = new StationCommand(
                UUID.randomUUID(),
                packet.getCallsign(),
                welcomeCenter,
                packet.getReceivedTime(),
                packet.getCommand(),
                type);
        command.setPacketProcessorId(packet.getPacketProcessorId());
        stationCommandQueue.offer(command);
    }

    private void determineCallsignTo(StationPacket packet) {
        String content = packet.getCommand();
        if ((content == null) || (content.isBlank()) || (content.isEmpty())) {
            return;
        }
        content = content.substring(1); // skip over message DTI character

        try {
            int indexToSep = content.indexOf(":");
            if (indexToSep == -1) {
                objectLog.error("Could not find callsignTo separator - " + content);
                return;
            }
            String callsignTo = content.substring(0, indexToSep);
            packet.setCallsignTo(callsignTo.stripTrailing().toUpperCase());
            content = content.substring(indexToSep + 1);
            packet.setCommand(AprsMessageProtocol.normalize(content));
        } catch (Exception e) {
            objectLog.error("Exception caught parsing message", e);
            return;
        }
    }

    private boolean isWelcomeCenterCommand(StationPacket packet) {
        String content = packet.getCommand();
        if ((content == null) || (content.isBlank()) || (content.isEmpty())) {
            return false;
        }
        return stationCommandProcessor.isRecognizedCommand(packet.getCommand());
    }

    private boolean isIgnoreStation(String callsign) {
        return ignoreStationAccessor.isIgnoreStation(callsign);
    }

    private boolean isAckOrRej(StationPacket packet) {
        String content = packet.getCommand();
        if ((content == null) || (content.isBlank()) || (content.isEmpty())) {
            return false;
        }
        if (content.startsWith("ack") || content.startsWith("rej")) {
            return true;
        }
        return false;
    }

    private PacketType parsePacket(StationPacket packet) {
        return packetParser.parse(packet);
    }

    @PreDestroy
    void stop() {
        worker.shutdownNow();
    }
}
