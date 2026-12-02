package dev.jbang.launch;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Rejects arguments that can't be shown to the user or passed to a terminal safely.
 * Shell characters are not rejected here; {@link TerminalLauncher} quotes them.
 */
public class CommandSecurityValidator {
    
    // Control characters, plus bidi overrides/isolates and zero-width characters that can hide or reorder text
    private static final Pattern UNSAFE_PATTERN = Pattern.compile(
        "[\\p{Cntrl}\\u202A-\\u202E\\u2066-\\u2069\\u200B-\\u200D\\uFEFF]"
    );
    
    /**
     * Validates command arguments for security risks.
     * 
     * @param commandArgs the command arguments to validate
     * @throws SecurityException if any dangerous patterns are detected
     */
    public static void validateCommand(List<String> commandArgs) {
        if (commandArgs == null || commandArgs.isEmpty()) {
            throw new SecurityException("Command arguments cannot be null or empty");
        }
        
        for (String arg : commandArgs) {
            validateArgument(arg);
        }
    }
    
    /**
     * Validates a single argument for security risks.
     * 
     * @param arg the argument to validate
     * @throws SecurityException if dangerous patterns are detected
     */
    public static void validateArgument(String arg) {
        if (arg == null) {
            throw new SecurityException("Argument cannot be null");
        }
        
        if (UNSAFE_PATTERN.matcher(arg).find()) {
            throw new SecurityException("Unsafe characters detected in argument: " + arg);
        }
    }
}
