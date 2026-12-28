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
package com.kc1vmz.aprswc.processor.aprs.kiss;

import com.kc1vmz.aprswc.communication.*;
import com.kc1vmz.aprswc.constants.ApplicationToCallConstant;
import com.kc1vmz.aprswc.object.*;
import com.kc1vmz.aprswc.processor.aprs.is.APRSInternetServerListenerAccessor;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.*;
import org.slf4j.LoggerFactory;

/** Per-instance KISS framing shared by TCP and serial accessors. */
public abstract class APRSKISSListenerAccessor extends PacketLoggingTransport {
    protected final CommunicationConfig config;
    protected InputStream input;
    protected OutputStream output;
    private boolean frameStarted;

    protected APRSKISSListenerAccessor(CommunicationConfig config) {
        this.config = config;
        this.frameStarted = false;
    }

    public StationPacket read() throws IOException {
        ByteArrayOutputStream frame = new ByteArrayOutputStream();
        boolean escaped = false;
        while (true) {
            int b = input.read();
            if (b < 0) {
                frameStarted = false;
                throw new EOFException("Connection closed");
            }
            if (b == 0xc0) {
                // A closing delimiter also starts the next frame, including across read() calls.
                boolean complete = frameStarted && frame.size() > 0 && !escaped;
                frameStarted = true;
                if (complete) break;
                frame.reset();
                escaped = false;
                continue;
            }
            if (!frameStarted) continue;
            if (escaped) {
                if (b != 0xdc && b != 0xdd) {
                    frame.reset();
                    frameStarted = false;
                    escaped = false;
                    continue;
                }
                b = b == 0xdc ? 0xc0 : 0xdb;
                escaped = false;
            } else if (b == 0xdb) {
                escaped = true;
                continue;
            }
            frame.write(b);
            if (frame.size() > 4096) {
                frame.reset();
                frameStarted = false;
            }
        }
        return decodeFrame(frame.toByteArray());
    }

    private StationPacket decodeFrame(byte[] bytes) {
        if (bytes.length < 17 || (bytes[0] & 15) != 0) return null;
        List<String> addresses = new ArrayList<>();
        int offset = 1;
        boolean last = false;
        while (!last) {
            if (offset + 7 > bytes.length || addresses.size() > 10) return null;
            StringBuilder call = new StringBuilder();
            for (int i = 0; i < 6; i++) call.append((char) ((bytes[offset + i] & 255) >> 1));
            int ssid = (bytes[offset + 6] >> 1) & 15;
            addresses.add(call.toString().trim() + (ssid == 0 ? "" : "-" + ssid));
            last = (bytes[offset + 6] & 1) != 0;
            offset += 7;
        }
        if (addresses.size() < 2
                || offset + 2 > bytes.length
                || bytes[offset] != 3
                || (bytes[offset + 1] & 255) != 0xf0) return null;
        String from = addresses.get(1);
        String path = addresses.get(0)
                + (addresses.size() > 2 ? "," + String.join(",", addresses.subList(2, addresses.size())) : "");
        String data = new String(bytes, offset + 2, bytes.length - offset - 2, StandardCharsets.US_ASCII);
        KISSPacket packet = new KISSPacket();
        packet.setCallsignFrom(from);
        packet.setCallsignTo(addresses.get(0));
        return new StationPacket(
                UUID.randomUUID(),
                config.id().toString(),
                from,
                LocalDateTime.now(),
                from + ">" + path + ":" + data,
                HexFormat.of().withUpperCase().formatHex(packet.getHeaderBytes()));
    }

    private KISSPacket packet(String path, String from, String to, String data) {
        KISSPacket p = new KISSPacket();
        p.setCallsignFrom(from);
        p.setCallsignTo(to);
        p.setApplicationName(ApplicationToCallConstant.TOCALL_NC2);
        p.setData(data);
        p.setValid(true);
        p.setDigipeaters(Arrays.stream(Objects.toString(path, "").split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList());
        return p;
    }

    private synchronized void write(byte[] bytes) throws IOException {
        output.write(KissPacketBuilder.build(bytes, (byte) 0));
        output.flush();
        try {
            byte[] frame = new byte[bytes.length + 1];
            System.arraycopy(bytes, 0, frame, 1, bytes.length);
            StationPacket packet = decodeFrame(frame);
            if (packet != null) recordTransmitted(packet.getCommand());
        } catch (RuntimeException failure) {
            LoggerFactory.getLogger(getClass()).error("Failed to format transmitted KISS packet history", failure);
        }
    }

    public void sendStatus(String from, String content) throws IOException {
        sendStatus(from, content, config.digiPath());
    }

    @Override
    public void sendStatus(String from, String content, String path) throws IOException {
        write(AX25PacketBuilder.buildObjectPacket(packet(path, from, null, ">" + content)));
    }

    public void sendMessage(String from, String to, String content) throws IOException {
        sendMessage(from, to, content, config.digiPath());
    }

    @Override
    public void sendMessage(String from, String to, String content, String path) throws IOException {
        write(AX25PacketBuilder.buildPacket(packet(path, from, to, content), ":"));
    }

    public void sendObject(ObjectBeacon b) throws IOException {
        sendObject(b, config.digiPath());
    }

    @Override
    public void sendObject(ObjectBeacon b, String path) throws IOException {
        write(AX25PacketBuilder.buildObjectPacket(
                packet(path, b.getCallsignFrom(), null, ";" + APRSInternetServerListenerAccessor.objectData(b))));
    }
}
