package dev.lumen.ui;

import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;

final class SettingsControls {
    private SettingsControls() {}

    static Button button(String text, Runnable action) {
        Button b = new Button(text);
        b.setOnAction(e -> action.run());
        return b;
    }

    static HBox row(String text, Control input) {
        Label label = new Label(text);
        label.setLabelFor(input);
        HBox.setHgrow(input, Priority.ALWAYS);
        label.setMinWidth(172);
        input.setAccessibleText(text);
        HBox box = new HBox(12, label, input);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    static CheckBox check(String text, boolean selected, java.util.function.Consumer<Boolean> apply) {
        CheckBox box = new CheckBox(text);
        box.setSelected(selected);
        box.setOnAction(e -> apply.accept(box.isSelected()));
        return box;
    }

}
