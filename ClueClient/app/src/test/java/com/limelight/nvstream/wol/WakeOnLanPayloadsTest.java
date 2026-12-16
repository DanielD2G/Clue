package com.limelight.nvstream.wol;

import static org.junit.Assert.assertEquals;

import com.clue.net.WakeTargets;
import com.limelight.nvstream.http.ComputerDetails;

import org.junit.Test;

/** CLUE: one magic packet per MAC: the serverinfo MAC's first, then each other adapter's once. */
public class WakeOnLanPayloadsTest {
    private static final String WAKE = "{\"targets\":[{\"mac\":\"02:7C:16:B4:13:4F\",\"broadcasts\":[\"192.168.4.255\"]},"
            + "{\"mac\":\"02:E0:4C:68:00:01\",\"broadcasts\":[]}]}";

    private static ComputerDetails pc(String mac) {
        ComputerDetails d = new ComputerDetails();
        d.macAddress = mac;
        return d;
    }

    private static int macByte(byte[] payload, int i) {
        return payload[6 + i] & 0xff;
    }

    @Test
    public void withoutTargetsOnlyTheServerinfoMac() {
        byte[][] p = WakeOnLanSender.createWolPayloads(pc("02:7C:16:B4:13:4F"), WakeTargets.NONE);
        assertEquals(1, p.length);
        assertEquals(102, p[0].length);
        assertEquals(0xff, p[0][0] & 0xff);
        assertEquals(0x4f, macByte(p[0], 5));
    }

    @Test
    public void theServerinfoMacIsNotSentTwice() {
        byte[][] p = WakeOnLanSender.createWolPayloads(pc("02:7c:16:b4:13:4f"), WakeTargets.parse(WAKE));
        assertEquals(2, p.length);
        assertEquals(0x4f, macByte(p[0], 5));
        assertEquals(0x01, macByte(p[1], 5));
        // The 16 repetitions of the second MAC
        assertEquals(0xe0, macByte(p[1], 6 * 15 + 1));
    }

    @Test
    public void anotherServerinfoMacKeepsEveryTarget() {
        byte[][] p = WakeOnLanSender.createWolPayloads(pc("11:22:33:44:55:66"), WakeTargets.parse(WAKE));
        assertEquals(3, p.length);
        assertEquals(0x66, macByte(p[0], 5));
        assertEquals(0x4f, macByte(p[1], 5));
        assertEquals(0x01, macByte(p[2], 5));
    }
}
