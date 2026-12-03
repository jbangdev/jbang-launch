package dev.jbang.launch;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Cli Tests")
class CliTest {

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    private int run(String stdin, String... args) {
        var in = new ByteArrayInputStream(stdin.getBytes(StandardCharsets.UTF_8));
        return Cli.run(args, in, new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
    }

    private String out() {
        return out.toString(StandardCharsets.UTF_8).trim();
    }

    private String err() {
        return err.toString(StandardCharsets.UTF_8).trim();
    }

    @Test
    @DisplayName("--to-url converts command line arguments")
    void toUrlFromArgs() {
        assertThat(run("", "--to-url", "jbang", "run", "Hello World.java")).isZero();
        assertThat(out()).isEqualTo("jbang:///run/Hello%20World.java");
    }

    @Test
    @DisplayName("--to-url - reads a quoted command line from stdin")
    void toUrlFromStdin() {
        assertThat(run("jbang run \"Hello World.java\" 'it''s' \"say \\\"hi\\\"\"\n", "--to-url", "-")).isZero();
        assertThat(UrlConverter.urlToCommand(out()))
                .containsExactly("jbang", "run", "Hello World.java", "its", "say \"hi\"");
    }

    @Test
    @DisplayName("--to-url - accepts what --from-url prints")
    void toUrlAcceptsFromUrlOutput() {
        String url = "jbang:///run/Hello%20World.java/--name%3D%22John%22";
        assertThat(run("", "--from-url", url)).isZero();
        String command = out();
        out.reset();

        assertThat(run(command + "\n", "--to-url", "-")).isZero();
        assertThat(out()).isEqualTo(UrlConverter.commandToUrl(
                UrlConverter.urlToCommand(url).toArray(new String[0])).toString());
    }

    @Test
    @DisplayName("--from-url accepts an unencoded URL, like the URL handler does")
    void fromUrlUnencoded() {
        assertThat(run("", "--from-url", "jbang:///run/a b.java")).isZero();
        assertThat(out()).isEqualTo("jbang run \"a b.java\"");
    }

    @Test
    @DisplayName("--from-url reports a URL that cannot be parsed instead of throwing")
    void fromUrlInvalid() {
        assertThat(run("", "--from-url", "jbang://")).isEqualTo(1);
        assertThat(err()).contains("Invalid URL: jbang://");
        assertThat(out()).isEmpty();
    }

    @Test
    @DisplayName("--from-url reports a URL without a command instead of throwing")
    void fromUrlWithoutPath() {
        assertThat(run("", "--from-url", "jbang:run")).isEqualTo(1);
        assertThat(err()).isEqualTo("Missing path in jbang:run");
    }

    @Test
    @DisplayName("--to-url reports a command line without a command instead of throwing")
    void toUrlWithoutCommand() {
        assertThat(run("", "--to-url", "jbang")).isEqualTo(1);
        assertThat(err()).contains("at least 2 arguments");
    }

    @Test
    @DisplayName("--from-url - reads the URL from stdin")
    void fromUrlFromStdin() {
        assertThat(run("jbang:///run/x.java\n", "--from-url", "-")).isZero();
        assertThat(out()).isEqualTo("jbang run x.java");
    }

    @Test
    @DisplayName("- with empty stdin fails with a message")
    void emptyStdin() {
        assertThat(run("", "--from-url", "-")).isEqualTo(1);
        assertThat(err()).contains("No input provided on stdin");
        assertThat(run("", "--to-url", "-")).isEqualTo(1);
    }

    @Test
    @DisplayName("an argument that is not a valid URI is rejected with a message")
    void invalidUri() {
        assertThat(Cli.parseUri("not a uri", new PrintStream(err, true, StandardCharsets.UTF_8))).isNull();
        assertThat(err()).contains("not a uri");
    }

    @Test
    @DisplayName("an argument without a scheme is rejected with a message")
    void uriWithoutScheme() {
        assertThat(Cli.parseUri("Hello.java", new PrintStream(err, true, StandardCharsets.UTF_8))).isNull();
        assertThat(err()).contains("Hello.java");
    }

    @Test
    @DisplayName("an unencoded URL (as passed by xdg-open or Windows ShellExecute) is encoded like a browser would")
    void unencodedUriIsAccepted() {
        URI uri = Cli.parseUri("jbang:///run/a b/q\"q/<x>/{y}/a|b/back\\slash/^/`t`/café/caf%C3%A9",
                new PrintStream(err, true, StandardCharsets.UTF_8));

        assertThat(err()).isEmpty();
        assertThat(UrlConverter.urlToCommand(uri.toString()))
                .containsExactly("jbang", "run", "a b", "q\"q", "<x>", "{y}", "a|b", "back\\slash", "^", "`t`",
                        "café", "café");
    }

    @Test
    @DisplayName("an unencoded URL without the third slash keeps its first argument")
    void unencodedUrlWithoutThirdSlash() {
        URI uri = Cli.parseUri("jbang://run/a b.java", System.err);

        assertThat(UrlConverter.urlToCommand(uri.toString())).containsExactly("jbang", "run", "a b.java");
    }

    @Test
    @DisplayName("existing %-escapes in an unencoded URL are kept, not encoded again")
    void existingEscapesAreKept() {
        URI uri = Cli.parseUri("jbang:///run/100%25/a%2Fb/%2525/a b", System.err);

        assertThat(UrlConverter.urlToCommand(uri.toString())).containsExactly("jbang", "run", "100%", "a/b", "%25", "a b");
    }

    @Test
    @DisplayName("# in an unencoded URL starts the fragment, as in a browser")
    void hashStartsFragment() {
        URI uri = Cli.parseUri("jbang:///run/a b#frag ment", System.err);

        assertThat(UrlConverter.urlToCommand(uri.toString())).containsExactly("jbang", "run", "a b");
        assertThat(uri.getFragment()).isEqualTo("frag ment");
    }

    @Test
    @DisplayName("a malformed %-escape is reported")
    void malformedEscape() {
        assertThat(Cli.parseUri("jbang:///run/100%", new PrintStream(err, true, StandardCharsets.UTF_8))).isNull();
        assertThat(err()).contains("jbang:///run/100%");
    }

    @Test
    @DisplayName("Windows: the URL is taken from the raw command line, where \" survives")
    void windowsUsesRawCommandLine() {
        // what ShellExecute builds from the registry command "<exe>" "%1", and how argv splits it
        String raw = "\"C:\\Program Files\\jbang-launch\\jbang-launch.exe\" \"jbang:///run/q\"q/a b/c\"";
        String[] argv = { "jbang:///run/qq/a", "b/c" };

        assertThat(Cli.urlArgument(argv, true, raw, System.err)).isEqualTo("jbang:///run/q\"q/a b/c");
    }

    @Test
    @DisplayName("Windows: an unquoted URL typed in a console is taken from the raw command line too")
    void windowsUnquotedRawCommandLine() {
        assertThat(Cli.urlArgument(new String[] { "jbang:///run/x.java" }, true,
                "jbang-launch.exe   jbang:///run/x.java", System.err)).isEqualTo("jbang:///run/x.java");
    }

    @Test
    @DisplayName("Windows without the raw command line: a URL split by an unencoded quote is refused, not truncated")
    void windowsSplitUrlIsRefused() {
        assertThat(Cli.urlArgument(new String[] { "jbang:///run/qq/a", "b/c" }, true, null,
                new PrintStream(err, true, StandardCharsets.UTF_8))).isNull();
        assertThat(err()).contains("%22");
    }

    @Test
    @DisplayName("Windows without the raw command line: a single argument is used as is")
    void windowsSingleArgumentWithoutRawCommandLine() {
        assertThat(Cli.urlArgument(new String[] { "jbang:///run/x.java" }, true, null, System.err))
                .isEqualTo("jbang:///run/x.java");
    }

    @Test
    @DisplayName("macOS/Linux: the first argument is the URL")
    void otherOsUsesFirstArgument() {
        assertThat(Cli.urlArgument(new String[] { "jbang:///run/q\"q/a b" }, false, null, System.err))
                .isEqualTo("jbang:///run/q\"q/a b");
    }

    @Test
    @DisplayName("a jbang:// argument is parsed")
    void validUri() {
        assertThat(Cli.parseUri("jbang:///run/x.java", System.err)).hasToString("jbang:///run/x.java");
    }

    @Test
    @DisplayName("only macOS waits for URI events after startup")
    void waitsForUriEventsOnlyOnMac() {
        assertThat(Cli.waitsForUriEvents("Mac OS X")).isTrue();
        assertThat(Cli.waitsForUriEvents("Linux")).isFalse();
        assertThat(Cli.waitsForUriEvents("Windows 11")).isFalse();
    }
}
