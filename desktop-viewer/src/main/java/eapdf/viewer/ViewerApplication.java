package eapdf.viewer;

import static eapdf.viewer.ViewerSession.rootOf;
import static eapdf.viewer.ViewerUi.button;
import static eapdf.viewer.ViewerUi.group;
import static eapdf.viewer.ViewerUi.iconButton;
import static eapdf.viewer.ViewerUi.rowIsVisible;
import static eapdf.viewer.ViewerUi.spacer;
import static eapdf.viewer.ViewerUi.styled;
import static eapdf.viewer.ViewerUi.toggle;

import com.dlsc.pdfviewfx.PDFBoxDocument;
import com.dlsc.pdfviewfx.PDFView;
import com.sun.javafx.stage.WindowHelper;
import eapdf.dialog.KdeFileDialog;
import eapdf.findings.FindingSource;
import eapdf.findings.FindingsReport.Location;
import eapdf.findings.FindingsReport.Row;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.StringJoiner;
import java.util.function.LongConsumer;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.concurrent.Task;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.geometry.Point2D;
import javafx.print.Printer;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.control.skin.SplitPaneSkin;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.image.ImageView;
import javafx.scene.input.InputEvent;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionGoTo;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDNamedDestination;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination;

public final class ViewerApplication extends Application {
    private static final String APP_NAME = "EA-PDF Desktop Viewer";
    private static final String VERSION = viewerVersion();
    private static final boolean LINUX = "Linux".equals(System.getProperty("os.name"));
    private static final double DEFAULT_SIDEBAR_FRACTION = .27;
    static final int MAX_CHILD_DEPTH = 8;
    private static final String STYLE = ViewerApplication.class.getResource("viewer.css").toExternalForm();
    private static final Pattern ISO_DATE_PREFIX = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

    private Stage stage;
    private ViewerSession current;
    private ViewerSession startingPortfolio;
    private boolean loadingAttachmentPreview;
    private AttachmentPreviewRequest pendingAttachmentPreview;
    private long attachmentPreviewGeneration;
    private Stage imagePreviewWindow;
    private ViewerSession navigationDocument;
    private final Map<ViewerSession, Node> portfolioBrowsers = new HashMap<>();
    private MailNavigation.Message message;
    private Integer selectedFolder;
    private boolean archiveOverview;
    private boolean busy;
    private boolean viewerInputBlocked;
    private Task<Path> linuxPicker;
    private boolean syncing;
    private boolean showMessages = true;
    private boolean showFiles = true;
    private boolean filesVisibilityChosen;
    private long request;
    private Thread opening;
    private final OpeningOverlay openingOverlay = new OpeningOverlay(this::closeOrCancel);
    private boolean cancellingOpen;
    private final Object openingCompletionLock = new Object();
    private Runnable pendingOpeningCleanup;
    private boolean stopping;
    private volatile long mailRequest;
    private boolean scanningMail;
    private ViewerSession scannedSession;
    private List<ViewerMailScan.Located> scannedMessages = List.of();
    private long lastFolderScroll;
    private boolean wheelConsumed;
    private boolean restoreTreeFocus;
    private double leftDivider;
    private double rightDivider;
    private double[] pendingSidebarPositions;
    private ViewerWindowState windowState;
    private final BorderPane shell = styled(new BorderPane(), "viewer-shell");
    private final BorderPane reader = styled(new BorderPane(), "reader-pane");
    private final SplitPane workspace = styled(new SplitPane(), "viewer-workspace");
    private final PDFView view = new PDFView();
    private final ContinuousReader viewport = new ContinuousReader(this::onScrolledPage, this::followPageLink, this::report);
    private final ViewerSearchPane searchPane = new ViewerSearchPane(
            view, viewport, () -> current, () -> busy, this::openArchiveHit, this::error);
    private final ViewerXmpActions xmpActions = new ViewerXmpActions(
            () -> current, this::savePath, this::showWindow, this::report, this::error);
    private final Label fileName = styled(new Label(), "document-title");
    private final HBox documentLocation = styled(new HBox(), "document-location");
    private final Label status = styled(new Label(), "status-message");
    private final Label containerFormat = styled(new Label(), "document-format", "container-format");
    private final Label documentFormat = styled(new Label(), "document-format");
    private final Label archiveStats = styled(new Label(), "archive-stats");
    private final Label totalPages = styled(new Label(), "page-count");
    private final Label fileCount = styled(new Label(), "sidebar-subtitle");
    private final Label messageCount = styled(new Label(), "sidebar-subtitle");
    private final Label filesTitle = styled(new Label("Files in this PDF"), "sidebar-title");
    private final TreeView<NavigationRow> tree = styled(new TreeView<>(), "sidebar-list", "message-tree");
    private final TreeView<NavigationRow> outlineTree = styled(new TreeView<>(), "sidebar-list", "message-tree");
    private final TitledPane outlines = styled(new TitledPane("PDF bookmarks", outlineTree), "pdf-bookmarks");
    private final ListView<FileRow> files = styled(new ListView<>(), "sidebar-list", "asset-list");
    private final TextField pageNumber = styled(new TextField(), "page-field");
    private final TextField filter = styled(new TextField(), "filter-field");
    private final Button parentButton = button("↑", "Return to parent PDF", this::returnToParent);
    private final Button previous = button("‹", "Previous page", () -> goPage(viewport.getPage() - 1));
    private final Button next = button("›", "Next page", () -> goPage(viewport.getPage() + 1));
    private final Button close = styled(button("×", "Close viewer", this::closeOrCancel), "quiet", "icon-button");
    private final Button fileScope = button("All files", "Show all files in this PDF", this::clearMessage);
    private final Button messagesToggle = button("Show messages", "Show messages pane", this::toggleMessages);
    private final Button filesToggle = button("Show files", "Show files pane", this::toggleFiles);
    private final Button downloadMessage = button("Download this message", "Download this message as a PDF", this::saveMessage);
    private final Button portfolioToggle = button("Portfolio view", "Show Portfolio view", this::togglePortfolio);
    private final CheckBox inferThreads = new CheckBox("Group similar subjects");
    private final ComboBox<String> zoom = styled(new ComboBox<>(), "zoom-select");
    private final javafx.beans.property.StringProperty navigationMode = new javafx.beans.property.SimpleStringProperty("Messages");
    private final Button conversationsToggle = styled(button("Conversations", "Show conversations",
            () -> navigationMode.set("Conversations".equals(navigationMode.get()) ? "Messages" : "Conversations")),
            "quiet");
    private final Map<MailNavigation.Message, TreeItem<NavigationRow>> messageRows = new HashMap<>();
    private final java.util.Set<Integer> expandedCollectionFolders = new java.util.HashSet<>();
    private VBox leftPanel;
    private final Button conversionButton = button("Conversion Findings", "Show conversion findings", this::showConversionFindings);
    private Stage conversionWindow;
    private ViewerSession conversionWindowSession;
    private VBox rightPanel;
    private VBox welcome;
    private HBox paneRestorers;
    private final HBox breadcrumbs = styled(new HBox(5), "viewer-breadcrumbs");
    private FlowPane controls;
    private MenuButton tools;

    @Override
    public void start(Stage window) {
        stage = window;
        windowState = new ViewerWindowState();
        leftDivider = windowState.divider("messagesDivider", DEFAULT_SIDEBAR_FRACTION);
        rightDivider = windowState.divider("filesDivider", 1 - DEFAULT_SIDEBAR_FRACTION);
        showMessages = windowState.flag("showMessages", true);
        showFiles = windowState.flag("showFiles", true);
        filesVisibilityChosen = windowState.flag("filesVisibilityChosen", false);
        workspace.getItems().add(reader);
        workspace.getStyleClass().add("reading-surface");
        view.setShowToolBar(false);
        view.setShowThumbnails(false);
        view.setShowSearchResults(false);
        view.setShowAll(true);
        view.setOnPrintError(failure -> showError("Could not print PDF", messageOf(failure)));
        viewport.addEventFilter(ScrollEvent.SCROLL, this::continueFolder);

        buildSidebars();
        buildControls();
        buildWelcome();
        var viewerVersion = styled(new Label("viewer " + VERSION), "status-message");
        viewerVersion.setMinWidth(Region.USE_PREF_SIZE);
        var statusBar = styled(new HBox(12, status, containerFormat, documentFormat, archiveStats, spacer(), viewerVersion),
                "viewer-status");
        statusBar.setAlignment(Pos.CENTER_LEFT);
        paneRestorers = styled(new HBox(8, messagesToggle, filesToggle), "reader-heading");
        reader.setTop(new VBox(paneRestorers, controls));
        shell.setTop(new VBox(buildHeader()));
        shell.setCenter(workspace);
        shell.setBottom(statusBar);
        shell.widthProperty().addListener((obs, before, after) -> {
            if (!filesVisibilityChosen && (before.doubleValue() < 1200) != (after.doubleValue() < 1200)) {
                Platform.runLater(this::updatePanels);
            }
        });
        shell.setOnDragOver(event -> {
            if (!busy && event.getDragboard().hasFiles()) event.acceptTransferModes(TransferMode.COPY);
            event.consume();
        });
        shell.setOnDragDropped(event -> {
            var paths = event.getDragboard().getFiles();
            boolean accepted = !busy && paths.size() == 1;
            if (accepted) openLocal(paths.getFirst().toPath());
            event.setDropCompleted(accepted);
            event.consume();
        });

        var layers = new StackPane(shell, searchPane);
        StackPane.setAlignment(searchPane, Pos.TOP_RIGHT);
        StackPane.setMargin(searchPane, new javafx.geometry.Insets(68, 16, 16, 16));
        shell.getTop().layoutBoundsProperty().addListener((obs, old, bounds) ->
                StackPane.setMargin(searchPane, new javafx.geometry.Insets(bounds.getHeight() + 8, 16, 16, 16)));
        layers.disableProperty().bind(openingOverlay.visibleProperty());
        var scene = new Scene(new StackPane(layers, openingOverlay), 1440, 920);
        scene.getStylesheets().add(STYLE);
        scene.getAccelerators().put(KeyCombination.keyCombination("Shortcut+O"), this::choosePdf);
        scene.getAccelerators().put(KeyCombination.keyCombination("Shortcut+W"), this::closeOrCancel);
        scene.getAccelerators().put(KeyCombination.keyCombination("Shortcut+F"), searchPane::open);
        filterViewerInput(stage, scene);
        scene.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (openingOverlay.isVisible()) {
                if (event.getCode() == KeyCode.ESCAPE || (event.isShortcutDown() && event.getCode() == KeyCode.W)) {
                    event.consume();
                    closeOrCancel();
                } else if (event.isShortcutDown()) {
                    event.consume();
                }
            } else if (event.getCode() == KeyCode.ESCAPE && searchPane.isVisible()) {
                searchPane.dismiss();
                event.consume();
            }
        });
        stage.setScene(scene);
        stage.setTitle(APP_NAME);
        stage.setMinWidth(850);
        stage.setMinHeight(600);
        windowState.restore(stage);
        windowState.track(stage);
        showDocument(null, null);
        stage.show();
        var arguments = getParameters().getUnnamed();
        if (arguments.size() == 1) {
            try {
                openLocal(Path.of(arguments.getFirst()));
            } catch (IllegalArgumentException error) {
                error("Could not open PDF", error);
            }
        } else if (!arguments.isEmpty()) {
            report("Pass one local PDF path when launching the viewer.");
        }
    }

    @Override
    public void stop() {
        openingOverlay.dismiss();
        if (linuxPicker != null) linuxPicker.cancel(true);
        Runnable cleanup;
        synchronized (openingCompletionLock) {
            stopping = true;
            cleanup = pendingOpeningCleanup;
            pendingOpeningCleanup = null;
        }
        if (cleanup != null) cleanup.run();
        saveDividers();
        if (windowState != null) {
            windowState.save(stage, leftDivider, rightDivider, showMessages, showFiles, filesVisibilityChosen, zoom.getValue());
        }
        shutdown();
        viewport.close();
    }

    private VBox buildHeader() {
        var mark = styled(new Region(), "brand-square");
        var brand = styled(group(mark, new Label("EA-PDF viewer")), "viewer-brand");
        var open = button("Open PDF…", "Open a local PDF (Ctrl+O)", this::choosePdf);
        open.getStyleClass().add("primary-button");
        open.setGraphic(ViewerGlyph.icon("folder", 17));
        tools.setGraphic(ViewerGlyph.icon("download", 17));
        close.setGraphic(ViewerGlyph.icon("close", 19));
        fileName.setMinWidth(0);
        fileName.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(fileName, Priority.ALWAYS);
        breadcrumbs.setMinWidth(0);
        HBox.setHgrow(breadcrumbs, Priority.ALWAYS);
        documentLocation.setMinWidth(0);
        documentLocation.getChildren().setAll(fileName, breadcrumbs);
        HBox.setHgrow(documentLocation, Priority.ALWAYS);
        var global = styled(group(portfolioToggle, conversionButton, searchPane.openButton(), tools, close), "global-actions");
        var gap = spacer();
        var header = styled(new HBox(12, brand, open, gap, documentLocation, global), "viewer-toolbar");
        header.setAlignment(Pos.CENTER_LEFT);
        var filenameRow = styled(new HBox(), "viewer-filename-row");
        Runnable arrange = () -> {
            boolean narrow = shell.getWidth() > 0 && shell.getWidth() < 1200;
            if (narrow && documentLocation.getParent() == header) {
                header.getChildren().remove(documentLocation);
                filenameRow.getChildren().add(documentLocation);
            } else if (!narrow && documentLocation.getParent() == filenameRow) {
                filenameRow.getChildren().remove(documentLocation);
                header.getChildren().add(header.getChildren().indexOf(global), documentLocation);
            }
            toggle(gap, narrow);
            toggle(filenameRow, narrow && !fileName.getText().isBlank());
        };
        shell.widthProperty().addListener((obs, old, width) -> arrange.run());
        fileName.textProperty().addListener((obs, old, filename) -> arrange.run());
        arrange.run();
        return new VBox(header, filenameRow);
    }

    private void buildControls() {
        pageNumber.setAccessibleText("Page number");
        pageNumber.setPrefColumnCount(4);
        totalPages.setMinWidth(72);
        totalPages.setPrefWidth(72);
        totalPages.setMaxWidth(72);
        pageNumber.setOnAction(event -> {
            try {
                goPage(Integer.parseInt(pageNumber.getText().strip()) - 1);
            } catch (NumberFormatException error) {
                updatePage();
            }
        });
        pageNumber.focusedProperty().addListener((obs, before, focused) -> {
            if (!focused) updatePage();
        });
        zoom.getItems().addAll("Fit width", "Fit page");
        for (int percent = 50; percent <= 200; percent += 10) zoom.getItems().add(percent + "%");
        zoom.setAccessibleText("Zoom");
        zoom.getSelectionModel().select(zoom.getItems().contains(windowState.zoom()) ? windowState.zoom() : "Fit page");
        zoom.valueProperty().addListener((obs, before, value) -> setZoom(value));
        setZoom(zoom.getValue());
        var scaleDown = button("−", "Zoom out", () -> adjustZoom(-1));
        var scaleUp = button("+", "Zoom in", () -> adjustZoom(1));
        iconButton(previous, "left");
        iconButton(next, "right");
        iconButton(scaleDown, "minus");
        iconButton(scaleUp, "plus");
        iconButton(parentButton, "arrowUp");
        downloadMessage.setGraphic(ViewerGlyph.icon("download", 17));
        tools = new MenuButton("Export metadata…");
        tools.getItems().addAll(menu("Export message CSV…", this::exportCsv),
                menu("Export original XMP…", xmpActions::exportOriginal),
                menu("Browse and export XMP streams…", this::browseXmp),
                menu("Print…", this::printPdf));
        var paging = styled(group(previous, new Label("Page"), pageNumber, totalPages, next), "page-position-controls");
        var magnification = styled(group(scaleDown, zoom, scaleUp), "page-zoom-controls");
        controls = styled(new FlowPane(8, 6, parentButton, paging, magnification, downloadMessage), "viewer-controls");
        controls.setAlignment(Pos.CENTER);
    }

    private void buildWelcome() {
        var title = styled(new Label("Your email—complete, authentic, accessible, structured."), "welcome-title");
        var copy = styled(new Label("Open or drop a PDF to browse its messages and embedded files."), "welcome-copy");
        title.setWrapText(true);
        copy.setWrapText(true);
        var open = button("Choose PDF…", "Choose a local PDF", this::choosePdf);
        open.getStyleClass().add("primary-button");
        var card = styled(new VBox(14, title, copy, open), "welcome-card");
        card.setAlignment(Pos.CENTER);
        welcome = styled(new VBox(card), "welcome-pane");
        welcome.setAlignment(Pos.CENTER);
    }

    private void buildSidebars() {
        outlineTree.setShowRoot(false);
        outlineTree.setPrefHeight(200);
        outlineTree.setAccessibleText("PDF bookmarks");
        outlineTree.setCellFactory(ignored -> new TreeCell<>() {
            @Override
            protected void updateItem(NavigationRow row, boolean empty) {
                super.updateItem(row, empty);
                setText(empty ? null : row.title());
            }
        });
        outlineTree.getSelectionModel().selectedItemProperty().addListener((obs, before, item) -> {
            if (!syncing && item != null && item.getValue() != null) goPage(item.getValue().page());
        });
        outlines.setExpanded(false);
        outlines.setAnimated(false);
        toggle(outlines, false);
        tree.setShowRoot(false);
        tree.setAccessibleText("Messages and collections");
        // JavaFX measures virtual rows before assigning their own width.
        // Reserve room for cell padding, disclosure, the icon and the scrollbar.
        var messageContentWidth = Bindings.max(0, tree.widthProperty().subtract(74));
        tree.setCellFactory(ignored -> new TreeCell<>() {
            {
                setPrefWidth(0);
            }

            @Override
            protected void updateItem(NavigationRow row, boolean empty) {
                super.updateItem(row, empty);
                setText(null);
                var label = empty ? null : styled(new Label(row.title()), "message-title");
                if (label != null) {
                    label.setWrapText(true);
                    label.maxWidthProperty().bind(messageContentWidth);
                }
                Node content = label;
                if (!empty && (!row.sender().isBlank() || !row.sent().isBlank())) {
                    var from = styled(new Label(row.sender()), "message-detail");
                    from.setMinWidth(0);
                    from.setMaxWidth(Double.MAX_VALUE);
                    HBox.setHgrow(from, Priority.ALWAYS);
                    var date = styled(new Label(displaySentDate(row.sent())), "message-detail");
                    date.setMinWidth(Region.USE_PREF_SIZE);
                    var detail = new HBox(6, from, date);
                    detail.maxWidthProperty().bind(messageContentWidth);
                    content = new VBox(3, label, detail);
                }
                if (content != null) {
                    var glyph = row.overview() ? "archive" : row.folder() != null ? "folder"
                            : row.message() != null ? "mail" : row.asset() != null ? "file" : null;
                    if (glyph != null) {
                        var item = styled(new HBox(6, ViewerGlyph.icon(glyph, 16), content), "navigation-row");
                        item.setAlignment(Pos.TOP_LEFT);
                        HBox.setHgrow(content, Priority.ALWAYS);
                        content = item;
                    }
                }
                setGraphic(content);
                setTooltip(empty || row.detail().isBlank() ? null : new Tooltip(row.detail()));
            }
        });
        tree.getSelectionModel().selectedItemProperty().addListener((obs, before, item) -> {
            if (!syncing && item != null && item.getValue() != null) selectRow(item.getValue());
        });
        tree.addEventFilter(KeyEvent.KEY_PRESSED, this::handleTreeKeys);
        tree.setOnMouseClicked(event -> {
            var selected = tree.getSelectionModel().getSelectedItem();
            if (selected != null && selected.getValue() != null && message == null
                    && selected.getValue().message() != null && selected.getValue().route().isEmpty()) {
                selectRow(selected.getValue());
            }
            if (event.getClickCount() == 2 && selected != null && selected.getValue() != null) {
                var row = selected.getValue();
                if (row.asset() != null && !row.asset().isCollectionPdf()) openNavigationAsset(row.asset());
            }
        });
        filter.setPromptText("Filter subject, sender or date");
        filter.setAccessibleText("Filter messages");
        filter.textProperty().addListener((obs, before, value) -> populateTree());
        var clearFilter = styled(button("", "Clear message filter", () -> {
            filter.clear();
            filter.requestFocus();
        }), "quiet", "filter-clear");
        iconButton(clearFilter, "close");
        clearFilter.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        clearFilter.visibleProperty().bind(filter.textProperty().isNotEmpty());
        clearFilter.managedProperty().bind(clearFilter.visibleProperty());
        var filterInput = new StackPane(filter, clearFilter);
        StackPane.setAlignment(clearFilter, Pos.CENTER_RIGHT);
        StackPane.setMargin(clearFilter, new javafx.geometry.Insets(0, 6, 0, 0));
        navigationMode.addListener((obs, before, value) -> {
            if (!syncing && value != null) {
                updateReader();
                populateTree();
            }
        });
        inferThreads.selectedProperty().addListener((obs, before, value) -> populateTree());
        inferThreads.setVisible(false);
        inferThreads.setManaged(false);
        VBox.setVgrow(tree, Priority.ALWAYS);
        messageCount.getStyleClass().add("badge");
        fileCount.getStyleClass().add("badge");
        leftPanel = styled(new VBox(10, sidebarHeader(styled(new Label("Messages"), "sidebar-title"),
                messageCount, "‹", "Hide messages pane", this::toggleMessages),
                filterInput, conversationsToggle, inferThreads, outlines, tree), "viewer-sidebar", "viewer-left");

        files.setCellFactory(ignored -> new ListCell<>() {
            {
                setPrefWidth(0);
            }

            @Override
            protected void updateItem(FileRow row, boolean empty) {
                super.updateItem(row, empty);
                setText(null);
                var graphic = empty ? null : fileRow(row);
                if (graphic instanceof Region region) {
                    region.maxWidthProperty().bind(widthProperty().subtract(14));
                    region.prefWidthProperty().bind(widthProperty().subtract(14));
                }
                setGraphic(graphic);
            }
        });
        VBox.setVgrow(files, Priority.ALWAYS);
        rightPanel = styled(new VBox(10, sidebarHeader(filesTitle, fileCount, "›", "Hide files pane", this::toggleFiles),
                fileScope, files), "viewer-sidebar", "viewer-right");
        workspace.setSkin(new SplitPaneSkin(workspace) {
            private double previousWidth;

            @Override
            protected void layoutChildren(double x, double y, double width, double height) {
                boolean sidebarResize = previousWidth > 0 && previousWidth != width
                        && (workspace.getItems().contains(leftPanel) || workspace.getItems().contains(rightPanel));
                var positions = pendingSidebarPositions;
                pendingSidebarPositions = null;
                if (positions == null && sidebarResize) positions = workspace.getDividerPositions();
                super.layoutChildren(x, y, width, height);
                previousWidth = width;
                if (positions != null) {
                    // The first pass distributes added pixels. Restore the sidebars' proportions at the new width.
                    workspace.setDividerPositions(positions);
                    super.layoutChildren(x, y, width, height);
                }
            }
        });
    }

    private HBox sidebarHeader(Label label, Label count, String glyph, String action, Runnable toggle) {
        label.setMinWidth(0);
        label.setWrapText(true);
        return styled(group(label, count, spacer(), styled(button(glyph, action, toggle), "quiet", "icon-button")),
                "sidebar-header");
    }

    private void handleTreeKeys(KeyEvent event) {
        if (event.isAltDown() || event.isControlDown() || event.isMetaDown() || tree.getRoot() == null) return;
        var code = event.getCode();
        int row = tree.getFocusModel().getFocusedIndex();
        if (row < 0) row = tree.getSelectionModel().getSelectedIndex();
        var item = row < 0 ? null : tree.getTreeItem(row);
        switch (code) {
            case UP, DOWN -> {
                if (!busy) {
                    int direction = code == KeyCode.DOWN ? 1 : -1;
                    int count = tree.getExpandedItemCount();
                    int start = row < 0 ? direction > 0 ? -1 : count : row;
                    for (int index = start + direction; index >= 0 && index < count; index += direction) {
                        var nextItem = tree.getTreeItem(index);
                        var value = nextItem == null ? null : nextItem.getValue();
                        if (value == null || (value.message() == null && value.asset() == null && value.page() < 0)) continue;
                        tree.getFocusModel().focus(index);
                        tree.getSelectionModel().select(index);
                        revealTreeRow(index);
                        break;
                    }
                }
                event.consume();
            }
            case HOME, END -> {
                int endpoint = code == KeyCode.HOME ? 0 : tree.getExpandedItemCount() - 1;
                if (endpoint >= 0) {
                    tree.getFocusModel().focus(endpoint);
                    revealTreeRow(endpoint);
                }
                event.consume();
            }
            case RIGHT, LEFT -> {
                if (item != null) {
                    var folder = !item.isLeaf() ? item : item.getParent();
                    if (folder != null && folder != tree.getRoot()
                            && (code == KeyCode.LEFT || folder == item)) {
                        folder.setExpanded(code == KeyCode.RIGHT);
                        int index = tree.getRow(folder);
                        tree.getFocusModel().focus(index);
                        revealTreeRow(index);
                    }
                }
                event.consume();
            }
            default -> { }
        }
    }

    private void revealTreeRow(int row) {
        if (row >= 0 && tree.getScene() != null && !rowIsVisible(tree, ".tree-cell", row)) tree.scrollTo(row);
    }

    private Node fileRow(FileRow row) {
        if (row.asset() == null) return styled(new Label(row.heading()), "asset-heading");
        return FileCards.build(row.asset(), this::titleFor, this::openVariant, this::saveVariant, this::goPage);
    }

    private String titleFor(String guid) {
        if (current == null) return "";
        return current.mail.messages().stream().filter(item -> item.guid().equals(guid))
                .map(MailNavigation.Message::title).findFirst().orElse("");
    }

    private void choosePdf() {
        if (busy) return;
        var path = choosePath("Open PDF", null);
        if (path != null) openLocal(path);
    }

    private Path choosePath(String title, String suggestedName) {
        if (viewerInputBlocked) return null;
        if (LINUX) return chooseLinuxPath(title, suggestedName);
        return chooseNativePath(stage, title, suggestedName);
    }

    private Path chooseNativePath(Window owner, String title, String suggestedName) {
        var chooser = new FileChooser();
        chooser.setTitle(title);
        File choice;
        if (suggestedName == null) {
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PDF files", "*.pdf", "*.PDF"));
            choice = chooser.showOpenDialog(owner);
        } else {
            chooser.setInitialFileName(suggestedName);
            choice = chooser.showSaveDialog(owner);
        }
        return choice == null ? null : choice.toPath();
    }

    private Path chooseLinuxPath(String title, String suggestedName) {
        var owner = Window.getWindows().stream().filter(Window::isFocused).findFirst().orElse(stage);
        boolean kde = KdeFileDialog.isKdeSession();
        // The Linux JavaFX backend creates X11 windows, including under XWayland.
        var peer = kde ? null : WindowHelper.getPeer(owner);
        long xid = peer == null ? 0 : peer.getRawHandle();
        String parentWindow = xid == 0 ? "" : "x11:" + Long.toHexString(xid);
        var picker = new Task<Path>() {
            @Override
            protected Path call() throws IOException, InterruptedException {
                if (kde) {
                    return suggestedName == null
                            ? KdeFileDialog.choose(title, null, KdeFileDialog.Mode.OPEN, "*.pdf *.PDF|PDF files")
                            : KdeFileDialog.choose(title, Path.of(suggestedName), KdeFileDialog.Mode.SAVE, null);
                }
                return XdgFileChooser.choose(parentWindow, title, suggestedName);
            }
        };
        picker.setOnSucceeded(event -> Platform.exitNestedEventLoop(picker, null));
        picker.setOnFailed(event -> Platform.exitNestedEventLoop(picker, null));
        picker.setOnCancelled(event -> Platform.exitNestedEventLoop(picker, null));
        linuxPicker = picker;
        try {
            withViewerInputBlocked(owner, () -> {
                Thread.ofVirtual().start(picker);
                return Platform.enterNestedEventLoop(picker);
            });
        } finally {
            linuxPicker = null;
        }
        if (picker.isCancelled()) return null;
        var failure = picker.getException();
        if (!kde && failure instanceof IOException) {
            return chooseNativePath(owner, title, suggestedName);
        }
        if (failure != null) {
            var message = failure.getLocalizedMessage();
            showError("Could not show the system file picker", message == null ? messageOf(failure) : message);
        }
        return picker.getValue();
    }

    private void filterViewerInput(Stage window, Scene scene) {
        scene.addEventFilter(InputEvent.ANY, event -> {
            if (!viewerInputBlocked) return;
            if (linuxPicker != null && event instanceof KeyEvent key && key.getEventType() == KeyEvent.KEY_PRESSED
                    && key.getCode() == KeyCode.ESCAPE) linuxPicker.cancel(true);
            event.consume();
        });
        window.addEventFilter(WindowEvent.WINDOW_CLOSE_REQUEST, event -> {
            if (!viewerInputBlocked) return;
            if (linuxPicker != null) linuxPicker.cancel(true);
            event.consume();
        });
    }

    private boolean avoidNativeModality() {
        // Disabling a maximized owner on GTK can apply its normal window bounds.
        return stage.isMaximized() && LINUX;
    }

    private <T> Optional<T> showDialog(Dialog<T> dialog) {
        if (!avoidNativeModality()) return dialog.showAndWait();
        dialog.initModality(Modality.NONE);
        return withViewerInputBlocked(stage, dialog::showAndWait);
    }

    private <T> T withViewerInputBlocked(Window owner, Supplier<T> show) {
        boolean wasBlocked = viewerInputBlocked;
        viewerInputBlocked = true;
        try {
            return show.get();
        } finally {
            viewerInputBlocked = wasBlocked;
            if (!wasBlocked && owner.isShowing()) owner.requestFocus();
        }
    }

    private void openLocal(Path path) {
        if (busy) return;
        Path source = path.toAbsolutePath().normalize();
        if (!Files.isRegularFile(source) || !Files.isReadable(source)) {
            report("Choose a readable local PDF file.");
            return;
        }
        try {
            if (Files.size(source) > 4L * 1024 * 1024 * 1024) {
                report("This file exceeds the Full reader’s 4 GiB PDF limit.");
                return;
            }
        } catch (IOException failure) {
            error("Could not open PDF", failure);
            return;
        }
        load(source, source.getFileName().toString(), null, null, null, "", null, false, null);
    }

    private void load(Path path, String name, ViewerSession parent, PdfNavigation.Asset source,
                      PdfNavigation.AssetStream stream, String password, FolderStep continuation,
                      boolean lastPage, PageTarget target) {
        boolean startingMember = parent != null && parent == startingPortfolio;
        startOpening(name, "Inspecting embedded files…", token -> {
            Path openedPath = path;
            ViewerSession session = null;
            PDFBoxDocument document = null;
            try {
                checkOpeningInterrupted();
                if (openedPath == null) openedPath = parent.extract(source, stream);
                if (parent != null) openedPath.toFile().deleteOnExit();
                checkOpeningInterrupted();
                session = ViewerSession.open(openedPath, name, parent, source, password);
                checkOpeningInterrupted();
                if (target != null) session.page = resolvePage(session, target);
                else if (startingMember) session.page = portfolioOpeningPage(session);
                checkOpeningInterrupted();
                document = new ViewerRenderingDocument(session.renderingPath.toFile());
                checkOpeningInterrupted();
                var loaded = session;
                var rendered = document;
                Runnable discard = () -> {
                    rendered.close();
                    loaded.close();
                };
                completeOpening(() -> {
                    if (token != request) {
                        discard.run();
                        finishOpening(token);
                        if (startingMember) showPortfolioPreview();
                        return;
                    }
                    finishOpening(token);
                    if (startingMember) showPortfolioPreview();
                    if (continuation != null && loaded.mail.collection()) {
                        rendered.close();
                        loaded.close();
                        report("Stopped at a nested collection. Select it to continue.");
                        return;
                    }
                    if (continuation != null && loaded.mail.messages().isEmpty()) {
                        rendered.close();
                        loaded.close();
                        openFolderStep(continuation.advance());
                        return;
                    }
                    var previousSession = current;
                    if (lastPage) {
                        loaded.page = rendered.getNumberOfPages() - 1;
                        loaded.position = new ContinuousReader.Position(loaded.page, 1, 0);
                    }
                    showDocument(loaded, rendered);
                    if (parent == null) closeSessions(previousSession, null);
                    else if (previousSession != parent && containsSession(previousSession, parent)) {
                        closeSessions(previousSession, parent);
                    }
                    if (isPortfolio(loaded)) PortfolioView.initialFile(loaded)
                            .ifPresent(asset -> openPortfolioStart(loaded, asset));
                }, discard);
            } catch (IOException | RuntimeException | OutOfMemoryError failure) {
                if (document != null) document.close();
                if (session != null) session.close();
                boolean retryPassword = failure instanceof InvalidPasswordException && !Thread.currentThread().isInterrupted();
                Path candidate = openedPath;
                Runnable discard = () -> {
                    if (parent != null && candidate != null) ViewerSession.deleteTemporaryFile(candidate);
                };
                if (session == null && !retryPassword) discard.run();
                completeOpening(() -> {
                    finishOpening(token);
                    if (token != request) {
                        if (retryPassword) discard.run();
                        if (startingMember) showPortfolioPreview();
                        return;
                    }
                    if (retryPassword) {
                        var answer = promptPassword(name);
                        if (answer != null) {
                            load(candidate, name, parent, source, null, answer, continuation, lastPage, target);
                            return;
                        }
                        report("Opening canceled.");
                        discard.run();
                    } else showError(continuation != null ? "Could not open the next PDF in this folder"
                            : parent != null ? "Could not open embedded PDF" : "Could not open PDF", messageOf(failure));
                    if (startingMember) showPortfolioPreview();
                }, discard);
            }
        });
    }

    private void startOpening(String name, String phase, LongConsumer task) {
        discardImagePreview();
        long token = ++request;
        opening = Thread.ofVirtual().name("eapdf-open-pdf").unstarted(() -> task.accept(token));
        setBusy(true);
        report("Opening " + name + "…");
        openingOverlay.schedule(phase);
        opening.start();
    }

    private void completeOpening(Runnable finish, Runnable cleanup) {
        synchronized (openingCompletionLock) {
            if (!stopping) {
                pendingOpeningCleanup = cleanup;
                Platform.runLater(() -> {
                    synchronized (openingCompletionLock) {
                        if (stopping) return;
                        pendingOpeningCleanup = null;
                    }
                    finish.run();
                });
                return;
            }
        }
        cleanup.run();
    }

    private static void checkOpeningInterrupted() {
        if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException();
    }

    private void finishOpening(long token) {
        openingOverlay.dismiss();
        opening = null;
        cancellingOpen = false;
        setBusy(false);
        if (token != request) report("Opening canceled.");
    }

    private String promptPassword(String name) {
        var dialog = new Dialog<String>();
        dialog.initOwner(stage);
        dialog.setTitle("Open protected PDF");
        dialog.setHeaderText(name);
        dialog.getDialogPane().getStylesheets().add(STYLE);
        var input = new PasswordField();
        input.setPromptText("PDF password");
        input.setAccessibleText("PDF password");
        dialog.getDialogPane().setContent(input);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        dialog.setResultConverter(button -> button == ButtonType.OK ? input.getText() : null);
        Platform.runLater(input::requestFocus);
        return showDialog(dialog).orElse(null);
    }

    private void closeOrCancel() {
        if (opening != null && !cancellingOpen) {
            request++;
            cancellingOpen = true;
            openingOverlay.dismiss();
            opening.interrupt();
            updateControls();
            report("Canceling opening…");
        } else if (busy && opening == null) {
            request++;
            setBusy(false);
            report("Reading XMP canceled.");
        } else if (!busy && current != null) {
            shutdown();
            showDocument(null, null);
        }
    }

    private void shutdown() {
        discardImagePreview();
        request++;
        if (opening != null) opening.interrupt();
        mailRequest++;
        searchPane.reset();
        viewport.clear();
        view.unload();
        closeSessions(current, null);
        current = null;
        portfolioBrowsers.clear();
    }

    private static void closeSessions(ViewerSession from, ViewerSession stop) {
        for (var item = from; item != stop; item = item.parent) item.close();
    }

    private void showDocument(ViewerSession session, PDFView.Document document) {
        showDocument(session, document, false);
    }

    private void showDocument(ViewerSession session, PDFView.Document document, boolean keepSearch) {
        syncing = true;
        if (current != null && viewport.getPageCount() > 0) current.position = viewport.position();
        if (rootOf(current) != rootOf(session)) {
            lastFolderScroll = 0;
            wheelConsumed = false;
        }
        var activeNavigation = navigationFor(session);
        boolean changedNavigation = navigationDocument != activeNavigation;
        var previousPortfolio = portfolioDocument(current);
        var activePortfolio = portfolioDocument(session);
        if (current != session) discardImagePreview();
        current = session;
        navigationDocument = activeNavigation;
        portfolioBrowsers.keySet().removeIf(owner -> !containsSession(session, owner));
        if (changedNavigation) {
            mailRequest++;
            scanningMail = false;
            scannedSession = null;
            scannedMessages = List.of();
            expandedCollectionFolders.clear();
        }
        message = null;
        archiveOverview = session != null && session == activeNavigation && isArchive(session);
        selectedFolder = null;
        searchPane.clearDocumentSearch();
        viewport.clear();
        if (document == null) view.unload();
        else {
            view.setDocument(document);
            view.setPage(Math.max(0, Math.min(session.page, document.getNumberOfPages() - 1)));
            viewport.setDocument(session.pdf.document(), document, view.getPage());
            if (session.position != null) viewport.restore(session.position);
        }
        if (previousPortfolio != activePortfolio || changedNavigation && activePortfolio == null) {
            navigationMode.set(activePortfolio != null && !PortfolioView.initiallyHidden(activePortfolio)
                    ? "Portfolio" : "Messages");
        }
        if (changedNavigation) {
            filter.clear();
            archiveStats.setText(session == null ? "" : ViewerArchiveStats.summary(rootOf(session)));
            toggle(archiveStats, !archiveStats.getText().isBlank());
        }
        fileName.setText(session == null ? "" : session.name);
        fileName.setTooltip(session == null ? null : new Tooltip(session.name));
        toggle(fileName, session == null || session.parent == null);
        updateBreadcrumbs(session);
        updateBookmarks(session);
        updateConversionHistory(session);
        boolean member = session != null && session.parent != null;
        updateFormat(containerFormat, member ? rootOf(session) : null, "Container ");
        updateFormat(documentFormat, session, member ? "Member " : "");
        if (!keepSearch) searchPane.reset();
        syncing = false;
        updateReader();
        if (changedNavigation || tree.getRoot() == null) populateTree();
        markNavigationPosition();
        updatePage();
        updateFiles();
        updateControls();
        if (session == null) report("Open or drop a PDF to begin.");
        else if (!session.mail.diagnostics().isEmpty() || session.pdf.assetsIncomplete()) {
            report(readingStatus(session) + " · Some document information is unavailable");
        } else report(readingStatus(session));
    }

    private static void updateFormat(Label label, ViewerSession session, String prefix) {
        toggle(label, session != null);
        if (session == null) {
            label.setText("");
            label.setTooltip(null);
            return;
        }
        var formats = new StringJoiner(" · ", prefix, "");
        var details = new StringJoiner("\n").add(session.name);
        if (!session.mail.profile().isEmpty()) formats.add("EA-PDF 1" + session.mail.profile());
        var identification = session.pdfIdentification;
        for (var variant : identification.variants()) {
            formats.add(variant.name());
            details.add(variant.tooltip());
        }
        var archival = PdfVersionSignatures.archivalProfile(session.mail.pdfaProfile());
        if (archival != null) {
            formats.add(archival.name());
            details.add("Declared " + archival.tooltip());
        }
        var base = identification.base();
        if (identification.variants().isEmpty()) formats.add(base == null ? "PDF version unknown" : base.name());
        if (base != null) details.add((identification.variants().isEmpty() && archival == null ? "" : "Base version · ")
                + base.tooltip());
        label.setText(formats.toString());
        label.setTooltip(new Tooltip(details.toString()));
    }

    private static ViewerSession navigationFor(ViewerSession session) {
        var root = rootOf(session);
        return root != null && root.mail.collection() && List.of("c", "ci").contains(root.mail.profile()) ? root : session;
    }

    private static boolean isArchive(ViewerSession session) {
        return session != null && List.of("m", "mi", "c", "ci").contains(session.mail.profile());
    }

    private String readingStatus(ViewerSession session) {
        return session.name + " · Page " + (viewport.getPage() + 1) + " of " + pageCount();
    }

    private void updateBreadcrumbs(ViewerSession session) {
        var trail = new ArrayList<Node>();
        if (session != null && session.parent != null) {
            for (var next = session; next != null; next = next.parent) {
                var destination = next;
                if (!trail.isEmpty()) trail.addFirst(new Label("/"));
                if (next == session) {
                    var current = styled(new Label(next.name), "breadcrumb-current");
                    current.setMinWidth(0);
                    current.setMaxWidth(Double.MAX_VALUE);
                    HBox.setHgrow(current, Priority.ALWAYS);
                    current.setTooltip(new Tooltip(session.breadcrumb()));
                    trail.addFirst(current);
                } else {
                    var part = styled(button(next.name, "Return to " + next.name,
                            () -> returnTo(destination)), "quiet", "breadcrumb-part");
                    part.setMinWidth(0);
                    part.setMaxWidth(180);
                    trail.addFirst(part);
                }
            }
        }
        breadcrumbs.getChildren().setAll(trail);
        toggle(breadcrumbs, session != null && session.parent != null);
    }

    private void setBusy(boolean value) {
        if (value && !busy && tree.isFocused()) restoreTreeFocus = true;
        busy = value;
        updateControls();
        tree.setDisable(value);
        files.setDisable(value);
        if (!value && restoreTreeFocus) {
            restoreTreeFocus = false;
            Platform.runLater(() -> {
                if (tree.getScene() != null && !busy) tree.requestFocus();
            });
        }
    }

    private void updateControls() {
        controls.setDisable(busy);
        close.setDisable(cancellingOpen || (current == null && !busy));
        close.setText(cancellingOpen ? "Canceling…" : busy ? "Cancel" : "×");
        close.setContentDisplay(busy ? javafx.scene.control.ContentDisplay.TEXT_ONLY
                : javafx.scene.control.ContentDisplay.GRAPHIC_ONLY);
        String cancelLabel = opening == null ? "Cancel reading XMP" : "Cancel opening";
        close.setAccessibleText(busy ? cancelLabel : "Close viewer");
        if (busy) close.getStyleClass().remove("icon-button");
        else if (!close.getStyleClass().contains("icon-button")) close.getStyleClass().add("icon-button");
        parentButton.setDisable(current == null || current.parent == null);
        parentButton.setVisible(current != null && current.parent != null);
        // Retain the same toolbar width on the cover and in a member PDF.
        parentButton.setManaged(current != null);
        pageNumber.setDisable(current == null);
        zoom.setDisable(current == null);
        tools.setDisable(current == null);
        searchPane.openButton().setDisable(current == null);
        downloadMessage.setDisable(current == null || selectedMessage() == null);
        conversionButton.setDisable(busy);
        toggle(conversionButton, current != null && (!current.mail.profile().isBlank()
                || !current.mail.conversionHistory().status().isBlank()));
        portfolioToggle.setDisable(busy);
        toggle(portfolioToggle, portfolioDocument(current) != null);
    }

    private void toggleMessages() {
        saveDividers();
        showMessages = !showMessages;
        updatePanels();
    }

    private void updateConversionHistory(ViewerSession session) {
        if (conversionWindow != null && conversionWindowSession != session) conversionWindow.close();
        var history = session == null ? ConversionHistory.UNAVAILABLE : session.mail.conversionHistory();
        conversionButton.setText(history.findings().isEmpty() ? "Conversion Findings"
                : "Conversion Findings (" + history.findings().size() + ")");
        conversionButton.getStyleClass().remove("conversion-findings-button");
        if (!history.findings().isEmpty()) conversionButton.getStyleClass().add("conversion-findings-button");
    }

    private void showConversionFindings() {
        if (current == null || busy) return;
        var session = current;
        if (conversionWindow != null) {
            if (conversionWindowSession == session) {
                conversionWindow.toFront();
                return;
            }
            conversionWindow.close();
        }
        var history = session.mail.conversionHistory();
        var pdf = session.pdf.document();
        int documentPages = pdf.getNumberOfPages();
        var pages = new HashMap<String, Integer>();
        if (!session.mail.collection()) for (var message : session.mail.messages()) {
            if (!message.guid().isBlank() && message.firstPage() >= 0 && message.firstPage() < documentPages)
                pages.putIfAbsent(message.guid(), message.firstPage() + 1);
        }
        var rows = history.findings().stream().map(finding -> {
            int candidate = pages.getOrDefault(finding.guid(), finding.page());
            int page = candidate > 0 && candidate <= documentPages ? candidate : 0;
            String filename = "INPUT_SKIPPED".equals(finding.code()) ? finding.label()
                    : FindingSource.filename(pdf, finding.guid(), finding.collectionKey(), page);
            var location = new Location("", finding.guid(), finding.collectionKey(), page, filename, finding.label());
            return new Row(location, finding.code(), finding.summary(), finding.details());
        }).toList();
        String status = rows.isEmpty() || !"LIMITATIONS".equals(history.status()) ? history.description() : "";
        var content = ViewerConversionFindings.content(session.name, status, rows,
                location -> conversionDestination(session, location), () -> downloadConversionFindings(session, rows));
        int height = rows.isEmpty() ? 245 : rows.size() == 1 ? 380 : 630;
        var popup = showWindow("Conversion Findings", content, 880, height);
        popup.setMinWidth(Math.min(540, popup.getWidth()));
        popup.setMinHeight(Math.min(320, popup.getHeight()));
        conversionWindow = popup;
        conversionWindowSession = session;
        popup.setOnHidden(event -> {
            if (conversionWindow == popup) {
                conversionWindow = null;
                conversionWindowSession = null;
            }
        });
    }

    private void downloadConversionFindings(ViewerSession session, List<Row> rows) {
        Path destination = savePath("Download conversion findings", "conversion-findings.txt");
        if (destination == null) return;
        if (!destination.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".txt"))
            destination = destination.resolveSibling(destination.getFileName() + ".txt");
        try {
            ViewerTools.saveConversionFindings(session, destination, rows);
        } catch (IOException failure) {
            error("Could not save conversion findings", failure);
        }
    }

    private ViewerConversionFindings.Destination conversionDestination(ViewerSession session, Location location) {
        if (current != session || busy) return null;
        var children = session.mail.collection() && !location.guid().isBlank()
                ? session.assets.stream().filter(asset -> asset.isCollectionPdf()
                        && (location.collectionKey().isBlank() ? asset.owners().contains(location.guid())
                            : asset.nameTreeKeys().contains(location.collectionKey()))).limit(2).toList()
                : List.<PdfNavigation.Asset>of();
        String label;
        Runnable open;
        if (children.size() == 1) {
            label = "Open message";
            open = () -> openAsset(children.getFirst(), null);
        } else if (location.page() > 0) {
            label = location.pageLabel();
            open = () -> goPage(location.page() - 1);
        } else {
            return null;
        }
        return new ViewerConversionFindings.Destination(label, () -> {
            if (current != session || busy) return false;
            open.run();
            return true;
        });
    }

    private void toggleFiles() {
        saveDividers();
        showFiles = !workspace.getItems().contains(rightPanel);
        filesVisibilityChosen = true;
        updatePanels();
    }

    private void saveDividers() {
        if (pendingSidebarPositions != null) return;
        double[] values = workspace.getDividerPositions();
        if (workspace.getItems().contains(leftPanel) && values.length > 0) leftDivider = values[0];
        if (workspace.getItems().contains(rightPanel) && values.length > 0) rightDivider = values[values.length - 1];
    }

    private void updatePanels() {
        var panels = new ArrayList<Node>();
        var portfolio = "Portfolio".equals(navigationMode.getValue()) ? portfolioDocument(current) : null;
        boolean left = current != null && portfolio == null && showMessages;
        boolean right = current != null && portfolio == null
                && (filesVisibilityChosen ? showFiles : shell.getWidth() >= 1200);
        if (portfolio != null) panels.add(portfolioBrowsers.computeIfAbsent(portfolio, owner ->
                PortfolioView.build(owner, asset -> openPortfolioMember(owner, asset),
                        asset -> saveAsset(owner, asset), () -> {
                            if (current != owner) returnTo(owner, true, 0);
                            else if (!busy) goPage(0);
                        })));
        if (left) panels.add(leftPanel);
        panels.add(reader);
        if (right) panels.add(rightPanel);
        if (!workspace.getItems().equals(panels)) {
            saveDividers();
            workspace.setOrientation(portfolio != null && PortfolioView.stacksPreview(portfolio)
                    ? Orientation.VERTICAL : Orientation.HORIZONTAL);
            workspace.getItems().setAll(panels);
            pendingSidebarPositions = null;
            if (portfolio != null) workspace.setDividerPositions(PortfolioView.dividerPosition(portfolio));
            else if (left && right) pendingSidebarPositions = new double[] {leftDivider, rightDivider};
            else if (left) pendingSidebarPositions = new double[] {leftDivider};
            else if (right) pendingSidebarPositions = new double[] {rightDivider};
            Platform.runLater(this::enableKeyboardDividers);
        }
        toggle(messagesToggle, current != null && portfolio == null && !left);
        toggle(filesToggle, current != null && portfolio == null && !right);
        toggle(paneRestorers, messagesToggle.isVisible() || filesToggle.isVisible());
        toggle(controls, current != null);
    }

    private void enableKeyboardDividers() {
        workspace.applyCss();
        boolean stacked = workspace.getOrientation() == Orientation.VERTICAL;
        var nodes = workspace.lookupAll(".split-pane-divider").stream()
                .sorted(java.util.Comparator.comparingDouble(node -> stacked
                        ? node.getBoundsInParent().getMinY() : node.getBoundsInParent().getMinX())).toList();
        for (int i = 0; i < nodes.size(); i++) {
            int index = i;
            var divider = nodes.get(i);
            divider.setFocusTraversable(true);
            divider.setAccessibleText("Resize reader pane");
            divider.setOnKeyPressed((KeyEvent event) -> {
                boolean decrease = event.getCode() == (stacked ? KeyCode.UP : KeyCode.LEFT);
                boolean increase = event.getCode() == (stacked ? KeyCode.DOWN : KeyCode.RIGHT);
                if ((decrease || increase) && index < workspace.getDividers().size()) {
                    var position = workspace.getDividers().get(index);
                    var delta = decrease ? -.02 : .02;
                    position.setPosition(Math.clamp(position.getPosition() + delta, .12, .88));
                    event.consume();
                }
            });
        }
    }

    private static boolean isPortfolio(ViewerSession session) {
        return session != null && session.mail.collection()
                && !List.of("c", "ci").contains(session.mail.profile());
    }

    private static ViewerSession portfolioDocument(ViewerSession session) {
        for (var owner = session; owner != null; owner = owner.parent) {
            if (isPortfolio(owner)) return owner;
        }
        return null;
    }

    private void updateReader() {
        var mode = navigationMode.getValue();
        toggle(conversationsToggle, navigationDocument != null && !navigationDocument.mail.profile().isBlank());
        conversationsToggle.setText("Conversations".equals(mode) ? "Browse messages" : "Conversations");
        inferThreads.setVisible("Conversations".equals(mode));
        inferThreads.setManaged(inferThreads.isVisible());
        if (current == null) reader.setCenter(welcome);
        else if (reader.getCenter() != viewport) reader.setCenter(viewport);
        portfolioToggle.setText("Portfolio".equals(mode) ? "Read PDF" : "Portfolio view");
        updatePanels();
        if ("Portfolio".equals(mode)) {
            var owner = portfolioDocument(current);
            var browser = portfolioBrowsers.get(owner);
            if (browser != null && current != owner) {
                var member = current;
                while (member.parent != owner) member = member.parent;
                PortfolioView.selectFile(browser, member.parentAsset);
            }
        }
    }

    private void togglePortfolio() {
        if (portfolioDocument(current) != null) {
            navigationMode.set("Portfolio".equals(navigationMode.getValue()) ? "Messages" : "Portfolio");
        }
    }

    private void populateTree() {
        if (syncing) return;
        var root = new TreeItem<NavigationRow>();
        root.setExpanded(true);
        messageRows.clear();
        syncing = true;
        try {
            if (current == null || navigationDocument == null) {
                tree.setRoot(root);
                return;
            }
            var browse = root;
            if ("Messages".equals(navigationMode.get()) && isArchive(navigationDocument) && filter.getText().isBlank()) {
                browse = new TreeItem<>(new NavigationRow(navigationDocument.name, "", null, null, -1, null,
                        List.of(), true));
                browse.setExpanded(true);
                root.getChildren().add(browse);
            }
            switch (navigationMode.getValue()) {
                case "Conversations" -> addConversations(root);
                case "Portfolio" -> addCollection(root, false);
                default -> {
                    if (navigationDocument.mail.collection()) {
                        if (filter.getText().isBlank()) addCollection(browse, true);
                        else addFilteredArchiveMessages(browse);
                    }
                    else for (var entry : navigationDocument.messagesByDate) addMessage(browse, entry);
                }
            }
            messageCount.setText(java.text.NumberFormat.getIntegerInstance().format(
                    Math.max(navigationDocument.mail.catalogMessageCount(), navigationDocument.mail.messages().size())));
            if (root.getChildren().isEmpty()) {
                root.getChildren().add(new TreeItem<>(new NavigationRow(
                        "Nothing to show", "", null, null, -1, null)));
            }
            // Attaching the complete tree avoids updating row indexes for each child.
            tree.setRoot(root);
            if (browse != root && archiveOverview && current == navigationDocument) {
                tree.getSelectionModel().select(browse);
            }
        } finally {
            syncing = false;
        }
        markNavigationPosition();
    }

    private void updateBookmarks(ViewerSession session) {
        var root = new TreeItem<NavigationRow>();
        root.setExpanded(true);
        if (session != null) addBookmarks(root);
        outlineTree.setRoot(root);
        toggle(outlines, !root.getChildren().isEmpty());
    }

    private void addBookmarks(TreeItem<NavigationRow> root) {
        var parents = new ArrayList<TreeItem<NavigationRow>>();
        parents.add(root);
        for (var bookmark : current.bookmarks) {
            int depth = Math.min(bookmark.depth(), parents.size() - 1);
            var item = new TreeItem<>(new NavigationRow(bookmark.title(), "Page " + (bookmark.page() + 1),
                    null, null, bookmark.page(), null));
            item.setExpanded(true);
            parents.get(depth).getChildren().add(item);
            parents.subList(depth + 1, parents.size()).clear();
            parents.add(item);
        }
    }

    private void addCollection(TreeItem<NavigationRow> root, boolean emailOnly) {
        var navigation = navigationDocument;
        var collator = Collator.getInstance();
        collator.setStrength(Collator.PRIMARY);
        var orderedFolders = navigation.mail.folders().stream()
                .sorted(Comparator.comparing(MailNavigation.Folder::name, collator)).toList();
        var folders = new HashMap<Integer, TreeItem<NavigationRow>>();
        folders.put(0, root);
        for (var folder : orderedFolders) {
            if (folder.id() != 0) {
                var node = new TreeItem<>(new NavigationRow(folder.name(), "", null, null, -1, folder.id()));
                node.setExpanded(expandedCollectionFolders.contains(folder.id()));
                node.expandedProperty().addListener((obs, before, expanded) -> {
                    if (expanded) expandedCollectionFolders.add(folder.id());
                    else expandedCollectionFolders.remove(folder.id());
                });
                folders.put(folder.id(), node);
            }
        }
        for (var folder : orderedFolders) {
            var node = folders.get(folder.id());
            if (node == null || node == root) continue;
            var target = folder.parentId() == null ? root : folders.getOrDefault(folder.parentId(), root);
            if (target != node) target.getChildren().add(node);
        }
        for (var asset : emailOnly ? navigation.collectionPdfsByDate : navigation.assets) {
            if (!emailOnly && asset.nameTreeKeys().isEmpty()) continue;
            if (!matches(asset.name(), filter.getText())) continue;
            var placements = asset.nameTreeKeys().stream().map(navigation.mail::folderId).distinct().toList();
            var headers = emailOnly ? navigation.collectionHeaders(asset) : MailNavigation.MessageHeaders.EMPTY;
            var row = new NavigationRow(asset.name(), asset.category(), asset, headers.from(), headers.sent());
            if (placements.isEmpty()) root.getChildren().add(new TreeItem<>(row));
            for (var id : placements) {
                var target = id == null ? root : folders.getOrDefault(id, root);
                target.getChildren().add(new TreeItem<>(row));
            }
        }
    }

    private void addMessage(TreeItem<NavigationRow> parent, MailNavigation.Message entry) {
        addMessage(parent, entry, List.of());
    }

    private boolean addMessage(TreeItem<NavigationRow> parent, MailNavigation.Message entry, List<String> route) {
        if (!matches(messageFilterText(entry.title(), entry.from(), entry.sent()), filter.getText())) return false;
        var node = new TreeItem<>(new NavigationRow(entry.title(), (entry.from() + "   " + entry.sent()).strip(),
                entry, null, entry.firstPage(), null, route));
        node.setExpanded(true);
        parent.getChildren().add(node);
        if (route.isEmpty()) messageRows.put(entry, node);
        return true;
    }

    private void addConversations(TreeItem<NavigationRow> root) {
        if (navigationDocument.mail.collection() && !ensureScannedMessages(root)) return;
        var routes = new IdentityHashMap<MailNavigation.Message, List<String>>();
        if (navigationDocument.mail.collection()) {
            for (var located : scannedMessages) routes.put(located.message(), located.route());
        }
        var archiveMessages = navigationDocument.mail.collection()
                ? scannedMessages.stream().map(ViewerMailScan.Located::message).toList() : navigationDocument.mail.messages();
        var rows = ViewerTools.conversations(archiveMessages, inferThreads.isSelected());
        for (var thread : rows) {
            if (thread.size() == 1) {
                addMessage(root, thread.getFirst(), routes.getOrDefault(thread.getFirst(), List.of()));
                continue;
            }
            var group = new TreeItem<>(new NavigationRow(thread.getFirst().title(), thread.size() + " messages",
                    null, null, -1, null));
            for (var entry : thread) addMessage(group, entry, routes.getOrDefault(entry, List.of()));
            if (!group.getChildren().isEmpty()) {
                group.setExpanded(true);
                root.getChildren().add(group);
            }
        }
    }

    private void addFilteredArchiveMessages(TreeItem<NavigationRow> root) {
        var results = new TreeItem<NavigationRow>();
        var listed = Collections.newSetFromMap(new IdentityHashMap<PdfNavigation.Asset, Boolean>());
        if (ensureScannedMessages(root)) {
            for (var located : scannedMessages) {
                var route = located.route();
                if (addMessage(results, located.message(), route) && route.size() == 1) {
                    var asset = ViewerSearch.resolve(navigationDocument.assets, route.getFirst());
                    if (asset != null) listed.add(asset);
                }
            }
        }
        // Match every listed member, including those outside the bounded child scan.
        String query = filter.getText();
        for (var member : navigationDocument.pdf.collectionMembers()) {
            var asset = member.asset();
            if (!asset.isCollectionPdf() || !listed.add(asset)) continue;
            String subject = member.itemText(COSName.SUBJECT);
            var headers = navigationDocument.collectionHeaders(asset);
            if (matches(messageFilterText(asset.name() + " " + subject, headers.from(), headers.sent()), query)) {
                String title = subject.isBlank() ? asset.name() : subject;
                results.getChildren().add(new TreeItem<>(new NavigationRow(title, asset.name(), asset,
                        headers.from(), headers.sent())));
            }
        }
        var ordered = ViewerTools.chronological(results.getChildren(), item -> item.getValue().sent());
        results.getChildren().clear();
        root.getChildren().addAll(ordered);
    }

    private boolean ensureScannedMessages(TreeItem<NavigationRow> root) {
        if (scannedSession == navigationDocument) return true;
        root.getChildren().add(new TreeItem<>(new NavigationRow("Reading archive message metadata…",
                "", null, null, -1, null)));
        if (scanningMail) return false;
        var session = navigationDocument;
        long token = ++mailRequest;
        scanningMail = true;
        Thread.ofVirtual().start(() -> {
            try {
                var found = ViewerMailScan.scan(session, () -> token != mailRequest);
                Platform.runLater(() -> {
                    if (token != mailRequest) return;
                    scanningMail = false;
                    scannedSession = session;
                    scannedMessages = found;
                    populateTree();
                });
            } catch (IOException | RuntimeException failure) {
                Platform.runLater(() -> {
                    if (token != mailRequest) return;
                    scanningMail = false;
                    scannedSession = session;
                    scannedMessages = List.of();
                    populateTree();
                    report("Some archive message metadata is unavailable.");
                });
            }
        });
        return false;
    }

    private void selectRow(NavigationRow row) {
        if (row.overview()) {
            if (current != navigationDocument) returnTo(navigationDocument, false);
            archiveOverview = true;
            clearMessage();
            return;
        }
        if (!row.route().isEmpty()) {
            openArchiveHit(navigationDocument, "", new ViewerSearch.Hit(row.route(), Math.max(0, row.page()), ""));
            return;
        }
        if (row.asset() != null) {
            if (row.asset().isCollectionPdf()) openNavigationAsset(row.asset());
            else files.getSelectionModel().select(new FileRow("", row.asset()));
            return;
        }
        if (row.message() != null) {
            archiveOverview = false;
            message = row.message();
            selectedFolder = null;
            updateFiles();
            updateControls();
            if (row.page() < 0) report("The body page is not identified in this PDF.");
        }
        if (row.folder() != null && current == navigationDocument) {
            selectedFolder = row.folder();
            message = null;
            updateFiles();
        }
        if (row.page() >= 0) goPage(row.page());
    }

    private void clearMessage() {
        message = null;
        selectedFolder = null;
        updateFiles();
    }

    private void updateFiles() {
        var result = new ArrayList<FileRow>();
        int count = 0;
        if (current != null) {
            var groups = new java.util.LinkedHashMap<String, List<PdfNavigation.Asset>>();
            for (var asset : current.assets) {
                if (message != null && !asset.owners().contains(message.guid())) continue;
                if (selectedFolder != null && asset.nameTreeKeys().stream().map(current.mail::folderId)
                        .noneMatch(selectedFolder::equals)) continue;
                groups.computeIfAbsent(asset.category(), ignored -> new ArrayList<>()).add(asset);
                count++;
            }
            groups.forEach((category, assets) -> {
                result.add(new FileRow(category, null));
                for (var asset : assets) result.add(new FileRow("", asset));
            });
        }
        fileCount.setText(java.text.NumberFormat.getIntegerInstance().format(count));
        filesTitle.setText(message == null ? "Files in this PDF" : "Files for this message");
        fileScope.setVisible(message != null || selectedFolder != null);
        fileScope.setManaged(fileScope.isVisible());
        files.getItems().setAll(result);
        files.setPlaceholder(new Label(message == null ? "No embedded files" : "No files linked to this message"));
    }

    private int pageCount() {
        return viewport.getPageCount();
    }

    private void goPage(int index) {
        if (current != null && pageCount() > 0) viewport.goToPage(Math.clamp(index, 0, pageCount() - 1));
    }

    private void onScrolledPage(int page) {
        if (!syncing && current != null && page != current.page) archiveOverview = false;
        if (view.getDocument() != null && view.getPage() != page) view.setPage(page);
        updatePage();
    }

    private void updatePage() {
        int pages = pageCount();
        int index = viewport.getPage();
        pageNumber.setText(pages == 0 ? "" : String.valueOf(index + 1));
        totalPages.setText("of " + pages);
        previous.setDisable(pages == 0 || index <= 0);
        next.setDisable(pages == 0 || index >= pages - 1);
        if (current == null || syncing || pages == 0) return;
        current.page = index;
        var owner = archiveOverview ? null : current.mail.messageAt(index);
        if (owner != null && !owner.equals(message)) {
            message = owner;
            selectedFolder = null;
            updateFiles();
        }
        var row = current == navigationDocument ? messageRows.get(owner) : null;
        if (row != null && tree.getSelectionModel().getSelectedItem() != row) {
            syncing = true;
            tree.getSelectionModel().select(row);
            revealTreeRow(tree.getRow(row));
            syncing = false;
        }
        updateControls();
        if (!busy) report(readingStatus(current));
    }

    private void setZoom(String value) {
        if (value != null) viewport.setZoom(value);
    }

    private void adjustZoom(int step) {
        var selected = zoom.getValue();
        int percent = selected != null && selected.endsWith("%")
                ? Integer.parseInt(selected.substring(0, selected.length() - 1)) : 100;
        zoom.getSelectionModel().select(Math.clamp(percent + step * 10, 50, 200) + "%");
    }

    private void returnToParent() {
        if (current != null && current.parent != null) returnTo(current.parent);
    }

    private void returnTo(ViewerSession destination) {
        returnTo(destination, true, null);
    }

    private void returnTo(ViewerSession destination, boolean markChild) {
        returnTo(destination, markChild, null);
    }

    private void returnTo(ViewerSession destination, boolean markChild, Integer page) {
        if (busy) return;
        startOpening(destination.name, "Opening PDF pages…", token -> {
            ViewerRenderingDocument document = null;
            try {
                checkOpeningInterrupted();
                document = new ViewerRenderingDocument(destination.renderingPath.toFile());
                checkOpeningInterrupted();
                var rendered = document;
                completeOpening(() -> {
                    finishOpening(token);
                    if (token != request) {
                        rendered.close();
                        return;
                    }
                    var previousSession = current;
                    var directChild = previousSession;
                    while (directChild != null && directChild.parent != destination) directChild = directChild.parent;
                    showDocument(destination, rendered);
                    if (page != null) goPage(page);
                    if (markChild && directChild != null) markCollectionMember(directChild.parentAsset);
                    closeSessions(previousSession, destination);
                }, rendered::close);
            } catch (RuntimeException | OutOfMemoryError failure) {
                if (document != null) document.close();
                completeOpening(() -> {
                    finishOpening(token);
                    if (token == request) showError("Could not return to parent PDF", messageOf(failure));
                }, () -> {});
            }
        });
    }

    private void markCollectionMember(PdfNavigation.Asset member) {
        if (tree.getRoot() == null || member == null) return;
        var selected = tree.getSelectionModel().getSelectedItem();
        if (selected != null && selected.getValue() != null && selected.getValue().asset() == member
                && tree.getRow(selected) >= 0) return;
        var pending = new java.util.ArrayDeque<TreeItem<NavigationRow>>();
        pending.add(tree.getRoot());
        while (!pending.isEmpty()) {
            var node = pending.removeFirst();
            var row = node.getValue();
            if (row != null && row.asset() == member) {
                syncing = true;
                for (var ancestor = node.getParent(); ancestor != null; ancestor = ancestor.getParent()) {
                    ancestor.setExpanded(true);
                }
                tree.getSelectionModel().select(node);
                revealTreeRow(tree.getRow(node));
                syncing = false;
                return;
            }
            pending.addAll(node.getChildren());
        }
    }

    private void markNavigationPosition() {
        if (navigationDocument == null || navigationDocument == current) return;
        var child = current;
        while (child != null && child.parent != navigationDocument) child = child.parent;
        if (child != null) markCollectionMember(child.parentAsset);
    }

    private void openNavigationAsset(PdfNavigation.Asset asset) {
        if (navigationDocument == null || current == null || busy || asset.variants().isEmpty()) return;
        if (current.parent == navigationDocument && current.parentAsset == asset) return;
        var variant = chooseVariant(asset);
        if (variant != null) openVariant(navigationDocument, asset, variant, null);
    }

    private void openPortfolioStart(ViewerSession owner, PdfNavigation.Asset asset) {
        if (owner.depth() >= MAX_CHILD_DEPTH || asset.variants().size() != 1
                || !asset.variants().getFirst().isPdf()) {
            openPortfolioMember(owner, asset);
            return;
        }
        // Keep the cover out of the screen while the declared PDF opens.
        // Leave the preview managed so it retains its geometry.
        startingPortfolio = owner;
        viewport.setVisible(false);
        openVariant(owner, asset, asset.variants().getFirst(), null);
    }

    private void showPortfolioPreview() {
        startingPortfolio = null;
        viewport.setVisible(true);
    }

    private static int portfolioOpeningPage(ViewerSession session) {
        var catalog = session.pdf.document().getDocumentCatalog();
        try {
            var action = catalog.getOpenAction();
            var destination = action instanceof PDActionGoTo goTo ? goTo.getDestination() : action;
            if (destination instanceof PDNamedDestination name) destination = catalog.findNamedDestinationPage(name);
            if (destination instanceof PDPageDestination page) {
                int index = page.retrievePageNumber();
                if (index >= 0 && index < session.pdf.document().getNumberOfPages()) return index;
            }
        } catch (IOException | IllegalArgumentException ignored) {
            // Fall back to the first page when the document's destination is unreadable.
        }
        return 0;
    }

    private void openPortfolioMember(ViewerSession owner, PdfNavigation.Asset asset) {
        if (busy || !containsSession(current, owner) || asset.variants().isEmpty()) return;
        if (current.parent == owner && current.parentAsset == asset) return;
        var variant = chooseVariant(asset);
        if (variant != null) openVariant(owner, asset, variant, null);
    }

    private void openAsset(PdfNavigation.Asset asset, PageTarget target) {
        if (current == null || busy || asset.variants().isEmpty()) return;
        var variant = chooseVariant(asset);
        if (variant == null) return;
        openVariant(asset, variant, target);
    }

    private void openVariant(PdfNavigation.Asset asset, PdfNavigation.AssetStream variant) {
        openVariant(asset, variant, null);
    }

    private void openVariant(PdfNavigation.Asset asset, PdfNavigation.AssetStream variant, PageTarget target) {
        openVariant(current, asset, variant, target);
    }

    private void openVariant(ViewerSession source, PdfNavigation.Asset asset,
                             PdfNavigation.AssetStream variant, PageTarget target) {
        if (source == null || busy) return;
        if (variant.isPdf()) {
            if (source.depth() >= MAX_CHILD_DEPTH) {
                report("This document reached the eight-level embedded PDF limit.");
                return;
            }
            load(null, asset.name(), source, asset, variant, "", null, false, target);
        } else if (variant.canPreview()) {
            openAttachmentPreview(new AttachmentPreviewRequest(source, asset, variant,
                    isImagePreview(asset.name(), variant.mimeType())));
        } else {
            saveVariant(source, asset, variant);
        }
    }

    private static boolean isImagePreview(String title, String media) {
        return media.matches("image/(?:png|jpeg|gif)")
                || (!media.startsWith("text/") && title.toLowerCase(Locale.ROOT).matches(".*\\.(?:png|jpe?g|gif)$"));
    }

    private record AttachmentPreviewRequest(ViewerSession source, PdfNavigation.Asset asset,
                                            PdfNavigation.AssetStream stream, boolean image) {}

    private record AttachmentPreview(BufferedImage image, String text) {}

    private void openAttachmentPreview(AttachmentPreviewRequest preview) {
        discardImagePreview();
        if (loadingAttachmentPreview) {
            pendingAttachmentPreview = preview;
            report("Waiting for the previous attachment preview…");
            return;
        }
        long generation = attachmentPreviewGeneration;
        loadingAttachmentPreview = true;
        report("Opening attachment preview…");
        var decode = new Task<AttachmentPreview>() {
            @Override
            protected AttachmentPreview call() throws IOException {
                byte[] payload = preview.source().preview(preview.asset(), preview.stream());
                return preview.image() ? new AttachmentPreview(AttachmentImagePreview.decode(payload), null)
                        : new AttachmentPreview(null, previewText(preview.stream(), payload));
            }
        };
        decode.setOnSucceeded(event -> finishAttachmentPreview(generation, preview, decode.getValue(), null));
        decode.setOnFailed(event -> finishAttachmentPreview(generation, preview, null, decode.getException()));
        Thread.ofVirtual().name("eapdf-attachment-preview").start(decode);
    }

    private void finishAttachmentPreview(long generation, AttachmentPreviewRequest preview,
                                         AttachmentPreview ready, Throwable failure) {
        loadingAttachmentPreview = false;
        if (pendingAttachmentPreview != null) {
            openAttachmentPreview(pendingAttachmentPreview);
            return;
        }
        if (attachmentPreviewGeneration != generation) return;
        if (!preview.image()) {
            if (failure != null) showError("Could not preview embedded file", messageOf(failure));
            else showTextPreview(preview.asset().name(), ready.text());
            return;
        }
        Node content;
        if (failure == null) {
            var picture = new ImageView(SwingFXUtils.toFXImage(ready.image(), null));
            picture.setPreserveRatio(true);
            picture.setFitWidth(AttachmentImagePreview.WIDTH);
            picture.setFitHeight(AttachmentImagePreview.HEIGHT);
            var scroll = new ScrollPane(picture);
            scroll.setFitToWidth(true);
            content = scroll;
            report("Image preview opened.");
        } else {
            String detail = failure instanceof IOException && failure.getMessage() != null
                    ? failure.getMessage() : "The image could not be decoded.";
            var explanation = new Label(detail);
            explanation.setWrapText(true);
            var save = button("Save Original…", "Save the embedded image",
                    () -> saveVariant(preview.source(), preview.asset(), preview.stream()));
            content = new VBox(12, explanation, save);
            report("Image preview unavailable.");
        }
        Stage popup = showWindow(preview.asset().name(), content, 820, 600);
        imagePreviewWindow = popup;
        popup.setOnHidden(event -> {
            if (imagePreviewWindow == popup) imagePreviewWindow = null;
        });
    }

    private void discardImagePreview() {
        attachmentPreviewGeneration++;
        pendingAttachmentPreview = null;
        if (imagePreviewWindow != null) imagePreviewWindow.close();
    }

    private static String previewText(PdfNavigation.AssetStream stream, byte[] payload) {
        var charset = StandardCharsets.UTF_8;
        var parameter = java.util.regex.Pattern.compile("(?i)\\bcharset\\s*=\\s*\"?([^\";\\s]+)")
                .matcher(java.util.Objects.toString(stream.mediaTypeParameters(), ""));
        if (parameter.find()) {
            try {
                charset = java.nio.charset.Charset.forName(parameter.group(1));
            } catch (IllegalArgumentException ignored) {
                // Unknown declarations are shown using the default preview encoding.
            }
        }
        int length = Math.min(payload.length, 1_000_000);
        String preview = new String(payload, 0, length, charset);
        return length == payload.length ? preview
                : preview + "\n\nPreview limited. Save the embedded file to view all of its contents.";
    }

    private void showTextPreview(String title, String value) {
        var text = new TextArea(value);
        text.setEditable(false);
        text.setWrapText(true);
        showWindow(title, text, 820, 600);
    }

    private PdfNavigation.AssetStream chooseVariant(PdfNavigation.Asset asset) {
        var variants = asset.variants();
        if (variants.isEmpty()) return null;
        if (variants.size() == 1) return variants.getFirst();
        var labels = variants.stream().map(PdfNavigation.AssetStream::variantName).toList();
        var dialog = new javafx.scene.control.ChoiceDialog<>(labels.getFirst(), labels);
        dialog.initOwner(stage);
        dialog.setTitle("Choose embedded file data");
        dialog.setHeaderText(asset.name());
        dialog.getDialogPane().getStylesheets().add(STYLE);
        return showDialog(dialog).map(label -> variants.get(labels.indexOf(label))).orElse(null);
    }

    private void saveAsset(ViewerSession owner, PdfNavigation.Asset asset) {
        if (busy || !containsSession(current, owner)) return;
        var selected = chooseVariant(asset);
        if (selected != null) saveVariant(owner, asset, selected);
    }

    private void saveVariant(PdfNavigation.Asset asset, PdfNavigation.AssetStream variant) {
        saveVariant(current, asset, variant);
    }

    private void saveVariant(ViewerSession source, PdfNavigation.Asset asset, PdfNavigation.AssetStream variant) {
        Path target = savePath("Save embedded file", PdfNavigation.safeFileName(asset.name()));
        if (target == null) return;
        try {
            var warnings = source.pdf.save(variant, target);
            report(warnings.isEmpty() ? "Saved " + target.getFileName() : String.join(" · ", warnings));
        } catch (IOException | RuntimeException failure) {
            error("Could not save embedded file", failure);
        }
    }

    private void continueFolder(ScrollEvent event) {
        if (event.isInertia() || Math.abs(event.getDeltaY()) <= Math.abs(event.getDeltaX())
                || event.isControlDown() || event.isMetaDown()) return;
        long now = System.nanoTime();
        if (now - lastFolderScroll > 200_000_000L) wheelConsumed = false;
        lastFolderScroll = now;
        if (wheelConsumed || busy || current == null || current.parent == null) return;
        int direction = event.getDeltaY() < 0 ? 1 : -1;
        boolean atEdge = direction > 0 ? viewport.atEnd() : viewport.atStart();
        if (!atEdge || current.mail.messages().isEmpty() || current.mail.collection()
                || !current.parent.mail.collection()) return;
        var parent = current.parent;
        var placements = current.parentAsset.nameTreeKeys().stream().map(parent.mail::folderId).distinct().toList();
        if (placements.size() != 1 || placements.getFirst() == null) return;
        int folder = placements.getFirst();
        var siblings = parent.collectionPdfsByDate.stream().filter(asset -> {
            var ids = asset.nameTreeKeys().stream().map(parent.mail::folderId).distinct().toList();
            return ids.size() == 1 && java.util.Objects.equals(ids.getFirst(), folder);
        }).toList();
        int index = siblings.indexOf(current.parentAsset);
        if (index < 0 || current.parentAsset.variants().stream().filter(PdfNavigation.AssetStream::isPdf).count() != 1) return;
        wheelConsumed = true;
        event.consume();
        openFolderStep(new FolderStep(parent, siblings, index + direction, direction));
    }

    private void openFolderStep(FolderStep step) {
        if (step.index() < 0 || step.index() >= step.siblings().size()) {
            report(step.direction() > 0 ? "End of messages in this folder." : "Beginning of messages in this folder.");
            return;
        }
        var sibling = step.siblings().get(step.index());
        var streams = sibling.variants().stream().filter(PdfNavigation.AssetStream::isPdf).toList();
        if (streams.size() != 1) {
            report(streams.isEmpty() ? "Missing embedded PDF: " + sibling.name() : "Ambiguous PDF streams: " + sibling.name());
            return;
        }
        load(null, sibling.name(), step.parent(), sibling, streams.getFirst(), "", step,
                step.direction() < 0, null);
    }

    private void followPageLink(int page, Point2D position) {
        if (busy || current == null) return;
        double x = position.getX();
        double y = position.getY();
        try {
            for (var link : current.pdf.links(page)) {
                if (x < link.left() || x > link.right() || y < link.top() || y > link.bottom()) continue;
                var target = link.targetPage() == null && link.namedDestination() == null ? null
                        : new PageTarget(link.targetPage(), link.namedDestination());
                if (link.asset() != null) openAsset(link.asset(), target);
                else if (link.parent() && current.parent != null) {
                    var parent = current.parent;
                    Integer destination = target == null ? null : resolvePage(parent, target);
                    returnTo(parent, true, destination);
                }
                else if (link.targetPage() != null) goPage(link.targetPage());
                else if (link.broken()) report("The attachment or page link is unavailable.");
                return;
            }
        } catch (IOException failure) {
            report("Could not read links on this page.");
        }
    }

    private static int resolvePage(ViewerSession session, PageTarget target) throws IOException {
        Integer page = target.page() != null ? target.page() : session.pdf.namedPage(target.name());
        if (page == null || page < 0 || page >= session.pdf.document().getNumberOfPages()) {
            throw new IOException("The link’s destination page is unavailable.");
        }
        return page;
    }

    private void openArchiveHit(ViewerSession root, String query, ViewerSearch.Hit hit) {
        if (busy || !containsSession(current, root)) return;
        if (isActiveRoute(root, hit.path())) {
            goPage(hit.page());
            searchPane.highlight(query);
            return;
        }
        String name = hit.path().isEmpty() ? root.name : hit.path().getLast().replaceFirst("^<\\d+>", "");
        startOpening(name, "Inspecting embedded files…", token -> {
            var found = root;
            ViewerRenderingDocument document = null;
            try {
                for (var key : hit.path()) {
                    checkOpeningInterrupted();
                    var asset = ViewerSearch.resolve(found.assets, key);
                    if (asset == null) throw new IOException("The search result’s PDF is no longer available.");
                    var stream = ViewerSearch.preferredStream(asset);
                    if (stream == null) throw new IOException("The search result has no embedded PDF data.");
                    var path = found == root ? found.extract(asset, stream) : found.pdf.extract(stream);
                    try {
                        checkOpeningInterrupted();
                        found = ViewerSession.open(path, asset.name(), found, asset);
                    } catch (IOException | RuntimeException | OutOfMemoryError failure) {
                        ViewerSession.deleteTemporaryFile(path);
                        throw failure;
                    }
                }
                checkOpeningInterrupted();
                document = new ViewerRenderingDocument(found.renderingPath.toFile());
                checkOpeningInterrupted();
                var loaded = found;
                var rendered = document;
                Runnable discard = () -> {
                    rendered.close();
                    closeSessions(loaded, root);
                };
                completeOpening(() -> {
                    finishOpening(token);
                    if (token != request) {
                        discard.run();
                        return;
                    }
                    var previousSession = current;
                    loaded.page = hit.page();
                    showDocument(loaded, rendered, !query.isBlank());
                    closeSessions(previousSession, root);
                    searchPane.highlight(query);
                }, discard);
            } catch (IOException | RuntimeException | OutOfMemoryError failure) {
                if (document != null) document.close();
                closeSessions(found, root);
                completeOpening(() -> {
                    finishOpening(token);
                    if (token == request) showError("Could not open search result", messageOf(failure));
                }, () -> {});
            }
        });
    }

    private boolean isActiveRoute(ViewerSession root, List<String> route) {
        var active = current;
        for (int i = route.size() - 1; i >= 0; i--) {
            if (active == root || active.parent == null
                    || ViewerSearch.resolve(active.parent.assets, route.get(i)) != active.parentAsset) return false;
            active = active.parent;
        }
        return active == root;
    }

    private static boolean containsSession(ViewerSession session, ViewerSession wanted) {
        for (var value = session; value != null; value = value.parent) {
            if (value == wanted) return true;
        }
        return false;
    }

    private MailNavigation.Message selectedMessage() {
        return message != null ? message : current == null ? null : current.mail.messageAt(viewport.getPage());
    }

    private void saveMessage() {
        var entry = selectedMessage();
        if (entry == null || current == null) {
            report("Select a message to save its source.");
            return;
        }
        Path path = savePath("Save this message as PDF", PdfNavigation.safeFileName(entry.title() + ".pdf"));
        if (path == null) return;
        try {
            ViewerTools.saveMessage(current, entry, path);
            report("Saved " + path.getFileName());
        } catch (IOException | RuntimeException failure) {
            error("Could not save message PDF", failure);
        }
    }

    private void exportCsv() {
        if (current == null) return;
        var options = csvOptions();
        if (options == null) return;
        Path path = savePath("Export message CSV", "messages.csv");
        if (path == null) return;
        try {
            ViewerTools.exportCsv(current, path, options.columns(), options.selected());
            report("Saved " + path.getFileName());
        } catch (IOException | RuntimeException failure) {
            error("Could not export message CSV", failure);
        }
    }

    private void printPdf() {
        if (current == null || busy || viewerInputBlocked || view.isPrinting()) return;
        if (Printer.getDefaultPrinter() != null) {
            view.print(stage);
            return;
        }

        var session = current;
        var saveCopy = new ButtonType("Save PDF copy…", ButtonBar.ButtonData.OK_DONE);
        var dialog = new Alert(Alert.AlertType.INFORMATION,
                "Add a printer in your system settings, or save a copy of the open PDF.",
                saveCopy, ButtonType.CANCEL);
        dialog.initOwner(stage);
        dialog.setTitle("Print PDF");
        dialog.setHeaderText("No printer is configured");
        dialog.getDialogPane().getStylesheets().add(STYLE);
        if (showDialog(dialog).orElse(ButtonType.CANCEL) != saveCopy) return;

        var target = savePath("Save PDF copy", PdfNavigation.safeFileName(session.name));
        if (target == null) return;
        try {
            ViewerTools.savePdfCopy(session, target);
            report("Saved " + target.getFileName());
        } catch (IOException | RuntimeException failure) {
            error("Could not save PDF copy", failure);
        }
    }

    private CsvOptions csvOptions() {
        var selected = selectedMessage();
        var scope = new ComboBox<String>();
        scope.getItems().add("All messages in this PDF");
        if (selected != null) scope.getItems().add("Selected message");
        scope.getSelectionModel().selectFirst();
        var columns = new ArrayList<CheckBox>();
        for (String key : ViewerTools.CSV_FIELDS) {
            var box = new CheckBox(key);
            box.setSelected(true);
            columns.add(box);
        }
        var fields = new FlowPane(12, 10);
        fields.setPrefWrapLength(460);
        fields.getChildren().addAll(columns);
        var dialog = new Dialog<CsvOptions>();
        dialog.initOwner(stage);
        dialog.setTitle("Export message CSV");
        dialog.getDialogPane().getStylesheets().add(STYLE);
        dialog.getDialogPane().setContent(new VBox(14, scope, fields));
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        dialog.getDialogPane().lookupButton(ButtonType.OK).disableProperty().bind(
                javafx.beans.binding.Bindings.createBooleanBinding(
                        () -> columns.stream().noneMatch(CheckBox::isSelected),
                        columns.stream().map(CheckBox::selectedProperty).toArray(javafx.beans.Observable[]::new)));
        dialog.setResultConverter(button -> button != ButtonType.OK ? null : new CsvOptions(
                columns.stream().filter(CheckBox::isSelected).map(CheckBox::getText).toList(),
                scope.getSelectionModel().getSelectedIndex() == 1 ? selected : null));
        return showDialog(dialog).orElse(null);
    }

    private void browseXmp() {
        if (current == null || busy) return;
        var session = current;
        long token = ++request;
        setBusy(true);
        report("Reading original XMP streams…");
        Thread.ofVirtual().start(() -> {
            try {
                var result = ViewerXmp.collect(session);
                Platform.runLater(() -> {
                    if (token == request) {
                        setBusy(false);
                        xmpActions.showStreams(session, result);
                    }
                });
            } catch (IOException | RuntimeException failure) {
                Platform.runLater(() -> {
                    if (token == request) {
                        setBusy(false);
                        error("Could not read XMP streams", failure);
                    }
                });
            }
        });
    }

    private Path savePath(String title, String name) {
        var path = choosePath(title, name);
        if (path == null) return null;
        var target = path.toAbsolutePath().normalize();
        try {
            if (ViewerTools.isSourcePath(target, current)) {
                report("Choose a different filename to preserve the open PDF.");
                return null;
            }
        } catch (IOException error) {
            report(messageOf(error));
            return null;
        }
        return target;
    }

    private Stage showWindow(String title, Node content, int width, int height) {
        var popup = new Stage();
        popup.initOwner(stage);
        popup.setTitle(title);
        var root = styled(new BorderPane(content), "preview-window");
        var screens = Screen.getScreensForRectangle(stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight());
        var bounds = (screens.isEmpty() ? Screen.getPrimary() : screens.getFirst()).getVisualBounds();
        var scene = new Scene(root,
                Math.clamp(width, 1.0, Math.max(1.0, bounds.getWidth() - 64)),
                Math.clamp(height, 1.0, Math.max(1.0, bounds.getHeight() - 64)));
        scene.getStylesheets().add(STYLE);
        filterViewerInput(popup, scene);
        scene.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE && !viewerInputBlocked) {
                event.consume();
                popup.close();
            }
        });
        popup.setScene(scene);
        popup.show();
        return popup;
    }

    private void report(String message) {
        status.setText(message);
    }

    private void error(String title, Exception failure) {
        showError(title, messageOf(failure));
    }

    private void showError(String title, String message) {
        report(message);
        var alert = new Alert(Alert.AlertType.ERROR, message);
        alert.initOwner(stage);
        if (avoidNativeModality()) alert.initModality(Modality.NONE);
        alert.setTitle(title);
        alert.setHeaderText(title);
        alert.getDialogPane().getStylesheets().add(STYLE);
        alert.show();
    }

    private static String messageOf(Throwable error) {
        var actual = error.getCause() == null ? error : error.getCause();
        return actual.getLocalizedMessage() == null ? actual.getClass().getSimpleName() : actual.getLocalizedMessage();
    }

    private static String displaySentDate(String sent) {
        String value = sent.strip();
        return ISO_DATE_PREFIX.matcher(value).lookingAt() ? value.substring(0, 10) : value;
    }

    private static String messageFilterText(String title, String sender, String sent) {
        return title + " " + sender + " " + sent + " " + displaySentDate(sent);
    }

    private static boolean matches(String value, String query) {
        if (query == null || query.isBlank()) return true;
        String haystack = " " + value.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ") + " ";
        for (String word : query.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (!word.isBlank() && !haystack.contains(" " + word + " ")) return false;
        }
        return true;
    }

    private static MenuItem menu(String label, Runnable action) {
        var item = new MenuItem(label);
        item.setOnAction(event -> action.run());
        return item;
    }

    private static String viewerVersion() {
        try (var input = ViewerApplication.class.getResourceAsStream("viewer-build.properties")) {
            if (input != null) {
                var build = new Properties();
                build.load(input);
                String version = build.getProperty("version", "");
                if (!version.isBlank() && !version.startsWith("$")) return version;
            }
        } catch (IOException unavailable) {
            // An unpacked development run may not include filtered resources.
        }
        return "development";
    }

    private record NavigationRow(String title, String detail, MailNavigation.Message message,
                                 PdfNavigation.Asset asset, int page, Integer folder, List<String> route, boolean overview,
                                 String sender, String sent) {
        NavigationRow(String title, String detail, MailNavigation.Message message,
                      PdfNavigation.Asset asset, int page, Integer folder, List<String> route, boolean overview) {
            this(title, detail, message, asset, page, folder, route, overview,
                    message == null ? "" : message.from(), message == null ? "" : message.sent());
        }

        NavigationRow(String title, String detail, PdfNavigation.Asset asset, String sender, String sent) {
            this(title, String.join("   ", detail, sender, sent).strip(), null, asset, -1, null, List.of(), false,
                    sender, sent);
        }

        NavigationRow(String title, String detail, MailNavigation.Message message,
                      PdfNavigation.Asset asset, int page, Integer folder) {
            this(title, detail, message, asset, page, folder, List.of(), false);
        }

        NavigationRow(String title, String detail, MailNavigation.Message message,
                      PdfNavigation.Asset asset, int page, Integer folder, List<String> route) {
            this(title, detail, message, asset, page, folder, route, false);
        }
    }

    private record FileRow(String heading, PdfNavigation.Asset asset) {}

    private record PageTarget(Integer page, String name) {}

    private record FolderStep(ViewerSession parent, List<PdfNavigation.Asset> siblings, int index, int direction) {
        FolderStep advance() { return new FolderStep(parent, siblings, index + direction, direction); }
    }

    private record CsvOptions(List<String> columns, MailNavigation.Message selected) {}
}
