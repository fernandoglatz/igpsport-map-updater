package io.github.fernandoglatz.igpsmap.config;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The data the app keeps in its folders and can download again. Generated maps, maps.csv and the
 * settings are never part of it. Clearing empties a folder but keeps the folder itself, and never
 * follows a link out of it.
 */
public final class StoredData {

    public enum Kind {
        SOURCES("Source listings and polygons",
                "Geofabrik index, openstreetmap.fr listings and OSM boundaries. Fetched again on the next match."),
        EXTRACTS("OpenStreetMap extracts (PBF) and polygons",
                "Downloaded again when a map needs them."),
        OFFICIAL_MAPS("Official maps from Add maps…",
                "Maps added with Add maps… leave the list until they are added again."),
        UPDATES("App update downloads", "Installers of new versions downloaded by Update."),
        TEMPORARY("Temporary files", "Leftovers of runs that were cancelled or failed.");

        private final String title;
        private final String description;

        Kind(String title, String description) {
            this.title = title;
            this.description = description;
        }

        public String title() {
            return title;
        }

        public String description() {
            return description;
        }

        /** Checked in the "Clear stored data" dialog: everything except maps the user picked by hand. */
        public boolean clearedByDefault() {
            return this != OFFICIAL_MAPS;
        }

        Path folder(AppPaths paths) {
            return switch (this) {
                case SOURCES -> paths.cache();
                case EXTRACTS -> paths.download();
                case OFFICIAL_MAPS -> paths.originals();
                case UPDATES -> paths.updates();
                case TEMPORARY -> paths.tmp();
            };
        }
    }

    /** One kind of data, its folder and its size in bytes (0 when the folder doesn't exist). */
    public record Entry(Kind kind, Path folder, long bytes) {
    }

    /** What clearing freed, and the files that could not be deleted (e.g. in use on Windows). */
    public record Cleared(long bytes, List<Path> failed) {
        public Cleared {
            failed = List.copyOf(failed);
        }
    }

    private StoredData() {
    }

    public static List<Entry> scan(AppPaths paths) {
        List<Entry> entries = new ArrayList<>();
        for (Kind kind : Kind.values()) {
            Path folder = kind.folder(paths);
            entries.add(new Entry(kind, folder, size(folder)));
        }
        return entries;
    }

    public static Cleared clear(AppPaths paths, Set<Kind> kinds) {
        long freed = 0;
        List<Path> failed = new ArrayList<>();
        for (Kind kind : Kind.values()) {
            if (kinds.contains(kind)) {
                freed += emptyFolder(kind.folder(paths), failed);
            }
        }
        return new Cleared(freed, failed);
    }

    /** Total size of the regular files below {@code folder}; links are not followed. */
    static long size(Path folder) {
        if (!Files.isDirectory(folder)) {
            return 0;
        }
        long[] total = {0};
        try {
            Files.walkFileTree(folder, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (attrs.isRegularFile()) {
                        total[0] += attrs.size();
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException e) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            // a partial total is fine for display
        }
        return total[0];
    }

    /** Deletes everything inside {@code folder} (links themselves, not their targets); returns bytes freed. */
    private static long emptyFolder(Path folder, List<Path> failed) {
        if (!Files.isDirectory(folder, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            return 0;
        }
        long[] freed = {0};
        try {
            Files.walkFileTree(folder, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    try {
                        Files.delete(file);
                        if (attrs.isRegularFile()) {
                            freed[0] += attrs.size();
                        }
                    } catch (IOException e) {
                        failed.add(file);
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException e) {
                    failed.add(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException e) {
                    if (!dir.equals(folder)) {
                        try {
                            Files.delete(dir);
                        } catch (IOException notEmpty) {
                            // a file inside could not be deleted; it is already reported
                        }
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            failed.add(folder);
        }
        return freed[0];
    }
}
