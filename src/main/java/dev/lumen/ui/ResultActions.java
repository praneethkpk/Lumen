package dev.lumen.ui;

import dev.lumen.core.IndexItem;
import dev.lumen.core.ItemKind;
import dev.lumen.core.UsageStore;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * What the action sheet offers for a given result.
 *
 * <p>Separated from {@link Overlay} so the list is data, not windowing: the overlay supplies
 * the capabilities through {@link Target} and this class only decides which ones apply to an
 * application, a file, a window, a calculation or a web query.
 */
final class ResultActions {

    /** The overlay's capabilities, so this class never touches the stage or the index. */
    interface Target {

        void open(IndexItem item);
        default void fileAction(IndexItem item, String action) {}

        void openAsAdmin(IndexItem item);

        void reveal(IndexItem item);

        void switchTo(IndexItem item);

        /** Copies text and dismisses the overlay. */
        void copy(String text);
        default void calculation(IndexItem item) { copy(item.path()); }

        /** Pastes text and dismisses the overlay. */
        void paste(String text);
        default void pinClipboard(String key) {}

        /** Runs a system command and dismisses the overlay. */
        void runCommand(String commandName);

        /** Runs a custom user-defined command and dismisses the overlay. */
        void runCustomCommand(String commandName, String commandLine);

        /** Opens a terminal and dismisses the overlay. */
        void openTerminal(String terminalId);

        /** Opens the item after asking the user for command-line arguments. */
        default void openWithArgs(IndexItem item) {
            open(item);
        }

        /** Removes/uninstalls the item where the platform allows it. */
        default void uninstall(IndexItem item) {
        }
    }

    private final Target target;
    private final Consumer<String> remember;
    private final UsageStore usage;

    ResultActions(Target target, Consumer<String> remember) {
        this(target, remember, null);
    }

    ResultActions(Target target, Consumer<String> remember, UsageStore usage) {
        this.target = target;
        this.remember = remember;
        this.usage = usage;
    }

    List<ActionMenu.Action> forItem(IndexItem item) {
        List<ActionMenu.Action> actions = new ArrayList<>(6);
        switch (item.kind()) {
            case APP, FILE, FOLDER -> {
                actions.add(new ActionMenu.Action("Open", "Enter", () -> {
                    remember.accept(item.path());
                    target.open(item);
                }));
                boolean storeApp = item.path().startsWith("shell:AppsFolder");
                if (!storeApp) actions.add(new ActionMenu.Action("Open as administrator", "",
                        () -> target.openAsAdmin(item)));
                if (!storeApp) actions.add(new ActionMenu.Action("Show in folder", "Ctrl+Enter",
                        () -> target.reveal(item)));
                actions.add(new ActionMenu.Action(storeApp ? "Copy app ID" : "Copy path", "",
                        () -> target.copy(storeApp ? item.path().substring(item.path().indexOf('\\') + 1) : item.path())));
                actions.add(new ActionMenu.Action("Copy name", "",
                        () -> target.copy(item.title())));
                if (usage != null) {
                    boolean pinned = usage.isPinned(item.path());
                    actions.add(new ActionMenu.Action(pinned ? "Unpin" : "Pin to top", "",
                            () -> {
                                if (pinned) {
                                    usage.unpin(item.path());
                                } else {
                                    usage.pin(item.path());
                                }
                            }));
                }
                if (item.kind() != ItemKind.APP) {
                    for (String action : List.of("Open terminal here", "New file", "New folder",
                            "Compress to ZIP", "Move to Recycle Bin")) {
                        actions.add(new ActionMenu.Action(action, "", () -> target.fileAction(item, action)));
                    }
                }
                if (item.kind() == ItemKind.APP) {
                    if (!storeApp) actions.add(new ActionMenu.Action("Run with arguments", "",
                            () -> target.openWithArgs(item)));
                    actions.add(new ActionMenu.Action("Manage installed apps", "",
                            () -> target.uninstall(item)));
                }
            }
            case WINDOW -> {
                actions.add(new ActionMenu.Action("Switch to window", "Enter",
                        () -> target.switchTo(item)));
                actions.add(new ActionMenu.Action("Copy title", "",
                        () -> target.copy(item.title())));
            }
            case CALC -> actions.add(new ActionMenu.Action("Copy result", "Enter",
                    () -> target.calculation(item)));
            case WEB -> actions.add(new ActionMenu.Action("Search the web", "Enter",
                    () -> target.open(item)));
            case CLIPBOARD -> {
                actions.add(new ActionMenu.Action("Paste", "Enter", () -> target.paste(item.path())));
                actions.add(new ActionMenu.Action(item.subtitle().startsWith("Pinned") ? "Unpin" : "Pin", "",
                        () -> target.pinClipboard(item.path())));
            }
            case COMMAND -> {
                if (item.path().startsWith("snippet:")) {
                    actions.add(new ActionMenu.Action("Paste snippet", "Enter", () -> target.runCommand(item.path())));
                } else if (item.path().startsWith("custom:")) {
                    actions.add(new ActionMenu.Action("Run…", "Enter",
                            () -> target.runCustomCommand(item.title(), item.path().substring("custom:".length()))));
                } else {
                    actions.add(new ActionMenu.Action("Run", "Enter", () -> target.runCommand(item.path())));
                }
            }
            case TERMINAL -> actions.add(new ActionMenu.Action("Open terminal", "Enter",
                    () -> target.openTerminal(item.path())));
            case AI -> {
                if (!item.path().isBlank()) {
                    actions.add(new ActionMenu.Action("Copy answer", "Enter", () -> target.copy(item.path())));
                }
            }
        }
        return actions;
    }
}
