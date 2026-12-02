package io.github.fernandoglatz.igpsmap.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ByteSizeTest {

    @Test
    void formatsInDecimalUnits() {
        assertEquals("31 KB", ByteSize.format(31_310));
        assertEquals("1 KB", ByteSize.format(12));
        assertEquals("34.0 MB", ByteSize.format(34_000_000));
        assertEquals("1.20 GB", ByteSize.format(1_200_000_000));
    }

    @Test
    void zeroAndUnknownSizesAreBlank() {
        assertEquals("", ByteSize.format(0));
        assertEquals("", ByteSize.format(-1));
    }
}
