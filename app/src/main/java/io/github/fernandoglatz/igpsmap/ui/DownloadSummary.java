package io.github.fernandoglatz.igpsmap.ui;

import io.github.fernandoglatz.igpsmap.pipeline.DownloadEstimate;

/** Footer text for {@link DownloadEstimate}: "Download: 2.31 GB" and a tooltip with the details. */
final class DownloadSummary {

    private DownloadSummary() {
    }

    static String label(DownloadEstimate estimate) {
        if (estimate.toDownload() == 0) {
            return estimate.cached() == 0 ? "" : "Download: none";
        }
        long known = estimate.toDownload() - estimate.unknownSize();
        if (known == 0) {
            return "Download: size unknown";
        }
        return "Download: " + ByteSize.format(estimate.bytes())
                + (estimate.unknownSize() > 0 ? " + " + extracts(estimate.unknownSize()) + " of unknown size" : "");
    }

    static String tooltip(DownloadEstimate estimate) {
        StringBuilder text = new StringBuilder();
        if (estimate.toDownload() > 0) {
            text.append(extracts(estimate.toDownload())).append(" to download");
        }
        if (estimate.cached() > 0) {
            text.append(text.isEmpty() ? "" : ", ").append(extracts(estimate.cached())).append(" already downloaded");
        }
        return text.append(". Maps that share an extract download it once.").toString();
    }

    private static String extracts(int n) {
        return n + (n == 1 ? " extract" : " extracts");
    }
}
