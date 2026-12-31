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
package com.kc1vmz.aprswc.statistics;

import com.kc1vmz.aprswc.communication.AprsMessageProtocol;
import com.kc1vmz.aprswc.object.WelcomeRegion;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public record StatisticsRecorder(JdbcTemplate jdbc) {
    public record Center(UUID id, boolean wasEnabled, boolean enabled, boolean wasOpen, boolean open) {}

    public record Point(UUID center, UUID id, String name, String type, String state) {}

    private static void safely(Runnable work) {
        try {
            work.run();
        } catch (RuntimeException failure) {
            LoggerFactory.getLogger(StatisticsRecorder.class)
                    .warn("Unable to record Welcome Center statistics", failure);
        }
    }

    @EventListener
    public void center(Center c) {
        if (!c.enabled() && !c.wasEnabled() || c.enabled() == c.wasEnabled() && c.open() == c.wasOpen()) return;
        safely(() -> {
            var now = Instant.now();
            String type = !c.enabled()
                    ? "STATISTICS_DISABLED"
                    : !c.wasEnabled() ? "STATISTICS_ENABLED" : c.open() ? "CENTER_OPENED" : "CENTER_CLOSED";
            jdbc.update(
                    "insert into welcome_center_events(center_id,event_time,event_type) values(?,?,?)",
                    c.id(),
                    now,
                    type);
            jdbc.update(
                    """
insert into welcome_center_events(center_id,event_time,event_type,poi_id,poi_name,poi_state)
select welcome_center_id,?,'POI_SNAPSHOT',id,name,case when ? then 'PAUSED' when ? then 'CLOSED' when temporarily_unavailable then 'UNAVAILABLE' else 'AVAILABLE' end
from points_of_interest where welcome_center_id=?
""",
                    now,
                    !c.enabled(),
                    !c.open(),
                    c.id());
        });
    }

    @EventListener
    public void point(Point p) {
        safely(() -> jdbc.update(
                "insert into welcome_center_events(center_id,event_time,event_type,poi_id,poi_name,poi_state) values(?,?,?,?,?,?)",
                p.center(),
                Instant.now(),
                p.type(),
                p.id(),
                p.name(),
                p.state()));
    }

    public void received(UUID center, String text, String call, String route) {
        String number = AprsMessageProtocol.identifier(text);
        safely(() -> jdbc.update(
                """
insert into welcome_center_events(center_id,event_time,event_type,station,route,transport,message_number)
select c.id,?,'MESSAGE_RECEIVED',?,?,i.type,? from welcome_centers c left join communication_instances i on cast(i.id as varchar)=?
where c.id=? and c.statistics_enabled and c.status='OPEN'
and not exists(select 1 from welcome_center_events where center_id=c.id and station=? and message_number=? and event_time>?)
""",
                Instant.now(),
                call,
                route,
                number,
                route,
                center,
                call,
                number,
                Instant.now().minusSeconds(1800)));
    }

    public void station(UUID center, String type, String call, String route, WelcomeRegion region, String command) {
        safely(() -> {
            String key = type.equals("STATION_FIRST_HEARD") ? "first:" + call : null;
            jdbc.update(
                    """
insert into welcome_center_events(center_id,event_time,event_type,station,route,transport,region_id,region_name,radio_command,dedup_key)
select c.id,?,?,?,?,i.type,?,?,?,? from welcome_centers c left join communication_instances i on cast(i.id as varchar)=?
where c.id=? and c.statistics_enabled and c.status='OPEN'
and not exists(select 1 from welcome_center_events where center_id=c.id and dedup_key=?)
""",
                    Instant.now(),
                    type,
                    call,
                    route,
                    region == null ? null : region.getId(),
                    region == null ? null : region.getName(),
                    command,
                    key,
                    route,
                    center,
                    key);
        });
    }

    public static void delivery(JdbcTemplate jdbc, UUID id, String type, Instant time) {
        safely(() -> jdbc.update(
                """
insert into welcome_center_events(center_id,event_time,event_type,station,route,transport,digi_path,policy_id,message_id,origin,dedup_key)
select c.id,?,?,d.recipient,d.route,i.type,case when i.type='APRS_IS' then 'TCPIP*' else d.resolved_path end,d.policy_id,d.id,d.statistics_origin,?
from message_deliveries d join welcome_centers c on c.id=d.center_id
left join communication_instances i on cast(i.id as varchar)=d.route
where d.id=? and c.statistics_enabled and c.status='OPEN' and coalesce(d.statistics_origin,'') <> 'PRIVATE'
""",
                time,
                type,
                type.equals("MESSAGE_RETRANSMITTED") ? null : type + ":" + id,
                id));
    }

    public void bulletin(UUID center, String route, String type, String path, UUID policy) {
        if (center == null) return;
        safely(() -> jdbc.update(
                """
insert into welcome_center_events(center_id,event_time,event_type,route,transport,digi_path,policy_id)
select c.id,?,?,?,i.type,case when i.type='APRS_IS' then 'TCPIP*' else coalesce(?,case c.digi_path_mode when 'DIRECT' then '' when 'CUSTOM' then c.digi_path else i.digi_path end) end,?
from welcome_centers c left join communication_instances i on cast(i.id as varchar)=?
where c.id=? and c.statistics_enabled
""",
                Instant.now(),
                type,
                route,
                path,
                policy,
                route,
                center));
    }
}
