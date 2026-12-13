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

import java.io.IOException;

/** Terminal remote outcome; an uncertain write must not be blindly retried. */
public final class NdjsonSendException extends IOException {
    private final String state;

    public NdjsonSendException(String state) {
        this(state, "");
    }

    public NdjsonSendException(String state, String code) {
        super(message(state, code));
        this.state = state;
    }

    private static String message(String state, String code) {
        if ("REJECTED".equals(state))
            return "NDJSON transmission rejected: "
                    + switch (code) {
                        case "unauthorized" -> "invalid or revoked transmission key";
                        case "forbidden" -> "key is not authorized for this source connection";
                        case "tx_disabled" -> "transmission is disabled on the server connection";
                        case "connection_unavailable" -> "server connection is disconnected or its queue is full";
                        case "rate_limited" -> "server request rate or result-capacity limit reached";
                        case "invalid_packet",
                                "unsupported_packet",
                                "bad_request" -> "packet cannot be sent by the selected server transport";
                        case "conflict" -> "request ID conflicts with an existing server request";
                        default -> "check key permissions, TX enablement, queue capacity and packet format";
                    };
        if ("FAILED".equals(state)) return "NDJSON transport write failed; delivery may be uncertain";
        return "NDJSON delivery uncertain; server result unavailable. Not automatically retransmitted";
    }

    public String state() {
        return state;
    }
}
