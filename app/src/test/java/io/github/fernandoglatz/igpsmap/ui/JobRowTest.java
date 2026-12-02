package io.github.fernandoglatz.igpsmap.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.fernandoglatz.igpsmap.device.DetectedMap;
import io.github.fernandoglatz.igpsmap.domain.MapFileName;
import io.github.fernandoglatz.igpsmap.matching.Confidence;
import io.github.fernandoglatz.igpsmap.matching.MapJob;
import io.github.fernandoglatz.igpsmap.matching.PolySource;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JobRowTest {

    @TempDir
    Path dir;

    private static JobRow row(String region, boolean runnable) {
        String file = "BR" + region + "2601122B83FO00N00E.map";
        MapJob job = new MapJob(new DetectedMap(Path.of(file), MapFileName.parse(file).orElseThrow()),
                runnable ? new PolySource.Remote(URI.create("https://o/x.poly"), "x") : null,
                runnable ? URI.create("https://g/x.pbf") : null, "x",
                runnable ? Confidence.HIGH : Confidence.UNMATCHED, 1, List.of(), List.of(), null);
        return JobRow.job(job);
    }

    @Test
    void groupIsCheckedWhenAllRunnableRowsAreChecked() {
        assertTrue(JobRow.allSelected(List.of(row("0100", true), row("0200", false))));
    }

    @Test
    void groupIsUncheckedWhenARunnableRowIsUnchecked() {
        JobRow a = row("0100", true);
        a.selected.set(false);
        assertFalse(JobRow.allSelected(List.of(a, row("0200", true))));
    }

    @Test
    void checkAllChecksOnlyRunnableRows() {
        JobRow ok = row("0100", true);
        ok.selected.set(false);
        JobRow unmatched = row("0200", false);

        JobRow.setAll(List.of(ok, unmatched), true);

        assertTrue(ok.selected.get());
        assertFalse(unmatched.selected.get());
    }

    @Test
    void uncheckAllUnchecksEverything() {
        JobRow a = row("0100", true);
        JobRow b = row("0200", true);
        JobRow.setAll(List.of(a, b), false);
        assertFalse(a.selected.get() || b.selected.get());
    }

    @Test
    void groupWithOnlyUnmatchedRowsIsUnchecked() {
        assertFalse(JobRow.allSelected(List.of(row("0100", false))));
    }

    @Test
    void readsTheOriginalFileSize() throws IOException {
        String file = "BR01002601122B83FO00N00E.map";
        Path path = Files.write(dir.resolve(file), new byte[1234]);
        MapJob job = new MapJob(new DetectedMap(path, MapFileName.parse(file).orElseThrow()), null, null, null,
                Confidence.UNMATCHED, 0, List.of(), List.of(), null);
        assertEquals(1234, JobRow.job(job).fileSize);
    }

    @Test
    void missingFilesHaveUnknownSize() {
        assertEquals(-1, row("0100", true).fileSize);
        assertEquals(-1, JobRow.group("BR").fileSize);
    }

    @Test
    void totalSizeSkipsUnknownSizes() throws IOException {
        JobRow known = JobRow.job(new MapJob(new DetectedMap(Files.write(dir.resolve("a.map"), new byte[500]),
                MapFileName.parse("BR01002601122B83FO00N00E.map").orElseThrow()), null, null, null,
                Confidence.UNMATCHED, 0, List.of(), List.of(), null));
        assertEquals(500, JobRow.totalSize(List.of(known, row("0200", true))));
        assertEquals(0, JobRow.totalSize(List.of()));
    }

    @Test
    void onlyJobsWhoseFileExistsAreOnDisk() throws IOException {
        Path kept = Files.write(dir.resolve("BR01002601122B83FO00N00E.map"), new byte[1]);
        Path gone = dir.resolve("BR02002601122B83FO00N00E.map");
        MapJob keptJob = new MapJob(new DetectedMap(kept, MapFileName.parse(kept.getFileName().toString()).orElseThrow()),
                null, null, null, Confidence.UNMATCHED, 0, List.of(), List.of(), null);
        MapJob goneJob = new MapJob(new DetectedMap(gone, MapFileName.parse(gone.getFileName().toString()).orElseThrow()),
                null, null, null, Confidence.UNMATCHED, 0, List.of(), List.of(), null);
        assertEquals(List.of(true, false), JobRow.onDisk(List.of(keptJob, goneJob)));
        assertEquals(List.of(), JobRow.onDisk(List.of()));
    }
}
