package eapdf.viewer;

import static eapdf.viewer.ViewerSession.rootOf;
import static eapdf.viewer.ViewerUi.button;
import static eapdf.viewer.ViewerUi.group;
import static eapdf.viewer.ViewerUi.iconButton;
import static eapdf.viewer.ViewerUi.rowIsVisible;
import static eapdf.viewer.ViewerUi.spacer;
import static eapdf.viewer.ViewerUi.styled;
import static eapdf.viewer.ViewerUi.toggle;

import com.dlsc.pdfviewfx.PDFView;
import java.io.IOException;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.collections.ListChangeListener;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

final class ViewerSearchPane extends VBox {
    private static final int SEARCH_RESULT_HEIGHT = 68;

    @FunctionalInterface
    interface HitOpener {
        void open(ViewerSession root, String query, ViewerSearch.Hit hit);
    }

    private final PDFView view;
    private final ContinuousReader viewport;
    private final Supplier<ViewerSession> currentSession;
    private final BooleanSupplier busy;
    private final HitOpener openHit;
    private final BiConsumer<String, Exception> reportError;

    private volatile long searchRequest;
    private boolean archiveSearchRunning;
    private volatile long documentSearchRequest;
    private ListView<ViewerSearch.Hit> archiveHitList;
    private ViewerSession archiveHitRoot;
    private String archiveHitQuery;

    private final TextField search = styled(new TextField(), "search-field");
    private final Label searchCount = styled(new Label(), "search-count");
    private final ComboBox<String> searchScope = new ComboBox<>();
    private final Button findAction = button("Find", "Start or cancel PDF search", this::runSearch);
    private final VBox searchBar = styled(new VBox(7), "viewer-search");
    private final VBox archiveResults = styled(new VBox(6), "collection-results");
    private final Button searchToggle = button("Search", "Search PDFs (Ctrl+F)", this::open);

    ViewerSearchPane(PDFView view, ContinuousReader viewport, Supplier<ViewerSession> currentSession,
                     BooleanSupplier busy, HitOpener openHit, BiConsumer<String, Exception> reportError) {
        super(8);
        this.view = view;
        this.viewport = viewport;
        this.currentSession = currentSession;
        this.busy = busy;
        this.openHit = openHit;
        this.reportError = reportError;

        searchToggle.setGraphic(ViewerGlyph.icon("search", 17));
        getStyleClass().add("search-panel");
        getChildren().addAll(searchHeading(), searchBar, archiveResults);
        managedProperty().bind(visibleProperty());
        setMinSize(0, 0);
        setPrefWidth(580);
        setMaxWidth(580);
        setMaxHeight(Region.USE_PREF_SIZE);
        archiveResults.setMinSize(0, 0);
        VBox.setVgrow(archiveResults, Priority.ALWAYS);
        searchBar.setMinHeight(Region.USE_PREF_SIZE);
        search.setPromptText("Find in this PDF…");
        search.setAccessibleText("PDF search");
        search.setOnAction(event -> {
            if ("This PDF".equals(searchScope.getValue()) && search.getText().equals(view.getSearchText())) selectSearchHit(1);
            else runSearch();
        });
        search.setMinWidth(90);
        search.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(search, Priority.ALWAYS);
        findAction.setMinWidth(82);
        findAction.setPrefWidth(82);
        findAction.setMaxWidth(82);
        searchScope.getItems().addAll("This PDF", "All files");
        searchScope.getSelectionModel().selectFirst();
        searchScope.setAccessibleText("Search scope");
        searchScope.valueProperty().addListener((obs, before, value) -> {
            stopArchiveSearch();
            clearDocumentSearch();
            clearArchiveResults();
            searchCount.setText("");
        });
        var searchControls = new HBox(8, searchScope, search, findAction,
                button("‹", "Previous search hit", () -> selectSearchHit(-1)),
                button("›", "Next search hit", () -> selectSearchHit(1)));
        searchControls.setAlignment(Pos.CENTER_LEFT);
        searchCount.setMinWidth(0);
        searchCount.setMaxWidth(Double.MAX_VALUE);
        searchBar.getChildren().setAll(searchControls, searchCount);
        search.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (archiveHitList == null || event.isAltDown() || event.isControlDown() || event.isMetaDown()) return;
            if (event.getCode() == KeyCode.DOWN || event.getCode() == KeyCode.UP) {
                activateArchiveResult(event.getCode() == KeyCode.DOWN ? 0 : archiveHitList.getItems().size() - 1);
                event.consume();
            }
        });
        view.getSearchResults().addListener((ListChangeListener<PDFView.SearchResult>) change -> updateSearchCount());
        view.selectedSearchResultProperty().addListener((obs, before, after) -> updateSearchCount());
        showSearch(false);
    }

    Button openButton() {
        return searchToggle;
    }

    void open() {
        if (currentSession.get() == null) return;
        showSearch(true);
        search.requestFocus();
    }

    void dismiss() {
        showSearch(false);
        searchToggle.requestFocus();
    }

    void reset() {
        search.clear();
        showSearch(false);
    }

    void highlight(String query) {
        if (!query.isBlank() && !query.equals(view.getSearchText())) searchThisPdf(query);
    }

    private HBox searchHeading() {
        var dismiss = styled(button("×", "Close search", this::dismiss), "icon-button");
        iconButton(dismiss, "close");
        return styled(group(styled(new Label("Search"), "sidebar-title"), spacer(), dismiss), "search-panel-heading");
    }

    private void showSearch(boolean visible) {
        setVisible(visible);
        if (!visible) {
            stopArchiveSearch();
            clearDocumentSearch();
            clearArchiveResults();
            searchCount.setText("");
        }
    }

    private void runSearch() {
        if (archiveSearchRunning) {
            stopArchiveSearch();
            searchCount.setText("Search canceled");
            return;
        }
        var query = search.getText().strip();
        if ("All files".equals(searchScope.getValue()) && !query.isEmpty()) {
            clearArchiveResults();
            runArchiveSearch(query);
            return;
        }
        searchThisPdf(query);
    }

    private void searchThisPdf(String query) {
        clearDocumentSearch();
        if (query.isEmpty() || !(view.getDocument() instanceof PDFView.SearchableDocument document)) return;
        long token = ++documentSearchRequest;
        var session = currentSession.get();
        view.setSearchText(query);
        boolean reportMatches = "This PDF".equals(searchScope.getValue());
        if (reportMatches) searchCount.setText("Searching…");
        Thread.ofVirtual().start(() -> {
            try {
                var results = document instanceof ViewerRenderingDocument renderer && session != null
                        ? renderer.search(session, query, () -> token != documentSearchRequest)
                        : document.getSearchResults(query);
                Platform.runLater(() -> {
                    if (token != documentSearchRequest) return;
                    view.getSearchResults().setAll(results);
                    viewport.setSearchResults(results, null);
                    updateSearchCount();
                });
            } catch (IOException | RuntimeException failure) {
                Platform.runLater(() -> {
                    if (token == documentSearchRequest && reportMatches) searchCount.setText("Could not search this PDF");
                });
            }
        });
    }

    void clearDocumentSearch() {
        documentSearchRequest++;
        view.setSearchText(null);
        view.setSelectedSearchResult(null);
        view.getSearchResults().clear();
        viewport.setSearchResults(List.of(), null);
    }

    private void selectSearchHit(int step) {
        if ("All files".equals(searchScope.getValue())) {
            moveArchiveResult(step);
            return;
        }
        var hits = view.getSearchResults();
        if (hits.isEmpty()) return;
        int old = hits.indexOf(view.getSelectedSearchResult());
        int nextHit = old < 0 ? (step < 0 ? hits.size() - 1 : 0) : Math.floorMod(old + step, hits.size());
        var selected = hits.get(nextHit);
        view.setSelectedSearchResult(selected);
        viewport.setSearchResults(hits, selected);
        viewport.revealSearchResult(selected);
    }

    private void updateSearchCount() {
        if (!"This PDF".equals(searchScope.getValue())) return;
        var hits = view.getSearchResults();
        if (hits.isEmpty()) {
            searchCount.setText(search.getText().isBlank() ? "" : "0 hits");
        } else {
            int index = hits.indexOf(view.getSelectedSearchResult());
            searchCount.setText((index < 0 ? "" : (index + 1) + " of ") + hits.size() + " hits");
        }
    }

    private void runArchiveSearch(String query) {
        var root = rootOf(currentSession.get());
        if (root == null) return;
        long token = ++searchRequest;
        archiveSearchRunning = true;
        findAction.setText("Cancel");
        searchCount.setText("Searching…");
        Thread.ofVirtual().start(() -> {
            try {
                var indexed = EmbeddedTextSearch.search(root, query, () -> token != searchRequest);
                var hits = indexed.isPresent() ? indexed.get() : ViewerSearch.search(root, query, () -> token != searchRequest, name ->
                        Platform.runLater(() -> {
                            if (token == searchRequest) searchCount.setText("Searching " + name + "…");
                        }));
                Platform.runLater(() -> {
                    if (token != searchRequest) return;
                    stopArchiveSearch();
                    searchCount.setText(hits.size() + (hits.size() == 1 ? " result" : " results"));
                    if (!hits.isEmpty()) showArchiveHits(root, query, hits);
                });
            } catch (IOException | RuntimeException failure) {
                Platform.runLater(() -> {
                    if (token == searchRequest) {
                        stopArchiveSearch();
                        reportError.accept("Could not search all files", failure);
                    }
                });
            }
        });
    }

    private void stopArchiveSearch() {
        searchRequest++;
        archiveSearchRunning = false;
        findAction.setText("Find");
    }

    private void showArchiveHits(ViewerSession root, String query, List<ViewerSearch.Hit> hits) {
        var result = styled(new ListView<ViewerSearch.Hit>(), "sidebar-list", "archive-hit-list");
        archiveHitList = result;
        archiveHitRoot = root;
        archiveHitQuery = query;
        result.getItems().setAll(hits);
        result.setAccessibleText("Search results");
        result.setMinSize(0, 0);
        result.setFixedCellSize(SEARCH_RESULT_HEIGHT);
        result.setPrefHeight((double) SEARCH_RESULT_HEIGHT * hits.size() + 2);
        result.setCellFactory(ignored -> new ListCell<>() {
            private final Label title = styled(new Label(), "message-title");
            private final Label snippet = styled(new Label(), "message-detail");
            private final VBox row = new VBox(4, title, snippet);

            {
                setPrefWidth(0);
                title.setMinWidth(0);
                snippet.setMinWidth(0);
                snippet.setWrapText(true);
                snippet.setMaxHeight(34);
                row.setMinWidth(0);
                row.prefWidthProperty().bind(Bindings.max(0, widthProperty().subtract(23)));
                setOnMouseClicked(event -> {
                    if (!isEmpty() && event.getButton() == MouseButton.PRIMARY && event.isStillSincePress()) {
                        activateArchiveResult(getIndex());
                        event.consume();
                    }
                });
            }

            @Override
            protected void updateItem(ViewerSearch.Hit hit, boolean empty) {
                super.updateItem(hit, empty);
                if (empty || hit == null) {
                    setGraphic(null);
                    setAccessibleText(null);
                } else {
                    var name = hit.path().isEmpty() ? root.name : hit.path().getLast().replaceFirst("^<\\d+>", "");
                    title.setText(name + " · Page " + (hit.page() + 1));
                    snippet.setText(hit.snippet());
                    setAccessibleText(title.getText() + ". " + hit.snippet());
                    setGraphic(row);
                }
            }
        });
        result.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.isAltDown() || event.isControlDown() || event.isMetaDown()) return;
            switch (event.getCode()) {
                case UP, DOWN -> moveArchiveResult(event.getCode() == KeyCode.DOWN ? 1 : -1);
                case ENTER, SPACE -> activateArchiveResult(result.getSelectionModel().getSelectedIndex());
                default -> { return; }
            }
            event.consume();
        });
        VBox.setVgrow(result, Priority.ALWAYS);
        archiveResults.getChildren().setAll(result);
        toggle(archiveResults, true);
    }

    private void moveArchiveResult(int direction) {
        var list = archiveHitList;
        if (list == null || list.getItems().isEmpty()) return;
        int selected = list.getSelectionModel().getSelectedIndex();
        activateArchiveResult(selected < 0 ? direction > 0 ? 0 : list.getItems().size() - 1 : selected + direction);
    }

    private void activateArchiveResult(int index) {
        var list = archiveHitList;
        if (busy.getAsBoolean() || list == null || index < 0 || index >= list.getItems().size()) return;
        list.getSelectionModel().select(index);
        list.getFocusModel().focus(index);
        if (!rowIsVisible(list, ".list-cell", index)) list.scrollTo(index);
        list.requestFocus();
        openHit.open(archiveHitRoot, archiveHitQuery, list.getItems().get(index));
    }

    private void clearArchiveResults() {
        archiveHitList = null;
        archiveHitRoot = null;
        archiveHitQuery = null;
        archiveResults.getChildren().clear();
        toggle(archiveResults, false);
    }
}
