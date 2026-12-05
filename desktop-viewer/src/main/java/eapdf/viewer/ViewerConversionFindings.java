package eapdf.viewer;

import static eapdf.viewer.ViewerUi.button;
import static eapdf.viewer.ViewerUi.spacer;
import static eapdf.viewer.ViewerUi.styled;

import eapdf.findings.FindingsReport;
import eapdf.findings.FindingsReport.Location;
import eapdf.findings.FindingsReport.Message;
import eapdf.findings.FindingsReport.Row;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import javafx.beans.binding.Bindings;
import javafx.scene.Node;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

final class ViewerConversionFindings {
    private ViewerConversionFindings() {}

    record Destination(String label, BooleanSupplier open) {}

    static Region content(String filename, String status, List<Row> rows, Function<Location, Destination> destination,
                          Runnable downloadReport) {
        var root = styled(new BorderPane(), "conversion-findings-window");
        var header = styled(new VBox(4, label(filename, "findings-context"),
                label("Conversion findings", "findings-title")), "findings-header");
        String description = rows.isEmpty() ? status : FindingsReport.countLabel(rows.size())
                + (status.isBlank() ? "" : " · " + status);
        header.getChildren().add(label(description, "findings-context"));
        root.setTop(header);

        Runnable close = () -> root.getScene().getWindow().hide();
        var download = button("Download report…", "Download the complete conversion findings report", downloadReport);
        root.setBottom(styled(new HBox(10, download, spacer(),
                button("Close", "Close Conversion Findings", close)), "findings-footer"));
        if (rows.isEmpty()) return root;

        var report = styled(new ListView<Message>(), "findings-report");
        report.setAccessibleText("Conversion findings report");
        report.getItems().setAll(FindingsReport.messages(rows));
        report.setCellFactory(view -> new ListCell<>() {
            @Override
            protected void updateItem(Message message, boolean empty) {
                super.updateItem(message, empty);
                setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
                if (empty || message == null) {
                    setGraphic(null);
                    setAccessibleText(null);
                    return;
                }
                Region graphic = messageRow(message, destination.apply(message.location()), close);
                graphic.prefWidthProperty().bind(Bindings.createDoubleBinding(
                        () -> Math.max(0, getWidth() - snappedLeftInset() - snappedRightInset()),
                        widthProperty(), insetsProperty()));
                setGraphic(graphic);
                setAccessibleText(graphic.getAccessibleText());
            }
        });
        report.setOnKeyPressed(event -> {
            var selected = report.getSelectionModel().getSelectedItem();
            if (event.getCode() == KeyCode.ENTER && selected != null) {
                Destination target = destination.apply(selected.location());
                if (target != null && target.open().getAsBoolean()) {
                    event.consume();
                    close.run();
                }
            }
        });
        root.setCenter(report);
        return root;
    }

    private static Region messageRow(Message message, Destination target, Runnable close) {
        Location location = message.location();
        var name = new TextFlow();
        name.setMinWidth(0);
        if (!location.filename().isBlank()) {
            name.getChildren().add(styled(new Text(location.filename()), "findings-filename"));
            if (!location.subjectLabel().isBlank()) name.getChildren().add(styled(new Text(" · "), "findings-subject"));
        }
        if (!location.subjectLabel().isBlank()) {
            name.getChildren().add(styled(new Text(location.subjectLabel()), "findings-subject"));
        }
        var heading = styled(new HBox(14, name), "findings-message-heading");
        HBox.setHgrow(name, Priority.ALWAYS);
        if (target != null) {
            var link = styled(new Hyperlink(target.label()), "findings-destination");
            link.setOnAction(event -> {
                if (target.open().getAsBoolean()) close.run();
            });
            heading.getChildren().add(link);
        } else if (!location.pageLabel().isBlank()) {
            heading.getChildren().add(label(location.pageLabel(), "findings-location"));
        }

        var row = styled(new VBox(6), "findings-message");
        if (!name.getChildren().isEmpty() || heading.getChildren().size() > 1) row.getChildren().add(heading);
        var accessible = new StringBuilder();
        if (!location.filename().isBlank()) accessible.append(location.filename()).append(". ");
        if (!location.subjectLabel().isBlank()) accessible.append(location.subjectLabel()).append(". ");
        if (!location.pageLabel().isBlank()) accessible.append(location.pageLabel()).append(". ");
        for (Row finding : message.findings()) {
            Node technical = styled(new VBox(2, label(finding.code(), "findings-code"),
                    label(finding.details(), "findings-details")), "findings-diagnostic");
            row.getChildren().addAll(label(finding.summary(), "findings-summary"), technical);
            accessible.append(finding.summary()).append(' ').append(finding.technicalDescription()).append(' ');
        }
        row.setAccessibleText(accessible.toString().strip());
        return row;
    }

    private static Label label(String text, String style) {
        var label = styled(new Label(text), style);
        label.setMinWidth(0);
        label.setWrapText(true);
        return label;
    }
}
