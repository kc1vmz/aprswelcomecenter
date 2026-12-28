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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.kc1vmz.aprswc.object.ObjectBeacon;
import com.kc1vmz.aprswc.processor.StationPacketQueue;
import com.kc1vmz.aprswc.processor.aprs.is.*;
import com.kc1vmz.aprswc.processor.aprs.kiss.*;
import com.kc1vmz.aprswc.processor.aprs.tnc2.APRSTNC2SerialListenerAccessor;
import com.kc1vmz.aprswc.processor.aprs.tnc2.APRSTNC2TCPIPListenerAccessor;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class CommunicationTransportTest {
    private CommunicationConfig config(String type, int port) {
        return new CommunicationConfig(
                UUID.randomUUID(),
                0,
                type,
                "127.0.0.1",
                port,
                "N1TEST",
                "123",
                "m/10",
                null,
                null,
                null,
                null,
                "WIDE1-1");
    }

    @Test
    void flexiblePathsAndDirectTransmissionsDoNotChangeConnectionDefaults() throws Exception {
        var custom = new DigiPath("CUSTOM", " long-lora-99 , wide2-1 ");
        assertEquals("LONG-LORA-99,WIDE2-1", custom.path());
        assertTrue(DigiPath.supported("TNC2_TCP", custom.path()));
        assertFalse(DigiPath.supported("KISS_SERIAL", custom.path()));
        assertFalse(DigiPath.supported("KENWOOD_SERIAL", custom.path()));
        for (String bad : List.of("", "A,,B", "A*", "qAR", "TCPIP", "A:B", "A\rB", "A,B,C,D,E,F,G,H,I"))
            assertThrows(RuntimeException.class, () -> new DigiPath("CUSTOM", bad));
        var transport = new APRSTNC2TCPIPListenerAccessor(config("TNC2_TCP", 1));
        ReflectionTestUtils.setField(transport, "writer", new StringWriter());
        List<String> history = new ArrayList<>();
        transport.setPacketLogger(history::add);
        transport.sendMessage("N1TEST", "W1ABC", "Hello", custom.path());
        transport.sendStatus("N1TEST", "Local", DigiPath.resolve(new DigiPath("DIRECT", null), "WIDE1-1"));
        transport.sendStatus("N1TEST", "Default");
        assertTrue(history.get(0).contains(",LONG-LORA-99,WIDE2-1::"));
        assertFalse(history.get(1).contains(","));
        assertTrue(history.get(2).contains(",WIDE1-1:"));
    }

    @Test
    void statusAndBulletinWireFormatsAcrossTransports() throws Exception {
        var c = config("APRS_IS", 1);
        List<PacketLoggingTransport> transports = List.of(
                new APRSInternetServerListenerAccessor(c, mock(APRSUtilityAccessor.class)),
                new APRSTNC2TCPIPListenerAccessor(c),
                new APRSTNC2SerialListenerAccessor(c) {},
                new APRSTCPIPListenerAccessor(c),
                new KenwoodSerialTransport(c));
        for (var transport : transports) {
            List<String> history = new ArrayList<>();
            transport.setPacketLogger(history::add);
            if (transport instanceof KenwoodSerialTransport) {
                var session = mock(KenwoodSession.class);
                doAnswer(call -> {
                            call.getArgument(3, Runnable.class).run();
                            return null;
                        })
                        .when(session)
                        .send(any(), any(), any(), any());
                ReflectionTestUtils.setField(transport, "session", session);
            } else if (transport instanceof APRSKISSListenerAccessor
                    || transport instanceof APRSTNC2SerialListenerAccessor)
                ReflectionTestUtils.setField(transport, "output", new ByteArrayOutputStream());
            else ReflectionTestUtils.setField(transport, "writer", new StringWriter());
            transport.sendStatus("N1TEST", "Ready for visitors");
            assertTrue(
                    history.getFirst().endsWith(":>Ready for visitors"),
                    transport.getClass().getName());
            for (String address : List.of("BLN", "BLN1", "BLN0WXMY", "BLNA-WEB", "BLNASCACS", "BLND-RPT1")) {
                transport.sendMessage("N1TEST", address, "Bulletin text");
                assertTrue(
                        history.getLast().endsWith(String.format(":%-9s:Bulletin text", address)), history.getLast());
            }
        }
    }

    @Test
    void internetConnectionsHaveIndependentConfigurationAndSourceIdsAndCanSendDuringRead() throws Exception {
        try (var first = new ServerSocket(0);
                var second = new ServerSocket(0)) {
            first.setSoTimeout(3000);
            second.setSoTimeout(3000);
            var utility = mock(APRSUtilityAccessor.class);
            when(utility.generateAuthStr(any(), any())).thenReturn("user N1TEST pass 123");
            var a = config("APRS_IS", first.getLocalPort());
            var b = config("APRS_IS", second.getLocalPort());
            var t1 = new APRSInternetServerListenerAccessor(a, utility);
            var t2 = new APRSInternetServerListenerAccessor(b, utility);
            List<String> history = new ArrayList<>();
            t1.setPacketLogger(history::add);
            try {
                t1.connect();
                t2.connect();
                try (var peer1 = first.accept();
                        var peer2 = second.accept()) {
                    peer1.setSoTimeout(3000);
                    peer2.setSoTimeout(3000);
                    var in1 = new BufferedReader(new InputStreamReader(peer1.getInputStream()));
                    var in2 = new BufferedReader(new InputStreamReader(peer2.getInputStream()));
                    assertEquals("user N1TEST pass 123", in1.readLine());
                    assertEquals("user N1TEST pass 123", in2.readLine());
                    var reading = CompletableFuture.supplyAsync(() -> {
                        try {
                            return t1.read();
                        } catch (IOException e) {
                            throw new UncheckedIOException(e);
                        }
                    });
                    assertTrue(history.isEmpty()); // Authentication is never logged.
                    t1.sendMessage("N1TEST", "N2TEST", "Hello");
                    assertEquals(in1.readLine(), history.getFirst());
                    var object = new ObjectBeacon(
                            "LANDMARK9", "N1TEST-7", "07258.30W", "4336.50N", "?", "\\", "Local landmark", true, null);
                    t1.sendObject(object);
                    String live = in1.readLine();
                    assertEquals(live, history.get(1));
                    assertTrue(live.startsWith("N1TEST-7>"));
                    assertTrue(live.contains(":;LANDMARK9*"));
                    assertTrue(live.endsWith("4336.50N\\07258.30W?Local landmark"));
                    object.setActive(false);
                    t1.sendObject(object);
                    assertTrue(in1.readLine().contains(":;LANDMARK9_"));
                    peer1.getOutputStream().write("N2TEST>APRS:one\r\n".getBytes());
                    peer2.getOutputStream().write("N3TEST>APRS:two\r\n".getBytes());
                    assertEquals(
                            a.id().toString(), reading.get(3, TimeUnit.SECONDS).getPacketProcessorId());
                    assertEquals(b.id().toString(), t2.read().getPacketProcessorId());
                }
            } finally {
                t1.close();
                t2.close();
            }
        }
    }

    @Test
    void kissTcpHandlesSplitAndCoalescedFramesAndStampsItsUuid() throws Exception {
        try (var server = new ServerSocket(0)) {
            var c = config("KISS_TCP", server.getLocalPort());
            var transport = new APRSTCPIPListenerAccessor(c);
            try {
                transport.connect();
                try (var peer = server.accept()) {
                    var packet = new KISSPacket();
                    packet.setCallsignFrom("N1TEST");
                    packet.setCallsignTo("N2TEST");
                    packet.setApplicationName("APRS");
                    packet.setDigipeaters(List.of("WIDE1-1"));
                    packet.setData("hello");
                    byte[] frame = KissPacketBuilder.build(AX25PacketBuilder.buildPacket(packet, ":"), (byte) 0);
                    var out = peer.getOutputStream();
                    out.write(frame, 0, 5);
                    out.flush();
                    out.write(frame, 5, frame.length - 5);
                    out.write(frame);
                    out.flush();
                    var first = transport.read();
                    var second = transport.read();
                    assertEquals(c.id().toString(), first.getPacketProcessorId());
                    assertEquals("N1TEST", first.getCallsign());
                    assertEquals(first.getCommand(), second.getCommand());
                    assertTrue(first.getCommand().contains("WIDE1-1"));
                }
            } finally {
                transport.close();
            }
        }
    }

    @Test
    void kissObjectUsesWelcomeCenterSourceAndPreservesNineCharacterObjectName() throws Exception {
        class MemoryKiss extends APRSKISSListenerAccessor {
            final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

            MemoryKiss() {
                super(config("KISS_TCP", 8001));
                output = bytes;
            }

            public void connect() {}

            public void close() {}

            void loopback() {
                input = new ByteArrayInputStream(bytes.toByteArray());
            }
        }
        var transport = new MemoryKiss();
        List<String> history = new ArrayList<>();
        transport.setPacketLogger(history::add);
        var beacon = new ObjectBeacon(
                "LANDMARK9", "N1TEST-7", "07258.30W", "4336.50N", "?", "\\", "Local landmark", true, null);
        transport.sendObject(beacon);
        beacon.setActive(false);
        transport.sendObject(beacon);
        transport.loopback();
        var live = transport.read();
        var down = transport.read();
        assertEquals(List.of(live.getCommand(), down.getCommand()), history);
        transport.setPacketLogger(packet -> {
            throw new IllegalStateException("Database unavailable");
        });
        assertDoesNotThrow(() -> transport.sendObject(beacon));
        assertEquals("N1TEST-7", live.getCallsign());
        assertTrue(live.getCommand().contains(":;LANDMARK9*"));
        assertTrue(live.getCommand().endsWith("4336.50N\\07258.30W?Local landmark"));
        assertTrue(down.getCommand().contains(":;LANDMARK9_"));
    }

    @Test
    void frequencyObjectNameKeepsPunctuationAndSuffixCaseOnAir() {
        var beacon = new ObjectBeacon("146.52-aB", "N1TEST", "07258.30W", "4336.50N", "c", "/", "Repeater", true, null);
        var packet = new KISSPacket();
        packet.setCallsignFrom("N1TEST");
        packet.setApplicationName("APRS");
        packet.setDigipeaters(List.of());
        for (boolean active : List.of(true, false)) {
            beacon.setActive(active);
            packet.setData(";" + APRSInternetServerListenerAccessor.objectData(beacon));
            String encoded = new String(AX25PacketBuilder.buildObjectPacket(packet), StandardCharsets.ISO_8859_1);
            assertTrue(encoded.contains(";146.52-aB" + (active ? "*" : "_")));
        }
    }

    @Test
    void stopClosesBlockedReadAndDisablesRouting() throws Exception {
        try (var server = new ServerSocket(0)) {
            var worker = new PacketListenerKISS(config("KISS_TCP", server.getLocalPort()), new StationPacketQueue());
            worker.start();
            try (var peer = server.accept()) {
                assertTimeoutPreemptively(Duration.ofSeconds(3), () -> {
                    while (!worker.health().equals("CONNECTED")) Thread.sleep(10);
                });
                assertTimeoutPreemptively(Duration.ofSeconds(3), () -> assertTrue(worker.stop()));
                assertFalse(
                        worker.send(t -> t.sendMessage("A", "B", "C"), () -> fail("Stopped sends must be dropped")));
                assertEquals(-1, peer.getInputStream().read());
            } finally {
                worker.stop();
            }
        }
    }
}
