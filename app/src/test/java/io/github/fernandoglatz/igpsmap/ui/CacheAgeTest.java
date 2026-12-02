package io.github.fernandoglatz.igpsmap.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class CacheAgeTest {

    @Test
    void offersThePresets() {
        assertEquals(List.of(1L, 7L, 30L), CacheAge.choices(7));
    }

    @Test
    void keepsAHandSetValueAmongThem() {
        assertEquals(List.of(1L, 3L, 7L, 30L), CacheAge.choices(3));
        assertEquals(List.of(1L, 7L, 30L, 90L), CacheAge.choices(90));
    }

    @Test
    void ignoresInvalidValues() {
        assertEquals(List.of(1L, 7L, 30L), CacheAge.choices(0));
    }

    @Test
    void labels() {
        assertEquals("1 day", CacheAge.label(1));
        assertEquals("30 days", CacheAge.label(30));
    }
}
