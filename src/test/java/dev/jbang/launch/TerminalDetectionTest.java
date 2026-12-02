package dev.jbang.launch;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import dev.jbang.launch.TerminalLauncher.OsKind;
import dev.jbang.launch.TerminalLauncher.Platform;

@DisplayName("Terminal detection Tests")
class TerminalDetectionTest {

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
        "gnome-terminal      | gnome-terminal --",
        "ptyxis              | ptyxis --",
        "konsole             | konsole -e",
        "xfce4-terminal      | xfce4-terminal -x",
        "mate-terminal       | mate-terminal -x",
        "xterm               | xterm -e",
        "alacritty           | alacritty -e",
        "x-terminal-emulator | x-terminal-emulator -e",
        "kitty               | kitty",
        "foot                | foot",
        "wezterm             | wezterm start --",
    })
    @DisplayName("Linux: each terminal gets its own flag for running a command")
    void linuxTerminalFlags(String terminal, String prefix) throws Exception {
        var cmd = TerminalLauncher.buildLaunchCommand(List.of("jbang", "run", "x.java"),
                new Platform(OsKind.LINUX, List.of(terminal)));

        List<String> expected = new java.util.ArrayList<>(Arrays.asList(prefix.split(" ")));
        expected.addAll(List.of("bash", "-c", "jbang run x.java; exec bash"));
        assertThat(cmd).containsExactlyElementsOf(expected);
    }

    @Test
    @DisplayName("Linux: tilix takes the command as one string")
    void tilixTakesOneString() throws Exception {
        var cmd = TerminalLauncher.buildLaunchCommand(List.of("jbang", "run", "it's.java"),
                new Platform(OsKind.LINUX, List.of("tilix")));

        assertThat(cmd).containsExactly("tilix", "-e", "bash -c 'jbang run '\\''it'\\''\\'\\'''\\''s.java'\\''; exec bash'");
    }

    @Test
    @DisplayName("GNOME prefers ptyxis, then gnome-terminal")
    void gnomePrefersPtyxis() {
        assertThat(TerminalLauncher.linuxTerminalCandidates("GNOME", null)).startsWith("ptyxis", "gnome-terminal");
        assertThat(TerminalLauncher.linuxTerminalCandidates("ubuntu:GNOME", null)).startsWith("ptyxis", "gnome-terminal");
    }

    @Test
    @DisplayName("KDE prefers konsole")
    void kdePrefersKonsole() {
        assertThat(TerminalLauncher.linuxTerminalCandidates("KDE", null)).startsWith("konsole");
        assertThat(TerminalLauncher.linuxTerminalCandidates(null, "plasma-kde")).startsWith("konsole");
    }

    @Test
    @DisplayName("unknown desktop tries the distro default first, then the known terminals")
    void unknownDesktop() {
        assertThat(TerminalLauncher.linuxTerminalCandidates(null, null))
                .startsWith("x-terminal-emulator")
                .contains("ptyxis", "gnome-terminal", "konsole", "xfce4-terminal", "mate-terminal", "tilix",
                        "kitty", "alacritty", "wezterm", "foot", "xterm")
                .doesNotHaveDuplicates();
    }

    @Test
    @DisplayName("Windows probes with where, others with the shell's command -v")
    void probeCommand() {
        assertThat(TerminalLauncher.probeCommand(OsKind.WINDOWS, "wt.exe")).containsExactly("where", "wt.exe");
        assertThat(TerminalLauncher.probeCommand(OsKind.LINUX, "ptyxis"))
                .containsExactly("sh", "-c", "command -v \"$1\"", "sh", "ptyxis");
    }
}
