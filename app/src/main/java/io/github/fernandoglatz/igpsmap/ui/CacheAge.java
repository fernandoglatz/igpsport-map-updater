package io.github.fernandoglatz.igpsmap.ui;

import java.util.List;
import java.util.TreeSet;

/** Choices of Settings > Keep source listings for. */
final class CacheAge {

    private static final List<Long> PRESETS = List.of(1L, 7L, 30L);

    private CacheAge() {
    }

    /** The presets plus the current value when it was set by hand in the settings file, ascending. */
    static List<Long> choices(long currentDays) {
        TreeSet<Long> days = new TreeSet<>(PRESETS);
        if (currentDays > 0) {
            days.add(currentDays);
        }
        return List.copyOf(days);
    }

    static String label(long days) {
        return days + (days == 1 ? " day" : " days");
    }
}
