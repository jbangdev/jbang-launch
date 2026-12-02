package dev.jbang.launch;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

/**
 * Opens a real terminal running jbang, so it needs a desktop session and jbang on the PATH.
 */
@EnabledIfEnvironmentVariable(named = "JBANG_LAUNCH_E2E", matches = "true")
@DisplayName("TerminalLauncher end-to-end Tests")
class TerminalLauncherE2ETest {

    @TempDir
    Path tmp;

    @Test
    @DisplayName("arguments reach the launched jbang script literally")
    void argumentsArriveLiterally() throws Exception {
        boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
        Path script = Path.of("src/test/resources/ArgsToFile.java").toAbsolutePath();
        Path out = tmp.resolve("args.txt");

        List<String> expected = new ArrayList<>(List.of("it's", "Hello World.java", "$HOME", "$env:USERNAME",
                "a;b", "[1.0,2.0)", "a?b*c", "$(id)"));
        if (!windows) {
            expected.addAll(List.of("q\"q", "x & y | z"));
        }
        List<String> command = new ArrayList<>(List.of("jbang", script.toString(), out.toString()));
        command.addAll(expected);

        TerminalLauncher.launchInTerminal(command);

        Instant deadline = Instant.now().plus(Duration.ofMinutes(2));
        while (!Files.exists(out) && Instant.now().isBefore(deadline)) {
            Thread.sleep(500);
        }
        Thread.sleep(500);
        assertThat(Files.readAllLines(out)).containsExactlyElementsOf(expected);
    }
}
