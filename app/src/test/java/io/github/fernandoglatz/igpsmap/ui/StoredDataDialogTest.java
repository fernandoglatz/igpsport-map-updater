package io.github.fernandoglatz.igpsmap.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.fernandoglatz.igpsmap.config.StoredData;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class StoredDataDialogTest {

    private static final List<StoredData.Entry> ENTRIES = List.of(
            new StoredData.Entry(StoredData.Kind.SOURCES, Path.of("cache"), 31_000_000),
            new StoredData.Entry(StoredData.Kind.EXTRACTS, Path.of("download"), 2_280_000_000L),
            new StoredData.Entry(StoredData.Kind.UPDATES, Path.of("updates"), 0));

    @Test
    void totalAddsTheCheckedKinds() {
        assertEquals("Frees 2.31 GB.", StoredDataDialog.totalLabel(ENTRIES,
                EnumSet.of(StoredData.Kind.SOURCES, StoredData.Kind.EXTRACTS)));
        assertEquals("Frees 31.0 MB.", StoredDataDialog.totalLabel(ENTRIES, Set.of(StoredData.Kind.SOURCES)));
    }

    @Test
    void emptyChoicesSaySo() {
        assertEquals("Nothing selected.", StoredDataDialog.totalLabel(ENTRIES, Set.of()));
        assertEquals("Frees nothing.", StoredDataDialog.totalLabel(ENTRIES, Set.of(StoredData.Kind.UPDATES)));
    }

    @Test
    void emptyFoldersAreLabelledEmpty() {
        assertEquals("empty", StoredDataDialog.sizeLabel(0));
        assertEquals("31.0 MB", StoredDataDialog.sizeLabel(31_000_000));
    }
}
