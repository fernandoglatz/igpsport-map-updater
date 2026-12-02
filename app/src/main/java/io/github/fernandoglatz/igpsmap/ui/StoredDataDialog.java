package io.github.fernandoglatz.igpsmap.ui;

import io.github.fernandoglatz.igpsmap.config.StoredData;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javafx.geometry.HPos;
import javafx.geometry.Insets;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.stage.Window;

/** Tools > Clear stored data: one checkbox per kind of data, with its size; returns the kinds to delete. */
final class StoredDataDialog extends Dialog<Set<StoredData.Kind>> {

    private final Map<StoredData.Kind, CheckBox> boxes = new LinkedHashMap<>();
    private final Label total = new Label();
    private final List<StoredData.Entry> entries;

    StoredDataDialog(Window owner, List<StoredData.Entry> entries) {
        this.entries = List.copyOf(entries);
        initOwner(owner);
        setTitle("Clear stored data");
        setHeaderText("Choose what to delete. Everything here can be downloaded again;\n"
                + "generated maps, maps.csv and your settings are kept.");

        GridPane grid = new GridPane();
        grid.setHgap(16);
        grid.setVgap(2);
        grid.setPadding(new Insets(8, 4, 4, 4));
        ColumnConstraints name = new ColumnConstraints();
        name.setHgrow(Priority.ALWAYS);
        ColumnConstraints size = new ColumnConstraints();
        size.setHalignment(HPos.RIGHT);
        grid.getColumnConstraints().addAll(name, size);
        int row = 0;
        for (StoredData.Entry entry : entries) {
            CheckBox box = new CheckBox(entry.kind().title());
            box.setSelected(entry.bytes() > 0 && entry.kind().clearedByDefault());
            box.setDisable(entry.bytes() == 0);
            box.selectedProperty().addListener((obs, was, now) -> refresh());
            boxes.put(entry.kind(), box);
            Label description = new Label(entry.kind().description());
            description.getStyleClass().add("hint");
            description.setWrapText(true);
            description.setMaxWidth(500);
            description.setPadding(new Insets(0, 0, 8, 26));
            grid.add(box, 0, row);
            grid.add(new Label(sizeLabel(entry.bytes())), 1, row++);
            grid.add(description, 0, row++, 2, 1);
        }
        grid.add(total, 0, row, 2, 1);
        getDialogPane().setContent(grid);
        getDialogPane().setPrefWidth(560);

        ButtonType clear = new ButtonType("Clear", ButtonBar.ButtonData.OK_DONE);
        getDialogPane().getButtonTypes().addAll(clear, ButtonType.CANCEL);
        getDialogPane().getStylesheets().add(StoredDataDialog.class.getResource("/ui/app.css").toExternalForm());
        setResultConverter(button -> button == clear ? selected() : null);
        refresh();
    }

    private Set<StoredData.Kind> selected() {
        Set<StoredData.Kind> kinds = EnumSet.noneOf(StoredData.Kind.class);
        boxes.forEach((kind, box) -> {
            if (box.isSelected()) {
                kinds.add(kind);
            }
        });
        return kinds;
    }

    private void refresh() {
        Set<StoredData.Kind> kinds = selected();
        total.setText(totalLabel(entries, kinds));
        getDialogPane().lookupButton(getDialogPane().getButtonTypes().get(0)).setDisable(kinds.isEmpty());
    }

    static String sizeLabel(long bytes) {
        return bytes > 0 ? ByteSize.format(bytes) : "empty";
    }

    /** "Frees 2.31 GB", or a hint when nothing is checked. */
    static String totalLabel(List<StoredData.Entry> entries, Set<StoredData.Kind> kinds) {
        long bytes = entries.stream().filter(e -> kinds.contains(e.kind())).mapToLong(StoredData.Entry::bytes).sum();
        return kinds.isEmpty() ? "Nothing selected." : "Frees " + (bytes > 0 ? ByteSize.format(bytes) : "nothing") + ".";
    }
}
