package io.github.fernandoglatz.igpsmap.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.fernandoglatz.igpsmap.pipeline.DownloadEstimate;
import org.junit.jupiter.api.Test;

class DownloadSummaryTest {

    @Test
    void showsTheTotalSize() {
        DownloadEstimate estimate = new DownloadEstimate(2_310_000_000L, 3, 1, 0);
        assertEquals("Download: 2.31 GB", DownloadSummary.label(estimate));
        assertEquals("3 extracts to download, 1 extract already downloaded. Maps that share an extract download it once.",
                DownloadSummary.tooltip(estimate));
    }

    @Test
    void mentionsExtractsOfUnknownSize() {
        assertEquals("Download: 34.0 MB + 1 extract of unknown size",
                DownloadSummary.label(new DownloadEstimate(34_000_000, 2, 0, 1)));
        assertEquals("Download: size unknown", DownloadSummary.label(new DownloadEstimate(0, 2, 0, 2)));
    }

    @Test
    void everythingDownloadedNeedsNothing() {
        DownloadEstimate estimate = new DownloadEstimate(0, 0, 2, 0);
        assertEquals("Download: none", DownloadSummary.label(estimate));
        assertEquals("2 extracts already downloaded. Maps that share an extract download it once.",
                DownloadSummary.tooltip(estimate));
    }

    @Test
    void nothingSelectedShowsNothing() {
        assertEquals("", DownloadSummary.label(DownloadEstimate.NONE));
    }
}
