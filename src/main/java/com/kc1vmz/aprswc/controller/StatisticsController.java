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
package com.kc1vmz.aprswc.controller;

import com.kc1vmz.aprswc.statistics.StatisticsReports;
import com.kc1vmz.aprswc.statistics.StatisticsReports.Page;
import java.time.Instant;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

@RestController
@RequestMapping("/api/v1/welcome-centers/{id}/statistics")
public record StatisticsController(StatisticsReports reports) {
    @GetMapping({
        "",
        "/{section:overview|stations|regions|commands|activity|points-of-interest|messages|events|delivery|visits}"
    })
    public Mono<Page> report(
            @PathVariable UUID id,
            @PathVariable(required = false) String section,
            @RequestParam(defaultValue = "1970-01-01T00:00:00Z") Instant from,
            @RequestParam(required = false) Instant until,
            @RequestParam(defaultValue = "UTC") String zone,
            @RequestParam(defaultValue = "") String search,
            @RequestParam(required = false) UUID region,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "1") int sort,
            @RequestParam(defaultValue = "true") boolean desc) {
        return Mono.fromCallable(() -> reports.report(
                        id,
                        section == null ? "overview" : section,
                        from,
                        until == null ? Instant.now() : until,
                        zone,
                        search,
                        region,
                        offset,
                        limit,
                        sort,
                        desc))
                .subscribeOn(Schedulers.boundedElastic());
    }
}
