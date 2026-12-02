package io.github.fernandoglatz.igpsmap.pipeline;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.fernandoglatz.igpsmap.device.DetectedMap;
import io.github.fernandoglatz.igpsmap.domain.MapFileName;
import io.github.fernandoglatz.igpsmap.matching.Confidence;
import io.github.fernandoglatz.igpsmap.matching.MapJob;
import io.github.fernandoglatz.igpsmap.matching.PolySource;
import io.github.fernandoglatz.igpsmap.net.HttpFetcher.RemoteFile;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DownloadEstimateTest {

    private static final Instant MODIFIED = Instant.parse("2026-11-30T00:00:00Z");
    private static final PolySource POLY = new PolySource.Remote(URI.create("https://o/x.poly"), "x");

    @TempDir
    Path dir;

    private static MapJob job(String region, String pbf) {
        String file = "BR" + region + "2601122B83FO00N00E.map";
        return new MapJob(new DetectedMap(Path.of(file), MapFileName.parse(file).orElseThrow()),
                pbf == null ? null : POLY, pbf == null ? null : URI.create(pbf), "x",
                pbf == null ? Confidence.UNMATCHED : Confidence.HIGH, 1, List.of(), List.of(), null);
    }

    private static Function<URI, Optional<RemoteFile>> server(Map<String, RemoteFile> files, AtomicInteger calls) {
        return url -> {
            calls.incrementAndGet();
            return Optional.ofNullable(files.get(url.toString()));
        };
    }

    private Path cached(String name, Instant modified) throws IOException {
        Path file = dir.resolve(name);
        Files.writeString(file, "pbf");
        Files.setLastModifiedTime(file, FileTime.from(modified));
        return file;
    }

    @Test
    void sumsEachExtractOnceHoweverManyMapsUseIt() {
        AtomicInteger calls = new AtomicInteger();
        Map<String, RemoteFile> files = Map.of(
                "https://g/brazil.osm.pbf", new RemoteFile(1_000, MODIFIED),
                "https://g/chile.osm.pbf", new RemoteFile(250, MODIFIED));
        DownloadEstimate estimate = DownloadEstimate.of(List.of(
                job("0100", "https://g/brazil.osm.pbf"),
                job("0200", "https://g/brazil.osm.pbf"),
                job("0300", "https://g/chile.osm.pbf")), dir, server(files, calls));

        assertEquals(new DownloadEstimate(1_250, 2, 0, 0), estimate);
        assertEquals(2, calls.get());
    }

    @Test
    void upToDateLocalCopiesAreNotCounted() throws IOException {
        cached("brazil.osm.pbf", MODIFIED);
        Map<String, RemoteFile> files = Map.of("https://g/brazil.osm.pbf", new RemoteFile(1_000, MODIFIED));
        DownloadEstimate estimate = DownloadEstimate.of(List.of(job("0100", "https://g/brazil.osm.pbf")), dir,
                server(files, new AtomicInteger()));
        assertEquals(new DownloadEstimate(0, 0, 1, 0), estimate);
    }

    @Test
    void outdatedLocalCopiesAreDownloadedAgain() throws IOException {
        cached("brazil.osm.pbf", MODIFIED.minusSeconds(86_400));
        Map<String, RemoteFile> files = Map.of("https://g/brazil.osm.pbf", new RemoteFile(1_000, MODIFIED));
        DownloadEstimate estimate = DownloadEstimate.of(List.of(job("0100", "https://g/brazil.osm.pbf")), dir,
                server(files, new AtomicInteger()));
        assertEquals(new DownloadEstimate(1_000, 1, 0, 0), estimate);
    }

    @Test
    void localCopyIsUsedWhenTheServerCannotBeReached() throws IOException {
        cached("brazil.osm.pbf", MODIFIED);
        DownloadEstimate estimate = DownloadEstimate.of(List.of(job("0100", "https://g/brazil.osm.pbf")), dir,
                server(Map.of(), new AtomicInteger()));
        assertEquals(new DownloadEstimate(0, 0, 1, 0), estimate);
    }

    @Test
    void extractsOfUnknownSizeAreCountedApart() {
        Map<String, RemoteFile> files = new ConcurrentHashMap<>();
        files.put("https://g/chile.osm.pbf", new RemoteFile(-1, null));
        DownloadEstimate estimate = DownloadEstimate.of(List.of(
                job("0100", "https://g/brazil.osm.pbf"), // unreachable
                job("0200", "https://g/chile.osm.pbf")), dir, server(files, new AtomicInteger()));
        assertEquals(new DownloadEstimate(0, 2, 0, 2), estimate);
    }

    @Test
    void unmatchedJobsAndEmptySelectionsNeedNothing() {
        AtomicInteger calls = new AtomicInteger();
        assertEquals(DownloadEstimate.NONE, DownloadEstimate.of(List.of(job("0100", null)), dir, server(Map.of(), calls)));
        assertEquals(DownloadEstimate.NONE, DownloadEstimate.of(List.of(), dir, server(Map.of(), calls)));
        assertEquals(0, calls.get());
    }
}
