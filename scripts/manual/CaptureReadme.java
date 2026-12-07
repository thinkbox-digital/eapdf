import com.sun.javafx.application.ParametersImpl;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import javafx.animation.AnimationTimer;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.image.ImageView;
import javafx.stage.Stage;
import eapdf.viewer.ViewerApplication;

public final class CaptureReadme {
    private static Throwable failure;

    public static void main(String[] args) {
        Application.launch(Capture.class, args);
        if (failure != null) throw new IllegalStateException("Could not capture the Desktop Viewer", failure);
    }

    public static final class Capture extends Application {
        private ViewerApplication viewer;

        @Override
        public void start(Stage stage) throws ReflectiveOperationException {
            List<String> args = getParameters().getUnnamed();
            viewer = new ViewerApplication();
            ParametersImpl.registerParameters(viewer, new ParametersImpl(List.of(args.getFirst())));
            viewer.start(stage);

            var tree = (TreeView<?>) field("tree");
            var pages = (Parent) field("viewport");
            var profile = (Label) field("documentFormat");
            var container = (Label) field("containerFormat");
            var output = Path.of(args.get(1));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);

            new AnimationTimer() {
                private boolean memberSelected;

                @Override
                public void handle(long now) {
                    try {
                        if (System.nanoTime() >= deadline) {
                            throw new IllegalStateException("Timed out waiting for a message in the 1c collection to render");
                        }
                        if (!memberSelected) {
                            if (profile.getText().startsWith("EA-PDF 1c")) {
                                memberSelected = selectFirstMember(tree);
                            }
                            return;
                        }
                        if (!container.getText().startsWith("Container EA-PDF 1c") || !firstPageRendered(pages)) return;

                        var snapshot = stage.getScene().snapshot(null);
                        if (!ImageIO.write(SwingFXUtils.fromFXImage(snapshot, null), "png", output.toFile())) {
                            throw new IllegalStateException("The PNG writer is unavailable");
                        }
                    } catch (Exception error) {
                        failure = error;
                    }
                    stop();
                    Platform.exit();
                }
            }.start();
        }

        @Override
        public void stop() {
            if (viewer != null) viewer.stop();
        }

        private Object field(String name) throws ReflectiveOperationException {
            Field field = ViewerApplication.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(viewer);
        }
    }

    private static <T> boolean selectFirstMember(TreeView<T> tree) throws ReflectiveOperationException {
        var member = findMember(tree.getRoot());
        if (member == null) return false;
        for (var parent = member.getParent(); parent != null; parent = parent.getParent()) parent.setExpanded(true);
        tree.getSelectionModel().select(member);
        return true;
    }

    private static <T> TreeItem<T> findMember(TreeItem<T> item) throws ReflectiveOperationException {
        var row = item.getValue();
        if (row != null && rowValue(row, "asset") != null) return item;
        for (var child : item.getChildren()) {
            var member = findMember(child);
            if (member != null) return member;
        }
        return null;
    }

    private static Object rowValue(Object row, String name) throws ReflectiveOperationException {
        var accessor = row.getClass().getDeclaredMethod(name);
        accessor.setAccessible(true);
        return accessor.invoke(row);
    }

    private static boolean firstPageRendered(Parent viewport) {
        return viewport.lookupAll(".continuous-page").stream()
                .filter(page -> page.getAccessibleText().startsWith("Page 1 of "))
                .flatMap(page -> page.lookupAll(".image-view").stream())
                .anyMatch(node -> node instanceof ImageView image && image.getImage() != null);
    }
}
