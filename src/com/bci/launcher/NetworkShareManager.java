
package com.bci.launcher;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

public final class NetworkShareManager {

    private NetworkShareManager() {
    }

    private static final String DEFAULT_SHARE_NAME =
            "CreoConfig";

    public static String getDefaultShareName() {
        return DEFAULT_SHARE_NAME;
    }

    public static boolean isNetworkPath(String path) {

        return path != null
                && path.startsWith("\\\\")
                && !path.startsWith("\\\\?\\")
                && !path.startsWith("\\\\.\\");
    }

    // ==========================================
    // CREATE OR REUSE NETWORK SHARE
    // ==========================================

    public static Path createShare(
            Path directory,
            String shareName,
            String authorizedAccount
    ) throws Exception {

        if (directory == null) {
            throw new IOException(
                    "Select a configuration directory."
            );
        }

        Path validated =
                CreoConfigManager.validateDirectory(
                        directory.toString()
                );

        // Already a network directory.

        if (isNetworkPath(validated.toString())) {
            return validated;
        }

        Path localPath = validated.toRealPath();

        if (localPath.getParent() == null) {
            throw new IOException(
                    "Sharing an entire drive is not allowed."
            );
        }

        if (!Files.isDirectory(localPath)) {
            throw new IOException(
                    "Configuration directory does not exist."
            );
        }

        if (shareName == null
                || !shareName.matches(
                        "[A-Za-z0-9][A-Za-z0-9_-]{0,62}"
                )) {

            throw new IOException(
                    "Invalid network share name."
            );
        }

        if (authorizedAccount == null
                || authorizedAccount.isBlank()) {

            throw new IOException(
                    "Enter an authorized Windows account or group."
            );
        }

        // Only the folder sharing operation is elevated.

        String script = """
                $ErrorActionPreference = 'Stop'

                try {

                    $folder = %s
                    $shareName = %s
                    $account = %s

                    if (-not (Test-Path -LiteralPath $folder `
                            -PathType Container)) {
                        exit 12
                    }

                    $config = Join-Path $folder 'config.pro'

                    if (-not (Test-Path -LiteralPath $config `
                            -PathType Leaf)) {
                        exit 12
                    }

                    try {

                        $ntAccount = New-Object `
                            System.Security.Principal.NTAccount `
                            -ArgumentList $account

                        $sid = $ntAccount.Translate(
                            [System.Security.Principal.SecurityIdentifier]
                        )

                        $account = $sid.Translate(
                            [System.Security.Principal.NTAccount]
                        ).Value

                    } catch {
                        exit 13
                    }

                    # Reject broad access groups.

                    $blocked = @(
                        'S-1-1-0',
                        'S-1-5-11',
                        'S-1-5-32-545',
                        'S-1-5-32-546',
                        'S-1-5-7'
                    )

                    if ($blocked -contains $sid.Value) {
                        exit 14
                    }

                    $existing = Get-SmbShare `
                        -Name $shareName `
                        -ErrorAction SilentlyContinue

                    if ($existing) {

                        if (@($existing).Count -ne 1) {
                            exit 15
                        }

                        if ($existing.Special) {
                            exit 15
                        }

                        $oldPath = [IO.Path]::GetFullPath(
                            $existing.Path
                        ).TrimEnd([char]92)

                        $newPath = [IO.Path]::GetFullPath(
                            $folder
                        ).TrimEnd([char]92)

                        if ($oldPath -ine $newPath) {
                            exit 15
                        }

                        # Reuse only when the requested account
                        # already has explicit Read share access.

                        $access = @(
                            Get-SmbShareAccess -Name $shareName |
                            Where-Object {
                                $_.AccountName -ieq $account -and
                                $_.AccessControlType -eq 'Allow' -and
                                $_.AccessRight -eq 'Read'
                            }
                        )

                        if ($access.Count -eq 0) {
                            exit 16
                        }

                        exit 0
                    }

                    New-SmbShare `
                        -Name $shareName `
                        -Path $folder `
                        -ReadAccess $account `
                        -Description 'BCIPL Creo Configuration' `
                        -FolderEnumerationMode AccessBased `
                        -ErrorAction Stop | Out-Null

                    exit 0

                } catch {
                    exit 17
                }
                """.formatted(
                psLiteral(localPath.toString()),
                psLiteral(shareName),
                psLiteral(authorizedAccount.trim())
        );

        executeElevated(script);

        // Generate the shared UNC directory.

        String machineName =
                System.getenv("COMPUTERNAME");

        if (machineName == null
                || machineName.isBlank()) {

            throw new IOException(
                    "Unable to identify the Admin computer name."
            );
        }

        String uncPath =
                "\\\\" + machineName + "\\" + shareName;

        // Confirm access under the actual launcher user.

        return CreoConfigManager.validateDirectory(
                uncPath
        );
    }

    // ==========================================
    // WINDOWS UAC ELEVATION
    // ==========================================

    private static void executeElevated(
            String script
    ) throws Exception {

        String encoded = Base64.getEncoder()
                .encodeToString(
                        script.getBytes(
                                StandardCharsets.UTF_16LE
                        )
                );

        String elevationScript = """
                $ErrorActionPreference = 'Stop'

                try {

                    $exe = Join-Path $PSHOME 'powershell.exe'

                    $process = Start-Process `
                        -FilePath $exe `
                        -ArgumentList @(
                            '-NoProfile',
                            '-NonInteractive',
                            '-EncodedCommand',
                            '%s'
                        ) `
                        -Verb RunAs `
                        -Wait `
                        -PassThru

                    exit $process.ExitCode

                } catch {
                    exit 20
                }
                """.formatted(encoded);

        String elevationEncoded = Base64.getEncoder()
                .encodeToString(
                        elevationScript.getBytes(
                                StandardCharsets.UTF_16LE
                        )
                );

        String systemRoot =
                System.getenv("SystemRoot");

        if (systemRoot == null
                || systemRoot.isBlank()) {

            throw new IOException(
                    "Windows system directory not available."
            );
        }

        Path powershell = Path.of(
                systemRoot,
                "System32",
                "WindowsPowerShell",
                "v1.0",
                "powershell.exe"
        );

        ProcessBuilder builder =
                new ProcessBuilder(
                        powershell.toString(),
                        "-NoProfile",
                        "-NonInteractive",
                        "-EncodedCommand",
                        elevationEncoded
                );

        builder.redirectErrorStream(true);

        builder.redirectOutput(
                ProcessBuilder.Redirect.DISCARD
        );

        Process process = builder.start();

        int exitCode = process.waitFor();

        switch (exitCode) {

            case 0:
                return;

            case 12:
                throw new IOException(
                        "Configuration directory or config.pro "
                        + "is unavailable."
                );

            case 13:
                throw new IOException(
                        "Windows account or group was not found."
                );

            case 14:
                throw new IOException(
                        "Use an authorized account or group "
                        + "instead of a broad access group."
                );

            case 15:
                throw new IOException(
                        "The share name is already assigned "
                        + "to another directory or reserved share."
                );

            case 16:
                throw new IOException(
                        "Existing share permissions require review. "
                        + "No permissions were changed."
                );

            case 17:
                throw new IOException(
                        "Windows could not create the network share. "
                        + "Check SMB services and company IT policy."
                );

            case 20:
                throw new IOException(
                        "Windows administrator approval was "
                        + "cancelled or unavailable."
                );

            default:
                throw new IOException(
                        "Network sharing failed. Exit code: "
                        + exitCode
                );
        }
    }

    private static String psLiteral(String value) {

        return "'" + value.replace("'", "''") + "'";
    }
}
