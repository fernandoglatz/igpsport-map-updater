package io.github.fernandoglatz.igpsmap.pipeline;

import io.github.fernandoglatz.igpsmap.matching.MapJob;
import io.github.fernandoglatz.igpsmap.net.HttpFetcher.RemoteFile;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

/**
 * What generating {@code jobs} will download: the PBF extracts not yet in the download folder, or
 * older there than on the server (the same rule {@link GenerationService} applies). Each extract
 * counts once, however many maps use it. {@code unknownSize} extracts must be downloaded but the
 * server didn't say how big they are, so {@code bytes} leaves them out.
 */
public record DownloadEstimate(long bytes, int toDownload, int cached, int unknownSize) {

    private static final int CONCURRENCY = 4;

    public static final DownloadEstimate NONE = new DownloadEstimate(0, 0, 0, 0);

    /** Asks the server about each distinct extract ({@code head}, a few at a time) and compares with local copies. */
    public static DownloadEstimate of(List<MapJob> jobs, Path downloadDir, Function<URI, Optional<RemoteFile>> head) {
        Set<URI> urls = new LinkedHashSet<>();
        for (MapJob job : jobs) {
            if (job.runnable()) {
                urls.add(job.pbfUrl());
            }
        }
        if (urls.isEmpty()) {
            return NONE;
        }
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(CONCURRENCY, urls.size()), r -> {
            Thread thread = new Thread(r, "download-estimate");
            thread.setDaemon(true);
            return thread;
        });
        try {
            List<CompletableFuture<Optional<RemoteFile>>> answers = new ArrayList<>();
            for (URI url : urls) {
                answers.add(CompletableFuture.supplyAsync(() -> head.apply(url), pool));
            }
            long bytes = 0;
            int toDownload = 0;
            int cached = 0;
            int unknown = 0;
            int i = 0;
            for (URI url : urls) {
                Optional<RemoteFile> remote = answers.get(i++).join();
                if (isCurrent(GenerationService.pbfTarget(downloadDir, url), remote)) {
                    cached++;
                } else if (remote.isPresent() && remote.get().size() >= 0) {
                    toDownload++;
                    bytes += remote.get().size();
                } else {
                    toDownload++;
                    unknown++;
                }
            }
            return new DownloadEstimate(bytes, toDownload, cached, unknown);
        } finally {
            pool.shutdownNow();
        }
    }

    /** A local copy is used unless the server reports a newer one. */
    private static boolean isCurrent(Path local, Optional<RemoteFile> remote) {
        if (!Files.exists(local)) {
            return false;
        }
        Instant remoteModified = remote.map(RemoteFile::lastModified).orElse(null);
        if (remoteModified == null) {
            return true;
        }
        try {
            return !Files.getLastModifiedTime(local).toInstant().isBefore(remoteModified);
        } catch (IOException e) {
            return false;
        }
    }
}
