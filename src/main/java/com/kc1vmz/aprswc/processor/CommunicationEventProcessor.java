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
import com.kc1vmz.aprswc.accessor.WelcomeCenterAccessor;
import com.kc1vmz.aprswc.communication.CommunicationScope;
import com.kc1vmz.aprswc.content.PolicyContentService;
import com.kc1vmz.aprswc.enumeration.CommunicationEventType;
import com.kc1vmz.aprswc.enumeration.MessageType;
import com.kc1vmz.aprswc.object.CommunicationEvent;
import com.kc1vmz.aprswc.object.CommunicationPolicy;
import com.kc1vmz.aprswc.object.StationMessage;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class CommunicationEventProcessor {
    private static final Logger log = LoggerFactory.getLogger(CommunicationEventProcessor.class);

    private final CommunicationEventQueue queue;

    private final CommunicationPolicyAccessor communicationPolicyAccessor;

    private final StationMessageQueue stationMessageQueue;

    private final WelcomeCenterAccessor welcomeCenterAccessor;

    private final ExecutorService worker =
            Executors.newSingleThreadExecutor(runnable -> new Thread(runnable, "CommunicationEventProcessor"));

    private final PolicyContentService content;

    public CommunicationEventProcessor(
            CommunicationEventQueue queue,
            CommunicationPolicyAccessor communicationPolicyAccessor,
            StationMessageQueue stationMessageQueue,
            WelcomeCenterAccessor welcomeCenterAccessor,
            PolicyContentService content) {
        this.queue = queue;
        this.communicationPolicyAccessor = communicationPolicyAccessor;
        this.stationMessageQueue = stationMessageQueue;
        this.welcomeCenterAccessor = welcomeCenterAccessor;
        this.content = content;
    }

    @PostConstruct
    void start() {
        worker.submit(this::process);
    }

    private void process() {
        while (!Thread.currentThread().isInterrupted()) {
            try {
                CommunicationEvent value = queue.take();
                processEvent(value);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException exception) {
                log.error("CommunicationEventProcessor failed", exception);
            }
        }
    }

    void processEvent(CommunicationEvent event) {
        if ((event.getType().equals(CommunicationEventType.ENTER_REGION))
                || (event.getType().equals(CommunicationEventType.EXIT_REGION))) {
            CommunicationPolicy policy =
                    communicationPolicyAccessor.findById(event.getContext()).block();
            processCommunicationPolicy(event, policy);
        }
    }

    void processCommunicationPolicy(CommunicationEvent event, CommunicationPolicy policy) {
        // need to send a StationMessage based on the
        if (policy == null || policy.getWelcomeCenter() == null) {
            return;
        }
        var center = welcomeCenterAccessor
                .findOpenById(policy.getWelcomeCenter().getId())
                .block();
        if (center == null || !CommunicationScope.of(center).allows(event.getPacketProcessorId())) return;
        if (policy.getMessageType().equals(MessageType.MESSAGE)) {
            StationMessage stationMessage = new StationMessage(
                    UUID.randomUUID(),
                    event.getCallsign(),
                    center.getCallsign(),
                    center,
                    null,
                    content.resolve(policy),
                    null,
                    MessageType.MESSAGE);
            stationMessage.setStatisticsOrigin(
                    event.isPrivatePacket() ? "PRIVATE" : event.getType().name());
            stationMessage.setOriginPolicy(policy.getId(), policy.getVersion());
            stationMessage.setPacketProcessorId(event.getPacketProcessorId());
            stationMessage.setRequiresOpenCenter(true);
            stationMessageQueue.offer(stationMessage);
        }
    }

    @PreDestroy
    void stop() {
        worker.shutdownNow();
    }
}
