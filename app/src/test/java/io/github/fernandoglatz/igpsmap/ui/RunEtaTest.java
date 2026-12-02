package io.github.fernandoglatz.igpsmap.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class RunEtaTest {

    private static final long MIN = 60_000_000_000L;

    @Test
    void estimatesNothingBeforeTheFirstMapFinishes() {
        RunEta eta = new RunEta(List.of(100L, 100L), 0);
        eta.jobStarted(0, 0);
        assertTrue(eta.remainingNanos(5 * MIN).isEmpty());
        assertEquals("Elapsed 5 min · estimating time left…", eta.text(5 * MIN));
    }

    @Test
    void scalesTheRemainingMapsByTheirSize() {
        RunEta eta = new RunEta(List.of(100L, 300L, 200L), 0);
        eta.jobStarted(0, 0);
        eta.jobFinished(0, 10 * MIN, true); // 0.1 min per unit
        eta.jobStarted(1, 10 * MIN);
        // map 1 has 30 min of its own, map 2 adds 20 min
        assertEquals(50 * MIN, eta.remainingNanos(10 * MIN).getAsLong());
        // 5 minutes into map 1: 25 + 20
        assertEquals(45 * MIN, eta.remainingNanos(15 * MIN).getAsLong());
        assertEquals("Elapsed 15 min · about 45 min left", eta.text(15 * MIN));
    }

    @Test
    void aMapRunningLongerThanEstimatedAddsNothingNegative() {
        RunEta eta = new RunEta(List.of(100L, 100L, 100L), 0);
        eta.jobStarted(0, 0);
        eta.jobFinished(0, 10 * MIN, true);
        eta.jobStarted(1, 10 * MIN);
        assertEquals(10 * MIN, eta.remainingNanos(40 * MIN).getAsLong()); // only map 2 is left to estimate
    }

    @Test
    void failedAndSkippedMapsDontSkewTheRate() {
        RunEta eta = new RunEta(List.of(100L, 100L, 100L), 0);
        eta.jobStarted(0, 0);
        eta.jobFinished(0, MIN / 60, false); // failed after a second: no sample
        eta.jobFinished(1, MIN / 60, false); // skipped, never started
        assertTrue(eta.remainingNanos(MIN).isEmpty());
        eta.jobStarted(2, MIN);
        eta.jobFinished(2, 11 * MIN, true);
        assertEquals(0, eta.remainingNanos(11 * MIN).getAsLong());
        assertEquals("Elapsed 11 min", eta.text(11 * MIN));
    }

    @Test
    void unknownSizesWeighLikeAnAverageMap() {
        RunEta eta = new RunEta(List.of(100L, -1L, 300L), 0);
        eta.jobStarted(0, 0);
        eta.jobFinished(0, 10 * MIN, true);
        // average known size is 200: 20 min + 30 min
        assertEquals(50 * MIN, eta.remainingNanos(10 * MIN).getAsLong());
    }

    @Test
    void withNoKnownSizesEveryMapWeighsTheSame() {
        RunEta eta = new RunEta(List.of(-1L, -1L, -1L), 0);
        eta.jobStarted(0, 0);
        eta.jobFinished(0, 4 * MIN, true);
        assertEquals(8 * MIN, eta.remainingNanos(4 * MIN).getAsLong());
    }

    @Test
    void shortRemaindersReadAsLessThanAMinute() {
        RunEta eta = new RunEta(List.of(100L, 1L), 0);
        eta.jobStarted(0, 0);
        eta.jobFinished(0, 10 * MIN, true);
        assertEquals("Elapsed 10 min · less than a minute left", eta.text(10 * MIN));
    }

    @Test
    void outOfRangeIndexesAreIgnored() {
        RunEta eta = new RunEta(List.of(100L), 0);
        eta.jobFinished(5, MIN, true);
        assertTrue(eta.remainingNanos(MIN).isEmpty());
    }

    @Test
    void formatsDurations() {
        assertEquals("0 s", RunEta.duration(-5));
        assertEquals("45 s", RunEta.duration(45_000_000_000L));
        assertEquals("12 min", RunEta.duration(12 * MIN + 30_000_000_000L));
        assertEquals("1 h 05 min", RunEta.duration(65 * MIN));
        assertEquals("26 h 00 min", RunEta.duration(26 * 60 * MIN));
    }
}
