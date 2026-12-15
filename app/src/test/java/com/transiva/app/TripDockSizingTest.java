package com.transiva.app;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class TripDockSizingTest {
    @Test public void actionsShareOneRowAtTypicalPhoneAndTabletWidths() {
        assertEquals(4, TripDockSizing.columns(288, 4, 61, 4));
        assertEquals(5, TripDockSizing.columns(328, 5, 61, 4));
        assertEquals(5, TripDockSizing.columns(544, 5, 61, 4));
        assertEquals(4, TripDockSizing.columns(328, 4, 61, 4));
    }

    @Test public void actionsWrapAtNarrowWidthsAndLargeTextSizes() {
        assertEquals(3, TripDockSizing.columns(288, 5, 61, 4));
        assertEquals(2, TripDockSizing.columns(328, 4, 95, 4));
        assertEquals(1, TripDockSizing.columns(180, 5, 100, 4));
        assertEquals(0, TripDockSizing.columns(328, 0, 48, 4));
    }

    @Test public void equalCellsFillTheRowWithoutPixelOverflow() {
        for (int width : new int[]{288, 328, 379, 544}) {
            int columns = TripDockSizing.columns(width, 5, 60, 4);
            int first = TripDockSizing.cellStart(width, columns, 4, 1) - 4;
            for (int col = 0; col < columns; col++) {
                int start = TripDockSizing.cellStart(width, columns, 4, col);
                int end = TripDockSizing.cellStart(width, columns, 4, col + 1) - 4;
                assertTrue(Math.abs((end - start) - first) <= 1);
                if (col == columns - 1) assertEquals(width, end);
            }
        }
    }

    @Test public void swipeInstructionHasOnePrefixForBothLabelFormats() {
        assertEquals("Geser untuk mulai perjalanan", TripDockSizing.swipeInstruction("Geser untuk mulai perjalanan"));
        assertEquals("Geser untuk tiba di resto", TripDockSizing.swipeInstruction("📍 Geser • Tiba di resto"));
        assertEquals("Geser untuk tiba di persinggahan 2", TripDockSizing.swipeInstruction("📍 Geser • Tiba di Persinggahan 2"));
    }

    @Test public void waitingClockCountsDownThroughFreeTimeThenCountsUp() {
        assertEquals("Gratis  04:05", WaitingClock.text(55, 300));
        assertEquals("00:01", WaitingClock.digits(299, 300));
        assertEquals("Berbayar  00:00", WaitingClock.text(300, 300));
        assertEquals("Berbayar  00:01", WaitingClock.text(301, 300));
    }
    @org.junit.Test public void usesToolbarFallbackWhenMapControlsWouldOverlap() {
        org.junit.Assert.assertEquals(0, TripDockSizing.mapControlsThatFit(320, 60, 48, 8));
        org.junit.Assert.assertEquals(1, TripDockSizing.mapControlsThatFit(110, 72, 48, 8));
        org.junit.Assert.assertEquals(2, TripDockSizing.mapControlsThatFit(320, 72, 48, 8));
    }
}
