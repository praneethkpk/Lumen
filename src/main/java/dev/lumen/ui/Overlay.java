package dev.lumen.ui;

import dev.lumen.core.Hit;
import dev.lumen.core.IndexItem;
import dev.lumen.core.SearchEngine;
import dev.lumen.core.SearchCoordinator;
import dev.lumen.core.UsageStore;
import dev.lumen.platform.WindowFocus;
import dev.lumen.config.Config;
import javafx.scene.control.Button;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.shape.SVGPath;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.util.Duration;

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
    private boolean composing, imePending;
    private Runnable rebuild = () -> {};
    private double dragX, dragY;
    private boolean moved;

    public void onRebuild(Runnable action) { rebuild = action; }

    private String monitor() { return bounds.getMinX() + "," + bounds.getMinY(); }

    private double[] placement() {
        double[] p = preferences.monitorPositions.get(monitor());
        return p != null && p.length == 3 ? p : null;
    }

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
    private final SearchEngine engine;
    private final SearchCoordinator coordinator;
    private boolean pendingSearch, firstBatch;
    private Boolean pendingReveal;
    private boolean manualSelection;
    private final UsageStore usage;
    private final IntSupplier indexSize;
    private final BooleanSupplier rebuilding;
    private final BooleanSupplier truncated;

    private final VBox shell = new VBox();
    private final TextField field = new TextField();
    private final ListView<Hit> list = new ListView<>();
    private final ToggleGroup categories = new ToggleGroup();
    private final HBox filters = new HBox(3);
    private final Label emptyTitle = new Label("No results");
    private final Label emptyHint = new Label("Try a different word or choose All.");
    private final Label resultCount = new Label();
    private final Label enterAction = new Label("Open");
    private final Button actionButton = new Button("Actions");
    private final Button previewButton = new Button("Preview");
    private HBox footer;
    private Config preferences = new Config();
    private Runnable settingsAction = () -> {};
    private boolean expanded;
    private static final List<String> SCOPES = List.of("", "apps", "files-only", "folders", "win", "cmd");
    private static final List<String> LABELS = List.of("All", "Apps", "Files", "Folders", "Windows", "Commands");

    private final ResultPreview preview = new ResultPreview();
    /** Results plus, when open, the action sheet beside them. */
    private final HBox body = new HBox(8);
    private final Label footerRight = new Label();
    private final Label errorBanner = new Label();
    private final PauseTransition errorTimer = new PauseTransition(Duration.seconds(4));

    private Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
    private StackPane root;
    private ActionMenu actionMenu;
    private final ResultLauncher launcher;
    private final ResultActions resultActions;
    private final Timeline foregroundPoll =
            new Timeline(new KeyFrame(Duration.millis(POLL_MS), e -> checkForeground()));
    private int awayTicks;

    public Overlay(Stage stage, SearchEngine engine, UsageStore usage, IntSupplier indexSize,
                   boolean hideOnFocusLoss) {
        this(stage, engine, usage, indexSize, () -> false, () -> false, hideOnFocusLoss);
    }

    public Overlay(Stage stage, SearchEngine engine, UsageStore usage, IntSupplier indexSize,
                   BooleanSupplier rebuilding, BooleanSupplier truncated, boolean hideOnFocusLoss) {
        this.stage = stage;
        this.engine = engine;
        this.coordinator = new SearchCoordinator(engine, Platform::runLater);
        this.usage = usage;
        this.indexSize = indexSize;
        this.rebuilding = rebuilding;
        this.truncated = truncated;
        preferences.hideOnFocusLoss = hideOnFocusLoss;
        this.launcher = new ResultLauncher(this::dismissForAction, this::show, this::showError,
                Overlay::copyToClipboard);
        launcher.acceptCalculation = engine::acceptCalculation;
        launcher.history = engine.clipboard();
        launcher.refreshHistory = () -> refresh(true);
        preview.history = launcher.history;
        this.resultActions = new ResultActions(launcher, path -> engine.rememberOpen(query(), path), usage);
    }

    public void setAliases(dev.lumen.providers.AliasProvider aliases) {
        launcher.aliases = aliases;
    }

    public void configure(Config config, Runnable settingsAction) {
        this.preferences = config;
        launcher.settings = config;
        this.settingsAction = settingsAction;
        if (root != null) updateAppearance();
    }

    public void updateAppearance() {
        Theme.apply(root, preferences.theme);
        field.setPromptText("Español".equals(preferences.language)
                ? "Buscar aplicaciones, archivos y comandos" : "Search apps, files and commands");
        var names = "Español".equals(preferences.language)
                ? List.of("Todo", "Apps", "Archivos", "Carpetas", "Ventanas", "Comandos") : LABELS;
        for (int i = 0; i < names.size(); i++)
            ((ToggleButton) categories.getToggles().get(i)).setText(names.get(i));
        stage.setOpacity(preferences.opacityPercent / 100.0);
        list.setFixedCellSize(preferences.rowHeight);
        updateVisibility();
        resize();
    }

    private static void visible(javafx.scene.Node node, boolean show) {
        node.setManaged(show);
        node.setVisible(show);
    }

    private void updateVisibility() {
        boolean show = expanded || !preferences.compactMode || !field.getText().isBlank() || scope() != 0;
        visible(filters, show);
        visible(body, show);
        visible(footer, show);
    }

    private int scope() {
        return Math.max(0, categories.getToggles().indexOf(categories.getSelectedToggle()));
    }

    private String query() {
        String prefix = SCOPES.get(scope());
        return prefix.isEmpty() ? field.getText() : prefix + " " + field.getText();
    }

    boolean completeExample() { return OverlayControls.completeExample(field, scope()); }

    void choose(int index) {
        categories.selectToggle(categories.getToggles().get(index));
        closeActions();
        field.requestFocus();
        refresh(true);
    }

    void settings() {
        dismissForAction();
        settingsAction.run();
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
            if (composing) return;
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
                if (preview.isShowing()) togglePreview();
                else if (!field.getText().isEmpty()) field.clear();
                else if (scope() != 0) choose(0);
                else hide();
                event.consume();
            }
        });

        stage.setScene(scene);
        updateAppearance();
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
        if (!preferences.hideOnFocusLoss) {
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


        field.getStyleClass().add("search-field");
        field.setPromptText("Search apps, files, windows and commands");
        field.setAccessibleText("Search Lumen");
        HBox.setHgrow(field, Priority.ALWAYS);
        Label clear = new Label("×");
        clear.getStyleClass().add("clear-button");
        clear.setVisible(false);
        clear.setOnMousePressed(event -> {
            field.clear();
            field.requestFocus();
            event.consume();
        });
        field.addEventFilter(javafx.scene.input.InputMethodEvent.INPUT_METHOD_TEXT_CHANGED, event -> {
            coordinator.cancel();
            pendingSearch = false;
            pendingReveal = null;
            composing = true;
            if (event.getComposed().isEmpty()) {
                // Let TextField commit the text before submitting a single query.
                Platform.runLater(() -> {
                    if (composing && !imePending) {
                        composing = false;
                        refresh(true);
                    }
                });
            }
            imePending = !event.getComposed().isEmpty();
        });
        field.textProperty().addListener((obs, old, value) -> {
            boolean hasText = value != null && !value.isEmpty();
            clear.setVisible(hasText);
            closeActions();
            clearError();
            if (!composing) refresh(true);
        });
        Button settings = new Button("\uE713");
        settings.getStyleClass().add("settings-button");
        settings.setAccessibleText("Settings");
        settings.setTooltip(new Tooltip("Settings   Ctrl+,"));
        settings.setFocusTraversable(false);
        settings.setOnAction(e -> settings());
        SVGPath lens = new SVGPath();
        lens.setContent("M 15 15 L 21 21 M 17.5 10 A 7.5 7.5 0 1 1 2.5 10 A 7.5 7.5 0 1 1 17.5 10");
        lens.getStyleClass().add("lens");
        HBox searchPill = new HBox(13, lens, field, clear, settings);
        searchPill.setOnMousePressed(e -> {
            if (e.isPrimaryButtonDown() && (e.getTarget() == searchPill || e.getTarget() == lens)) {
                dragX = e.getScreenX() - stage.getX();
                dragY = e.getScreenY() - stage.getY();
                moved = true;
            }
        });
        searchPill.setOnMouseDragged(e -> {
            if (!moved) return;
            stage.setX(e.getScreenX() - dragX);
            stage.setY(e.getScreenY() - dragY);
        });
        searchPill.setOnMouseReleased(e -> {
            if (!moved) return;
            moved = false;
            bounds = OverlayControls.activeScreen().getVisualBounds();
            double x = stage.getX() - bounds.getMinX(), y = stage.getY() - bounds.getMinY();
            if (y < 32) { x = (bounds.getWidth() - stage.getWidth()) / 2; y = 0; }
            preferences.monitorPositions.put(monitor(), new double[]{x, y, stage.getWidth() - 52});
            resize();
            preferences.save();
        });
        searchPill.setAlignment(Pos.CENTER_LEFT);
        searchPill.getStyleClass().add("search-pill");
        searchPill.setOnMouseClicked(e -> field.requestFocus());

        filters.getStyleClass().add("filters");
        filters.setAlignment(Pos.CENTER_LEFT);
        for (int i = 0; i < LABELS.size(); i++) {
            int index = i;
            ToggleButton tab = new ToggleButton(LABELS.get(i));
            tab.setToggleGroup(categories);
            tab.setFocusTraversable(false);
            tab.setTooltip(new Tooltip("Ctrl+" + (i + 1)));
            tab.setOnAction(e -> choose(index));
            filters.getChildren().add(tab);
        }
        categories.selectToggle(categories.getToggles().getFirst());
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        resultCount.getStyleClass().add("hint");
        filters.getChildren().addAll(gap, resultCount);
        field.focusedProperty().addListener((obs, was, focused) -> {
            if (focused) {
                if (!searchPill.getStyleClass().contains("focused")) {
                    searchPill.getStyleClass().add("focused");
                }
            } else {
                searchPill.getStyleClass().remove("focused");
            }
        });

        list.getStyleClass().add("result-list");
        list.setAccessibleText("Search results");
        list.setFocusTraversable(false);
        list.setFixedCellSize(preferences.rowHeight);
        list.setCellFactory(view -> new ResultCell(field::getText, usage, launcher.history));
        list.setPrefHeight(preferences.rowHeight);
        list.setMinHeight(0);
        list.setPlaceholder(OverlayControls.emptyState(emptyTitle, emptyHint));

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

        footer = OverlayControls.buildFooter(footerRight, enterAction, previewButton, actionButton,
                this::togglePreview, this::showActions);

        errorBanner.getStyleClass().add("error-banner");
        errorBanner.setMaxWidth(Double.MAX_VALUE);
        errorBanner.setWrapText(true);
        errorBanner.setManaged(false);
        errorBanner.setVisible(false);
        errorTimer.setOnFinished(e -> clearError());

        // The action sheet shares this row with the results instead of floating over them:
        // one layout owns both, so the stage can be sized to exactly what is on screen.
        body.setPadding(new Insets(10));
        body.setAlignment(Pos.TOP_LEFT);
        body.setFillHeight(false);
        HBox.setHgrow(list, Priority.ALWAYS);
        // The list must be able to give up width when the action sheet takes a column.
        list.setMinWidth(0);
        list.setMaxWidth(Double.MAX_VALUE);
        list.getSelectionModel().selectedItemProperty().addListener((obs, previous, selected) -> {
            if (javafx.application.Platform.isAccessibilityActive()) {
                field.setAccessibleHelp(selected == null ? "No selection"
                        : selected.item().title() + ", " + selected.item().kind() + ", " + selected.item().subtitle());
                field.notifyAccessibleAttributeChanged(javafx.scene.AccessibleAttribute.HELP);
            }
            if (preview.isShowing() && selected != null) preview.showPreview(selected);
            // Don't restyle both footer buttons during the transient reset between batches.
            if (selected == null && pendingSearch) return;
            enterAction.setText(selected == null ? "Open" : ResultCell.actionLabel(selected.item()));
            actionButton.setDisable(selected == null);
            previewButton.setDisable(selected == null);
        });
        body.getChildren().addAll(list, preview.getContainer());

        shell.getChildren().addAll(searchPill, filters, errorBanner, body, footer);
        StackPane container = new StackPane(shell);
        container.setAlignment(Pos.TOP_CENTER);
        StackPane.setMargin(shell, new Insets(26));

        field.addEventFilter(KeyEvent.KEY_TYPED, e -> {
            if (!composing && field.getText().isEmpty() && "?".equals(e.getCharacter())) {
                e.consume();
                settings();
            }
        });
        field.addEventFilter(KeyEvent.KEY_PRESSED, event -> OverlayControls.onKeyPressed(
                event, this, field, composing, body.isManaged(), SCOPES.size()));

        return container;
    }

    void togglePreview() {
        if (!body.isManaged() || (!preview.isShowing() && list.getSelectionModel().getSelectedItem() == null)) return;
        closeActions();
        if (preview.isShowing()) preview.hide();
        else preview.showPreview(list.getSelectionModel().getSelectedItem());
        previewButton.setText(preview.isShowing() ? "Hide preview" : "Preview");
        resize();
        field.requestFocus();
    }

    void expandResults() {
        expanded = true;
        updateVisibility();
        resize();
    }

    void requestRebuild() {
        rebuild.run();
        footerRight.setText("Updating index…");
    }

    void move(int delta) {
        int size = list.getItems().size();
        if (size == 0) {
            return;
        }
        int current = list.getSelectionModel().getSelectedIndex();
        int next = Math.floorMod(current + delta, size);
        manualSelection = true;
        list.getSelectionModel().select(next);
        if (list.getItems().size() * preferences.rowHeight > list.getHeight()) list.scrollTo(next);
    }

    void activate(boolean reveal) {
        if (!body.isManaged()) return;
        if (pendingSearch && list.getItems().isEmpty()) {
            pendingReveal = reveal;
            return;
        }
        Hit hit = list.getSelectionModel().getSelectedItem();
        if (hit == null) {
            return;
        }

        IndexItem item = hit.item();
        if (reveal && !item.path().startsWith("shell:AppsFolder") && switch (item.kind()) {
            case APP, FILE, FOLDER -> true;
            default -> false;
        }) {
            launcher.reveal(item.path());
            return;
        }
        resultActions.forItem(item).stream().findFirst().ifPresent(action -> action.handler().run());
    }

    // ---- actions -------------------------------------------------------

    void showActions() {
        if (!body.isManaged()) return;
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

        preview.hide();
        previewButton.setText("Preview");
        resize();
    }

    private void closeActions() {
        if (actionMenu == null) return;
        body.getChildren().remove(actionMenu);
        actionMenu = null;
        resize();
    }

    /** Wraps an action so running it always dismisses the sheet first. */
    private ActionMenu.Action dismissThen(ActionMenu.Action action) {
        return new ActionMenu.Action(action.label(), action.hint(), () -> {
            closeActions();
            action.handler().run();
            if (stage.isShowing()) refresh(false);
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
        if (composing) return;
        // FX delivery runs after this turn clears the previous Enter target.
        coordinator.submit(query(), update -> {
            pendingSearch = !update.complete();
            if (firstBatch || !list.getItems().equals(update.hits())) applyResults(update.hits(), update.intent());
            firstBatch = false;
            if (!stage.isShowing() && field.getText().isEmpty()) {
                root.applyCss();
                root.layout();
            }
            if (pendingReveal != null && !update.hits().isEmpty()) {
                boolean reveal = pendingReveal;
                pendingReveal = null;
                activate(reveal);
            }
        });
        updateVisibility();
        pendingSearch = firstBatch = true;
        pendingReveal = null;
        if (resetSelection) {
            manualSelection = false;
            list.getItems().clear();

            emptyTitle.setText("Searching…");
            emptyHint.setText("");
            resultCount.setText("");
            footerRight.setText("Searching…");
        }
    }

    private void applyResults(List<Hit> hits, dev.lumen.core.FileIntent intent) {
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

        if (hits.isEmpty()) {
            actionButton.setDisable(true);
            previewButton.setDisable(true);
            enterAction.setText("Open");
            emptyTitle.setText(field.getText().isBlank() ? "Start typing to search" : "No results");
            emptyHint.setText(scope() == 0 ? "Press ? in an empty search bar for shortcuts."
                    : "Press Ctrl 1 to search all categories.");
        }
        resultCount.setText(hits.size() + (hits.size() == 1 ? " result" : " results"));
        if (!list.getItems().equals(hits)) list.getItems().setAll(hits);
        if (!hits.isEmpty()) {
            list.getSelectionModel().select(target);
            if (list.getItems().size() > MAX_VISIBLE_ROWS) list.scrollTo(target);
        } else {
            preview.hide();
        }

        footerRight.setText(OverlayControls.indexed(indexSize.getAsInt())
                + (rebuilding.getAsBoolean() ? " · Updating" : truncated.getAsBoolean() ? " · Limit reached" : ""));
        OverlayControls.describe(field, footerRight, hits, scope(), intent, emptyHint);
        if (!preview.isShowing()) previewButton.setText("Preview");
        resize();
    }

    private final PauseTransition idleDelay = new PauseTransition(Duration.seconds(10));
    private volatile long activity;

    public void scheduleIdle() {
        if (stage.isShowing()) return;
        long ticket = ++activity;
        idleDelay.setOnFinished(event -> {
            if (!preferences.releaseIdleMemory || activity != ticket || javafx.stage.Window.getWindows().stream().anyMatch(javafx.stage.Window::isShowing))
                return;
            if (rebuilding.getAsBoolean()) { scheduleIdle(); return; }
            engine.idleDisk(true);
            Thread.ofPlatform().daemon().name("lumen-idle").start(() -> {
                if (activity != ticket) return;
                // Trim first, then touch the live index during collection and warmup.
                dev.lumen.platform.IdleMemory.release();
                if (activity != ticket) return;
                System.gc();
                if (activity == ticket) engine.warmLocal();
                // Rebuild quick access while hidden. Never replay a previous query.
                Platform.runLater(() -> {
                    if (activity != ticket || stage.isShowing()) return;
                    categories.selectToggle(categories.getToggles().getFirst());
                    if (field.getText().isEmpty()) refresh(true);
                    else field.clear();
                    root.applyCss();
                    root.layout();
                });
            });
        });
        idleDelay.playFromStart();
    }

    public void shutdown() {
        activity++;
        idleDelay.stop();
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
            bounds = OverlayControls.activeScreen().getVisualBounds();
            resize();
        }
    }

    private void resize() {
        double[] p = placement();
        double width = Math.min(p == null ? preferences.overlayWidth : Math.clamp(p[2], 640, 1100),
                bounds.getWidth() - 60);
        shell.setPrefWidth(width);
        int rows = Math.min(list.getItems().size(), MAX_VISIBLE_ROWS);
        double height = rows == 0 ? 100 : rows * preferences.rowHeight;
        list.setPrefHeight(Math.min(height, Math.max(preferences.rowHeight, bounds.getHeight() - 240)));
        if (!stage.isShowing()) return;
        stage.setWidth(width + 52);
        stage.setHeight(Math.min(bounds.getHeight(), Math.ceil(root.prefHeight(width + 52))));
        if (p == null) {
            OverlayControls.centerHorizontally(stage, bounds);
            OverlayControls.positionVertically(stage, bounds, preferences.verticalPercent);
        } else {
            stage.setX(bounds.getMinX() + Math.max(0, Math.min(p[0], bounds.getWidth() - stage.getWidth())));
            stage.setY(bounds.getMinY() + Math.max(0, Math.min(p[1], bounds.getHeight() - stage.getHeight())));
        }
    }

    public void show() {
        activity++;
        idleDelay.stop();
        engine.idleDisk(false);
        long traceStart = System.nanoTime();
        awayTicks = 0;

        // Already on screen but behind another window: raise it instead of toggling it away.
        if (stage.isShowing()) {
            takeForeground();
            field.requestFocus();
            startForegroundPoll();
            return;
        }

        launcher.previous = dev.lumen.platform.DesktopActions.foreground();
        bounds = OverlayControls.activeScreen().getVisualBounds();
        expanded = false;
        categories.selectToggle(categories.getToggles().getFirst());
        if (field.getText().isEmpty()) refresh(true);
        else field.clear();
        updateAppearance();

        stage.show();
        if (!preferences.reduceMotion) {
            var fade = new javafx.animation.FadeTransition(Duration.millis(85), shell);
            fade.setFromValue(0.85);
            fade.setToValue(1);
            fade.play();
        }
        stage.toFront();
        stage.requestFocus();
        // The stage now has a real width, so this sizes the overlay to its content; before
        // show() the preferred height is computed against a not-yet-known width.
        resize();
        field.requestFocus();
        takeForeground();

        startForegroundPoll();

        System.out.printf("[show] %.2f ms (visible, foreground=%s)%n",
                (System.nanoTime() - traceStart) / 1_000_000.0, WindowFocus.isForeground());
    }

    private void startForegroundPoll() {
        if (preferences.hideOnFocusLoss) {
            foregroundPoll.playFromStart();
        }
    }

    private void dismissForAction() {
        // Release focus before showing a confirmation or sending Ctrl+V to another app.
        hide();
    }

    public void hide() {
        composing = imePending = false;
        coordinator.cancel();
        pendingSearch = false;
        pendingReveal = null;
        foregroundPoll.stop();
        awayTicks = 0;
        stage.hide();
        scheduleIdle();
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

}
