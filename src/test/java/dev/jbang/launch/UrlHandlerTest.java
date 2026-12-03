package dev.jbang.launch;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("UrlHandler Tests")
class UrlHandlerTest {

    /** Records what the user was asked and shown, and answers confirmations with {@code answer}. */
    static class FakeUi implements UrlHandler.Ui {
        boolean canConfirm = true;
        boolean answer = true;
        String confirmed;
        String errorTitle;
        String errorMessage;

        @Override
        public boolean canConfirm() {
            return canConfirm;
        }

        @Override
        public boolean confirm(String command) {
            confirmed = command;
            return answer;
        }

        @Override
        public void showError(String title, String message) {
            errorTitle = title;
            errorMessage = message;
        }
    }

    private final FakeUi ui = new FakeUi();
    private final List<List<String>> launched = new ArrayList<>();
    private RuntimeException launchFailure;
    private IOException launchIoFailure;

    private int handle(String url) {
        return new UrlHandler(ui, args -> {
            if (launchIoFailure != null) throw launchIoFailure;
            if (launchFailure != null) throw launchFailure;
            launched.add(args);
        }).handle(URI.create(url));
    }

    @Test
    @DisplayName("confirmed command is launched")
    void launchesConfirmedCommand() {
        assertThat(handle("jbang:///run/x.java")).isZero();
        assertThat(launched).containsExactly(List.of("jbang", "run", "x.java"));
    }

    @Test
    @DisplayName("declined command is not launched")
    void declinedCommandIsNotLaunched() {
        ui.answer = false;

        assertThat(handle("jbang:///run/x.java")).isZero();
        assertThat(launched).isEmpty();
    }

    @Test
    @DisplayName("the confirmation shows arguments quoted, so their boundaries are visible")
    void confirmationShowsQuotedCommand() {
        handle("jbang:///run/Hello%20World.java");

        assertThat(ui.confirmed).isEqualTo("jbang run \"Hello World.java\"");
    }

    @Test
    @DisplayName("other schemes are refused, never run as a command")
    void otherSchemesAreRefused() {
        assertThat(handle("foo:///x")).isEqualTo(1);
        assertThat(launched).isEmpty();
        assertThat(ui.confirmed).isNull();
        assertThat(ui.errorMessage).contains("foo:///x");
    }

    @Test
    @DisplayName("the scheme is case-insensitive and always runs jbang")
    void schemeIsCaseInsensitive() {
        handle("JBang:///run/x.java");

        assertThat(launched).containsExactly(List.of("jbang", "run", "x.java"));
    }

    @Test
    @DisplayName("without a way to confirm (headless), nothing is run")
    void headlessRefuses() {
        ui.canConfirm = false;

        assertThat(handle("jbang:///run/x.java")).isEqualTo(1);
        assertThat(launched).isEmpty();
        assertThat(ui.errorMessage).contains("jbang run x.java");
    }

    @Test
    @DisplayName("a launch failure is reported as an execution error, not a security rejection")
    void launchFailureIsExecutionError() {
        launchIoFailure = new IOException("No known terminal emulator found on Linux.");

        assertThat(handle("jbang:///run/x.java")).isEqualTo(1);
        assertThat(ui.errorTitle).isEqualTo("Execution Error");
        assertThat(ui.errorMessage).contains("No known terminal emulator found").doesNotContainIgnoringCase("security");
    }

    @Test
    @DisplayName("an unsupported platform is reported as an execution error")
    void unsupportedPlatformIsExecutionError() {
        launchFailure = new UnsupportedOperationException("Windows Terminal (wt.exe) not found for WSL launch.");

        assertThat(handle("jbang:///run/x.java")).isEqualTo(1);
        assertThat(ui.errorTitle).isEqualTo("Execution Error");
    }

    @Test
    @DisplayName("a rejected argument is reported as a security violation")
    void rejectedArgumentIsSecurityViolation() {
        launchFailure = new SecurityException("Unsafe characters detected in argument");

        assertThat(handle("jbang:///run/x.java")).isEqualTo(1);
        assertThat(ui.errorTitle).isEqualTo("Security Violation");
    }

    @Test
    @DisplayName("a URL without a command is reported")
    void urlWithoutCommand() {
        assertThat(handle("jbang:x")).isEqualTo(1);
        assertThat(launched).isEmpty();
        assertThat(ui.errorMessage).isNotBlank();
    }
}
