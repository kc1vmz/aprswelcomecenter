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
import static org.mockito.Mockito.*;

import com.kc1vmz.aprswc.accessor.*;
import com.kc1vmz.aprswc.communication.CommunicationInstanceManager;
import com.kc1vmz.aprswc.communication.CommunicationScope;
import com.kc1vmz.aprswc.communication.MessageIdentifierService;
import com.kc1vmz.aprswc.content.InformationResponseText;
import com.kc1vmz.aprswc.content.PolicyContentService;
import com.kc1vmz.aprswc.database.ApplicationSettingsRepository;
import com.kc1vmz.aprswc.database.CommunicationInstanceRepository;
import com.kc1vmz.aprswc.enumeration.*;
import com.kc1vmz.aprswc.object.*;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

class ClosedCenterProcessingTest {
    private WelcomeCenter center() {
        return new WelcomeCenter(
                UUID.randomUUID(),
                "Center",
                "Description",
                "KC1VMZ",
                null,
                "KC1VMZ",
                null,
                null,
                null,
                null,
                "07106.00W",
                "4218.00N",
                "c",
                "/",
                List.of());
    }

    @Test
    void periodicBeaconsOnlyForOpenCenters() {
        var queue = mock(ObjectBeaconQueue.class);
        var processor = new WelcomeCenterObjectBeaconProcessor(null, null, null, queue);
        var route = new CommunicationInstance();
        route.setId(UUID.randomUUID());
        var center = center();
        center.setStatus(WelcomeCenterStatus.CLOSED);
        processor.beaconWelcomeCenterObject(center, route);
        verifyNoInteractions(queue);
        center.setStatus(WelcomeCenterStatus.OPEN);
        processor.beaconWelcomeCenterObject(center, route);
        verify(queue).offer(any());
    }

    @Test
    void periodicBeaconsUseEachRouteIntervalAndRejectQueuedBeaconsAfterDisabling() {
        var accessor = mock(WelcomeCenterAccessor.class);
        var pois = mock(PointOfInterestService.class);
        var instances = mock(CommunicationInstanceRepository.class);
        var queue = mock(ObjectBeaconQueue.class);
        var center = center();
        center.setStatus(WelcomeCenterStatus.OPEN);
        when(accessor.findAll()).thenReturn(Flux.just(center));
        when(accessor.findOpenById(center.getId())).thenReturn(Mono.just(center));
        var fast = routeWithInterval(10);
        var slow = routeWithInterval(30);
        var disabled = routeWithInterval(0);
        when(instances.findAll()).thenReturn(List.of(fast, slow, disabled));
        when(instances.findById(fast.getId())).thenReturn(Optional.of(fast));
        var snapshot = new PointOfInterestService.Snapshot(
                UUID.randomUUID(),
                1,
                "TESTPO",
                "",
                "4218.00N",
                "07106.00W",
                "c",
                "/",
                center.getCallsign(),
                true,
                CommunicationScope.of(center));
        when(pois.liveSnapshots()).thenReturn(List.of(snapshot));

        var processor = new WelcomeCenterObjectBeaconProcessor(accessor, pois, instances, queue);
        try {
            processor.queueDueBeacons(0);
            var first = ArgumentCaptor.forClass(ObjectBeacon.class);
            verify(queue, timeout(2000).times(4)).offer(first.capture());
            assertThat(first.getAllValues())
                    .extracting(ObjectBeacon::getTargetInstanceIds)
                    .containsExactlyInAnyOrder(
                            Set.of(fast.getId()), Set.of(fast.getId()), Set.of(slow.getId()), Set.of(slow.getId()));
            var fastCenter = first.getAllValues().stream()
                    .filter(b -> b.getObjectName().equals(center.getCallsign()))
                    .filter(b -> b.getTargetInstanceIds().contains(fast.getId()))
                    .findFirst()
                    .orElseThrow();
            assertThat(fastCenter.isTransmissionPermitted()).isTrue();
            clearInvocations(queue);
            processor.queueDueBeacons(TimeUnit.MINUTES.toNanos(10));
            var second = ArgumentCaptor.forClass(ObjectBeacon.class);
            verify(queue, timeout(2000).times(2)).offer(second.capture());
            assertThat(second.getAllValues())
                    .allMatch(b -> b.getTargetInstanceIds().equals(Set.of(fast.getId())));
            fast.setObjectBeaconIntervalMinutes(0);
            assertThat(fastCenter.isTransmissionPermitted()).isFalse();
            clearInvocations(queue);
            processor.queueDueBeacons(TimeUnit.MINUTES.toNanos(20));
            verifyNoInteractions(queue);
        } finally {
            processor.stop();
        }
    }

    private CommunicationInstance routeWithInterval(int minutes) {
        var route = new CommunicationInstance();
        route.setId(UUID.randomUUID());
        route.setObjectBeaconIntervalMinutes(minutes);
        return route;
    }

    @Test
    void dailyAnnouncementsSkipClosedCentersAndRecheckBeforeSending() {
        var daily = new WelcomeCenterDailyProcessor(
                null, null, new InformationResponseText(mock(ApplicationSettingsRepository.class)));
        var queue = mock(StationMessageQueue.class);
        ReflectionTestUtils.setField(daily, "stationMessageQueue", queue);
        var center = center();
        center.setStatus(WelcomeCenterStatus.CLOSED);
        daily.processWelcomeCenter(center);
        verifyNoInteractions(queue);
        center.setStatus(WelcomeCenterStatus.OPEN);
        daily.processWelcomeCenter(center);
        var captured = ArgumentCaptor.forClass(StationMessage.class);
        verify(queue).offer(captured.capture());

        var centers = mock(WelcomeCenterAccessor.class);
        var communications = mock(CommunicationInstanceManager.class);
        var sender =
                new StationMessageProcessor(null, null, null, null, null, null, mock(MessageIdentifierService.class));
        ReflectionTestUtils.setField(sender, "welcomeCenterAccessor", centers);
        ReflectionTestUtils.setField(sender, "communications", communications);
        when(centers.findOpenById(center.getId())).thenReturn(Mono.empty());
        sender.processMessage(captured.getValue());
        verify(centers).findOpenById(center.getId());
        verifyNoInteractions(communications);
    }

    @Test
    void closedCentersDoNotGenerateEnterOrExitEvents() {
        var processor = new StationPacketProcessor(mock(PolicyAutomationProcessor.class));
        var policies = mock(CommunicationPolicyAccessor.class);
        var queue = mock(CommunicationEventQueue.class);
        ReflectionTestUtils.setField(processor, "communicationPolicyAccessor", policies);
        ReflectionTestUtils.setField(processor, "communicationEventQueue", queue);
        var center = center();
        center.setStatus(WelcomeCenterStatus.CLOSED);
        processor.triggerEnterEvents(center, null, "test");
        processor.triggerExitEvents(center, null, "test");
        verifyNoInteractions(policies, queue);
    }

    @Test
    void pendingRegionEventsRecheckCurrentStateBeforeGeneratingMessages() {
        var processor = new CommunicationEventProcessor(null, null, null, null, new PolicyContentService(null, null));
        var centers = mock(WelcomeCenterAccessor.class);
        var queue = mock(StationMessageQueue.class);
        ReflectionTestUtils.setField(processor, "welcomeCenterAccessor", centers);
        ReflectionTestUtils.setField(processor, "stationMessageQueue", queue);
        var center = center(); // Stale OPEN snapshot, now closed in database.
        var policy = new CommunicationPolicy(
                UUID.randomUUID(),
                null,
                center,
                "Hello",
                null,
                null,
                MessageType.MESSAGE,
                CommunicationEventType.ENTER_REGION,
                "BLN1");
        when(centers.findOpenById(center.getId())).thenReturn(Mono.empty());
        for (var type : List.of(CommunicationEventType.ENTER_REGION, CommunicationEventType.EXIT_REGION)) {
            processor.processCommunicationPolicy(
                    new CommunicationEvent(null, center, type, policy.getId(), "N1TEST", null), policy);
        }
        verifyNoInteractions(queue);
        when(centers.findOpenById(center.getId())).thenReturn(Mono.just(center));
        processor.processCommunicationPolicy(
                new CommunicationEvent(
                        null, center, CommunicationEventType.ENTER_REGION, policy.getId(), "N1TEST", null),
                policy);
        verify(queue).offer(argThat(StationMessage::isRequiresOpenCenter));
    }

    @Test
    void closedCenterIgnoresInboundMessagesWithoutAckOrReject() {
        var processor = new StationPacketProcessor(mock(PolicyAutomationProcessor.class));
        var centers = mock(WelcomeCenterAccessor.class);
        var messages = mock(StationMessageQueue.class);
        var commands = mock(StationCommandQueue.class);
        ReflectionTestUtils.setField(processor, "welcomeCenterAccessor", centers);
        ReflectionTestUtils.setField(processor, "stationMessageQueue", messages);
        ReflectionTestUtils.setField(processor, "stationCommandQueue", commands);
        when(centers.findOpenByCallsign("KC1VMZ")).thenReturn(Mono.empty());
        for (String content : List.of("HELP{1", "STOP{2", "START{3", "UNKNOWN{4")) {
            StationPacket packet = new StationPacket(null, "test", "N1TEST", null, ":KC1VMZ   :" + content, null);
            ReflectionTestUtils.invokeMethod(processor, "processMessagePacket", packet, null);
        }
        verifyNoInteractions(messages, commands);
    }

    @Test
    void pendingCommandsAreDiscardedWhileClosedWithoutChangingIgnoreList() {
        var processor = new StationCommandProcessor(
                null, null, null, null, null, null, new PolicyContentService(null, null), null, null);
        var centers = mock(WelcomeCenterAccessor.class);
        var messages = mock(StationMessageQueue.class);
        var ignores = mock(IgnoreStationAccessor.class);
        ReflectionTestUtils.setField(processor, "welcomeCenterAccessor", centers);
        ReflectionTestUtils.setField(processor, "stationMessageQueue", messages);
        ReflectionTestUtils.setField(processor, "ignoreStationAccessor", ignores);
        var center = center();
        when(centers.findOpenById(center.getId())).thenReturn(Mono.empty());
        for (String command : List.of("HELP", "INFO", "START", "STOP", "WEATHER")) {
            processor.processCommand(
                    new StationCommand(null, "N1TEST", center, null, command, StationCommandType.UNKNOWN));
        }
        verifyNoInteractions(messages, ignores);
    }

    @Test
    void outgoingAutomaticMessagesAreDiscardedIfCenterClosedSinceQueueing() {
        var processor =
                new StationMessageProcessor(null, null, null, null, null, null, mock(MessageIdentifierService.class));
        var centers = mock(WelcomeCenterAccessor.class);
        var settings = mock(CommunicationInstanceManager.class);
        var messages = mock(StationMessageAccessor.class);
        ReflectionTestUtils.setField(processor, "welcomeCenterAccessor", centers);
        ReflectionTestUtils.setField(processor, "communications", settings);
        ReflectionTestUtils.setField(processor, "stationMessageAccessor", messages);
        var center = center();
        when(centers.findOpenById(center.getId())).thenReturn(Mono.empty());
        var message = new StationMessage(null, "N1TEST", "KC1VMZ", center, null, "Welcome", null, MessageType.MESSAGE);
        message.setRequiresOpenCenter(true);
        processor.processMessage(message);
        verifyNoInteractions(settings, messages);
    }
}
