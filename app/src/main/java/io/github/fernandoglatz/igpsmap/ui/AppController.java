package io.github.fernandoglatz.igpsmap.ui;

import io.github.fernandoglatz.igpsmap.catalog.CatalogNode;
import io.github.fernandoglatz.igpsmap.catalog.OfficialCatalog;
import io.github.fernandoglatz.igpsmap.catalog.OfficialMapDownloader;
import io.github.fernandoglatz.igpsmap.catalog.Product;
import io.github.fernandoglatz.igpsmap.config.AppPaths;
import io.github.fernandoglatz.igpsmap.config.Settings;
import io.github.fernandoglatz.igpsmap.config.StoredData;
import io.github.fernandoglatz.igpsmap.config.SystemMemory;
import io.github.fernandoglatz.igpsmap.device.DetectedMap;
import io.github.fernandoglatz.igpsmap.device.DetectedSource;
import io.github.fernandoglatz.igpsmap.device.DeviceScanner;
import io.github.fernandoglatz.igpsmap.device.UnsupportedDevice;
import io.github.fernandoglatz.igpsmap.domain.MapFileName;
import io.github.fernandoglatz.igpsmap.io.MapsCsv;
import io.github.fernandoglatz.igpsmap.matching.MapJob;
import io.github.fernandoglatz.igpsmap.matching.Matcher;
import io.github.fernandoglatz.igpsmap.matching.PolySource;
import io.github.fernandoglatz.igpsmap.net.DiskCache;
import io.github.fernandoglatz.igpsmap.net.HttpFetcher;
import io.github.fernandoglatz.igpsmap.net.ProgressListener;
import io.github.fernandoglatz.igpsmap.pipeline.CancelToken;
import io.github.fernandoglatz.igpsmap.pipeline.DownloadEstimate;
import io.github.fernandoglatz.igpsmap.pipeline.GenerationListener;
import io.github.fernandoglatz.igpsmap.pipeline.GenerationService;
import io.github.fernandoglatz.igpsmap.pipeline.JobResult;
import io.github.fernandoglatz.igpsmap.pipeline.OsmosisCommand;
import io.github.fernandoglatz.igpsmap.pipeline.ProcessRunner;
import io.github.fernandoglatz.igpsmap.pipeline.SystemProcessRunner;
import io.github.fernandoglatz.igpsmap.sources.GeofabrikIndex;
import io.github.fernandoglatz.igpsmap.sources.GeofabrikRegion;
import io.github.fernandoglatz.igpsmap.sources.OsmBoundarySource;
import io.github.fernandoglatz.igpsmap.sources.OsmFrPolygonCrawler;
import io.github.fernandoglatz.igpsmap.sources.PolyCandidate;
import io.github.fernandoglatz.igpsmap.update.PackageType;
import io.github.fernandoglatz.igpsmap.update.Platform;
import io.github.fernandoglatz.igpsmap.update.ReleaseInfo;
import io.github.fernandoglatz.igpsmap.update.UpdateChecker;
import io.github.fernandoglatz.igpsmap.update.UpdateInstaller;
import io.github.fernandoglatz.igpsmap.update.Version;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** UI-independent application logic; every method may block and runs off the FX thread. */
public final class AppController {

    private static final int CRAWL_DEPTH = 3;
    private static final int CRAWL_CONCURRENCY = 4;
    private static final java.time.Duration OVERPASS_TIMEOUT = java.time.Duration.ofMinutes(4);
    /** Geofabrik updates extracts daily; an hour-old answer is good enough for an estimate. */
    private static final java.time.Duration HEAD_MAX_AGE = java.time.Duration.ofHours(1);

    private final AppPaths paths;
    private final DeviceScanner scanner;
    private final HttpFetcher fetcher;
    private final ProcessRunner runner;
    private volatile Settings settings;

    private volatile GeofabrikIndex index;
    private final Map<String, CountryPolygons> polygonsByCountry = new ConcurrentHashMap<>();
    private final Map<String, CountryPolygons> boundariesByCountry = new ConcurrentHashMap<>();
    private final Map<java.net.URI, RemoteAnswer> remoteFiles = new ConcurrentHashMap<>();

    /** A successful HEAD answer and when it was received. */
    private record RemoteAnswer(HttpFetcher.RemoteFile file, java.time.Instant at) {
    }

    /** Crawl result per country: candidates, or the error that prevented the crawl. */
    private record CountryPolygons(List<PolyCandidate> candidates, IOException error) {
    }

    public AppController(AppPaths paths, Settings settings, DeviceScanner scanner, HttpFetcher fetcher, ProcessRunner runner) {
        this.paths = paths;
        this.settings = settings;
        this.scanner = scanner;
        this.fetcher = fetcher;
        this.runner = runner;
    }

    public static AppController createDefault(Path cwd) {
        AppPaths paths = AppPaths.detect(cwd);
        return new AppController(paths, Settings.load(paths.settingsFile(), paths), DeviceScanner.system(),
                HttpFetcher.createDefault(), new SystemProcessRunner());
    }

    public AppPaths paths() {
        return paths;
    }

    public Settings settings() {
        return settings;
    }

    public void updateSettings(Settings newSettings) {
        settings = newSettings;
        try {
            newSettings.save(paths.settingsFile());
        } catch (IOException e) {
            // Settings are a convenience; failing to persist them must not block the user.
        }
    }

    public List<DetectedSource> detect() {
        return scanner.detectDevices();
    }

    /** Connected iGPSPORT devices without maps this app can update. */
    public List<UnsupportedDevice> detectUnsupported() {
        return scanner.detectUnsupported();
    }

    public List<DetectedMap> scanFolder(Path folder) {
        return scanner.scan(folder, DeviceScanner.DEFAULT_DEPTH);
    }

    /** Matches every map; progress receives 0..1. Fails only if the Geofabrik index cannot load. */
    public List<MapJob> match(List<DetectedMap> maps, Consumer<Double> progress) throws IOException {
        DiskCache cache = cache();
        if (index == null) {
            index = GeofabrikIndex.load(fetcher, cache);
        }
        OsmFrPolygonCrawler crawler = new OsmFrPolygonCrawler(fetcher, cache, OsmFrPolygonCrawler.DEFAULT_BASE,
                CRAWL_DEPTH, CRAWL_CONCURRENCY);
        // Overpass answers for large countries can take a few minutes.
        OsmBoundarySource boundaries = new OsmBoundarySource(fetcher.withTimeout(OVERPASS_TIMEOUT), cache,
                OsmBoundarySource.DEFAULT_OVERPASS_ENDPOINTS, OsmBoundarySource.DEFAULT_POLYGONS,
                OsmBoundarySource.DEFAULT_BACKOFFS);
        Matcher.BoundarySource boundarySource = new Matcher.BoundarySource() {
            @Override
            public List<PolyCandidate> forCountry(String countryCode) throws IOException {
                return boundariesFor(boundaries, countryCode);
            }

            @Override
            public org.locationtech.jts.geom.Geometry geometry(PolyCandidate candidate) throws IOException {
                return boundaries.geometry(candidate);
            }
        };
        Matcher matcher = new Matcher(index, country -> polygonsFor(crawler, country), boundarySource,
                MapsCsv.read(paths.mapsCsv()));
        List<MapJob> jobs = new ArrayList<>();
        for (int i = 0; i < maps.size(); i++) {
            jobs.add(matcher.match(maps.get(i)));
            progress.accept((i + 1.0) / maps.size());
        }
        return jobs;
    }

    /** The official map catalog of {@code product} (cached; "Refresh sources" clears it). */
    public List<CatalogNode> catalog(Product product) throws IOException {
        return new OfficialCatalog(fetcher, cache(), OfficialCatalog.DEFAULT_API).load(product);
    }

    /** Downloads the original maps of one catalog entry into the originals folder. */
    public OfficialMapDownloader.Result downloadOfficial(CatalogNode node, Product product, ProgressListener progress) {
        return new OfficialMapDownloader(fetcher, paths.originals()).fetch(node, product, progress);
    }

    /** Product to preselect in the "Add maps" dialog for the current source (may be null). */
    public Optional<Product> preselectProduct(DetectedSource source) {
        return CatalogSelection.preselect(sourceLabels(source == null ? null : source.root()), settings.lastProduct());
    }

    /** Names that may identify the device: the folder name and, on Windows, the volume label. */
    static List<String> sourceLabels(Path root) {
        List<String> labels = new ArrayList<>();
        if (root == null) {
            return labels;
        }
        if (root.getFileName() != null) {
            labels.add(root.getFileName().toString());
        }
        try {
            labels.add(Files.getFileStore(root).name());
        } catch (IOException | RuntimeException e) {
            // no volume label available
        }
        return labels;
    }

    /** Downloaded map files as detected maps, skipping unknown names and regions already present. */
    static List<DetectedMap> toDetected(List<Path> files, Collection<DetectedMap> existing) {
        Set<String> seen = new HashSet<>();
        existing.forEach(m -> seen.add(m.name().regionKey()));
        List<DetectedMap> result = new ArrayList<>();
        for (Path file : files) {
            Optional<MapFileName> name = MapFileName.parse(file.getFileName().toString());
            if (name.isPresent() && seen.add(name.get().regionKey())) {
                result.add(new DetectedMap(file, name.get()));
            }
        }
        return result;
    }

    /** The jobs of {@code added} whose region is not already among {@code existing}. */
    static List<MapJob> newJobs(List<MapJob> existing, List<MapJob> added) {
        Set<String> seen = new HashSet<>();
        existing.forEach(j -> seen.add(j.map().name().regionKey()));
        return added.stream().filter(j -> seen.add(j.map().name().regionKey())).toList();
    }

    /** A newer release than the running version (and not skipped), or empty; empty also when run from source. */
    public Optional<ReleaseInfo> checkForUpdate() throws IOException {
        return checkForUpdate(settings.skippedVersion());
    }

    /** Help > Check for updates: like {@link #checkForUpdate()}, but a skipped version counts too. */
    public Optional<ReleaseInfo> checkForUpdateNow() throws IOException {
        return checkForUpdate(null);
    }

    private Optional<ReleaseInfo> checkForUpdate(String skippedVersion) throws IOException {
        Optional<Version> current = Version.current();
        if (current.isEmpty()) {
            return Optional.empty();
        }
        cleanUpdates();
        Optional<ReleaseInfo> latest = new UpdateChecker(fetcher, UpdateChecker.DEFAULT_API).latest();
        return latest.flatMap(r -> UpdateChecker.newer(r, current.get(), skippedVersion));
    }

    /** Size of each kind of data the app stores and can download again. */
    public List<StoredData.Entry> storedData() {
        return StoredData.scan(paths);
    }

    /** Deletes the chosen kinds of stored data; in-memory copies of cleared sources are forgotten too. */
    public StoredData.Cleared clearStoredData(
            Set<StoredData.Kind> kinds) {
        if (kinds.contains(StoredData.Kind.SOURCES)) {
            forgetSources();
        }
        if (kinds.contains(StoredData.Kind.EXTRACTS)) {
            remoteFiles.clear();
        }
        return StoredData.clear(paths, kinds);
    }

    private void forgetSources() {
        index = null;
        polygonsByCountry.clear();
        boundariesByCountry.clear();
        remoteFiles.clear();
    }

    /** The release file matching this installation, or empty when it must be downloaded by hand. */
    public Optional<ReleaseInfo.Asset> updateAsset(ReleaseInfo release) {
        return UpdateChecker.asset(release, PackageType.current(), Platform.current());
    }

    /** Removes downloaded installers of versions already installed (best effort). */
    public void cleanUpdates() {
        Version.current().ifPresent(v -> {
            try {
                updateInstaller().cleanUp(v);
            } catch (IOException e) {
                // leftover downloads are harmless
            }
        });
    }

    public UpdateInstaller updateInstaller() {
        return new UpdateInstaller(fetcher, paths.updates(), UpdateInstaller.systemStarter(),
                UpdateInstaller.Environment.current(paths.root()));
    }

    /**
     * How much generating {@code jobs} will download (PBF extracts not yet downloaded or outdated).
     * Server answers are reused for an hour; failed requests are retried next time.
     */
    public DownloadEstimate estimateDownload(List<MapJob> jobs) {
        return DownloadEstimate.of(jobs, paths.download(), this::remoteFile);
    }

    private Optional<HttpFetcher.RemoteFile> remoteFile(java.net.URI url) {
        java.time.Instant now = java.time.Instant.now();
        RemoteAnswer known = remoteFiles.get(url);
        if (known != null && known.at().plus(HEAD_MAX_AGE).isAfter(now)) {
            return Optional.of(known.file());
        }
        Optional<HttpFetcher.RemoteFile> answer = fetcher.head(url);
        answer.ifPresent(file -> remoteFiles.put(url, new RemoteAnswer(file, now)));
        return answer;
    }

    /** Forgets cached sources so the next match fetches fresh listings and polygons. */
    public void refreshSources() throws IOException {
        cache().clear();
        forgetSources();
    }

    /** Saves confirmed rows that have a downloadable polygon to maps.csv. */
    public void confirm(List<MapJob> jobs) throws IOException {
        List<MapsCsv.Row> rows = new ArrayList<>();
        for (MapJob job : jobs) {
            if (job.pbfUrl() != null && job.poly() instanceof PolySource.Remote remote) {
                rows.add(new MapsCsv.Row(job.map().path().getFileName().toString(),
                        job.pbfUrl().toString(), remote.url().toString()));
            }
        }
        if (!rows.isEmpty()) {
            MapsCsv.upsert(paths.mapsCsv(), rows);
        }
    }

    public List<JobResult> generate(List<MapJob> jobs, GenerationListener listener, CancelToken cancel) {
        GenerationService service = new GenerationService(fetcher, runner, paths, settings,
                OsmosisCommand.currentJavaExecutable(), System.getProperty("java.class.path"), tagOverrideDirs(),
                SystemMemory.system());
        return service.runAll(jobs, listener, cancel);
    }

    /** Stops any running osmosis process; called when the window closes. */
    public void shutdown() {
        if (runner instanceof SystemProcessRunner system) {
            system.killAll();
        }
    }

    public static List<MapJob> preselected(List<MapJob> jobs) {
        return jobs.stream().filter(j -> j.confidence().preselected()).toList();
    }

    private List<Path> tagOverrideDirs() {
        LinkedHashSet<Path> dirs = new LinkedHashSet<>();
        dirs.add(paths.root());
        dirs.add(Path.of("").toAbsolutePath());
        return List.copyOf(dirs);
    }

    private DiskCache cache() {
        return new DiskCache(paths.cache(), settings.cacheMaxAge(), Clock.systemUTC());
    }

    /** One Overpass query per country and session; a failure is remembered until "Refresh sources". */
    private List<PolyCandidate> boundariesFor(OsmBoundarySource source, String countryCode) throws IOException {
        CountryPolygons result = boundariesByCountry.computeIfAbsent(countryCode, cc -> {
            try {
                return new CountryPolygons(source.boundaries(cc), null);
            } catch (IOException e) {
                return new CountryPolygons(List.of(), e);
            }
        });
        if (result.error() != null) {
            throw result.error();
        }
        return result.candidates();
    }

    private List<PolyCandidate> polygonsFor(OsmFrPolygonCrawler crawler, GeofabrikRegion country) throws IOException {
        CountryPolygons result = polygonsByCountry.computeIfAbsent(country.id(), id -> {
            try {
                String path = crawler.findCountryPath(GeofabrikIndex.pathOf(country), country.id(), country.name())
                        .orElseThrow(() -> new IOException("No openstreetmap.fr polygons found for " + country.name()));
                return new CountryPolygons(crawler.crawl(path), null);
            } catch (IOException e) {
                return new CountryPolygons(List.of(), e);
            }
        });
        if (result.error() != null) {
            throw result.error();
        }
        return result.candidates();
    }
}
