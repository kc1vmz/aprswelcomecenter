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

import com.kc1vmz.aprswc.object.ObjectBeacon;
import com.kc1vmz.aprswc.object.StationPacket;
import java.io.IOException;

public interface CommunicationTransport extends AutoCloseable {
    void connect() throws Exception;

    StationPacket read() throws IOException;

    void sendMessage(String from, String to, String content) throws IOException;

    default void sendMessage(String from, String to, String content, String path) throws IOException {
        sendMessage(from, to, content);
    }

    void sendStatus(String from, String content) throws IOException;

    default void sendStatus(String from, String content, String path) throws IOException {
        sendStatus(from, content);
    }

    void sendObject(ObjectBeacon beacon) throws IOException;

    default void sendObject(ObjectBeacon beacon, String path) throws IOException {
        sendObject(beacon);
    }

    default String readiness() {
        return "CONNECTED";
    }

    default String diagnostic() {
        return null;
    }

    default long writeTimeoutSeconds() {
        return 5;
    }

    default void requestId(String value) {}

    void close();
}
