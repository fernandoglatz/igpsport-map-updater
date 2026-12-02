package io.github.fernandoglatz.igpsmap.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StoredDataTest {

    @TempDir
    Path dir;

    private AppPaths paths;

    @BeforeEach
    void setUp() {
        paths = AppPaths.detect(dir, "Linux", dir.resolve("home"), Map.of());
    }

    private Path file(Path path, int bytes) throws IOException {
        Files.createDirectories(path.getParent());
        return Files.write(path, new byte[bytes]);
    }

    private long bytes(List<StoredData.Entry> entries, StoredData.Kind kind) {
        return entries.stream().filter(e -> e.kind() == kind).findFirst().orElseThrow().bytes();
    }

    @Test
    void measuresEachKindOfData() throws IOException {
        file(paths.cache().resolve("geofabrik/index.json"), 300);
        file(paths.download().resolve("brazil-latest.osm.pbf"), 1000);
        file(paths.download().resolve("polygons/host/df.poly"), 50);
        file(paths.originals().resolve("IGS630S/BR0100.map"), 70);

        List<StoredData.Entry> entries = StoredData.scan(paths);

        assertEquals(StoredData.Kind.values().length, entries.size());
        assertEquals(300, bytes(entries, StoredData.Kind.SOURCES));
        assertEquals(1050, bytes(entries, StoredData.Kind.EXTRACTS));
        assertEquals(70, bytes(entries, StoredData.Kind.OFFICIAL_MAPS));
        assertEquals(0, bytes(entries, StoredData.Kind.UPDATES)); // folder doesn't exist
    }

    @Test
    void clearsOnlyTheChosenKindsAndKeepsTheirFolders() throws IOException {
        file(paths.cache().resolve("a/b.json"), 300);
        file(paths.download().resolve("brazil-latest.osm.pbf"), 1000);
        file(paths.tmp().resolve("out.map"), 20);

        StoredData.Cleared cleared = StoredData.clear(paths, EnumSet.of(StoredData.Kind.SOURCES, StoredData.Kind.TEMPORARY));

        assertEquals(320, cleared.bytes());
        assertTrue(cleared.failed().isEmpty());
        assertTrue(Files.isDirectory(paths.cache()));
        assertEquals(0, StoredData.size(paths.cache()));
        assertFalse(Files.exists(paths.cache().resolve("a")));
        assertTrue(Files.exists(paths.download().resolve("brazil-latest.osm.pbf")));
    }

    @Test
    void neverTouchesGeneratedMapsCsvOrSettings() throws IOException {
        Path output = file(paths.output().resolve("BR01002601122B83FO00N00E.map"), 10);
        Path csv = file(paths.mapsCsv(), 10);
        Path settings = file(paths.settingsFile(), 10);

        StoredData.clear(paths, EnumSet.allOf(StoredData.Kind.class));

        assertTrue(Files.exists(output));
        assertTrue(Files.exists(csv));
        assertTrue(Files.exists(settings));
    }

    @Test
    void doesNotFollowLinksOutOfTheFolder() throws IOException {
        Path outside = file(dir.resolve("elsewhere/keep.pbf"), 10);
        Files.createDirectories(paths.download());
        try {
            Files.createSymbolicLink(paths.download().resolve("link"), outside.getParent());
        } catch (UnsupportedOperationException | IOException e) {
            assumeTrue(false, "symbolic links not available");
        }

        StoredData.clear(paths, Set.of(StoredData.Kind.EXTRACTS));

        assertTrue(Files.exists(outside));
        assertFalse(Files.exists(paths.download().resolve("link"), java.nio.file.LinkOption.NOFOLLOW_LINKS));
    }

    @Test
    void clearingMissingFoldersFreesNothing() {
        StoredData.Cleared cleared = StoredData.clear(paths, EnumSet.allOf(StoredData.Kind.class));
        assertEquals(0, cleared.bytes());
        assertTrue(cleared.failed().isEmpty());
    }

    @Test
    void officialMapsAreKeptByDefault() {
        assertFalse(StoredData.Kind.OFFICIAL_MAPS.clearedByDefault());
        assertTrue(StoredData.Kind.EXTRACTS.clearedByDefault());
        assertTrue(StoredData.Kind.SOURCES.clearedByDefault());
    }
}
