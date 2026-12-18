package dev.lumen.ui;

import javafx.geometry.*;
import javafx.scene.control.*;
import javafx.scene.input.*;
import javafx.scene.layout.*;
import javafx.stage.Screen;
import javafx.stage.Stage;
import java.util.List;

/** Layout and input bindings for the search field, empty state and footer. */
final class OverlayControls {
    private OverlayControls() {}

    static HBox buildFooter(Label footerRight, Label enterAction, Button previewButton, Button actionButton,
                            Runnable preview, Runnable actions) {
        footerRight.getStyleClass().add("footer-count");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        previewButton.setOnAction(e -> preview.run());
        actionButton.setOnAction(e -> actions.run());
        for (Button button : List.of(previewButton, actionButton)) {
            button.setFocusTraversable(false);
            button.setDisable(true);
            button.getStyleClass().add("footer-button");
        }
        actionButton.setGraphic(key("Ctrl K"));
        previewButton.setGraphic(key("Ctrl Tab"));
        HBox enter = new HBox(6, key("Enter"), enterAction);
        enter.setAlignment(Pos.CENTER_LEFT);
        HBox bar = new HBox(12, footerRight, spacer, previewButton, actionButton, enter);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("footer");
        return bar;
    }

    private static Label key(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("kbd");
        return label;
    }

    static VBox emptyState(Label emptyTitle, Label emptyHint) {
        emptyTitle.getStyleClass().add("empty");
        emptyHint.getStyleClass().add("empty-hint");
        VBox box = new VBox(2, emptyTitle, emptyHint);
        box.setAlignment(Pos.CENTER);
        box.setPadding(new Insets(18, 0, 10, 0));
        return box;
    }

    static void onKeyPressed(KeyEvent event, Overlay overlay, TextField field, boolean composing,
                             boolean expanded, int scopes) {
        if (composing || (event.isAltDown() && event.getCode() == KeyCode.TAB)) return;
        if (event.getCode() == KeyCode.F5) {
            overlay.requestRebuild();
            event.consume();
            return;
        }
        if (event.isControlDown() && event.getCode() == KeyCode.P) {
            overlay.togglePreview();
            event.consume();
            return;
        }
        if (event.isControlDown() && event.getCode() == KeyCode.COMMA) {
            event.consume();
            overlay.settings();
            return;
        }
        int tab = event.getCode().getCode() - KeyCode.DIGIT1.getCode();
        if (event.isControlDown() && tab >= 0 && tab < scopes) {
            event.consume();
            overlay.choose(tab);
            return;
        }
        if (!expanded && (event.getCode() == KeyCode.DOWN || event.getCode() == KeyCode.TAB)) {
            overlay.expandResults();
            event.consume();
            return;
        }
        if (event.isControlDown() && event.getCode() == KeyCode.K) {
            overlay.showActions();
            event.consume();
            return;
        }
        switch (event.getCode()) {
            case DOWN -> {
                overlay.move(1);
                event.consume();
            }
            case UP -> {
                overlay.move(-1);
                event.consume();
            }
            case RIGHT -> {
                // Only take the arrow at the end of the query; otherwise it is a caret move.
                if (field.getCaretPosition() >= field.getText().length()) {
                    overlay.showActions();
                    event.consume();
                }
            }
            case TAB -> {
                if (event.isControlDown()) {
                    overlay.togglePreview();
                } else {
                    overlay.move(event.isShiftDown() ? -1 : 1);
                }
                event.consume();
            }
            case ENTER -> {
                overlay.activate(event.isControlDown());
                event.consume();
            }
            case ESCAPE -> event.consume(); // the scene-level filter does the work
            default -> {
            }
        }
    }

    static void centerHorizontally(Stage stage, Rectangle2D bounds) {
        stage.setX(bounds.getMinX() + (bounds.getWidth() - stage.getWidth()) / 2.0);
    }

    static void positionVertically(Stage stage, Rectangle2D bounds, int percent) {
        double preferred = bounds.getMinY() + bounds.getHeight() * percent / 100.0;
        // Keep the whole panel on screen when a long result list makes it tall.
        double highest = bounds.getMaxY() - stage.getHeight();
        stage.setY(Math.max(bounds.getMinY(), Math.min(preferred, highest)));
    }

    static Screen activeScreen() {
        Screen primary = Screen.getPrimary();
        try {
            var pointer = new javafx.scene.robot.Robot().getMousePosition();
            for (Screen screen : Screen.getScreensForRectangle(pointer.getX(), pointer.getY(), 1, 1)) {
                return screen;
            }
        } catch (RuntimeException e) {
            // Headless or a transient display failure: fall back to the primary display.
        }
        return primary;
    }
}
