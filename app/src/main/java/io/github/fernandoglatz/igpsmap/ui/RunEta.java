package io.github.fernandoglatz.igpsmap.ui;

import java.util.List;
import java.util.OptionalLong;

/**
 * Time left for a whole generation run. Each map is weighted by its original file size (bigger
 * regions take longer); the time per byte comes from the maps that finished successfully. The map
 * in progress counts with whatever is left of its own estimate. Not thread-safe.
 */
final class RunEta {

    private static final long SECOND = 1_000_000_000L;

    private final double[] weights;
    private final boolean[] finished;
    private final long startNanos;
    private int current = -1;
    private long currentStart;
    private long measuredNanos;
    private double measuredWeight;

    /** {@code sizes}: original file size per map, in run order; unknown sizes are negative. */
    RunEta(List<Long> sizes, long startNanos) {
        this.startNanos = startNanos;
        weights = new double[sizes.size()];
        finished = new boolean[sizes.size()];
        double known = sizes.stream().filter(s -> s > 0).mapToLong(Long::longValue).average().orElse(1);
        for (int i = 0; i < weights.length; i++) {
            weights[i] = sizes.get(i) > 0 ? sizes.get(i) : known;
        }
    }

    /** {@code index} is 0-based. */
    void jobStarted(int index, long nowNanos) {
        current = index;
        currentStart = nowNanos;
    }

    /** {@code measured}: the map ran to the end, so its time is a sample for the rest. */
    void jobFinished(int index, long nowNanos, boolean measured) {
        if (index < 0 || index >= finished.length) {
            return;
        }
        finished[index] = true;
        if (index == current) {
            if (measured) {
                measuredNanos += nowNanos - currentStart;
                measuredWeight += weights[index];
            }
            current = -1;
        }
    }

    /** Empty until a map finished successfully; 0 once every map is done. */
    OptionalLong remainingNanos(long nowNanos) {
        double waiting = 0;
        boolean pending = false;
        for (int i = 0; i < weights.length; i++) {
            if (!finished[i] && i != current) {
                waiting += weights[i];
                pending = true;
            }
        }
        if (!pending && current < 0) {
            return OptionalLong.of(0);
        }
        if (measuredWeight <= 0) {
            return OptionalLong.empty();
        }
        double perWeight = measuredNanos / measuredWeight;
        double left = waiting * perWeight;
        if (current >= 0) {
            left += Math.max(0, weights[current] * perWeight - (nowNanos - currentStart));
        }
        return OptionalLong.of(Math.round(left));
    }

    /** "Elapsed 12 min · about 1 h 05 min left". */
    String text(long nowNanos) {
        String elapsed = "Elapsed " + duration(nowNanos - startNanos);
        OptionalLong left = remainingNanos(nowNanos);
        if (left.isEmpty()) {
            return elapsed + " · estimating time left…";
        }
        if (left.getAsLong() == 0) {
            return elapsed;
        }
        return elapsed + " · " + (left.getAsLong() < 60 * SECOND ? "less than a minute left"
                : "about " + duration(left.getAsLong()) + " left");
    }

    long elapsedNanos(long nowNanos) {
        return nowNanos - startNanos;
    }

    /** "45 s", "12 min", "1 h 05 min". */
    static String duration(long nanos) {
        long seconds = Math.max(0, nanos / SECOND);
        if (seconds < 60) {
            return seconds + " s";
        }
        long minutes = seconds / 60;
        if (minutes < 60) {
            return minutes + " min";
        }
        return minutes / 60 + " h " + String.format(java.util.Locale.ROOT, "%02d", minutes % 60) + " min";
    }
}
