package com.transiva.app;

import java.util.Locale;

final class TripDockSizing {
    private TripDockSizing() {}

    static int columns(int width, int buttonCount, int minWidth, int gap) {
        int fit = (width + gap) / (minWidth + gap);
        if (buttonCount <= fit) return buttonCount;
        // Use balanced rows when all actions cannot fit in one.
        return Math.max(1, Math.min(fit, (buttonCount + 1) / 2));
    }

    static int mapControlsThatFit(int width, int height, int control, int gap) {
        if (height < control + 2 * gap || width < control + 2 * gap) return 0;
        return width >= 2 * control + 3 * gap ? 2 : 1;
    }

    static int cellStart(int width, int columns, int gap, int column) {
        return (width - gap * (columns - 1)) * column / columns + gap * column;
    }

    static String swipeInstruction(String label) {
        int separator = label.indexOf(" • ");
        String verb = (separator >= 0 ? label.substring(separator + 3) : label)
                .trim().toLowerCase(new Locale("id", "ID"));
        String prefix = "Geser untuk ";
        return prefix + (verb.startsWith("geser untuk ") ? verb.substring(prefix.length()) : verb);
    }
}
