//JAVA 25+
//RUNTIME_OPTIONS --enable-native-access=ALL-UNNAMED
//DEPS com.formdev:flatlaf:3.6.1
//SOURCES Cli.java WindowsCommandLine.java UrlHandler.java UrlConverter.java TerminalLauncher.java CommandSecurityValidator.java
package dev.jbang.launch;

import static java.awt.Desktop.getDesktop;
import static java.awt.Desktop.isDesktopSupported;
import static java.awt.GraphicsEnvironment.isHeadless;
import static java.lang.System.err;
import static java.lang.System.exit;
import static java.lang.System.out;

import java.awt.Desktop;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.Rectangle;
import java.net.URI;

import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.UnsupportedLookAndFeelException;

import com.formdev.flatlaf.FlatLightLaf;

public class JBangLaunch {
    public static void main(String[] args) {
        if (args != null && Cli.isCommand(args)) {
            exit(Cli.run(args, System.in, out, err));
        }

        // Original URL handler functionality
        installURIListener();

        if (args != null && args.length > 0) {
            boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
            String url = Cli.urlArgument(args, windows, windows ? WindowsCommandLine.readLauncherCommandLine() : null, err);
            URI uri = url == null ? null : Cli.parseUri(url, err);
            if (uri == null) {
                exit(1);
            }
            handleURI(uri);
            // Don't exit immediately - let the dialog handle the flow
            return;
        }

        if (!Cli.waitsForUriEvents(System.getProperty("os.name"))) {
            Cli.printUsage(err);
            exit(1);
        }

        // On macOS the URL arrives as an event after startup, so keep the application alive
        try {
            Thread.currentThread().join();
        } catch (InterruptedException e) {
            // Exit gracefully if interrupted
            exit(0);
        }
    }

    /**
     * Installs the URI listener which is used to handle the jbang:// protocol 
     * on MacOS.
     */
    private static void installURIListener() {
        if (isDesktopSupported()) {
            Desktop dt = getDesktop();
            if (dt.isSupported(Desktop.Action.APP_OPEN_URI)) {
                dt.setOpenURIHandler((event) -> {
                    handleURI(event.getURI());
                });
            }
        }
    }

    private static void handleURI(URI uri) {
        if (isHeadless()) {
            exit(new UrlHandler(new HeadlessUi(), TerminalLauncher::launchInTerminal).handle(uri));
        }
        setupLookAndFeel();
        SwingUtilities.invokeLater(() -> {
            try {
                exit(new UrlHandler(new SwingUi(), TerminalLauncher::launchInTerminal).handle(uri));
            } catch (Exception e) {
                err.println("Error handling " + uri + ": " + e.getMessage());
                e.printStackTrace();
                exit(1);
            }
        });
    }

    /**
     * Asks and tells the user through dialogs.
     */
    private static class SwingUi implements UrlHandler.Ui {
        @Override
        public boolean canConfirm() {
            return true;
        }

        @Override
        public boolean confirm(String command) {
            JOptionPane optionPane = new JOptionPane("Execute jbang command?\n\n" + command,
                    JOptionPane.QUESTION_MESSAGE, JOptionPane.YES_NO_OPTION);
            showDialog(optionPane, "jbang:// URL Handler");
            return Integer.valueOf(JOptionPane.YES_OPTION).equals(optionPane.getValue());
        }

        @Override
        public void showError(String title, String message) {
            showDialog(new JOptionPane(message, JOptionPane.ERROR_MESSAGE, JOptionPane.DEFAULT_OPTION), title);
        }

        private static void showDialog(JOptionPane optionPane, String title) {
            JDialog dialog = optionPane.createDialog(title);
            // Position the dialog on the same screen as the mouse, but centered
            Rectangle screenBounds = getActiveScreenBounds();
            dialog.setLocation(screenBounds.x + (screenBounds.width - dialog.getWidth()) / 2,
                    screenBounds.y + (screenBounds.height - dialog.getHeight()) / 2);
            dialog.setVisible(true);
        }
    }

    /**
     * Without a display there is no way to confirm, so commands are never run.
     */
    private static class HeadlessUi implements UrlHandler.Ui {
        @Override
        public boolean canConfirm() {
            return false;
        }

        @Override
        public boolean confirm(String command) {
            return false;
        }

        @Override
        public void showError(String title, String message) {
            err.println(title + ": " + message);
        }
    }

    /**
     * Needed to position the dialog on the same screen as the mouse.
     * Otherwise the dialog will be shown on the default screen which
     * might not be the one the user is currently using.
     * @return
     */
    private static Rectangle getActiveScreenBounds() {
        // Get the current mouse location
        Point mouseLocation = MouseInfo.getPointerInfo().getLocation();
        
        // Find which screen contains the mouse cursor
        GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
        GraphicsDevice targetScreen = null;
        
        for (GraphicsDevice screen : ge.getScreenDevices()) {
            Rectangle bounds = screen.getDefaultConfiguration().getBounds();
            if (bounds.contains(mouseLocation)) {
                targetScreen = screen;
                break;
            }
        }
        
        // If no screen found, use the default screen
        if (targetScreen == null) {
            targetScreen = ge.getDefaultScreenDevice();
        }
        
        // Get the bounds of the target screen
        Rectangle screenBounds = targetScreen.getDefaultConfiguration().getBounds();
        return screenBounds;
    }

    private static void setupLookAndFeel() {
        try {
            UIManager.setLookAndFeel(new FlatLightLaf());
        } catch (UnsupportedLookAndFeelException e) {
            err.println("WARN: Failed to set look and feel");
            e.printStackTrace();
        }
    }
}
