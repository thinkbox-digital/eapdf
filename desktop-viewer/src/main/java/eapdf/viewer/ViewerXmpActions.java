package eapdf.viewer;

import static eapdf.viewer.ViewerUi.button;
import static eapdf.viewer.ViewerUi.group;
import static eapdf.viewer.ViewerUi.styled;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.beans.binding.Bindings;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

final class ViewerXmpActions {
    @FunctionalInterface
    interface PreviewWindow {
        void show(String title, Node content, int width, int height);
    }

    private final Supplier<ViewerSession> currentSession;
    private final BiFunction<String, String, Path> savePath;
    private final PreviewWindow showWindow;
    private final Consumer<String> report;
    private final BiConsumer<String, Exception> error;

    ViewerXmpActions(Supplier<ViewerSession> currentSession, BiFunction<String, String, Path> savePath,
                     PreviewWindow showWindow, Consumer<String> report, BiConsumer<String, Exception> error) {
        this.currentSession = currentSession;
        this.savePath = savePath;
        this.showWindow = showWindow;
        this.report = report;
        this.error = error;
    }

    void exportOriginal() {
        if (currentSession.get() == null) return;
        Path path = savePath.apply("Export original XMP", "metadata.xmp");
        if (path == null) return;
        try {
            ViewerTools.exportXmp(currentSession.get(), path);
            report.accept("Saved " + path.getFileName());
        } catch (IOException | RuntimeException failure) {
            error.accept("Could not export XMP", failure);
        }
    }

    void showStreams(ViewerSession source, ViewerXmp.Result result) {
        if (result.packets().isEmpty()) {
            report.accept(result.issues().isEmpty() ? "No XMP streams are recorded." : result.issues().getFirst());
            return;
        }
        var list = styled(new ListView<ViewerXmp.Packet>(), "sidebar-list");
        list.getItems().setAll(result.packets());
        list.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        list.setAccessibleText("XMP streams");
        list.setMinWidth(0);
        list.setCellFactory(ignored -> new ListCell<>() {
            {
                setPrefWidth(0);
                setWrapText(true);
            }

            @Override
            protected void updateItem(ViewerXmp.Packet value, boolean empty) {
                super.updateItem(value, empty);
                setText(empty || value == null ? null : value.toString());
            }
        });
        var text = xmpPreview();
        list.getSelectionModel().selectedItemProperty().addListener((obs, previous, packet) ->
                text.setText(packet == null ? "" : ViewerXmp.preview(packet)));
        list.getSelectionModel().selectAll();
        list.getSelectionModel().select(0);
        var preview = button("Preview", "Preview the selected XMP stream", () -> {
            var packet = list.getSelectionModel().getSelectedItem();
            if (packet == null) return;
            var larger = xmpPreview();
            larger.setText(text.getText());
            showWindow.show(packet.toString(), larger, 1080, 780);
        });
        preview.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        var save = button("Save ZIP…", "Save the selected XMP streams with their manifest", () -> {
            var selected = List.copyOf(list.getSelectionModel().getSelectedItems());
            if (selected.isEmpty()) return;
            var path = savePath.apply("Export XMP streams", "metadata.zip");
            if (path == null) return;
            try {
                if (ViewerTools.isSourcePath(path, source)) {
                    report.accept("Choose a different filename to preserve the source PDF.");
                    return;
                }
                ViewerXmp.save(path, result, selected);
                report.accept("Saved " + path.getFileName());
            } catch (IOException | RuntimeException failure) {
                error.accept("Could not save XMP streams", failure);
            }
        });
        save.disableProperty().bind(Bindings.isEmpty(list.getSelectionModel().getSelectedItems()));
        String note = result.packets().size() + " XMP streams";
        if (!result.issues().isEmpty()) note += " · Some streams could not be read";
        var panes = new SplitPane(list, text);
        panes.setDividerPositions(.33);
        VBox.setVgrow(panes, Priority.ALWAYS);
        showWindow.show("Browse and select XMP streams",
                styled(new VBox(12, new Label(note), panes, group(preview, save)), "xmp-browser"), 1220, 790);
        report.accept(note);
    }

    private static TextArea xmpPreview() {
        var text = styled(new TextArea(), "xmp-preview");
        text.setEditable(false);
        text.setWrapText(true);
        text.setAccessibleText("Original XMP preview");
        return text;
    }
}
