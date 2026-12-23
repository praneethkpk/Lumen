package dev.lumen.ui;

import dev.lumen.core.Hit;
import dev.lumen.core.IndexItem;
import dev.lumen.core.ItemKind;
import dev.lumen.platform.ShellIcons;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import dev.lumen.core.UsageStore;
import java.util.function.Supplier;
import java.util.Locale;

/**
 * One result row: icon or kind badge, title, subtitle, and the Enter action.
 *
 * <p>Real shell icons are extracted in the background ({@link ShellIcons}), so a row paints
 * its badge immediately and upgrades to the icon when it arrives. The cell is reused by
 * {@code ListView}, so a late callback checks that the row still shows the same result before
 * touching it.
 *
 */
public final class ResultCell extends ListCell<Hit> {
    private static final double ICON_SIZE = 24;
    private final Supplier<String> query;
    private final UsageStore usage;
    private final Label match = new Label();
    private final Label suffix = new Label();
    private final HBox root = new HBox(12);
    private final StackPane badge = new StackPane();
    private final Label badgeGlyph = new Label();
    private final ImageView icon = new ImageView();
    private final Label title = new Label();
    private final Label subtitle = new Label();
    private final Label action = new Label();
    private final HBox headline = new HBox(title, match, suffix);
    private final VBox text = new VBox(2, headline, subtitle);

    private final dev.lumen.providers.ClipboardProvider history;

    public ResultCell(Supplier<String> query, UsageStore usage) { this(query, usage, null); }

    ResultCell(Supplier<String> query, UsageStore usage, dev.lumen.providers.ClipboardProvider history) {
        this.history = history;
        this.query = query;
        this.usage = usage;
        // A result row never wraps. Let the list determine its width without
        // repeatedly measuring both labels to compute the preferred text width.
        text.setPrefWidth(0);
        text.setMaxWidth(Double.MAX_VALUE);
        root.prefWidthProperty().bind(widthProperty().subtract(2));
        root.setMinWidth(0);
        headline.setMinWidth(0);
        headline.setAlignment(Pos.CENTER_LEFT);
        suffix.setMinWidth(0);
        suffix.setPrefWidth(0);
        suffix.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(suffix, Priority.ALWAYS);
        match.setMinWidth(0);
        match.getStyleClass().addAll("item-title", "matched");
        suffix.getStyleClass().add("item-title");
        action.setMinWidth(Region.USE_PREF_SIZE);
        getStyleClass().add("result-cell");
        root.getStyleClass().add("result-row");
        root.setMinHeight(0);
        root.setMaxHeight(Double.MAX_VALUE);

        badge.getStyleClass().add("badge");
        badge.setMinSize(32, 32);
        badge.setPrefSize(32, 32);
        badge.setMaxSize(32, 32);
        badgeGlyph.getStyleClass().add("badge-glyph");
        icon.setFitWidth(ICON_SIZE);
        icon.setFitHeight(ICON_SIZE);
        icon.setPreserveRatio(true);
        icon.setSmooth(true);
        icon.setVisible(false);
        badge.getChildren().addAll(icon, badgeGlyph);

        title.getStyleClass().add("item-title");
        subtitle.getStyleClass().add("item-subtitle");
        action.getStyleClass().add("item-action");

        // Let long paths ellipsize instead of pushing the row wider than the window.
        text.setMinWidth(0);
        title.setMinWidth(0);
        title.setMaxWidth(Double.MAX_VALUE);
        subtitle.setMinWidth(0);
        subtitle.setMaxWidth(Double.MAX_VALUE);
        text.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(text, Priority.ALWAYS);

        root.setAlignment(Pos.CENTER_LEFT);
        root.setPadding(new Insets(0, 16, 0, 12));
        root.getChildren().addAll(badge, text, action);
        setGraphic(root);
        setOnDragDetected(event -> {
            Hit hit = getItem();
            if (isEmpty() || hit == null || getListView() == null
                    || getListView().getSelectionModel().getSelectedItem() != hit) return;
            var file = ResultDrag.dragFile(hit.item());
            if (file == null) return;
            var content = new javafx.scene.input.ClipboardContent();
            content.putFiles(java.util.List.of(file));
            startDragAndDrop(javafx.scene.input.TransferMode.COPY).setContent(content);
            event.consume();
        });
    }

    @Override
    protected void updateItem(Hit hit, boolean empty) {
        super.updateItem(hit, empty);

        if (empty || hit == null) {
            // Keep the cell subtree attached so new queries do not repeat CSS setup.
            root.setVisible(false);
            setAccessibleText(null);
            return;
        }

        root.setVisible(true);
        IndexItem item = hit.item();
        String raw = query.get().strip();
        String value = item.title();
        int start = matchStart(value, raw);
        title.setText(start < 0 ? value : value.substring(0, start));
        // Keep headline children stable across cell reuse. Changing managed state
        // invalidates the parent layout even when only the highlighted range moves.
        match.setText(start < 0 ? "" : value.substring(start, start + raw.length()));
        suffix.setText(start < 0 ? "" : value.substring(start + raw.length()));
        subtitle.setText(item.subtitle());
        boolean local = item.kind() == ItemKind.APP || item.kind() == ItemKind.FILE || item.kind() == ItemKind.FOLDER;
        String kind = switch (item.kind()) {
            case APP -> "App";
            case AI -> "AI";
            case CALC -> "Calculator";
            default -> item.kind().name().charAt(0) + item.kind().name().substring(1).toLowerCase(Locale.ROOT);
        };
        if (local && usage.isPinned(item.path())) kind = "Pinned";
        else if (local && raw.isEmpty() && usage.lastUsed(item.path()) > 0) kind = "Recent";
        action.setText(kind);
        setAccessibleText(value + ", " + kind + ", " + item.subtitle());

        Image ready = ShellIcons.cached(item);
        if (item.kind() == dev.lumen.core.ItemKind.CLIPBOARD && history != null) {
            byte[] bytes = history.thumbnail(item.path());
            if (bytes != null) ready = new Image(new java.io.ByteArrayInputStream(bytes));
        }
        if (ready != null) {
            showIcon(ready);
        } else {
            showBadge(item);
            ShellIcons.request(item, image -> {
                if (getItem() == hit) {
                    showIcon(image);
                }
            });
        }

        setGraphic(root);
    }

    static int matchStart(String text, String query) {
        if (query.isEmpty()) return -1;
        for (int i = 0; i <= text.length() - query.length(); i++) {
            if (text.regionMatches(true, i, query, 0, query.length())) return i;
        }
        return -1;
    }

    private void showIcon(Image image) {
        if (image == null) {
            return;
        }
        icon.setImage(image);
        icon.setVisible(true);
        badgeGlyph.setVisible(false);
        badgeClass("badge-icon");
    }

    private void badgeClass(String name) {
        var classes = badge.getStyleClass();
        if (classes.size() != 2 || !name.equals(classes.get(1))) classes.setAll("badge", name);
    }

    private void showBadge(IndexItem item) {
        icon.setImage(null);
        icon.setVisible(false);
        badgeGlyph.setVisible(true);
        badgeGlyph.setStyle(switch (item.kind()) {
            case AI, TERMINAL -> "";
            default -> "-fx-font-family: 'Segoe MDL2 Assets'; -fx-font-size: 16px;";
        });
        badgeGlyph.setText(glyph(item));
        badgeClass("badge-" + item.kind().name().toLowerCase(Locale.ROOT));
    }

    private static String glyph(IndexItem item) {
        return switch (item.kind()) {
            case APP -> "\uE71D";
            case FILE -> "\uE7C3";
            case FOLDER -> "\uE8B7";
            case CALC -> "\uE8EF";
            case WEB -> "\uE774";
            case WINDOW -> "\uE737";
            case CLIPBOARD -> "\uE77F";
            case COMMAND -> dev.lumen.providers.CommandProvider.find(item.path())
                    .map(dev.lumen.providers.CommandProvider.Command::icon)
                    .filter(code -> code.matches("[0-9A-F]{4}"))
                    .map(code -> String.valueOf((char)Integer.parseInt(code, 16))).orElse("\uE756");
            case TERMINAL -> ">_";
            case AI -> "✦";
        };
    }

    static String actionLabel(IndexItem item) {
        return switch (item.kind()) {
            case APP, FILE, FOLDER -> "Open";
            case CALC -> "Copy";
            case WEB -> "Search";
            case WINDOW -> "Switch";
            case CLIPBOARD -> "Paste";
            case COMMAND -> item.path().startsWith("snippet:") ? "Paste" : "Run";
            case TERMINAL -> "Open";
            case AI -> "Copy";
        };
    }

}
