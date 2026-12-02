package dev.jbang.launch;


import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class TerminalLauncher {

    public enum OsKind { MAC, LINUX, WINDOWS, WSL }

    /**
     * The OS to launch on and the terminals available on it, in order of preference.
     */
    public record Platform(OsKind os, List<String> terminals) {

        public static Platform current() {
            String os = System.getProperty("os.name").toLowerCase();
            OsKind kind;
            List<String> candidates;
            if (isWSL()) {
                kind = OsKind.WSL;
                candidates = List.of("wt.exe");
            } else if (os.contains("win")) {
                kind = OsKind.WINDOWS;
                candidates = List.of("wt.exe");
            } else if (os.contains("mac")) {
                kind = OsKind.MAC;
                candidates = List.of();
            } else if (os.contains("nux") || os.contains("nix")) {
                kind = OsKind.LINUX;
                candidates = detectPreferredLinuxTerminals();
            } else {
                throw new UnsupportedOperationException("Unsupported OS: " + os);
            }
            return new Platform(kind, candidates.stream().filter(TerminalLauncher::isCommandAvailable).toList());
        }
    }

    public static void launchInTerminal(List<String> commandArgs) throws IOException {
        new ProcessBuilder(buildLaunchCommand(commandArgs, Platform.current())).start();
    }

    /**
     * Builds the process command line that opens a terminal running the given command.
     *
     * @throws SecurityException if an argument can't be passed safely
     * @throws IOException if no usable terminal is available
     */
    public static List<String> buildLaunchCommand(List<String> commandArgs, Platform platform) throws IOException {
        if (commandArgs == null || commandArgs.isEmpty()) {
            throw new IllegalArgumentException("No command specified.");
        }

        CommandSecurityValidator.validateCommand(commandArgs);
        
        String command = commandArgs.stream()
                .map(TerminalLauncher::posixQuote)
                .collect(Collectors.joining(" "));

        return switch (platform.os()) {
            case WSL -> launchInWSL(command, platform);
            case WINDOWS -> launchOnWindows(commandArgs, platform);
            case MAC -> launchOnMac(command);
            case LINUX -> launchOnLinux(command, platform);
        };
    }

    // region OS-specific implementations

    // jbang.cmd re-parses its arguments with cmd.exe, and PowerShell 5.1 mangles " when calling native commands
    private static final Pattern WINDOWS_UNSAFE = Pattern.compile("[\"%^&|<>]");

    /**
     * Runs the command in PowerShell. It is passed with -EncodedCommand so the only
     * characters cmd.exe (needed for "start") sees are base64.
     */
    private static List<String> launchOnWindows(List<String> commandArgs, Platform platform) {
        for (String arg : commandArgs) {
            if (WINDOWS_UNSAFE.matcher(arg).find()) {
                throw new SecurityException("Characters \" % ^ & | < > are not supported on Windows: " + arg);
            }
        }
        String script = "& " + commandArgs.stream()
                .map(arg -> "'" + arg.replace("'", "''") + "'")
                .collect(Collectors.joining(" "));
        String encoded = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));

        List<String> cmd = new ArrayList<>(List.of("cmd", "/c", "start", ""));
        if (platform.terminals().contains("wt.exe")) {
            cmd.add("wt.exe");
        }
        cmd.addAll(List.of("powershell", "-NoExit", "-EncodedCommand", encoded));
        return cmd;
    }

    /**
     * Starts Windows Terminal directly through WSL interop, so cmd.exe never parses the command.
     * wt.exe treats ; as its own command separator, so it is escaped.
     */
    private static List<String> launchInWSL(String command, Platform platform) {
        if (command.contains("\"")) {
            throw new SecurityException("Character \" is not supported on WSL: " + command);
        }
        if (platform.terminals().contains("wt.exe")) {
            return List.of("wt.exe", "wsl.exe", "-e", "bash", "-c", (command + "; exec bash").replace(";", "\\;"));
        } else {
            throw new UnsupportedOperationException("Windows Terminal (wt.exe) not found for WSL launch.");
        }
    }

    private static List<String> launchOnMac(String command) {
        return List.of("osascript", "-e",
                "tell app \"Terminal\" to do script \"" + command.replace("\\", "\\\\").replace("\"", "\\\"") + "\"");
    }

    private static List<String> launchOnLinux(String command, Platform platform) throws IOException {
        for (String term : platform.terminals()) {
            List<String> cmd = new ArrayList<>();
            cmd.add(term);
            if (!term.contains("xterm")) {
                cmd.add("--");
            }
            cmd.addAll(List.of("bash", "-c", command + "; exec bash"));
            return cmd;
        }

        throw new IOException("No known terminal emulator found on Linux.");
    }

    // endregion

    // region Helpers

    private static boolean isCommandAvailable(String cmd) {
        try {
            Process p = new ProcessBuilder("which", cmd).start();
            return p.waitFor() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean isWSL() {
        try {
            Process process = new ProcessBuilder("uname", "-r").start();
            Scanner scanner = new Scanner(process.getInputStream());
            while (scanner.hasNextLine()) {
                String line = scanner.nextLine().toLowerCase();
                if (line.contains("microsoft")) {
                    return true;
                }
            }
        } catch (IOException ignored) {}
        return false;
    }

    private static List<String> detectPreferredLinuxTerminals() {
        String desktop = System.getenv("XDG_CURRENT_DESKTOP");
        String session = System.getenv("DESKTOP_SESSION");

        Set<String> terms = new LinkedHashSet<>();

        if (desktop != null) {
            if (desktop.contains("GNOME")) terms.add("gnome-terminal");
            if (desktop.contains("KDE")) terms.add("konsole");
            if (desktop.contains("XFCE")) terms.add("xfce4-terminal");
            if (desktop.contains("MATE")) terms.add("mate-terminal");
        }

        if (session != null) {
            if (session.contains("xfce")) terms.add("xfce4-terminal");
            if (session.contains("kde")) terms.add("konsole");
        }

        terms.addAll(List.of("tilix", "gnome-terminal", "konsole", "xfce4-terminal", "mate-terminal", "xterm"));
        return new ArrayList<>(terms);
    }

    private static final Pattern POSIX_SAFE = Pattern.compile("[A-Za-z0-9_@%+=:,./-]+");

    /**
     * Quotes an argument for a POSIX shell, using single quotes unless it only has safe characters.
     */
    private static String posixQuote(String arg) {
        if (POSIX_SAFE.matcher(arg).matches()) {
            return arg;
        }
        return "'" + arg.replace("'", "'\\''") + "'";
    }

    // endregion
}
