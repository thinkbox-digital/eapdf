package eapdf.viewer;

import javafx.animation.PauseTransition;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

final class OpeningOverlay extends StackPane {
    private final PauseTransition delay = new PauseTransition(Duration.seconds(1));
    private final Label message = new Label();
    private final Button cancel = new Button("Cancel");
    private Node previousFocus;

    OpeningOverlay(Runnable cancelOpening) {
        var title = new Label("Opening EA-PDF");
        title.getStyleClass().add("opening-title");
        message.setWrapText(true);
        var progress = new ProgressBar(ProgressBar.INDETERMINATE_PROGRESS);
        progress.setMaxWidth(Double.MAX_VALUE);
        cancel.setOnAction(event -> cancelOpening.run());
        var actions = new HBox(cancel);
        actions.setAlignment(Pos.CENTER_RIGHT);
        var card = new VBox(title, message, progress, actions);
        card.getStyleClass().add("opening-card");
        card.setMaxSize(420, Region.USE_PREF_SIZE);
        getChildren().add(card);
        getStyleClass().add("opening-overlay");
        setAccessibleRoleDescription("Dialog");
        setAccessibleText(title.getText());
        setVisible(false);
        managedProperty().bind(visibleProperty());
        delay.setOnFinished(event -> {
            previousFocus = getScene().getFocusOwner();
            setVisible(true);
            cancel.requestFocus();
        });
    }

    void schedule(String phase) {
        message.setText(phase);
        cancel.setAccessibleHelp("Opening EA-PDF. " + phase);
        delay.playFromStart();
    }

    void dismiss() {
        delay.stop();
        setVisible(false);
        if (previousFocus != null && previousFocus.getScene() == getScene() && !previousFocus.isDisabled()) {
            previousFocus.requestFocus();
        }
        previousFocus = null;
    }
}
