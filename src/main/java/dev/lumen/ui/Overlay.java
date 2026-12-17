package dev.lumen.ui;

import dev.lumen.core.Hit;
import dev.lumen.core.IndexItem;
import dev.lumen.core.QueryCompletions;
import dev.lumen.core.SearchEngine;
import dev.lumen.core.SearchCoordinator;
import dev.lumen.core.UsageStore;
import dev.lumen.platform.WindowFocus;
import dev.lumen.ui.ResultPreview;
import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.ScaleTransition;
import javafx.animation.Timeline;
import javafx.animation.TranslateTransition;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.effect.BoxBlur;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.util.Duration;

import javax.imageio.ImageIO;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.Robot;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

/**
 * The search overlay: a borderless, always-on-top panel that is shown and hidden by the
 * global hotkey.
 *
 * <p>Kept in one class on purpose — it owns the whole interaction model (keyboard
 * navigation, activation, dismissal) and splitting it would only add indirection.
 */
public final class Overlay {

    private static final double WIDTH = 760;
    private static final double ROW_HEIGHT = 56;
    private static final int MAX_VISIBLE_ROWS = 8;

    /**
     * How often the native foreground window is checked while the overlay is visible.
     * JavaFX's {@code isFocused()} cannot be trusted for this (it reports true while
     * Windows keeps another app in front), so the real answer has to be polled.
     */
    private static final int POLL_MS = 200;

    /**
     * Ticks the overlay may stay out of the foreground before it hides. 3 × 200 ms is long
     * enough to ride out a fast Alt+Tab back or a menu opening, and short enough that the
     * window never sits on top of an app the user is trying to use.
     */
    private static final int AWAY_TICKS_BEFORE_HIDE = 3;

    private final Stage stage;
    private final SearchCoordinator coordinator;
    private boolean pendingSearch;
    private Boolean pendingReveal;
    private boolean manualSelection;
    private final UsageStore usage;
    private final IntSupplier indexSize;
    private final BooleanSupplier rebuilding;
    private final BooleanSupplier truncated;

    private static final int MAX_SUGGESTIONS = 5;

    private final VBox shell = new VBox(6);
    private final TextField field = new TextField();
    private final ListView<Hit> list = new ListView<>();
    private final ListView<QueryCompletions.Completion> suggestionsList = new ListView<>();
    private final PauseTransition suggestionsDelay = new PauseTransition(Duration.millis(150));
    private final ResultPreview preview = new ResultPreview();
    /** Results plus, when open, the action sheet beside them. */
    private final HBox body = new HBox(8);
    private final Label footerRight = new Label();
    private final Label errorBanner = new Label();
    private final PauseTransition errorTimer = new PauseTransition(Duration.seconds(4));

    /** Blurred screenshot of the desktop, sitting under the translucent shell. */
    private final ImageView backdrop = new ImageView();
    private final Pane backdropLayer = new Pane();
    private final Rectangle backdropClip = new Rectangle();
    private Robot robot;

    private StackPane root;
    private ActionMenu actionMenu;
    private final ResultLauncher launcher;
    private final ResultActions resultActions;
    private final Timeline foregroundPoll =
            new Timeline(new KeyFrame(Duration.millis(POLL_MS), e -> checkForeground()));
    private final boolean hideOnFocusLoss;
    private int awayTicks;

    public Overlay(Stage stage, SearchEngine engine, UsageStore usage, IntSupplier indexSize,
                   boolean hideOnFocusLoss) {
        this(stage, engine, usage, indexSize, () -> false, () -> false, hideOnFocusLoss);
    }

    public Overlay(Stage stage, SearchEngine engine, UsageStore usage, IntSupplier indexSize,
                   BooleanSupplier rebuilding, BooleanSupplier truncated, boolean hideOnFocusLoss) {
        this.stage = stage;
        this.coordinator = new SearchCoordinator(engine, Platform::runLater);
        this.usage = usage;
        this.indexSize = indexSize;
        this.rebuilding = rebuilding;
        this.truncated = truncated;
        this.hideOnFocusLoss = hideOnFocusLoss;
        this.launcher = new ResultLauncher(this::dismissForAction, this::show, this::showError,
                Overlay::copyToClipboard);
        this.resultActions = new ResultActions(launcher, path -> engine.rememberOpen(field.getText(), path), usage);
    }

    public void install() {
        stage.initStyle(StageStyle.TRANSPARENT);
        stage.setAlwaysOnTop(true);
        stage.setResizable(false);
        stage.setTitle("Lumen");
        java.net.URL icon = getClass().getResource("/lumen.png");
        if (icon != null) {
            stage.getIcons().add(new javafx.scene.image.Image(icon.toExternalForm()));
        }

        StackPane built = buildRoot();
        root = built;
        Scene scene = new Scene(built, WIDTH + 52, 160, Color.TRANSPARENT);
        scene.getStylesheets().add(getClass().getResource("/styles.css").toExternalForm());
        // Belt and braces: nothing behind the card may paint, so the stage stays a
        // transparent sheet with only the glass panel drawn on it.
        built.setStyle("-fx-background-color: transparent;");
        scene.setFill(Color.TRANSPARENT);

        scene.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            // The action sheet owns the keyboard while it is open: Esc backs out of the
            // sheet, not out of the launcher.
            if (actionMenu != null) {
                if (actionMenu.handleKey(event)) {
                    event.consume();
                    return;
                }
                if (event.getCode() == KeyCode.LEFT) {
                    closeActions();
                    event.consume();
                    return;
                }
            }
            if (event.getCode() == KeyCode.ESCAPE) {
                if (field.getText().isEmpty()) {
                    hide();
                } else {
                    field.clear();
                }
                event.consume();
            }
        });

        stage.setScene(scene);
        foregroundPoll.setCycleCount(Animation.INDEFINITE);
        foregroundPoll.setDelay(Duration.ZERO);
    }

    /**
     * Hides the overlay when Windows no longer gives it the foreground.
     *
     * <p>This deliberately does not use {@code stage.focusedProperty()}: JavaFX reports the
     * stage as focused while Windows keeps another app in front, which left the overlay
     * visible, always-on-top and unable to receive input — the app underneath could not be
     * reached without minimising. The native foreground window is the only reliable signal.
     */
    private void checkForeground() {
        if (!stage.isShowing()) {
            foregroundPoll.stop();
            return;
        }
        if (!hideOnFocusLoss) {
            awayTicks = 0;
            return;
        }
        if (WindowFocus.isForeground()) {
            if (awayTicks > 0) {
                System.out.println("[focus] foreground regained after "
                        + awayTicks * POLL_MS + " ms");
            }
            awayTicks = 0;
            return;
        }

        awayTicks++;
        if (awayTicks == 1) {
            System.out.println("[focus] left the foreground (foreground=\""
                    + WindowFocus.foregroundTitle() + "\")");
        }
        if (awayTicks >= AWAY_TICKS_BEFORE_HIDE) {
            System.out.println("[focus] stayed away for " + awayTicks * POLL_MS
                    + " ms; hiding");
            hide();
        }
    }

    private StackPane buildRoot() {
        shell.getStyleClass().add("shell");
        shell.setPrefWidth(WIDTH);
        // The shell is a card, not a full-window surface: never let the StackPane stretch
        // it to the stage's size (that also keeps the stage sized to the content).
        shell.setMaxWidth(Region.USE_PREF_SIZE);
        shell.setMaxHeight(Region.USE_PREF_SIZE);
        shell.setPadding(new Insets(16, 16, 12, 16));

        field.getStyleClass().add("search-field");
        field.setPromptText("Search apps, files, or ask anything…");
        HBox.setHgrow(field, Priority.ALWAYS);
        Label clear = new Label("×");
        clear.getStyleClass().add("clear-button");
        clear.setVisible(false);
        clear.setManaged(false);
        clear.setOnMousePressed(event -> {
            field.clear();
            field.requestFocus();
            event.consume();
        });
        field.textProperty().addListener((obs, old, value) -> {
            boolean hasText = value != null && !value.isEmpty();
            clear.setVisible(hasText);
            clear.setManaged(hasText);
            closeActions();
            clearError();
            refresh(true);
        });
        suggestionsList.getStyleClass().add("suggestions-list");
        suggestionsList.setFocusTraversable(false);
        suggestionsList.setFixedCellSize(34);
        suggestionsList.setCellFactory(view -> new SuggestionCell());
        suggestionsList.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY) {
                acceptSuggestion();
            }
        });

        Label keycap = new Label("ESC");
        keycap.getStyleClass().add("kbd");
        keycap.setAlignment(Pos.CENTER);

        Region glyph = magnifier();

        // The search bar is one pill: the magnifier and the Esc keycap float inside it so
        // the text field reads as a single control rather than three stacked widgets.
        StackPane searchPill = new StackPane(field, glyph, clear, keycap);
        searchPill.getStyleClass().add("search-pill");
        searchPill.setMinHeight(48);
        searchPill.setPrefHeight(48);
        searchPill.setMaxHeight(48);
        StackPane.setAlignment(glyph, Pos.CENTER_LEFT);
        StackPane.setMargin(glyph, new Insets(0, 0, 0, 15));
        StackPane.setAlignment(clear, Pos.CENTER_RIGHT);
        StackPane.setMargin(clear, new Insets(0, 56, 0, 0));
        StackPane.setAlignment(keycap, Pos.CENTER_RIGHT);
        StackPane.setMargin(keycap, new Insets(0, 10, 0, 0));
        field.focusedProperty().addListener((obs, was, focused) -> {
            if (focused) {
                if (!searchPill.getStyleClass().contains("focused")) {
                    searchPill.getStyleClass().add("focused");
                }
            } else {
                searchPill.getStyleClass().remove("focused");
            }
        });

        Region divider = new Region();
        divider.getStyleClass().add("divider");
        divider.setMinHeight(1);
        divider.setMaxHeight(1);

        list.getStyleClass().add("result-list");
        list.setFocusTraversable(false);
        // Cells vary in height: the first row of each group carries a header above it.
        list.setCellFactory(view -> new ResultCell());
        list.setPlaceholder(emptyState());

        list.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2) {
                activate(event.isControlDown());
            }
        });
        // Keep typing possible after clicking a row.
        list.setOnMousePressed(event -> {
            manualSelection = true;
            Platform.runLater(field::requestFocus);
        });

        HBox footer = buildFooter();

        errorBanner.getStyleClass().add("error-banner");
        errorBanner.setMaxWidth(Double.MAX_VALUE);
        errorBanner.setWrapText(true);
        errorBanner.setManaged(false);
        errorBanner.setVisible(false);
        errorTimer.setOnFinished(e -> clearError());

        // The action sheet shares this row with the results instead of floating over them:
        // one layout owns both, so the stage can be sized to exactly what is on screen.
        body.setAlignment(Pos.TOP_LEFT);
        body.setFillHeight(false);
        HBox.setHgrow(list, Priority.ALWAYS);
        // The list must be able to give up width when the action sheet takes a column.
        list.setMinWidth(0);
        list.setMaxWidth(Double.MAX_VALUE);
        list.getSelectionModel().selectedItemProperty().addListener((obs, previous, selected) -> {
            if (preview.isShowing() && selected != null) preview.showPreview(selected);
        });
        body.getChildren().addAll(list, preview.getContainer());

        shell.getChildren().addAll(searchPill, divider, errorBanner, suggestionsList, body, footer);

        // A frosted layer under the panel: the desktop is captured before the stage is
        // shown, blurred, and clipped to the shell's rounded shape. If capture fails the
        // shell's own translucent fill still reads as glass.
        backdrop.setPreserveRatio(false);
        backdrop.setSmooth(true);
        backdrop.setOpacity(0.55);
        backdrop.setMouseTransparent(true);
        backdrop.setEffect(new BoxBlur(40, 40, 2));

        // The blur spills past the card's edges, so it lives inside a clipped layer that is
        // unmanaged (it must never influence the stage size) and positioned in syncBackdrop().
        backdropLayer.getChildren().add(backdrop);
        backdropLayer.setClip(backdropClip);
        backdropLayer.setMouseTransparent(true);
        backdropLayer.setManaged(false);

        StackPane container = new StackPane(backdropLayer, shell);
        container.setPadding(Insets.EMPTY);
        container.setAlignment(Pos.TOP_CENTER);
        StackPane.setMargin(shell, new Insets(26));

        field.addEventFilter(KeyEvent.KEY_PRESSED, this::onKeyPressed);

        return container;
    }

    private HBox buildFooter() {
        HBox navigate = hint("↑↓", "navigate");
        HBox open = hint("↵", "open");
        HBox actions = hint("Ctrl+K", "actions");
        HBox close = hint("Esc", "close");

        footerRight.getStyleClass().add("footer-count");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox footer = new HBox(12, navigate, open, actions, close, spacer, footerRight);
        footer.setAlignment(Pos.CENTER_LEFT);
        footer.getStyleClass().add("footer");
        return footer;
    }

    private static HBox hint(String key, String label) {
        Label keycap = new Label(key);
        keycap.getStyleClass().add("kbd");
        Label text = new Label(label);
        text.getStyleClass().add("hint");
        HBox box = new HBox(5, keycap, text);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    private static Region magnifier() {
        Canvas canvas = new Canvas(20, 20);
        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.setStroke(Color.web("#a9afb8"));
        gc.setLineWidth(1.7);
        gc.strokeOval(2.5, 2.5, 11, 11);
        gc.strokeLine(12.5, 12.5, 17.5, 17.5);

        StackPane wrapper = new StackPane(canvas);
        wrapper.setMinWidth(20);
        wrapper.setMaxWidth(20);
        return wrapper;
    }

    private static VBox emptyState() {
        Label title = new Label("No results");
        title.getStyleClass().add("empty");
        Label hint = new Label("Try an app name, a file, or “cmd settings”.");
        hint.getStyleClass().add("empty-hint");
        VBox box = new VBox(2, title, hint);
        box.setAlignment(Pos.CENTER);
        box.setPadding(new Insets(18, 0, 10, 0));
        return box;
    }

    private void onKeyPressed(KeyEvent event) {
        if (event.isControlDown() && event.getCode() == KeyCode.K) {
            showActions();
            event.consume();
            return;
        }
        switch (event.getCode()) {
            case DOWN -> {
                move(1);
                event.consume();
            }
            case UP -> {
                move(-1);
                event.consume();
            }
            case RIGHT -> {
                // Only take the arrow at the end of the query; otherwise it is a caret move.
                if (field.getCaretPosition() >= field.getText().length()) {
                    showActions();
                    event.consume();
                }
            }
            case TAB -> {
                if (event.isAltDown()) {
                    // Alt+Tab is the Windows task switcher combo; never consume it here.
                    break;
                }
                if (event.isControlDown()) {
                    // Ctrl+Tab toggles preview
                    if (preview.isShowing()) {
                        preview.hide();
                    } else {
                        Hit hit = list.getSelectionModel().getSelectedItem();
                        if (hit != null) {
                            preview.showPreview(hit);
                        }
                    }
                } else {
                    move(event.isShiftDown() ? -1 : 1);
                }
                event.consume();
            }
            case ENTER -> {
                activate(event.isControlDown());
                event.consume();
            }
            case ESCAPE -> event.consume(); // the scene-level filter does the work
            default -> {
            }
        }
    }

    private void move(int delta) {
        int size = list.getItems().size();
        if (size == 0) {
            return;
        }
        int current = list.getSelectionModel().getSelectedIndex();
        int next = Math.floorMod(current + delta, size);
        manualSelection = true;
        list.getSelectionModel().select(next);
        list.scrollTo(next);
    }

    private void activate(boolean reveal) {
        if (pendingSearch && list.getItems().isEmpty()) {
            pendingReveal = reveal;
            return;
        }
        Hit hit = list.getSelectionModel().getSelectedItem();
        if (hit == null) {
            return;
        }

        IndexItem item = hit.item();
        if (reveal && switch (item.kind()) {
            case APP, FILE, FOLDER -> true;
            default -> false;
        }) {
            launcher.reveal(item.path());
            return;
        }
        resultActions.forItem(item).stream().findFirst().ifPresent(action -> action.handler().run());
    }

    // ---- actions -------------------------------------------------------

    private void showActions() {
        if (actionMenu != null) {
            closeActions();
            return;
        }
        Hit hit = list.getSelectionModel().getSelectedItem();
        if (hit == null) {
            return;
        }

        List<ActionMenu.Action> actions = resultActions.forItem(hit.item()).stream()
                .map(this::dismissThen)
                .toList();
        if (actions.isEmpty()) {
            return;
        }

        ActionMenu menu = new ActionMenu(hit.item().title(), actions, this::closeActions);
        menu.setMaxHeight(Region.USE_PREF_SIZE);
        actionMenu = menu;
        body.getChildren().add(menu);

        // Animate action menu: slide up + fade in (140ms)
        menu.setOpacity(0);
        menu.setTranslateY(20);
        var fade = new FadeTransition(Duration.millis(140), menu);
        fade.setFromValue(0);
        fade.setToValue(1);
        var slide = new TranslateTransition(Duration.millis(140), menu);
        slide.setFromY(20);
        slide.setToY(0);
        slide.setInterpolator(Interpolator.SPLINE(0.2, 0.8, 0.2, 1));
        fade.play();
        slide.play();

        Platform.runLater(() -> {
            if (stage.isShowing()) {
                resize();
            }
        });
        System.out.println("[actions] opened for " + hit.item().title());
    }

    private void closeActions() {
        if (actionMenu == null) {
            return;
        }
        // Animate action menu close: slide down + fade out (100ms)
        var fade = new FadeTransition(Duration.millis(100), actionMenu);
        fade.setFromValue(1);
        fade.setToValue(0);
        var slide = new TranslateTransition(Duration.millis(100), actionMenu);
        slide.setFromY(0);
        slide.setToY(12);
        slide.setInterpolator(Interpolator.EASE_IN);
        fade.setOnFinished(e -> {
            body.getChildren().remove(actionMenu);
            actionMenu = null;
            Platform.runLater(() -> {
                if (stage.isShowing()) {
                    resize();
                }
            });
        });
        fade.play();
        slide.play();
    }

    /** Wraps an action so running it always dismisses the sheet first. */
    private ActionMenu.Action dismissThen(ActionMenu.Action action) {
        return new ActionMenu.Action(action.label(), action.hint(), () -> {
            closeActions();
            action.handler().run();
        });
    }

    // ---- inline feedback -----------------------------------------------

    private void showError(String message) {
        System.err.println("[launch] " + message);
        errorBanner.setText(message);
        errorBanner.setManaged(true);
        errorBanner.setVisible(true);
        errorTimer.playFromStart();
        resize();
    }

    private void clearError() {
        errorTimer.stop();
        if (!errorBanner.isVisible()) {
            return;
        }
        errorBanner.setManaged(false);
        errorBanner.setVisible(false);
        resize();
    }

    private static void copyToClipboard(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
    }

    private void refresh(boolean resetSelection) {
        pendingSearch = true;
        pendingReveal = null;
        if (resetSelection) {
            manualSelection = false;
            // A fast Enter must never launch the preceding query's result.
            list.getItems().clear();
            updateSuggestionsVisibility(false);
            footerRight.setText("Searching…");
        }
        coordinator.submit(field.getText(), update -> {
            pendingSearch = !update.complete();
            if (!list.getItems().equals(update.hits()) || update.complete()) applyResults(update.hits());
            if (pendingReveal != null && !update.hits().isEmpty()) {
                boolean reveal = pendingReveal;
                pendingReveal = null;
                activate(reveal);
            }
        });
    }

    private void applyResults(List<Hit> hits) {
        Hit selected = list.getSelectionModel().getSelectedItem();
        int target = 0;
        if ((manualSelection || actionMenu != null) && selected != null) {
            String selectedId = selected.id();
            for (int i = 0; i < hits.size(); i++) {
                if (hits.get(i).id().equals(selectedId)) {
                    target = i;
                    break;
                }
            }
        }

        // Show suggestions when there are no results
        boolean hasResults = !hits.isEmpty();
        if (hasResults) {
            hideSuggestions();
            updateSuggestionsVisibility(false);
        } else {
            showSuggestions();
            updateSuggestionsVisibility(true);
        }

        if (!list.getItems().equals(hits)) list.getItems().setAll(hits);
        if (!hits.isEmpty()) {
            list.getSelectionModel().select(target);
            list.scrollTo(target);
        } else {
            preview.hide();
        }

        StringBuilder status = new StringBuilder();
        String query = field.getText();
        if (query != null && !query.isBlank()) {
            status.append(hits.size()).append(" result");
            if (hits.size() != 1) {
                status.append('s');
            }
            status.append(" · ");
        }
        status.append(String.format("%,d indexed", indexSize.getAsInt()));
        if (truncated.getAsBoolean()) {
            status.append(" · truncated");
        }
        if (rebuilding.getAsBoolean()) {
            status.append(" · indexing…");
        }
        footerRight.setText(status.toString());
        resize();
    }

    private void showSuggestions() {
        String query = field.getText();
        if (query == null || query.isEmpty()) {
            suggestionsList.getItems().setAll(QueryCompletions.suggest(""));
        } else {
            suggestionsList.getItems().setAll(QueryCompletions.suggest(query));
        }
        suggestionsList.getSelectionModel().select(0);
    }

    private void hideSuggestions() {
        suggestionsList.getItems().clear();
    }

    private void updateSuggestionsVisibility(boolean show) {
        suggestionsList.setVisible(show);
        suggestionsList.setManaged(show);
    }

    private void acceptSuggestion() {
        QueryCompletions.Completion selected = suggestionsList.getSelectionModel().getSelectedItem();
        if (selected != null) {
            field.setText(selected.suggestion());
            hideSuggestions();
        }
    }

    public void shutdown() {
        coordinator.close();
        preview.hide();
    }

    public void refreshIfVisible() {
        if (stage.isShowing()) {
            refresh(false);
        }
    }

    /** True once the stage and its scene exist, so a self-test can report on the UI. */
    public boolean isReady() {
        return root != null && stage.getScene() != null;
    }

    /** Re-centers and re-sizes after a monitor is added, removed or its DPI changes. */
    public void onDisplayChange() {
        if (stage.isShowing()) {
            resize();
        }
    }

    private void resize() {
        // Every caller that needs a size runs while the window is on screen; sizing a hidden
        // stage only fights the size it will be given on show().
        if (!stage.isShowing()) {
            return;
        }
        int rows = Math.min(list.getItems().size(), MAX_VISIBLE_ROWS);
        int headers = 0;
        if (rows > 0) {
            Object previousKind = null;
            for (int i = 0; i < rows; i++) {
                Object kind = list.getItems().get(i).item().kind();
                if (kind != previousKind) {
                    headers++;
                    previousKind = kind;
                }
            }
        }
        double height = rows == 0 ? 60
                : rows * ROW_HEIGHT + headers * ResultCell.HEADER_HEIGHT + 4;

        list.setMinHeight(height);
        list.setPrefHeight(height);
        list.setMaxHeight(height);

        // A non-resizable transparent stage keeps the size its scene was constructed with
        // when sizeToScene() runs, so the height is applied from the live content instead.
        // Without this the window stays one row tall and later results scroll out of sight.
        stage.sizeToScene();
        stage.setHeight(root.prefHeight(stage.getWidth()));

        Rectangle2D bounds = activeScreen().getVisualBounds();
        centerHorizontally(bounds);
        positionVertically(bounds);
        syncBackdrop();
    }

    /** Blurs and blits the desktop underneath the panel, clipped to the shell's radius. */
    private void captureBackdrop() {
        Rectangle2D screen = activeScreen().getBounds();
        try {
            if (robot == null) {
                robot = new Robot();
            }
            BufferedImage shot = robot.createScreenCapture(new java.awt.Rectangle(
                    (int) Math.round(screen.getMinX()),
                    (int) Math.round(screen.getMinY()),
                    (int) Math.round(screen.getWidth()),
                    (int) Math.round(screen.getHeight())));
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            ImageIO.write(shot, "png", png);
            backdrop.setImage(new Image(new ByteArrayInputStream(png.toByteArray())));
            backdrop.setVisible(true);
        } catch (Throwable e) {
            // Headless, a locked desktop or a denied capture: the shell's own translucent
            // fill is still a usable glass surface.
            backdrop.setImage(null);
            backdrop.setVisible(false);
        }
    }

    /** Keeps the blurred screenshot aligned with the desktop as the panel moves and grows. */
    private void syncBackdrop() {
        if (root != null) {
            root.applyCss();
            root.layout();
        }
        Bounds shellBounds = shell.getBoundsInParent();
        if (root != null) {
            // The clipped layer is unmanaged, so it is sized by hand to the scene.
            backdropLayer.resizeRelocate(0, 0, root.getWidth(), root.getHeight());
        }
        if (shellBounds.getWidth() > 0 && shellBounds.getHeight() > 0) {
            backdropClip.setX(shellBounds.getMinX());
            backdropClip.setY(shellBounds.getMinY());
            backdropClip.setWidth(shellBounds.getWidth());
            backdropClip.setHeight(shellBounds.getHeight());
            backdropClip.setArcWidth(56);
            backdropClip.setArcHeight(56);
        }
        if (backdrop.getImage() != null && root != null) {
            // Crop the screenshot to exactly the window's on-screen rect, so the blurred
            // pixels line up with the desktop behind the card at any size or position.
            Rectangle2D screen = activeScreen().getBounds();
            Image image = backdrop.getImage();
            double scaleX = image.getWidth() / Math.max(1, screen.getWidth());
            double scaleY = image.getHeight() / Math.max(1, screen.getHeight());
            double vx = (stage.getX() - screen.getMinX()) * scaleX;
            double vy = (stage.getY() - screen.getMinY()) * scaleY;
            double vw = Math.min(image.getWidth() - vx, root.getWidth() * scaleX);
            double vh = Math.min(image.getHeight() - vy, root.getHeight() * scaleY);
            if (vw <= 0 || vh <= 0) {
                return;
            }
            backdrop.setViewport(new Rectangle2D(Math.max(0, vx), Math.max(0, vy), vw, vh));
            backdrop.setFitWidth(root.getWidth());
            backdrop.setFitHeight(root.getHeight());
            backdrop.setLayoutX(0);
            backdrop.setLayoutY(0);
        }
    }

    public void show() {
        long traceStart = System.nanoTime();
        awayTicks = 0;

        // Already on screen but behind another window: raise it instead of toggling it away.
        if (stage.isShowing()) {
            takeForeground();
            field.requestFocus();
            startForegroundPoll();
            return;
        }

        if (field.getText().isEmpty()) refresh(true);
        else field.clear();
        captureBackdrop();

        stage.show();
        stage.toFront();
        stage.requestFocus();
        // The stage now has a real width, so this sizes the overlay to its content; before
        // show() the preferred height is computed against a not-yet-known width.
        resize();
        field.requestFocus();
        takeForeground();

        // Show animation: rise out of a soft blur — fade, a short slide and a hair of
        // scale, on the reference site's quick 0.23/1/0.32/1 curve.
        shell.setOpacity(0);
        shell.setTranslateY(10);
        shell.setScaleX(0.985);
        shell.setScaleY(0.985);
        var fade = new FadeTransition(Duration.millis(160), shell);
        fade.setFromValue(0);
        fade.setToValue(1);
        var slide = new TranslateTransition(Duration.millis(160), shell);
        slide.setFromY(10);
        slide.setToY(0);
        slide.setInterpolator(Interpolator.SPLINE(0.23, 1, 0.32, 1));
        var grow = new ScaleTransition(Duration.millis(160), shell);
        grow.setFromX(0.985);
        grow.setFromY(0.985);
        grow.setToX(1);
        grow.setToY(1);
        grow.setInterpolator(Interpolator.SPLINE(0.23, 1, 0.32, 1));
        fade.play();
        slide.play();
        grow.play();

        startForegroundPoll();

        System.out.printf("[show] %.2f ms (visible, foreground=%s)%n",
                (System.nanoTime() - traceStart) / 1_000_000.0, WindowFocus.isForeground());
    }

    private void startForegroundPoll() {
        if (hideOnFocusLoss) {
            foregroundPoll.playFromStart();
        }
    }

    private void dismissForAction() {
        // Release focus before showing a confirmation or sending Ctrl+V to another app.
        stage.hide();
        hide();
    }

    public void hide() {
        coordinator.cancel();
        pendingSearch = false;
        pendingReveal = null;
        foregroundPoll.stop();
        awayTicks = 0;
        if (stage.isShowing()) {
            // Hide animation: fade out + a short lift (110ms).
            var fade = new FadeTransition(Duration.millis(110), shell);
            fade.setFromValue(1);
            fade.setToValue(0);
            var slide = new TranslateTransition(Duration.millis(110), shell);
            slide.setFromY(0);
            slide.setToY(-6);
            slide.setInterpolator(Interpolator.EASE_OUT);
            fade.setOnFinished(e -> stage.hide());
            fade.play();
            slide.play();
        }
        // Clear the transient UI after the window is gone, so closing the sheet cannot
        // trigger a visible re-layout on the way out.
        closeActions();
        clearError();
        preview.hide();
    }

    /**
     * Hotkey behaviour: hide only when Windows says the overlay owns the foreground. If it
     * is visible but behind something, bring it forward — otherwise the first press looks
     * like it did nothing and the second one closes a window the user cannot see.
     */
    public void toggle() {
        if (stage.isShowing() && WindowFocus.isForeground()) {
            hide();
        } else {
            show();
        }
    }

    /**
     * Activation can be refused by Windows, and it can also land a few milliseconds late.
     * JavaFX's {@code isFocused()} is optimistic right after {@code show()}, so the native
     * foreground window is the only trustworthy answer.
     */
    private void takeForeground() {
        WindowFocus.claim();
        if (WindowFocus.isForeground()) {
            return;
        }
        stage.requestFocus();
        field.requestFocus();
        claimWithRetries(0);
    }

    private void claimWithRetries(int attempt) {
        long[] delays = {60, 150, 300};
        if (attempt >= delays.length) {
            // A visible, always-on-top window that cannot take input would sit in front of
            // the app the user is trying to use. Hide it and say why in the log.
            System.out.println("[focus] could not take the foreground after retries (foreground=\""
                    + WindowFocus.foregroundTitle() + "\"); hiding");
            hide();
            return;
        }
        PauseTransition retry = new PauseTransition(Duration.millis(delays[attempt]));
        retry.setOnFinished(e -> {
            if (!stage.isShowing()) {
                return;
            }
            if (WindowFocus.isForeground()) {
                return;
            }
            boolean raised = WindowFocus.claim();
            field.requestFocus();
            System.out.println("[focus] retry " + (attempt + 1) + "/" + delays.length + " "
                    + (raised ? "ok" : "refused")
                    + ", foreground=\"" + WindowFocus.foregroundTitle() + "\"");
            if (WindowFocus.isForeground()) {
                return;
            }
            claimWithRetries(attempt + 1);
        });
        retry.play();
    }

    public boolean isShowing() {
        return stage.isShowing();
    }

    private void centerHorizontally(Rectangle2D bounds) {
        stage.setX(bounds.getMinX() + (bounds.getWidth() - stage.getWidth()) / 2.0);
    }

    private void positionVertically(Rectangle2D bounds) {
        double preferred = bounds.getMinY() + bounds.getHeight() * 0.18;
        // Keep the whole panel on screen when a long result list makes it tall.
        double highest = bounds.getMaxY() - stage.getHeight();
        stage.setY(Math.max(bounds.getMinY(), Math.min(preferred, highest)));
    }

    private static Screen activeScreen() {
        Screen primary = Screen.getPrimary();
        try {
            Point pointer = MouseInfo.getPointerInfo().getLocation();
            for (Screen screen : Screen.getScreensForRectangle(pointer.x, pointer.y, 1, 1)) {
                return screen;
            }
        } catch (RuntimeException e) {
            // Headless or a transient AWT failure: fall back to the primary display.
        }
        return primary;
    }
}
