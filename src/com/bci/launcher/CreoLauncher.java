
package com.bci.launcher;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

public final class CreoLauncher {

    public Process launch(CreoInstallation installation)
            throws IOException {

        return launch(
                installation,
                CreoConfigManager.getActiveConfigPath()
        );
    }

    public Process launch(
            CreoInstallation installation,
            Path configDirectory
    ) throws IOException {

        // Validate Creo executable.
        Path executable = Path.of(
                installation.getExecutablePath()
        ).toAbsolutePath().normalize();

        if (!Files.isRegularFile(executable)
                || !Files.isReadable(executable)) {

            throw new IOException(
                    "The Creo executable is missing "
                    + "or cannot be read:\n"
                    + executable
            );
        }

        String lower = executable.toString()
                .toLowerCase(Locale.ROOT);

        if (!lower.endsWith(
                "\\parametric\\bin\\parametric.exe")
                && !lower.endsWith(
                        "/parametric/bin/parametric.exe")) {

            throw new IOException(
                    "The selected file does not look "
                    + "like a Creo Parametric executable."
            );
        }

        // Validate the selected configuration folder.
        Path configFolder =
                CreoConfigManager.validateDirectory(
                        configDirectory.toString()
                );

        Path configFile =
                configFolder.resolve("config.pro");

        // Prepare Creo process.
        ProcessBuilder processBuilder =
                new ProcessBuilder(executable.toString());

        // Preserve existing Creo working directory.
        processBuilder.directory(
                executable.getParent()
                        .getParent()
                        .toFile()
        );

        // Apply the selected configuration directory.
        processBuilder.environment().put(
                "PTC_CREO_ALT_SETTINGS_PATH",
                configFolder.toString()
        );

        System.out.println(
                "Creo Executable: " + executable
        );

        System.out.println(
                "Active Config File: " + configFile
        );

        System.out.println(
                "PTC_CREO_ALT_SETTINGS_PATH: "
                + configFolder
        );

        return processBuilder.start();
    }
}
