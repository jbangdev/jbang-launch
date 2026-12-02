package dev.jbang.launch;

import java.io.InputStream;
import java.io.PrintStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Scanner;

/**
 * Command line handling for jbang-launch, kept free of System.exit and GUI so it can be tested.
 */
public class Cli {

    /**
     * @return true if the arguments are a command handled by {@link #run}, rather than a URI to launch
     */
    public static boolean isCommand(String[] args) {
        return args.length > 0 && (args[0].equals("--to-url") || args[0].equals("--from-url"));
    }

    /**
     * Runs a conversion command.
     *
     * @return the process exit code
     */
    public static int run(String[] args, InputStream in, PrintStream out, PrintStream err) {
        if (args[0].equals("--to-url")) {
            if (args.length < 2) {
                err.println("Usage: jbang-launch --to-url jbang <command> [args]");
                err.println("       jbang-launch --to-url - (read command from stdin)");
                return 1;
            }

            String[] commandArgs = Arrays.copyOfRange(args, 1, args.length);
            if (args[1].equals("-")) {
                String line = readLine(in, err);
                if (line == null) {
                    return 1;
                }
                commandArgs = splitCommandLine(line).toArray(new String[0]);
            }

            var url = UrlConverter.commandToUrl(commandArgs);
            out.println(url);
            return 0;
        } else {
            if (args.length < 2) {
                err.println("Usage: jbang-launch --from-url <jbang://url>");
                err.println("       jbang-launch --from-url - (read URL from stdin)");
                return 1;
            }

            String url = args[1];
            if (url.equals("-")) {
                url = readLine(in, err);
                if (url == null) {
                    return 1;
                }
            }

            out.println(UrlConverter.urlToCommandString(url));
            return 0;
        }
    }

    /**
     * Parses the URI passed on the command line.
     *
     * @return the URI, or null (after reporting to err) if it is not a usable URI
     */
    public static URI parseUri(String arg, PrintStream err) {
        try {
            URI uri = new URI(encodeIllegalCharacters(arg));
            if (uri.getScheme() == null) {
                err.println("Not a jbang:// URL: " + arg);
                return null;
            }
            return uri;
        } catch (URISyntaxException e) {
            err.println("Invalid URL: " + arg + " (" + e.getReason() + ")");
            return null;
        }
    }

    // ASCII characters allowed in a URI by RFC 3986, besides letters and digits; % is kept as-is for existing escapes
    private static final String URI_CHARS = "-._~:/?#[]@!$&'()*+,;=%";

    /**
     * Browsers percent-encode characters that are illegal in a URI before handing it over,
     * but Windows ShellExecute and xdg-open pass hand-written URLs through raw, so do the same here.
     */
    private static String encodeIllegalCharacters(String s) {
        StringBuilder sb = new StringBuilder();
        for (byte b : s.getBytes(StandardCharsets.UTF_8)) {
            char c = (char) (b & 0xff);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || URI_CHARS.indexOf(c) >= 0) {
                sb.append(c);
            } else {
                sb.append(String.format("%%%02X", b & 0xff));
            }
        }
        return sb.toString();
    }

    /**
     * On macOS URLs are delivered as events after startup, so the app has to stay alive waiting for them.
     */
    public static boolean waitsForUriEvents(String osName) {
        return osName.toLowerCase().contains("mac");
    }

    public static void printUsage(PrintStream out) {
        out.println("Usage: jbang-launch <jbang://url>");
        out.println("       jbang-launch --to-url jbang <command> [args]");
        out.println("       jbang-launch --from-url <jbang://url>");
        out.println("Use - instead of the command or URL to read it from stdin.");
    }

    /**
     * Reads the first non-blank line from stdin.
     *
     * @return the trimmed line, or null (after reporting to err) if there is none
     */
    private static String readLine(InputStream in, PrintStream err) {
        var sc = new Scanner(in, StandardCharsets.UTF_8);
        while (sc.hasNextLine()) {
            String line = sc.nextLine().trim();
            if (!line.isEmpty()) {
                return line;
            }
        }
        err.println("No input provided on stdin");
        return null;
    }

    /**
     * Splits a command line into arguments, honouring '...' and "..." quoting and backslash escapes.
     */
    private static List<String> splitCommandLine(String line) {
        List<String> result = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inArg = false;
        char quote = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quote == '\'') {
                if (c == '\'') {
                    quote = 0;
                } else {
                    current.append(c);
                }
            } else if (quote == '"') {
                if (c == '"') {
                    quote = 0;
                } else if (c == '\\' && i + 1 < line.length() && "\"\\$`".indexOf(line.charAt(i + 1)) >= 0) {
                    current.append(line.charAt(++i));
                } else {
                    current.append(c);
                }
            } else if (Character.isWhitespace(c)) {
                if (inArg) {
                    result.add(current.toString());
                    current.setLength(0);
                    inArg = false;
                }
            } else {
                inArg = true;
                if (c == '\'' || c == '"') {
                    quote = c;
                } else if (c == '\\' && i + 1 < line.length()) {
                    current.append(line.charAt(++i));
                } else {
                    current.append(c);
                }
            }
        }
        if (inArg) {
            result.add(current.toString());
        }
        return result;
    }
}
