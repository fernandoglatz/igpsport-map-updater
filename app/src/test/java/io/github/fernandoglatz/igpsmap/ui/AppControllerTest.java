package io.github.fernandoglatz.igpsmap.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.fernandoglatz.igpsmap.config.AppPaths;
import io.github.fernandoglatz.igpsmap.config.Settings;
import io.github.fernandoglatz.igpsmap.device.DetectedMap;
import io.github.fernandoglatz.igpsmap.domain.BoundingBox;
import io.github.fernandoglatz.igpsmap.domain.MapFileName;
import io.github.fernandoglatz.igpsmap.io.MapsCsv;
import io.github.fernandoglatz.igpsmap.matching.Confidence;
import io.github.fernandoglatz.igpsmap.matching.MapJob;
import io.github.fernandoglatz.igpsmap.matching.PolySource;
import io.github.fernandoglatz.igpsmap.net.HttpFetcher;
import io.github.fernandoglatz.igpsmap.net.StubServer;
import io.github.fernandoglatz.igpsmap.pipeline.DownloadEstimate;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AppControllerTest {

    @TempDir
    Path dir;

    private static MapJob job(String fileName, PolySource poly, Confidence confidence) {
        return new MapJob(new DetectedMap(Path.of("/dev", fileName), MapFileName.parse(fileName).orElseThrow()), poly,
                URI.create("https://g/brazil-latest.osm.pbf"), "brazil", confidence, 1.0, List.of(), List.of(), null);
    }

    private AppController controller() {
        AppPaths paths = AppPaths.detect(dir, "Linux", dir.resolve("home"), Map.of());
        return new AppController(paths, Settings.defaults(paths), null, null, null);
    }

    @Test
    void confirmWritesRemoteRowsAndSkipsBoundingBoxRows() throws IOException {
        AppController controller = controller();
        controller.confirm(List.of(
                job("BR01002601122B83FO00N00E.map", new PolySource.Remote(URI.create("https://o/df.poly"), "df"), Confidence.HIGH),
                job("BR02002601122833DN04O04Q.map", new PolySource.FromBoundingBox(new BoundingBox(0, 0, 1, 1)), Confidence.FALLBACK)));

        List<MapsCsv.Row> rows = MapsCsv.read(controller.paths().mapsCsv());
        assertEquals(List.of(new MapsCsv.Row("BR01002601122B83FO00N00E.map", "https://g/brazil-latest.osm.pbf", "https://o/df.poly")), rows);
    }

    @Test
    void confirmWithNothingToSaveLeavesNoFile() throws IOException {
        AppController controller = controller();
        controller.confirm(List.of());
        assertEquals(false, Files.exists(controller.paths().mapsCsv()));
    }

    @Test
    void preselectedKeepsCsvManualAndHighOnly() {
        PolySource poly = new PolySource.Remote(URI.create("https://o/x.poly"), "x");
        List<MapJob> jobs = List.of(
                job("BR01002601122B83FO00N00E.map", poly, Confidence.CSV),
                job("BR02002601122B83FO00N00E.map", poly, Confidence.HIGH),
                job("BR03002601122B83FO00N00E.map", poly, Confidence.MEDIUM),
                job("BR04002601122B83FO00N00E.map", poly, Confidence.FALLBACK),
                job("BR05002601122B83FO00N00E.map", poly, Confidence.MANUAL));
        assertEquals(List.of("0100", "0200", "0500"),
                AppController.preselected(jobs).stream().map(j -> j.map().name().regionCode()).toList());
    }

    @Test
    void downloadedFilesBecomeDetectedMapsWithoutDuplicates() {
        List<DetectedMap> existing = List.of(new DetectedMap(Path.of("/dev/BR01002303102B83FO00N00E.map"),
                MapFileName.parse("BR01002303102B83FO00N00E.map").orElseThrow()));
        Path dl = dir.resolve("originals");
        List<DetectedMap> added = AppController.toDetected(List.of(
                dl.resolve("BR01002604202B83FO00N00E.map"), // same region as a device map, newer date
                dl.resolve("BR25002604202833DN04O04Q.map"),
                dl.resolve("BR25002604202833DN04O04Q.map"),
                dl.resolve("FR9400C.map")), existing);

        assertEquals(List.of(dl.resolve("BR25002604202833DN04O04Q.map")), added.stream().map(DetectedMap::path).toList());
    }

    @Test
    void newJobsSkipsRegionsAlreadyInTheList() {
        PolySource poly = new PolySource.Remote(URI.create("https://o/x.poly"), "x");
        List<MapJob> existing = List.of(job("BR01002601122B83FO00N00E.map", poly, Confidence.CSV));
        List<MapJob> added = List.of(job("BR01002604202B83FO00N00E.map", poly, Confidence.HIGH),
                job("BR25002604202833DN04O04Q.map", poly, Confidence.HIGH));
        assertEquals(List.of("2500"), AppController.newJobs(existing, added).stream()
                .map(j -> j.map().name().regionCode()).toList());
    }

    @Test
    void deviceLabelsIncludeTheFolderName() {
        List<String> labels = AppController.sourceLabels(dir.resolve("IGS630S"));
        assertEquals("IGS630S", labels.get(0));
        assertEquals(List.of(), AppController.sourceLabels(null));
    }

    @Test
    void downloadEstimateAsksTheServerOncePerExtract() throws IOException {
        try (StubServer server = new StubServer()) {
            server.handle("/brazil-latest.osm.pbf", ex -> {
                ex.getResponseHeaders().add("Content-Length", "5000");
                StubServer.send(ex, 200, new byte[0]);
            });
            AppPaths paths = AppPaths.detect(dir, "Linux", dir.resolve("home"), Map.of());
            AppController controller = new AppController(paths, Settings.defaults(paths), null,
                    new HttpFetcher(java.net.http.HttpClient.newHttpClient(), "test", java.time.Duration.ofSeconds(2)), null);
            PolySource poly = new PolySource.Remote(URI.create("https://o/x.poly"), "x");
            MapJob job = new MapJob(new DetectedMap(Path.of("/dev/BR01002601122B83FO00N00E.map"),
                    MapFileName.parse("BR01002601122B83FO00N00E.map").orElseThrow()), poly,
                    server.uri("/brazil-latest.osm.pbf"), "brazil", Confidence.HIGH, 1.0, List.of(), List.of(), null);

            assertEquals(new DownloadEstimate(5000, 1, 0, 0), controller.estimateDownload(List.of(job)));
            assertEquals(new DownloadEstimate(5000, 1, 0, 0), controller.estimateDownload(List.of(job)));
            assertEquals(1, server.requests.size());

            controller.refreshSources();
            controller.estimateDownload(List.of(job));
            assertEquals(2, server.requests.size());
        }
    }

    @Test
    void downloadEstimateRetriesFailedRequests() throws IOException {
        try (StubServer server = new StubServer()) {
            server.handle("/x.osm.pbf", ex -> StubServer.send(ex, 503, new byte[0]));
            AppPaths paths = AppPaths.detect(dir, "Linux", dir.resolve("home"), Map.of());
            AppController controller = new AppController(paths, Settings.defaults(paths), null,
                    new HttpFetcher(java.net.http.HttpClient.newHttpClient(), "test", java.time.Duration.ofSeconds(2)), null);
            PolySource poly = new PolySource.Remote(URI.create("https://o/x.poly"), "x");
            MapJob job = new MapJob(new DetectedMap(Path.of("/dev/BR01002601122B83FO00N00E.map"),
                    MapFileName.parse("BR01002601122B83FO00N00E.map").orElseThrow()), poly,
                    server.uri("/x.osm.pbf"), "x", Confidence.HIGH, 1.0, List.of(), List.of(), null);

            assertEquals(new DownloadEstimate(0, 1, 0, 1), controller.estimateDownload(List.of(job)));
            controller.estimateDownload(List.of(job));
            assertEquals(2, server.requests.size());
        }
    }

    @Test
    void clearingStoredDataDeletesOnlyTheChosenKinds() throws IOException {
        AppController controller = controller();
        Path index = controller.paths().cache().resolve("geofabrik/index.json");
        Path pbf = controller.paths().download().resolve("brazil-latest.osm.pbf");
        Files.createDirectories(index.getParent());
        Files.createDirectories(pbf.getParent());
        Files.write(index, new byte[40]);
        Files.write(pbf, new byte[100]);

        assertEquals(40, controller.storedData().stream()
                .filter(e -> e.kind() == io.github.fernandoglatz.igpsmap.config.StoredData.Kind.SOURCES)
                .findFirst().orElseThrow().bytes());
        assertEquals(40, controller.clearStoredData(
                java.util.Set.of(io.github.fernandoglatz.igpsmap.config.StoredData.Kind.SOURCES)).bytes());
        assertEquals(false, Files.exists(index));
        assertEquals(true, Files.exists(pbf));
    }
}
