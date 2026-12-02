package io.github.fernandoglatz.igpsmap.ui;

import io.github.fernandoglatz.igpsmap.matching.MapJob;
import io.github.fernandoglatz.igpsmap.pipeline.GenerationListener;
import io.github.fernandoglatz.igpsmap.pipeline.JobResult;
import java.util.List;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/** Generation progress: current job, time left, step, log and a final summary. */
final class RunView extends VBox implements GenerationListener {

    private static final int MAX_LOG_LINES = 5000;

    private final Label overall = new Label();
    private final Label eta = new Label();
    private final Timeline etaTicker = new Timeline(new KeyFrame(Duration.seconds(1), e -> showEta()));
    private RunEta runEta;
    private List<Long> originalSizes = List.of();
    private int finishedJobs;
    private final Label step = new Label();
    private final Label detail = new Label();
    private final DownloadMeter meter = new DownloadMeter();
    /** Latest byte counts not yet shown; only one UI update is queued at a time. */
    private final java.util.concurrent.atomic.AtomicReference<long[]> pendingBytes =
            new java.util.concurrent.atomic.AtomicReference<>();
    private final ProgressBar overallBar = new ProgressBar(0);
    private final ProgressBar stepBar = new ProgressBar(0);
    private final TextArea log = new TextArea();
    private final ListView<String> summary = new ListView<>();
    final Button cancel = new Button("Cancel");
    final Button back = new Button("Back to review");
    final Button openOutput = new Button("Open output folder");
    private int logLines;
    private int total;

    RunView() {
        setSpacing(8);
        setPadding(new Insets(12));
        log.setEditable(false);
        log.getStyleClass().add("log");
        overallBar.setMaxWidth(Double.MAX_VALUE);
        stepBar.setMaxWidth(Double.MAX_VALUE);
        summary.setPrefHeight(140);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox buttons = new HBox(8, cancel, spacer, openOutput, back);
        VBox.setVgrow(log, Priority.ALWAYS);
        detail.getStyleClass().add("hint");
        eta.getStyleClass().add("hint");
        eta.setMinWidth(Region.USE_PREF_SIZE);
        etaTicker.setCycleCount(Animation.INDEFINITE);
        Region etaSpacer = new Region();
        HBox.setHgrow(etaSpacer, Priority.ALWAYS);
        HBox overallRow = new HBox(8, overall, etaSpacer, eta);
        getChildren().addAll(overallRow, overallBar, step, stepBar, detail, log, new Label("Summary"), summary, buttons);
    }

    /** {@code sizes}: original file size of each map to generate, in run order (-1 when unknown). */
    void reset(List<Long> sizes) {
        total = sizes.size();
        originalSizes = List.copyOf(sizes);
        runEta = new RunEta(sizes, System.nanoTime());
        finishedJobs = 0;
        showEta();
        etaTicker.playFromStart();
        logLines = 0;
        log.clear();
        summary.getItems().clear();
        overall.setText("Starting…");
        step.setText("");
        detail.setText("");
        overallBar.setProgress(0);
        stepBar.setProgress(0);
        cancel.setDisable(false);
        back.setDisable(true);
    }

    void finished(List<JobResult> results) {
        long ok = results.stream().filter(r -> r.status() == JobResult.Status.SUCCESS).count();
        int warnings = JobResult.warnings(results).size();
        overall.setText("Done: " + ok + " of " + results.size() + " maps generated."
                + (warnings > 0 ? " ⚠ Memory mode failed for " + warnings + (warnings == 1 ? " map." : " maps.") : ""));
        step.setText("");
        detail.setText("");
        overallBar.setProgress(1);
        stepBar.setProgress(1);
        stopEta();
        cancel.setDisable(true);
        back.setDisable(false);
    }

    void failed(Throwable error) {
        overall.setText("Generation stopped: " + error.getMessage());
        stopEta();
        cancel.setDisable(true);
        back.setDisable(false);
    }

    @Override
    public void onJobStart(int index, int count, MapJob job) {
        long now = System.nanoTime();
        Platform.runLater(() -> {
            runEta.jobStarted(index - 1, now);
            showEta();
            overall.setText("Map " + index + " of " + count + ": " + job.map().path().getFileName());
            overallBar.setProgress((index - 1.0) / Math.max(1, total));
        });
    }

    @Override
    public void onStep(String text) {
        Platform.runLater(() -> {
            step.setText(text);
            detail.setText("");
        });
    }

    @Override
    public void onDownload(long done, long total) {
        if (pendingBytes.getAndSet(new long[] {done, total, System.nanoTime()}) == null) {
            Platform.runLater(() -> {
                long[] latest = pendingBytes.getAndSet(null);
                if (latest != null) {
                    detail.setText(meter.update(latest[0], latest[1], latest[2]));
                }
            });
        }
    }

    /** Latest progress not yet shown; only one UI update is queued at a time. */
    private final java.util.concurrent.atomic.AtomicReference<Double> pendingProgress =
            new java.util.concurrent.atomic.AtomicReference<>();

    @Override
    public void onProgress(double fraction) {
        if (pendingProgress.getAndSet(fraction) == null) {
            Platform.runLater(() -> {
                Double latest = pendingProgress.getAndSet(null);
                if (latest != null) {
                    stepBar.setProgress(latest < 0 ? ProgressBar.INDETERMINATE_PROGRESS : latest);
                }
            });
        }
    }

    @Override
    public void onLog(String line) {
        Platform.runLater(() -> appendLog(line));
    }

    @Override
    public void onJobDone(JobResult result) {
        long now = System.nanoTime();
        Platform.runLater(() -> {
            // Results arrive in run order, one per job, so the count is the job's index.
            int index = finishedJobs++;
            runEta.jobFinished(index, now, result.status() == JobResult.Status.SUCCESS);
            showEta();
            long originalSize = index < originalSizes.size() ? originalSizes.get(index) : -1;
            long outputSize = result.output() == null ? -1 : JobRow.fileSize(result.output());
            summary.getItems().add(summaryLine(result, originalSize, outputSize));
            appendLog("[" + result.status() + "] " + result.message());
        });
    }

    /** "✔ BR0100….map — Generated BR0100….map (3.7 MB → 34.0 MB)"; sizes are -1 when unknown. */
    static String summaryLine(JobResult result, long originalSize, long outputSize) {
        String icon = switch (result.status()) {
            case SUCCESS -> result.warning() != null ? "⚠" : "✔";
            case FAILED -> "✕";
            case SKIPPED -> "–";
            case CANCELLED -> "■";
        };
        String after = result.status() == JobResult.Status.SUCCESS ? ByteSize.format(outputSize) : "";
        String before = ByteSize.format(originalSize);
        String sizes = after.isEmpty() ? "" : " (" + (before.isEmpty() ? "" : before + " → ") + after + ")";
        return icon + " " + result.job().map().path().getFileName() + " — " + result.message() + sizes
                + (result.warning() != null ? " ⚠ " + result.warning() : "");
    }

    private void showEta() {
        if (runEta != null) {
            eta.setText(runEta.text(System.nanoTime()));
        }
    }

    private void stopEta() {
        etaTicker.stop();
        if (runEta != null) {
            eta.setText("Total time " + RunEta.duration(runEta.elapsedNanos(System.nanoTime())));
        }
    }

    private void appendLog(String line) {
        log.appendText(line + "\n");
        if (++logLines > MAX_LOG_LINES) {
            String text = log.getText();
            int cut = text.indexOf('\n', text.length() / 5);
            if (cut > 0) {
                log.deleteText(0, cut + 1);
                logLines = (int) log.getText().chars().filter(c -> c == '\n').count();
            }
        }
    }
}
