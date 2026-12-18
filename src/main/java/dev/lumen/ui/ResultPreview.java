package dev.lumen.ui;

import dev.lumen.core.Hit;
import dev.lumen.core.IndexItem;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Preview pane for search results - shows file content, window info, etc.
 * Activated with Ctrl+Tab when result is selected.
 */
public final class ResultPreview {

    private final VBox container = new VBox();
    private final HBox header = new HBox(12);
    private final javafx.scene.image.ImageView icon = new javafx.scene.image.ImageView();
    private final Label titleLabel = new Label();
    private final Label subtitleLabel = new Label();
    private final TextArea contentArea = new TextArea();
    private final Region divider = new Region();

    private boolean showing = false;

    public ResultPreview() {
        setupUI();
    }

    private void setupUI() {
        container.getStyleClass().add("result-preview");
        container.setMinWidth(0);
        container.setMaxWidth(380);
        container.setPrefWidth(320);
        container.setMaxHeight(365);
        container.setFillWidth(true);

        divider.getStyleClass().add("preview-divider");
        divider.setMinWidth(1);
        divider.setMaxWidth(1);
        divider.setMinHeight(1);
        divider.setMaxHeight(1);
        HBox.setHgrow(container, Priority.ALWAYS);

        // Header
        header.getStyleClass().add("preview-header");
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(10, 14, 10, 14));

        titleLabel.getStyleClass().add("preview-title");
        titleLabel.setWrapText(false);
        titleLabel.setMaxWidth(280);

        subtitleLabel.getStyleClass().add("preview-subtitle");
        subtitleLabel.setWrapText(false);
        subtitleLabel.setMaxWidth(280);

        VBox headerText = new VBox(2, titleLabel, subtitleLabel);
        headerText.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(headerText, Priority.ALWAYS);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        icon.setFitWidth(28);
        icon.setFitHeight(28);
        icon.managedProperty().bind(icon.imageProperty().isNotNull());
        header.getChildren().addAll(icon, headerText, spacer);

        // Content area
        contentArea.getStyleClass().add("preview-content");
        contentArea.setEditable(false);
        contentArea.setWrapText(true);
        contentArea.setFocusTraversable(false);
        contentArea.setFont(Font.font("Cascadia Mono", 11));
        contentArea.setPrefHeight(200);
        contentArea.setMaxHeight(300);

        thumbnail.setFitWidth(262);
        thumbnail.setFitHeight(128);
        thumbnail.setPreserveRatio(true);
        thumbnail.setManaged(false);
        thumbnail.setVisible(false);
        contentArea.setMinHeight(54);
        contentArea.setPrefHeight(185);
        VBox.setVgrow(contentArea, Priority.ALWAYS);
        container.getChildren().addAll(header, thumbnail, contentArea);
        container.setManaged(false);
        container.setVisible(false);
    }

    public VBox getContainer() {
        return container;
    }

    private final javafx.scene.image.ImageView thumbnail = new javafx.scene.image.ImageView();

    private static javafx.scene.image.Image thumbnail(IndexItem item) {
        if (item.kind() != dev.lumen.core.ItemKind.FILE ||
                !item.path().toLowerCase(java.util.Locale.ROOT).matches(".*\\.(png|jpe?g|bmp)$")) return null;
        try {
            Path file = Path.of(item.path());
            if (!Files.isRegularFile(file) || Files.size(file) > 12_000_000) return null;
            try (var input = Files.newInputStream(file)) {
                var image = new javafx.scene.image.Image(input, 524, 256, true, true);
                return image.isError() ? null : image;
            }
        } catch (IOException | RuntimeException ex) {
            return null;
        }
    }

    dev.lumen.providers.ClipboardProvider history;
    private Thread pending;
    private long generation;

    private void cancelPending() {
        generation++;
        thumbnail.setImage(null);
        thumbnail.setVisible(false);
        thumbnail.setManaged(false);
        if (pending != null) pending.interrupt();
        pending = null;
    }

    public void showPreview(Hit hit) {
        if (hit == null) {
            hide();
            return;
        }

        IndexItem item = hit.item();
        icon.setImage(null);
        if (dev.lumen.platform.ShellIcons.supports(item.kind())) {
            icon.setUserData(item);
            dev.lumen.platform.ShellIcons.request(item, image -> {
                if (icon.getUserData() == item) icon.setImage(image);
            });
        } else icon.setUserData(null);
        titleLabel.setText(item.title());
        subtitleLabel.setText(item.subtitle());

        cancelPending();
        long request = generation;
        if (item.kind() == dev.lumen.core.ItemKind.CLIPBOARD && item.path().startsWith("\0bitmap:")) {
            byte[] bytes = history == null ? null : history.thumbnail(item.path());
            if (bytes != null) {
                thumbnail.setImage(new javafx.scene.image.Image(new java.io.ByteArrayInputStream(bytes)));
                thumbnail.setManaged(true);
                thumbnail.setVisible(true);
            }
            contentArea.setText("Clipboard image · Enter pastes the original bitmap");
        } else if (hit.snippet() != null) {
            String snippet = hit.snippet();
            contentArea.setText(snippet);
            int start = snippet.indexOf('【');
            int end = snippet.indexOf('】', start);
            if (start >= 0 && end > start) contentArea.selectRange(start + 1, end);
        } else {
            contentArea.setText("Loading…");
            pending = Thread.startVirtualThread(() -> {
                String result;
                try {
                    result = generatePreview(item);
                } catch (RuntimeException ex) {
                    result = "Preview unavailable";
                }
                String text = result;
                var image = thumbnail(item);
                if (!Thread.currentThread().isInterrupted()) {
                    javafx.application.Platform.runLater(() -> {
                        if (generation != request) return;
                        thumbnail.setImage(image);
                        thumbnail.setManaged(image != null);
                        thumbnail.setVisible(image != null);
                        contentArea.setText(text);
                    });
                }
            });

        }
        if (!showing) {
            container.setManaged(true);
            container.setVisible(true);
            showing = true;

        }
    }

    public void hide() {
        cancelPending();
        contentArea.clear();
        if (showing) {
            container.setManaged(false);
            container.setVisible(false);
            showing = false;
        }
    }

    public boolean isShowing() {
        return showing;
    }

    private String generatePreview(IndexItem item) {
        return switch (item.kind()) {
            case FILE, FOLDER -> generateFilePreview(item.path());
            case APP -> generateAppPreview(item);
            case WINDOW -> generateWindowPreview(item);
            case CLIPBOARD -> generateClipboardPreview(item);
            case CALC -> generateCalcPreview(item);
            case WEB -> "Web search: " + item.path();
            case COMMAND -> "Command: " + item.title();
            case TERMINAL -> "Terminal: " + item.title();
            case AI -> item.path();
        };
    }

    private String generateFilePreview(String pathStr) {
        StringBuilder sb = new StringBuilder();
        try {
            Path path = Paths.get(pathStr);
            if (!Files.exists(path)) {
                return "File not found: " + pathStr;
            }

            sb.append("Path: ").append(pathStr).append("\n\n");

            if (Files.isDirectory(path)) {
                sb.append("[Folder]");
                try (var stream = Files.list(path)) {
                    stream.limit(10).forEach(p -> {
                        sb.append("\n  ").append(p.getFileName());
                    });
                }
                return sb.toString();
            }

            sb.append("Size: ").append(formatSize(Files.size(path))).append("\n");

            Instant modified = Files.getLastModifiedTime(path).toInstant();
            sb.append("Modified: ").append(modified.atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))).append("\n\n");

            if (Files.isRegularFile(path)) sb.append(readPreview(path));
        } catch (IOException e) {
            sb.append("Error reading file: ").append(e.getMessage());
        }
        return sb.toString();
    }

    static String readPreview(Path path) throws IOException {
        try (var stream = Files.newInputStream(path)) {
            byte[] bytes = stream.readNBytes(2048);
            String content = new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
            String excerpt = content.substring(0, Math.min(content.length(), 500));
            if (excerpt.isEmpty() || excerpt.indexOf('\0') >= 0 || excerpt.indexOf('\ufffd') >= 0) {
                return "[Binary or empty file]";
            }
            return "Content:\n" + excerpt + (content.length() > 500 ? "..." : "");
        }
    }

    private String generateAppPreview(IndexItem item) {
        StringBuilder sb = new StringBuilder();
        sb.append("Application: ").append(item.title()).append("\n");
        sb.append("Target: ").append(item.path()).append("\n");
        sb.append("\nPress Enter to launch");
        return sb.toString();
    }

    private String generateWindowPreview(IndexItem item) {
        StringBuilder sb = new StringBuilder();
        sb.append("Window: ").append(item.title()).append("\n");
        sb.append("HWND: ").append(item.path()).append("\n");
        sb.append("\nPress Enter to switch to this window");
        return sb.toString();
    }

    private String generateClipboardPreview(IndexItem item) {
        String content = item.path();
        StringBuilder sb = new StringBuilder();
        sb.append("Clipboard entry\n\n");
        if (content.length() > 200) {
            sb.append(content.substring(0, 200)).append("...");
        } else {
            sb.append(content);
        }
        sb.append("\n\nPress Enter to paste");
        return sb.toString();
    }

    private String generateCalcPreview(IndexItem item) {
        StringBuilder sb = new StringBuilder();
        if (item.subtitle().endsWith("Enter copies full output")) return item.path();
        sb.append("Calculator result\n\n");
        sb.append(item.title()).append("\n\n");
        sb.append("Press Enter to copy to clipboard");
        return sb.toString();
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        int exp = (int) (Math.log(bytes) / Math.log(1024));
        String unit = "KMGTPE".charAt(exp - 1) + "B";
        return String.format("%.1f %s", bytes / Math.pow(1024, exp), unit);
    }
}