package io.github.fernandoglatz.igpsmap.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.fernandoglatz.igpsmap.device.DetectedMap;
import io.github.fernandoglatz.igpsmap.domain.MapFileName;
import io.github.fernandoglatz.igpsmap.matching.Confidence;
import io.github.fernandoglatz.igpsmap.matching.MapJob;
import io.github.fernandoglatz.igpsmap.pipeline.JobResult;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class RunViewTest {

    private static final String FILE = "BR01002303102B83FO00N00E.map";

    private static MapJob job() {
        return new MapJob(new DetectedMap(Path.of(FILE), MapFileName.parse(FILE).orElseThrow()), null, null, null,
                Confidence.UNMATCHED, 0, List.of(), List.of(), null);
    }

    @Test
    void successShowsTheSizeBeforeAndAfter() {
        JobResult result = new JobResult(job(), JobResult.Status.SUCCESS, Path.of("BR01002601122B83FO00N00E.map"),
                "Generated BR01002601122B83FO00N00E.map");
        assertEquals("✔ " + FILE + " — Generated BR01002601122B83FO00N00E.map (3.7 MB → 34.0 MB)",
                RunView.summaryLine(result, 3_700_000, 34_000_000));
    }

    @Test
    void unknownOriginalSizeShowsOnlyTheNewSize() {
        JobResult result = new JobResult(job(), JobResult.Status.SUCCESS, Path.of("x.map"), "Generated x.map");
        assertEquals("✔ " + FILE + " — Generated x.map (34.0 MB)", RunView.summaryLine(result, -1, 34_000_000));
    }

    @Test
    void unknownOutputSizeIsLeftOut() {
        JobResult result = new JobResult(job(), JobResult.Status.SUCCESS, Path.of("x.map"), "Generated x.map",
                "Memory mode failed");
        assertEquals("⚠ " + FILE + " — Generated x.map ⚠ Memory mode failed", RunView.summaryLine(result, 2_000_000, -1));
    }

    @Test
    void failuresCarryNoSize() {
        JobResult result = new JobResult(job(), JobResult.Status.FAILED, null, "osmosis failed with exit code 1");
        assertEquals("✕ " + FILE + " — osmosis failed with exit code 1", RunView.summaryLine(result, 2_000_000, 1234));
    }
}
