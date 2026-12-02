package dev.jbang.launch;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * Reads the command line jbang-launch was started with on Windows, before it was split into
 * arguments, which loses " characters (see {@link Cli#urlArgument}).
 * <p>
 * The jpackage launcher starts a second copy of itself with a command line rebuilt from the
 * already split arguments, so the original is read from that parent process.
 */
public class WindowsCommandLine {

    private static final int PROCESS_QUERY_LIMITED_INFORMATION = 0x1000;
    private static final int PROCESS_COMMAND_LINE_INFORMATION = 60;
    private static final int STATUS_INFO_LENGTH_MISMATCH = 0xC0000004;

    /**
     * @return the unsplit command line of the parent jpackage launcher, or null if this process
     *         wasn't started by one or it can't be read
     */
    public static String readLauncherCommandLine() {
        try {
            ProcessHandle self = ProcessHandle.current();
            Optional<String> command = self.info().command();
            Optional<ProcessHandle> parent = self.parent();
            if (command.isEmpty() || parent.isEmpty() || !command.equals(parent.get().info().command())) {
                return null;
            }
            return commandLineOf(parent.get().pid());
        } catch (Throwable e) {
            return null;
        }
    }

    private static String commandLineOf(long pid) throws Throwable {
        Linker linker = Linker.nativeLinker();
        SymbolLookup kernel32 = SymbolLookup.libraryLookup("kernel32", Arena.global());
        SymbolLookup ntdll = SymbolLookup.libraryLookup("ntdll", Arena.global());
        MethodHandle openProcess = linker.downcallHandle(kernel32.find("OpenProcess").orElseThrow(),
                FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
        MethodHandle closeHandle = linker.downcallHandle(kernel32.find("CloseHandle").orElseThrow(),
                FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
        MethodHandle queryInformation = linker.downcallHandle(ntdll.find("NtQueryInformationProcess").orElseThrow(),
                FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
                        ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.ADDRESS));

        MemorySegment process = (MemorySegment) openProcess.invokeExact(PROCESS_QUERY_LIMITED_INFORMATION, 0, (int) pid);
        if (process.equals(MemorySegment.NULL)) {
            return null;
        }
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment length = arena.allocate(ValueLayout.JAVA_INT);
            int status = (int) queryInformation.invokeExact(process, PROCESS_COMMAND_LINE_INFORMATION,
                    MemorySegment.NULL, 0, length);
            if (status != STATUS_INFO_LENGTH_MISMATCH) {
                return null;
            }
            // the result is a UNICODE_STRING (USHORT Length, USHORT MaximumLength, PWSTR Buffer) followed by the text
            MemorySegment buffer = arena.allocate(length.get(ValueLayout.JAVA_INT, 0), 8);
            status = (int) queryInformation.invokeExact(process, PROCESS_COMMAND_LINE_INFORMATION,
                    buffer, (int) buffer.byteSize(), length);
            if (status != 0) {
                return null;
            }
            int bytes = Short.toUnsignedInt(buffer.get(ValueLayout.JAVA_SHORT, 0));
            MemorySegment text = buffer.get(ValueLayout.ADDRESS, 8).reinterpret(bytes);
            return new String(text.toArray(ValueLayout.JAVA_BYTE), StandardCharsets.UTF_16LE);
        } finally {
            int ignored = (int) closeHandle.invokeExact(process);
        }
    }
}
