package dev.jbang.launch;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;

/**
 * Handles a jbang:// URL: asks the user to confirm the command and launches it.
 */
public class UrlHandler {

    /** How the user is asked and told things. */
    public interface Ui {
        /** @return false if there is no way to ask the user, e.g. headless */
        boolean canConfirm();

        boolean confirm(String command);

        void showError(String title, String message);
    }

    /** Runs the command, e.g. in a terminal. */
    public interface Launcher {
        void launch(List<String> commandArgs) throws IOException;
    }

    private final Ui ui;
    private final Launcher launcher;

    public UrlHandler(Ui ui, Launcher launcher) {
        this.ui = ui;
        this.launcher = launcher;
    }

    /**
     * @return the process exit code
     */
    public int handle(URI uri) {
        if (!"jbang".equalsIgnoreCase(uri.getScheme())) {
            ui.showError("Unsupported URL", "Only jbang:// URLs are supported: " + uri);
            return 1;
        }

        List<String> commandArgs;
        try {
            commandArgs = new ArrayList<>(UrlConverter.urlToCommand(uri.toString()));
        } catch (IllegalArgumentException e) {
            ui.showError("Invalid URL", e.getMessage());
            return 1;
        }
        // the scheme is the command, so always run jbang whatever its case
        commandArgs.set(0, "jbang");
        String command = UrlConverter.toCommandString(commandArgs);

        if (!ui.canConfirm()) {
            ui.showError("Confirmation Required",
                    "Not running without confirmation (no display available):\n\n" + command);
            return 1;
        }
        if (!ui.confirm(command)) {
            return 0;
        }

        try {
            launcher.launch(commandArgs);
            return 0;
        } catch (IOException | UnsupportedOperationException e) {
            ui.showError("Execution Error", "Failed to launch jbang command: " + e.getMessage());
            return 1;
        } catch (SecurityException e) {
            ui.showError("Security Violation", e.getMessage() + "\n\nThis command was rejected for security reasons.");
            return 1;
        }
    }
}
