import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

// Used by TerminalLauncherE2ETest: writes the arguments after the first, one per line, to the file named by the first.
public class ArgsToFile {
    public static void main(String[] args) throws Exception {
        Files.write(Path.of(args[0]), Arrays.asList(args).subList(1, args.length));
    }
}
