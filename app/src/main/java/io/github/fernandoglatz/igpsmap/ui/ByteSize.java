package io.github.fernandoglatz.igpsmap.ui;

import java.util.Locale;

/** File sizes in decimal units, as file managers show them: "31 KB", "34.0 MB", "1.20 GB". */
final class ByteSize {

    private ByteSize() {
    }

    /** Empty for zero or unknown (negative) sizes. */
    static String format(long bytes) {
        if (bytes <= 0) {
            return "";
        }
        if (bytes < 1_000_000) {
            return Math.max(1, Math.round(bytes / 1000.0)) + " KB";
        }
        if (bytes < 1_000_000_000) {
            return String.format(Locale.ROOT, "%.1f MB", bytes / 1e6);
        }
        return String.format(Locale.ROOT, "%.2f GB", bytes / 1e9);
    }
}
