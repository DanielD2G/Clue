package com.clue.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.view.View;

import com.limelight.nvstream.jni.MoonBridge;

import org.junit.Test;

public class NotificationLineTest {

    @Test
    public void poorLinkWarnsSlowAbove5Mbps() {
        assertEquals(NotificationLine.SLOW, NotificationLine.warningFor(MoonBridge.CONN_STATUS_POOR, 5001));
        assertEquals(NotificationLine.POOR, NotificationLine.warningFor(MoonBridge.CONN_STATUS_POOR, 5000));
    }

    @Test
    public void okayLinkClearsAndOtherStatusesKeep() {
        assertEquals(NotificationLine.NONE, NotificationLine.warningFor(MoonBridge.CONN_STATUS_OKAY, 80000));
        assertEquals(NotificationLine.KEEP, NotificationLine.warningFor(-12345, 80000));
    }

    @Test
    public void linkNoticeWinsOverWarning() {
        assertEquals("notice", NotificationLine.text("notice", "warning"));
        assertEquals("warning", NotificationLine.text(null, "warning"));
        assertNull(NotificationLine.text(null, null));
    }

    @Test
    public void textShowsTheLineAndNoTextHidesIt() {
        NotificationLine line = new NotificationLine();
        assertEquals(View.VISIBLE, line.onText("warning"));
        assertEquals(View.GONE, line.onText(null));
    }

    @Test
    public void hidingRestoresTheVisibilityTheLineHad() {
        NotificationLine line = new NotificationLine();
        line.onText("warning");
        assertEquals(View.GONE, line.setHidden(true));
        assertEquals(View.VISIBLE, line.setHidden(false));

        line.onText(null);
        assertEquals(View.GONE, line.setHidden(true));
        assertEquals(View.GONE, line.setHidden(false));
    }

    @Test
    public void textWhileHiddenLeavesTheViewAndAppliesOnRestore() {
        NotificationLine line = new NotificationLine();
        line.setHidden(true);
        assertEquals(NotificationLine.UNCHANGED, line.onText("warning"));
        assertEquals(View.VISIBLE, line.setHidden(false));

        line.setHidden(true);
        assertEquals(NotificationLine.UNCHANGED, line.onText(null));
        assertEquals(View.GONE, line.setHidden(false));
    }

    @Test
    public void startsWithNothingToShow() {
        assertEquals(View.GONE, new NotificationLine().setHidden(false));
    }
}
