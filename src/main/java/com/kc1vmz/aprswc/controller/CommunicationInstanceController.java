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

import com.kc1vmz.aprswc.communication.CommunicationInstanceService;
import com.kc1vmz.aprswc.communication.NdjsonHttp;
import com.kc1vmz.aprswc.communication.SerialPorts;
import com.kc1vmz.aprswc.object.CommunicationInstance;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

@RestController
@RequestMapping("/api/v1/communication-instances")
public class CommunicationInstanceController {
    private final CommunicationInstanceService service;

    public CommunicationInstanceController(CommunicationInstanceService service) {
        this.service = service;
    }

    @GetMapping
    public Mono<List<CommunicationInstanceService.View>> all() {
        return Mono.fromCallable(service::list).subscribeOn(Schedulers.boundedElastic());
    }

    @GetMapping("/serialPorts")
    public Mono<SerialPorts.Result> serialPorts() {
        return Mono.fromCallable(() -> SerialPorts.discover(service.list().stream()
                        .map(CommunicationInstanceService.View::configuration)
                        .filter(c -> c.getType().endsWith("_SERIAL"))
                        .map(c -> new SerialPorts.Assignment(
                                c.getSerialDevice(), c.getLabel(), "ACTIVE".equals(c.getState())))
                        .toList()))
                .subscribeOn(Schedulers.boundedElastic());
    }

    @PostMapping("/ndjson-feeds")
    public Mono<List<NdjsonHttp.Feed>> feeds(@RequestBody Map<String, String> value) {
        return Mono.fromCallable(() -> NdjsonHttp.discover(value.get("serverUrl")))
                .subscribeOn(Schedulers.boundedElastic())
                .onErrorMap(error -> new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Cannot discover feeds. Check the server URL, connection and HTTPS certificate."));
    }

    @PostMapping
    public Mono<CommunicationInstance> create(@RequestBody CommunicationInstance value) {
        return Mono.fromCallable(() -> service.save(null, value)).subscribeOn(Schedulers.boundedElastic());
    }

    @PutMapping("/{id}")
    public Mono<CommunicationInstance> replace(@PathVariable UUID id, @RequestBody CommunicationInstance value) {
        return Mono.fromCallable(() -> service.save(id, value)).subscribeOn(Schedulers.boundedElastic());
    }

    @DeleteMapping("/{id}")
    public Mono<ResponseEntity<Void>> delete(@PathVariable UUID id, @RequestParam long version) {
        return Mono.fromCallable(() -> {
                    service.delete(id, version);
                    return ResponseEntity.noContent().<Void>build();
                })
                .subscribeOn(Schedulers.boundedElastic());
    }
}
