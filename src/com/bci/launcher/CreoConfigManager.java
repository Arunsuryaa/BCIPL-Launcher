package com.bci.launcher;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Base64;
import java.util.concurrent.TimeUnit;

public final class CreoConfigManager {

    public static final String ENV_VARIABLE
            = "BCIPL_CREO_CONFIG_DIR";

    private static final String VALUE_VARIABLE
            = "BCIPL_SELECTED_CONFIG_DIR";

    private static final String OUTPUT_PREFIX = "BCIPL:";

    private CreoConfigManager() {
    }

    // Read the latest persistent Windows User environment variable.
    public static String readUserDirectory() throws IOException {

        String script
                = "$ErrorActionPreference = 'Stop'; "
                + "try { "
                + "$value = [Environment]::GetEnvironmentVariable('"
                + ENV_VARIABLE + "', 'User'); "
                + "if ($null -eq $value) { $value = '' }; "
                + "$encoded = [Convert]::ToBase64String("
                + "[Text.Encoding]::UTF8.GetBytes($value)); "
                + "[Console]::WriteLine('BCIPL:' + $encoded); "
                + "exit 0 "
                + "} catch { "
                + "[Console]::Error.WriteLine($_.Exception.Message); "
                + "exit 1 }";

        String output = executePowerShell(script, null);

        for (String line : output.split("\\R")) {

            if (line.startsWith(OUTPUT_PREFIX)) {

                try {
                    byte[] decoded = Base64.getDecoder().decode(
                            line.substring(OUTPUT_PREFIX.length())
                    );

                    return new String(
                            decoded,
                            StandardCharsets.UTF_8
                    );

                } catch (IllegalArgumentException ex) {

                    throw new IOException(
                            "Invalid environment variable response.",
                            ex
                    );
                }
            }
        }

        throw new IOException(
                "Unable to read the user environment variable."
        );
    }

    // Validate and permanently save the selected directory.
    public static Path saveConfigDirectory(Path directory)
            throws IOException {

        Path validatedDirectory
                = validateDirectory(directory.toString());

        String script
                = "$ErrorActionPreference = 'Stop'; "
                + "try { "
                + "[Environment]::SetEnvironmentVariable('"
                + ENV_VARIABLE + "', "
                + "$env:" + VALUE_VARIABLE + ", 'User'); "
                + "exit 0 "
                + "} catch { "
                + "[Console]::Error.WriteLine($_.Exception.Message); "
                + "exit 1 }";

        executePowerShell(
                script,
                validatedDirectory.toString()
        );

        // Verify that Windows saved the value.
        String savedValue = readUserDirectory();

        if (!validatedDirectory.toString().equalsIgnoreCase(
                savedValue)) {

            throw new IOException(
                    "The environment variable could not be verified."
            );
        }

        return validatedDirectory;
    }

    // Get the active Creo configuration folder.
    public static Path getActiveConfigPath()
            throws IOException {

        return validateDirectory(readUserDirectory());
    }

    // Validate directory and config.pro access.
    public static Path validateDirectory(String directory)
            throws IOException {

        if (directory == null || directory.isBlank()) {

            throw new IOException(
                    "Creo configuration directory is not configured.\n"
                    + "Click Change to select the directory."
            );
        }

        try {

            Path folder = Path.of(directory).normalize();

            if (!folder.isAbsolute()) {
                throw new IOException(
                        "Please select an absolute directory path."
                );
            }

            if (NetworkShareManager.isNetworkPath(
                    folder.toString())) {

                NetworkCredentialManager.restoreIfSaved(folder);
            }

            if (!Files.isDirectory(folder)) {

                throw new IOException(
                        "Configuration directory is not accessible:\n"
                        + folder
                );
            }

            Path configFile = folder.resolve("config.pro");

            if (!Files.isRegularFile(configFile)
                    || !Files.isReadable(configFile)) {

                throw new IOException(
                        "config.pro is missing or cannot be read:\n"
                        + configFile
                );
            }

            // Confirm actual read access without modifying the file.
            try (InputStream input
                    = Files.newInputStream(configFile)) {
                // Successfully opened for reading.
            }

            return folder;

        } catch (InvalidPathException | SecurityException ex) {

            throw new IOException(
                    "Invalid or restricted configuration directory:\n"
                    + directory,
                    ex
            );
        }
    }

    // Execute Windows environment operations.
    private static String executePowerShell(
            String script,
            String selectedDirectory
    ) throws IOException {

        String systemRoot = System.getenv("SystemRoot");

        if (systemRoot == null || systemRoot.isBlank()) {

            throw new IOException(
                    "Windows system directory is unavailable."
            );
        }

        Path powershell = Path.of(
                systemRoot,
                "System32",
                "WindowsPowerShell",
                "v1.0",
                "powershell.exe"
        );

        String encodedCommand
                = Base64.getEncoder().encodeToString(
                        script.getBytes(
                                StandardCharsets.UTF_16LE
                        )
                );

        ProcessBuilder builder = new ProcessBuilder(
                powershell.toString(),
                "-NoLogo",
                "-NoProfile",
                "-NonInteractive",
                "-EncodedCommand",
                encodedCommand
        );

        builder.redirectErrorStream(true);

        // Pass the directory as data, not executable script.
        if (selectedDirectory != null) {

            builder.environment().put(
                    VALUE_VARIABLE,
                    selectedDirectory
            );
        }

        Process process;

        try {
            process = builder.start();
        } catch (IOException | SecurityException ex) {

            throw new IOException(
                    "Windows environment access is unavailable.\n"
                    + "Contact your IT administrator if restricted.",
                    ex
            );
        }

        try {

            if (!process.waitFor(15, TimeUnit.SECONDS)) {

                process.destroyForcibly();

                throw new IOException(
                        "Windows environment operation timed out."
                );
            }

            String output;

            try (InputStream input = process.getInputStream()) {

                output = new String(
                        input.readAllBytes(),
                        StandardCharsets.UTF_8
                ).trim();
            }

            if (process.exitValue() != 0) {

                throw new IOException(
                        "Windows user environment operation failed.\n"
                        + output
                );
            }

            return output;

        } catch (InterruptedException ex) {

            process.destroyForcibly();
            Thread.currentThread().interrupt();

            throw new IOException(
                    "Environment operation interrupted.",
                    ex
            );
        }
    }
}
