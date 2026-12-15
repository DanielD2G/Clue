package com.limelight.nvstream.wol;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.Scanner;

import com.limelight.LimeLog;
import com.limelight.nvstream.http.ComputerDetails;

public class WakeOnLanSender {
    // These ports will always be tried as-is.
    private static final int[] STATIC_PORTS_TO_TRY = new int[] {
        9, // Standard WOL port (privileged port)
        47009, // Port opened by Moonlight Internet Hosting Tool for WoL (non-privileged port)
    };

    // These ports will be offset by the base port number (47989) to support alternate ports.
    private static final int[] DYNAMIC_PORTS_TO_TRY = new int[] {
        47998, 47999, 48000, 48002, 48010, // Ports opened by GFE
    };

    private static void sendPacketsForAddress(InetAddress address, int httpPort, DatagramSocket sock, byte[] payload) throws IOException {
        IOException lastException = null;
        boolean sentWolPacket = false;

        // Try the static ports
        for (int port : STATIC_PORTS_TO_TRY) {
            try {
                DatagramPacket dp = new DatagramPacket(payload, payload.length);
                dp.setAddress(address);
                dp.setPort(port);
                sock.send(dp);
                sentWolPacket = true;
            } catch (IOException e) {
                e.printStackTrace();
                lastException = e;
            }
        }

        // Try the dynamic ports
        for (int port : DYNAMIC_PORTS_TO_TRY) {
            try {
                DatagramPacket dp = new DatagramPacket(payload, payload.length);
                dp.setAddress(address);
                dp.setPort((port - 47989) + httpPort);
                sock.send(dp);
                sentWolPacket = true;
            } catch (IOException e) {
                e.printStackTrace();
                lastException = e;
            }
        }

        if (!sentWolPacket) {
            throw lastException;
        }
    }
    
    public static void sendWolPacket(ComputerDetails computer) throws IOException {
        sendWolPacket(computer, com.clue.net.WakeTargets.NONE); // CLUE: the serverinfo MAC only
    }

    // CLUE: also wakes the PC's other adapters, as Rubylight's GET /wake lists them (every
    // adapter's MAC and IPv4 broadcast address, com.clue.net.WakeTargets): each MAC's packet goes
    // to every address below, then to each listed broadcast address. With none, as upstream.
    public static void sendWolPacket(ComputerDetails computer, com.clue.net.WakeTargets extra) throws IOException {
        byte[][] payloads = createWolPayloads(computer, extra); // CLUE: one per MAC
        IOException lastException = null;
        boolean sentWolPacket = false;
        int basePort = 0; // CLUE: the HTTP port of the first address, for the broadcasts below

        try (final DatagramSocket sock = new DatagramSocket(0)) {
            // Try all resolved remote and local addresses and broadcast addresses.
            // The broadcast address is required to avoid stale ARP cache entries
            // making the sleeping machine unreachable.
            for (ComputerDetails.AddressTuple address : new ComputerDetails.AddressTuple[] {
                    computer.localAddress, computer.remoteAddress,
                    computer.manualAddress, computer.ipv6Address,
            }) {
                if (address == null) {
                    continue;
                }
                if (basePort == 0) {
                    basePort = address.port; // CLUE
                }

                try {
                    sendPacketsForAddress(InetAddress.getByName("255.255.255.255"), address.port, sock, payloads);
                    sentWolPacket = true;
                } catch (IOException e) {
                    e.printStackTrace();
                    lastException = e;
                }

                try {
                    for (InetAddress resolvedAddress : InetAddress.getAllByName(address.address)) {
                        try {
                            sendPacketsForAddress(resolvedAddress, address.port, sock, payloads);
                            sentWolPacket = true;
                        } catch (IOException e) {
                            e.printStackTrace();
                            lastException = e;
                        }
                    }
                } catch (IOException e) {
                    // We may have addresses that don't resolve on this subnet,
                    // but don't throw and exit the whole function if that happens.
                    // We'll throw it at the end if we didn't send a single packet.
                    e.printStackTrace();
                    lastException = e;
                }
            }

            // CLUE: the subnet broadcasts of the PC's adapters (literal IPv4, never resolved)
            for (String broadcast : extra.broadcasts) {
                try {
                    sendPacketsForAddress(InetAddress.getByName(broadcast),
                            basePort != 0 ? basePort : com.limelight.nvstream.http.NvHTTP.DEFAULT_HTTP_PORT, sock, payloads);
                    sentWolPacket = true;
                } catch (IOException e) {
                    e.printStackTrace();
                    lastException = e;
                }
            }
        }

        // Propagate the DNS resolution exception if we didn't
        // manage to get a single packet out to the host.
        if (!sentWolPacket && lastException != null) {
            throw lastException;
        }
    }

    // CLUE: sends every payload; fails only when none could be sent
    private static void sendPacketsForAddress(InetAddress address, int httpPort, DatagramSocket sock, byte[][] payloads) throws IOException {
        IOException lastException = null;
        boolean sent = false;
        for (byte[] payload : payloads) {
            try {
                sendPacketsForAddress(address, httpPort, sock, payload);
                sent = true;
            } catch (IOException e) {
                lastException = e;
            }
        }
        if (!sent && lastException != null) {
            throw lastException;
        }
    }

    // CLUE: the serverinfo MAC's packet first (as upstream builds it), then one for each other MAC
    static byte[][] createWolPayloads(ComputerDetails computer, com.clue.net.WakeTargets extra) {
        java.util.List<String> others = extra.macsWith(computer.macAddress);
        String primary = others.isEmpty() ? null : others.get(0);
        boolean primaryParsed = primary != null && primary.equals(normalizedMac(computer.macAddress));
        java.util.List<byte[]> payloads = new java.util.ArrayList<>();
        payloads.add(createWolPayload(computer));
        for (int i = primaryParsed ? 1 : 0; i < others.size(); i++) {
            payloads.add(createWolPayload(others.get(i)));
        }
        return payloads.toArray(new byte[0][]);
    }

    private static String normalizedMac(String mac) {
        return mac == null ? null : mac.trim().toLowerCase(java.util.Locale.ROOT).replace('-', ':');
    }
    
    private static byte[] macStringToBytes(String macAddress) {
        byte[] macBytes = new byte[6];

        try (@SuppressWarnings("resource")
             final Scanner scan = new Scanner(macAddress).useDelimiter(":")
        ) {
            for (int i = 0; i < macBytes.length && scan.hasNext(); i++) {
                try {
                    macBytes[i] = (byte) Integer.parseInt(scan.next(), 16);
                } catch (NumberFormatException e) {
                    LimeLog.warning("Malformed MAC address: " + macAddress + " (index: " + i + ")");
                    break;
                }
            }
            return macBytes;
        }
    }
    
    private static byte[] createWolPayload(ComputerDetails computer) {
        return createWolPayload(computer.macAddress); // CLUE: built from a MAC string, for the other adapters too
    }

    private static byte[] createWolPayload(String mac) {
        byte[] payload = new byte[102];
        byte[] macAddress = macStringToBytes(mac);
        int i;
        
        // 6 bytes of FF
        for (i = 0; i < 6; i++) {
            payload[i] = (byte)0xFF;
        }
        
        // 16 repetitions of the MAC address
        for (int j = 0; j < 16; j++) {
            System.arraycopy(macAddress, 0, payload, i, macAddress.length);
            i += macAddress.length;
        }
        
        return payload;
    }
}
