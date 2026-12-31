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

import java.time.Instant;
import java.time.ZoneId;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public record StatisticsReports(NamedParameterJdbcTemplate db) {
    public record Page(boolean enabled, Instant since, List<Map<String, Object>> rows, boolean more) {}

    private static final String COUNTS =
            """
count(distinct station) as stations,
count(case when event_type='STATION_FIRST_HEARD' then 1 end) as first_heard,
count(case when event_type='WELCOME_CENTER_ENTERED' then 1 end) as entries,
count(case when event_type='WELCOME_CENTER_EXITED' then 1 end) as exits,
count(case when event_type='MESSAGE_SENT' then 1 end) as sent,
count(case when event_type='MESSAGE_RECEIVED' then 1 end) as received,
count(case when event_type='MESSAGE_RETRANSMITTED' then 1 end) as retries,
count(case when event_type='BULLETIN_SENT' then 1 end) as bulletins,
count(case when event_type='STATUS_REPORT_SENT' then 1 end) as reports,
count(case when event_type='SHRIEK_HEARD' then 1 end) as shrieks
""";
    private static final String POIS =
            """
select poi_id, (array_agg(poi_name order by event_time desc,id desc))[1] as poi_name,
min(case when event_type='POI_CREATED' then event_time end) as created,
max(case when event_type='POI_DELETED' then event_time end) as deleted,
count(case when event_type in ('POI_AVAILABLE','POI_UNAVAILABLE') then 1 end) as changes,
sum(case when poi_state='AVAILABLE' then duration else 0 end) as available_seconds,
sum(case when poi_state='UNAVAILABLE' then duration else 0 end) as unavailable_seconds,
sum(case when poi_state='CLOSED' then duration else 0 end) as closed_seconds,
round(100.0*sum(case when poi_state='AVAILABLE' then duration else 0 end)/
nullif(sum(case when poi_state in ('AVAILABLE','UNAVAILABLE','CLOSED') then duration else 0 end),0),1) as availability
from (select timeline.*,datediff('SECOND',greatest(event_time,:start),until_time) as duration from
(select e.*,coalesce(lead(event_time) over(partition by poi_id order by event_time,id),:endTime) as until_time
from welcome_center_events e where center_id=:id and poi_id is not null and event_time<:endTime) timeline
where until_time>=:start and (poi_state<>'DELETED' or event_time>=:start)) periods group by poi_id
""";
    private static final String VISITS =
            """
select count(duration) as completed_visits,count(*)-count(duration) as incomplete_visits,
round(avg(duration)/60.0,1) as average_minutes
from (select case when next_event='WELCOME_CENTER_EXITED' then datediff('SECOND',event_time,next_time) end as duration
from (select event_type,event_time,
lead(event_type) over(partition by station,period_id order by event_time,id) as next_event,
lead(event_time) over(partition by station,period_id order by event_time,id) as next_time
from (select id,event_time,event_type,station,
sum(case when event_type in ('CENTER_CLOSED','STATISTICS_DISABLED') then 1 else 0 end)
over(order by event_time,id) as period_id
from welcome_center_events where center_id=:id and event_time>=:start and event_time<:endTime
and event_type in ('WELCOME_CENTER_ENTERED','WELCOME_CENTER_EXITED','CENTER_CLOSED','STATISTICS_DISABLED')) periods) transitions
where event_type='WELCOME_CENTER_ENTERED') visits
""";
    private static final String DELIVERY =
            """
select count(*) as sent,count(ack_time) as acknowledged,count(rej_time) as rejected,count(exhaust_time) as exhausted,
round(100.0*count(ack_time)/nullif(count(*),0),1) as delivery_rate,
round(avg(case when ack_time is not null then greatest(0,datediff('MILLISECOND',sent_time,ack_time)) end)/1000.0,2) as average_ack_seconds
from (select message_id,min(case when event_type='MESSAGE_SENT' then event_time end) as sent_time,
min(case when event_type='MESSAGE_ACKNOWLEDGED' then event_time end) as ack_time,
min(case when event_type='MESSAGE_REJECTED' then event_time end) as rej_time,
min(case when event_type='MESSAGE_EXHAUSTED' then event_time end) as exhaust_time
from welcome_center_events where center_id=:id and message_id is not null group by message_id) d
where sent_time>=:start and sent_time<:endTime
""";

    public Page report(
            UUID id,
            String section,
            Instant from,
            Instant until,
            String zone,
            String search,
            UUID region,
            int offset,
            int limit,
            int sort,
            boolean desc) {
        var args = new HashMap<String, Object>();
        args.put("id", id);
        var now = Instant.now();
        if (offset < 0
                || limit < 1
                || limit > 1000
                || !from.isBefore(until)
                || !ZoneId.getAvailableZoneIds().contains(zone))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        args.put("start", from);
        args.put("endTime", until.isAfter(now) ? now : until);
        args.put("zone", zone);
        var flags = db.queryForList("select statistics_enabled from welcome_centers where id=:id", args, Boolean.class);
        if (flags.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var since = db.queryForObject(
                "select min(event_time) from welcome_center_events where center_id=:id and event_type='STATISTICS_ENABLED'",
                args,
                (rs, i) ->
                        rs.getTimestamp(1) == null ? null : rs.getTimestamp(1).toInstant());
        String where =
                " from welcome_center_events where center_id=:id and event_time>=:start and event_time<:endTime and event_type<>'POI_SNAPSHOT' ";
        if (!search.isBlank()) {
            args.put("query", search.trim().toUpperCase(Locale.ROOT));
            where +=
                    " and locate(:query,upper(concat_ws(' ',station,region_name,poi_name,radio_command,event_type,transport,digi_path)))>0 ";
        }
        if (region != null) {
            args.put("region", region);
            where += " and region_id=:region ";
        }
        String sql =
                switch (section) {
                    case "overview" -> "select " + COUNTS + where;
                    case "activity" -> "select formatdatetime(event_time,'yyyy-MM-dd','en',:zone) as activity_day,"
                            + COUNTS + where + " group by activity_day";
                    case "regions" -> "select region_id,(array_agg(region_name order by event_time desc,id desc))[1] as region_name,count(distinct station) as stations,count(case when event_type='REGION_ENTERED' then 1 end) as entries,count(case when event_type='REGION_EXITED' then 1 end) as exits"
                            + where + " and region_id is not null group by region_id";
                    case "stations" -> "select station,min(event_time) as first_seen,max(event_time) as last_seen,count(case when event_type=:entry then 1 end) as entries,count(case when event_type=:exit then 1 end) as exits,count(case when event_type='MESSAGE_SENT' then 1 end) as sent,count(case when event_type='MESSAGE_RECEIVED' then 1 end) as received"
                            + where + " and station is not null group by station";
                    case "messages" -> "select event_type,transport,count(*) as total" + where
                            + " and (event_type like 'MESSAGE_%' or event_type in ('BULLETIN_SENT','STATUS_REPORT_SENT')) group by event_type,transport";
                    case "delivery" -> DELIVERY;
                    case "visits" -> VISITS;
                    case "commands" -> "select radio_command,count(*) as requests" + where
                            + " and radio_command is not null group by radio_command";
                    case "points-of-interest" -> POIS;
                    case "events" -> "select event_time,event_type,station,region_name,poi_name,radio_command,transport,digi_path,message_id,id"
                            + where;
                    default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND);
                };
        args.put("entry", region == null ? "WELCOME_CENTER_ENTERED" : "REGION_ENTERED");
        args.put("exit", region == null ? "WELCOME_CENTER_EXITED" : "REGION_EXITED");
        int columns =
                switch (section) {
                    case "stations" -> 7;
                    case "regions" -> 5;
                    case "messages" -> 3;
                    case "commands" -> 2;
                    case "events" -> 10;
                    case "points-of-interest" -> 9;
                    case "activity" -> 11;
                    default -> 1;
                };
        if (sort < 1 || sort > columns) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        String tie =
                switch (section) {
                    case "events" -> ",id desc";
                    case "messages" -> ",1,2";
                    default -> ",1";
                };
        if (columns > 1) sql += " order by " + sort + (desc ? " desc" : " asc") + tie;
        args.put("limit", limit + 1);
        args.put("offset", offset);
        var rows = db.queryForList(sql + " limit :limit offset :offset", args);
        return new Page(flags.getFirst(), since, rows.subList(0, Math.min(limit, rows.size())), rows.size() > limit);
    }
}
