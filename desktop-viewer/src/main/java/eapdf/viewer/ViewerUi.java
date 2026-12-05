package eapdf.viewer;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

final class ViewerUi {
    private ViewerUi() {
    }

    static Button button(String label, String tooltip, Runnable action) {
        var button = new Button(label);
        button.setAccessibleText(tooltip);
        button.setTooltip(new Tooltip(tooltip));
        button.setOnAction(event -> action.run());
        return button;
    }

    static void iconButton(Button button, String glyph) {
        if (!button.getStyleClass().contains("icon-button")) button.getStyleClass().add("icon-button");
        button.setGraphic(ViewerGlyph.icon(glyph, 18));
        button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
    }

    static HBox group(Node... children) {
        var row = styled(new HBox(7, children), "toolbar-group");
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    static Region spacer() {
        var region = new Region();
        HBox.setHgrow(region, Priority.ALWAYS);
        return region;
    }

    static <T extends Node> T styled(T node, String... classes) {
        node.getStyleClass().addAll(classes);
        return node;
    }

    static void toggle(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    static boolean rowIsVisible(Node control, String cellSelector, int row) {
        var flow = control.lookup(".virtual-flow");
        if (flow != null) {
            var clip = flow.lookup(".clipped-container");
            var visibleArea = clip == null ? flow : clip;
            var bounds = visibleArea.localToScene(visibleArea.getBoundsInLocal());
            for (var node : flow.lookupAll(cellSelector)) {
                if (node instanceof IndexedCell<?> cell
                        && cell.isVisible() && !cell.isEmpty() && cell.getIndex() == row) {
                    var visible = cell.localToScene(cell.getBoundsInLocal());
                    if (visible.getMinY() >= bounds.getMinY() - 1 && visible.getMaxY() <= bounds.getMaxY() + 1) return true;
                }
            }
        }
        return false;
    }
}
