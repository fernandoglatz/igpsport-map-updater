package io.github.fernandoglatz.igpsmap.ui;

import io.github.fernandoglatz.igpsmap.matching.MapJob;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;

/** One tree row: either a country group (job == null) or a map job. */
final class JobRow {

    final String country;
    final ObjectProperty<MapJob> job = new SimpleObjectProperty<>();
    final BooleanProperty selected = new SimpleBooleanProperty();
    /** Size of the original map file in bytes; -1 for country rows or when it can't be read. */
    final long fileSize;

    private JobRow(String country, MapJob job, boolean selected, long fileSize) {
        this.country = country;
        this.job.set(job);
        this.selected.set(selected);
        this.fileSize = fileSize;
    }

    static JobRow group(String country) {
        return new JobRow(country, null, false, -1);
    }

    static JobRow job(MapJob job) {
        return new JobRow(job.map().name().countryCode(), job, job.confidence().preselected() && job.runnable(),
                fileSize(job.map().path()));
    }

    static long fileSize(java.nio.file.Path file) {
        try {
            return java.nio.file.Files.size(file);
        } catch (java.io.IOException | RuntimeException e) {
            return -1;
        }
    }

    /** Whether each job's original map file still exists. */
    static java.util.List<Boolean> onDisk(java.util.List<MapJob> jobs) {
        return jobs.stream().map(j -> java.nio.file.Files.exists(j.map().path())).toList();
    }

    /** Sum of the readable file sizes of {@code rows}. */
    static long totalSize(java.util.List<JobRow> rows) {
        return rows.stream().mapToLong(r -> Math.max(0, r.fileSize)).sum();
    }

    /** Country checkbox state: every runnable row is checked (unmatched rows can't be checked). */
    static boolean allSelected(java.util.List<JobRow> rows) {
        java.util.List<JobRow> runnable = rows.stream().filter(r -> r.job.get().runnable()).toList();
        return !runnable.isEmpty() && runnable.stream().allMatch(r -> r.selected.get());
    }

    /** Check all / Uncheck all: rows without a usable match are never checked. */
    static void setAll(java.util.List<JobRow> rows, boolean selected) {
        for (JobRow row : rows) {
            row.selected.set(selected && row.job.get().runnable());
        }
    }

    boolean isGroup() {
        return job.get() == null;
    }
}
