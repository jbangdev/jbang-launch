package dev.jbang.launch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.jbang.launch.TerminalLauncher.OsKind;
import dev.jbang.launch.TerminalLauncher.Platform;

@DisplayName("TerminalLauncher Tests")
class TerminalLauncherTest {

    private static final Platform LINUX = new Platform(OsKind.LINUX, List.of("gnome-terminal"));

    @Test
    @DisplayName("Linux: arguments with spaces and quotes stay single arguments")
    void linuxQuotesArguments() throws Exception {
        var cmd = TerminalLauncher.buildLaunchCommand(List.of("jbang", "run", "Hello World.java", "it's"), LINUX);

        assertThat(cmd).containsExactly("gnome-terminal", "--", "bash", "-c",
                "jbang run 'Hello World.java' 'it'\\''s'; exec bash");
    }

    @Test
    @DisplayName("Linux: shell characters are passed through literally, not rejected")
    void linuxPassesShellCharactersLiterally() throws Exception {
        var cmd = TerminalLauncher.buildLaunchCommand(List.of("jbang", "--deps", "g:a:[1.0,2.0)",
                "https://example.com/a.java?raw=true", "$(rm -rf ~); `id` | x & y > z"), LINUX);

        assertThat(cmd.get(4)).isEqualTo("jbang --deps 'g:a:[1.0,2.0)' 'https://example.com/a.java?raw=true' "
                + "'$(rm -rf ~); `id` | x & y > z'; exec bash");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "a\nb", "a\rb", "a\u0000b", "a\u001bb", "a\u007fb", // control characters
        "a\u202eb", "a\u2066b", "a\u200bb", "a\ufeffb"      // bidi overrides and zero-width characters
    })
    @DisplayName("characters that can't be shown or typed are rejected")
    void rejectsInvisibleCharacters(String arg) {
        assertThatThrownBy(() -> TerminalLauncher.buildLaunchCommand(List.of("jbang", arg), LINUX))
                .isInstanceOf(SecurityException.class);
    }

    @Test
    @DisplayName("macOS: command is POSIX quoted, then escaped for the AppleScript string")
    void macEscapesForAppleScript() throws Exception {
        var cmd = TerminalLauncher.buildLaunchCommand(List.of("jbang", "run", "say \"hi\"", "a\\b"),
                new Platform(OsKind.MAC, List.of()));

        assertThat(cmd).containsExactly("osascript", "-e",
                "tell app \"Terminal\" to do script \"jbang run 'say \\\"hi\\\"' 'a\\\\b'\"");
    }

    private static String decodePowerShell(List<String> cmd) {
        return new String(Base64.getDecoder().decode(cmd.get(cmd.size() - 1)), StandardCharsets.UTF_16LE);
    }

    @Test
    @DisplayName("Windows: command reaches PowerShell base64 encoded, so cmd.exe never parses it")
    void windowsUsesEncodedPowerShellCommand() throws Exception {
        var cmd = TerminalLauncher.buildLaunchCommand(List.of("jbang", "run", "it's", "Hello World.java"),
                new Platform(OsKind.WINDOWS, List.of()));

        assertThat(cmd.subList(0, cmd.size() - 1))
                .containsExactly("cmd", "/c", "start", "", "powershell", "-NoExit", "-EncodedCommand");
        assertThat(decodePowerShell(cmd)).isEqualTo("& 'jbang' 'run' 'it''s' 'Hello World.java'");
    }

    @Test
    @DisplayName("Windows: uses Windows Terminal when available")
    void windowsUsesWindowsTerminal() throws Exception {
        var cmd = TerminalLauncher.buildLaunchCommand(List.of("jbang", "run", "x.java"),
                new Platform(OsKind.WINDOWS, List.of("wt.exe")));

        assertThat(cmd.subList(0, cmd.size() - 1))
                .containsExactly("cmd", "/c", "start", "", "wt.exe", "powershell", "-NoExit", "-EncodedCommand");
        assertThat(decodePowerShell(cmd)).isEqualTo("& 'jbang' 'run' 'x.java'");
    }

    @ParameterizedTest
    @ValueSource(strings = { "q\"q", "%USERNAME%", "x^y", "a&b", "a|b", "a<b", "a>b" })
    @DisplayName("Windows: characters that jbang.cmd or PowerShell 5.1 reinterpret are rejected")
    void windowsRejectsCmdCharacters(String arg) {
        assertThatThrownBy(() -> TerminalLauncher.buildLaunchCommand(List.of("jbang", arg),
                new Platform(OsKind.WINDOWS, List.of())))
                .isInstanceOf(SecurityException.class);
    }

    @Test
    @DisplayName("WSL: Windows Terminal starts bash directly, with ; escaped for wt")
    void wslStartsBashInWindowsTerminal() throws Exception {
        var cmd = TerminalLauncher.buildLaunchCommand(List.of("jbang", "run", "Hello World.java", "a;b"),
                new Platform(OsKind.WSL, List.of("wt.exe")));

        assertThat(cmd).containsExactly("wt.exe", "wsl.exe", "-e", "bash", "-c",
                "jbang run 'Hello World.java' 'a\\;b'\\; exec bash");
    }

    @Test
    @DisplayName("WSL: \" is rejected (lost between WSL interop, wt.exe and wsl.exe)")
    void wslRejectsDoubleQuote() {
        assertThatThrownBy(() -> TerminalLauncher.buildLaunchCommand(List.of("jbang", "q\"q"),
                new Platform(OsKind.WSL, List.of("wt.exe"))))
                .isInstanceOf(SecurityException.class);
    }
}
