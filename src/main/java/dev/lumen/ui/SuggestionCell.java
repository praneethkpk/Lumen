package dev.lumen.ui;

import dev.lumen.core.QueryCompletions;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

/**
 * Renders a query completion suggestion.
 */
public final class SuggestionCell extends ListCell<QueryCompletions.Completion> {

    private final HBox root = new HBox(8);
    private final Label suggestionLabel = new Label();
    private final Label descriptionLabel = new Label();

    public SuggestionCell() {
        getStyleClass().add("suggestion-cell");
        root.setAlignment(Pos.CENTER_LEFT);
        root.setPadding(new Insets(4, 12, 4, 12));

        suggestionLabel.getStyleClass().add("suggestion-text");
        descriptionLabel.getStyleClass().add("suggestion-desc");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        root.getChildren().addAll(suggestionLabel, descriptionLabel);
        setGraphic(root);
    }

    @Override
    protected void updateItem(QueryCompletions.Completion item, boolean empty) {
        super.updateItem(item, empty);

        if (empty || item == null) {
            setText(null);
            setGraphic(null);
            return;
        }

        suggestionLabel.setText(item.suggestion());
        descriptionLabel.setText(item.description());
        setGraphic(root);
    }
}