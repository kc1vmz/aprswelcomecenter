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

import com.kc1vmz.aprswc.accessor.ExportData;
import com.kc1vmz.aprswc.accessor.WelcomeCenterMigration;
import com.kc1vmz.aprswc.accessor.WelcomeCenterMigration.Result;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

@RestController
@RequestMapping("/api/v1/welcome-centers")
public record WelcomeCenterMigrationController(WelcomeCenterMigration migration) {
    @GetMapping("/{id}/exportData")
    public Mono<ResponseEntity<ExportData>> download(@PathVariable UUID id) {
        return Mono.fromCallable(() -> {
                    var data = migration.exportData(id);
                    return ResponseEntity.ok()
                            .cacheControl(CacheControl.noStore())
                            .header(
                                    HttpHeaders.CONTENT_DISPOSITION,
                                    ContentDisposition.attachment()
                                            .filename(data.welcomeCenter().callsign() + "-welcome-center.json")
                                            .build()
                                            .toString())
                            .body(data);
                })
                .subscribeOn(Schedulers.boundedElastic());
    }

    @PostMapping("/exportData/validation")
    public Mono<Result> preview(@RequestBody ExportData data) {
        return Mono.fromCallable(() -> migration.receive(data, true)).subscribeOn(Schedulers.boundedElastic());
    }

    @PostMapping("/exportData")
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<Result> create(@RequestBody ExportData data) {
        return Mono.fromCallable(() -> migration.receive(data, false)).subscribeOn(Schedulers.boundedElastic());
    }
}
