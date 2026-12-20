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

import com.kc1vmz.aprswc.enumeration.*;
import com.kc1vmz.aprswc.object.*;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

public record ExportData(
        String format,
        int formatVersion,
        String applicationVersion,
        Instant exportedAt,
        Center welcomeCenter,
        List<Region> regions,
        List<Policy> communicationPolicies,
        List<Point> pointsOfInterest) {
    public static final String FORMAT = "APRSWelcomeCenter";
    public static final int VERSION = 1;

    public record Center(
            String name,
            String description,
            String callsign,
            String ownerName,
            String ownerCallsign,
            String organizationName,
            String organizationCallsign,
            String contactName,
            String contactCallsign,
            String longitude,
            String latitude,
            String symbolCode,
            String symbolId) {
        static Center from(WelcomeCenter x) {
            return new Center(
                    x.getName(),
                    x.getDescription(),
                    x.getCallsign(),
                    x.getOwnerName(),
                    x.getOwnerCallsign(),
                    x.getOrganizationName(),
                    x.getOrganizationCallsign(),
                    x.getContactName(),
                    x.getContactCallsign(),
                    x.getLongitude(),
                    x.getLatitude(),
                    x.getSymbolCode(),
                    x.getSymbolId());
        }

        WelcomeCenter build(List<WelcomeRegion> regions) {
            var c = new WelcomeCenter(
                    null,
                    name,
                    description,
                    callsign,
                    ownerName,
                    ownerCallsign,
                    organizationName,
                    organizationCallsign,
                    contactName,
                    contactCallsign,
                    longitude,
                    latitude,
                    symbolCode,
                    symbolId,
                    regions);
            c.setStatus(WelcomeCenterStatus.CLOSED);
            return c;
        }
    }

    public record Region(
            String name,
            String description,
            RegionType type,
            String topLeftLongitude,
            String topLeftLatitude,
            String bottomRightLongitude,
            String bottomRightLatitude,
            String centerLongitude,
            String centerLatitude,
            Integer diameter,
            DistanceUnit unit,
            List<RegionVertex> vertices) {
        static Region from(WelcomeRegion x) {
            return new Region(
                    x.getName(),
                    x.getDescription(),
                    x.getType(),
                    x.getTopLeftLongitude(),
                    x.getTopLeftLatitude(),
                    x.getBottomRightLongitude(),
                    x.getBottomRightLatitude(),
                    x.getCenterLongitude(),
                    x.getCenterLatitude(),
                    x.getDiameter(),
                    x.getUnit(),
                    x.getVertices());
        }

        WelcomeRegion build() {
            var r = new WelcomeRegion(
                    null,
                    name,
                    description,
                    type,
                    topLeftLongitude,
                    topLeftLatitude,
                    bottomRightLongitude,
                    bottomRightLatitude,
                    centerLongitude,
                    centerLatitude,
                    diameter,
                    unit);
            r.setVertices(vertices);
            return r;
        }
    }

    public record Point(
            String name,
            String description,
            String latitude,
            String longitude,
            String symbolCode,
            String symbolTableId) {
        static Point from(PointOfInterest x) {
            return new Point(
                    x.getName(),
                    x.getDescription(),
                    x.getLatitude(),
                    x.getLongitude(),
                    x.getSymbolCode(),
                    x.getSymbolTableId());
        }

        PointOfInterestService.Edit edit() {
            return new PointOfInterestService.Edit(
                    null, name, description, latitude, longitude, symbolCode, symbolTableId, true);
        }
    }

    public record Policy(
            String messageText,
            LocalTime startTime,
            LocalTime endTime,
            MessageType messageType,
            CommunicationEventType communicationEventType,
            PolicyAutomation automation,
            PolicyContentSource contentSource,
            String topicId,
            Map<String, String> topicParameters,
            String bulletinAddress,
            String command) {
        static Policy from(CommunicationPolicy x) {
            return new Policy(
                    x.getMessageText(),
                    x.getStartTime(),
                    x.getEndTime(),
                    x.getMessageType(),
                    x.getCommunicationEventType(),
                    x.getAutomation(),
                    x.getContentSource(),
                    x.getTopicId(),
                    x.getTopicParameters(),
                    x.getBulletinAddress(),
                    x.getCommunicationEventType() == CommunicationEventType.ON_REQUEST
                            ? x.getCategory().getCommand()
                            : null);
        }

        CommunicationPolicy build(WelcomeCenter center, CommunicationCategory category) {
            return new CommunicationPolicy(
                    null,
                    category,
                    center,
                    messageText,
                    startTime,
                    endTime,
                    messageType,
                    communicationEventType,
                    0,
                    automation,
                    null,
                    contentSource,
                    topicId,
                    topicParameters,
                    bulletinAddress);
        }
    }
}
