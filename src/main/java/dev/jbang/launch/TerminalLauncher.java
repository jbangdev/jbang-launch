package dev.jbang.launch;


import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.TimeUnit;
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
                candidates = linuxTerminalCandidates(System.getenv("XDG_CURRENT_DESKTOP"), System.getenv("DESKTOP_SESSION"));
            } else {
                throw new UnsupportedOperationException("Unsupported OS: " + os);
            }
            return new Platform(kind, candidates.stream().filter(term -> isCommandAvailable(kind, term)).toList());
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

    /**
     * How each Linux terminal is told to run a command: the arguments that go before it.
     */
    private static final Map<String, List<String>> LINUX_EXEC_FLAGS = Map.ofEntries(
            Map.entry("ptyxis", List.of("--")),
            Map.entry("gnome-terminal", List.of("--")),
            Map.entry("konsole", List.of("-e")),
            Map.entry("xfce4-terminal", List.of("-x")),
            Map.entry("mate-terminal", List.of("-x")),
            Map.entry("kitty", List.of()),
            Map.entry("alacritty", List.of("-e")),
            Map.entry("wezterm", List.of("start", "--")),
            Map.entry("foot", List.of()),
            Map.entry("x-terminal-emulator", List.of("-e")),
            Map.entry("xterm", List.of("-e")));

    private static List<String> launchOnLinux(String command, Platform platform) throws IOException {
        List<String> shell = List.of("bash", "-c", command + "; exec bash");
        for (String term : platform.terminals()) {
            List<String> cmd = new ArrayList<>();
            cmd.add(term);
            if (term.equals("tilix")) {
                // tilix -e takes a single command string, which it splits like a shell
                cmd.add("-e");
                cmd.add(shell.stream().map(TerminalLauncher::posixQuote).collect(Collectors.joining(" ")));
            } else {
                cmd.addAll(LINUX_EXEC_FLAGS.getOrDefault(term, List.of("-e")));
                cmd.addAll(shell);
            }
            return cmd;
        }

        throw new IOException("No known terminal emulator found on Linux.");
    }

    // endregion

    // region Helpers

    /**
     * @return the command line that exits with 0 if the given command is on the PATH
     */
    public static List<String> probeCommand(OsKind os, String cmd) {
        if (os == OsKind.WINDOWS) {
            return List.of("where", cmd);
        }
        // command -v is POSIX, unlike which which is missing on some minimal installs
        return List.of("sh", "-c", "command -v \"$1\"", "sh", cmd);
    }

    private static boolean isCommandAvailable(OsKind os, String cmd) {
        Process p = null;
        try {
            p = new ProcessBuilder(probeCommand(os, cmd))
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
            return p.waitFor(5, TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            if (p != null) {
                p.destroy();
            }
        }
    }

    private static boolean isWSL() {
        try {
            return Files.readString(Path.of("/proc/version")).toLowerCase().contains("microsoft");
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * @return the Linux terminals to try, most preferred first, for the given
     *         XDG_CURRENT_DESKTOP and DESKTOP_SESSION (either may be null)
     */
    public static List<String> linuxTerminalCandidates(String desktop, String session) {
        Set<String> terms = new LinkedHashSet<>();

        if (desktop != null) {
            if (desktop.contains("GNOME")) terms.addAll(List.of("ptyxis", "gnome-terminal"));
            if (desktop.contains("KDE")) terms.add("konsole");
            if (desktop.contains("XFCE")) terms.add("xfce4-terminal");
            if (desktop.contains("MATE")) terms.add("mate-terminal");
        }

        if (session != null) {
            if (session.contains("xfce")) terms.add("xfce4-terminal");
            if (session.contains("kde")) terms.add("konsole");
        }

        // x-terminal-emulator is the distro's configured default on Debian/Ubuntu
        terms.addAll(List.of("x-terminal-emulator", "ptyxis", "gnome-terminal", "konsole", "xfce4-terminal",
                "mate-terminal", "tilix", "kitty", "alacritty", "wezterm", "foot", "xterm"));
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
