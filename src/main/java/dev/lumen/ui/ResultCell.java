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

import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

/**
 * One result row: icon or kind badge, title, subtitle, and the Enter action.
 *
 * <p>Real shell icons are extracted in the background ({@link ShellIcons}), so a row paints
 * its badge immediately and upgrades to the icon when it arrives. The cell is reused by
 * {@code ListView}, so a late callback checks that the row still shows the same result before
 * touching it.
 *
 * <p>The first row of each kind also carries its group header above the row. The cell grows
 * by {@link #HEADER_HEIGHT} to make room, so the list uses variable-height cells instead of
 * a fixed row stride.
 */
public final class ResultCell extends ListCell<Hit> {

    private static final double ICON_SIZE = 22;
    static final double HEADER_HEIGHT = 30;

    private final HBox root = new HBox(12);
    private final StackPane badge = new StackPane();
    private final Label badgeGlyph = new Label();
    private final ImageView icon = new ImageView();
    private final Label title = new Label();
    private final Label subtitle = new Label();
    private final Label action = new Label();
    private final VBox text = new VBox(2, title, subtitle);

    public ResultCell() {
        getStyleClass().add("result-cell");
        root.getStyleClass().add("result-row");
        root.setMinHeight(56);
        root.setPrefHeight(56);
        root.setMaxHeight(56);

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

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.NEVER);

        root.setAlignment(Pos.CENTER_LEFT);
        root.setPadding(new Insets(0, 12, 0, 4));
        root.getChildren().addAll(badge, text, spacer, action);

        setGraphic(root);
    }

    @Override
    protected void updateItem(Hit hit, boolean empty) {
        super.updateItem(hit, empty);

        if (empty || hit == null) {
            setGraphic(null);
            return;
        }

        IndexItem item = hit.item();
        title.setText(item.title());
        subtitle.setText(item.subtitle());
        action.setText(actionLabel(item));

        Image ready = ShellIcons.cached(item);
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

        ItemKind currentKind = item.kind();
        List<Hit> items = getListView() == null ? List.of() : getListView().getItems();
        int index = getIndex();
        boolean firstOfGroup = index <= 0 || index >= items.size()
                || items.get(index - 1).item().kind() != currentKind;

        if (firstOfGroup) {
            HBox header = createGroupHeader(currentKind, groupCount(items, index, currentKind));
            header.getStyleClass().add("result-group-header-wrapper");
            VBox container = new VBox(0, header, root);
            setGraphic(container);
        } else {
            setGraphic(root);
        }
    }

    private static int groupCount(List<Hit> items, int index, ItemKind kind) {
        int start = index;
        while (start > 0 && items.get(start - 1).item().kind() == kind) {
            start--;
        }
        int end = index;
        while (end + 1 < items.size() && items.get(end + 1).item().kind() == kind) {
            end++;
        }
        return end - start + 1;
    }

    private HBox createGroupHeader(ItemKind kind, int count) {
        HBox header = new HBox(12);
        header.getStyleClass().add("result-group-header");
        header.setAlignment(Pos.CENTER_LEFT);
        header.setMinHeight(HEADER_HEIGHT);
        header.setPrefHeight(HEADER_HEIGHT);
        header.setMaxHeight(HEADER_HEIGHT);
        Label label = new Label(headerLabel(kind, count));
        label.getStyleClass().add("result-group-label");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        header.getChildren().addAll(label, spacer);
        header.setPadding(new Insets(8, 14, 2, 14));

        return header;
    }

    private void showIcon(Image image) {
        if (image == null) {
            return;
        }
        icon.setImage(image);
        icon.setVisible(true);
        badgeGlyph.setVisible(false);
        badge.getStyleClass().setAll("badge", "badge-icon");
    }

    private void showBadge(IndexItem item) {
        icon.setImage(null);
        icon.setVisible(false);
        badgeGlyph.setVisible(true);
        badgeGlyph.setText(glyph(item));
        badge.getStyleClass().setAll("badge",
                "badge-" + item.kind().name().toLowerCase(Locale.ROOT));
    }

    private static String glyph(IndexItem item) {
        return switch (item.kind()) {
            case APP -> "▶";
            case FILE -> "▤";
            case FOLDER -> "▸";
            case CALC -> "=";
            case WEB -> "↗";
            case WINDOW -> "▣";
            case CLIPBOARD -> "⎘";
            case COMMAND -> "⚡";
            case TERMINAL -> "⌘";
            case AI -> "✦";
        };
    }

    private static String actionLabel(IndexItem item) {
        return switch (item.kind()) {
            case APP, FILE, FOLDER -> "open";
            case CALC -> "copy";
            case WEB -> "search";
            case WINDOW -> "switch";
            case CLIPBOARD -> "paste";
            case COMMAND -> "run";
            case TERMINAL -> "open";
            case AI -> "copy";
        };
    }

    private static String headerLabel(ItemKind kind, int count) {
        String name;
        switch (kind) {
            case APP -> name = "Apps";
            case FILE -> name = "Files";
            case FOLDER -> name = "Folders";
            case WINDOW -> name = "Windows";
            case WEB -> name = "Web";
            case CALC -> name = "Calculator";
            case CLIPBOARD -> name = "Clipboard";
            case COMMAND -> name = "Commands";
            case TERMINAL -> name = "Terminals";
            default -> name = kind.name().toLowerCase(Locale.ROOT);
        }
        if (count > 0 && kind != ItemKind.WEB && kind != ItemKind.CALC) {
            name += " (" + count + ")";
        }
        return name;
    }
}