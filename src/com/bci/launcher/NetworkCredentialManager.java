
package com.bci.launcher;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.WString;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.platform.win32.Crypt32Util;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Locale;

public final class NetworkCredentialManager {

    private NetworkCredentialManager() {
    }

    private static final int RESOURCETYPE_DISK = 1;
    private static final int CONNECT_TEMPORARY = 4;
    private static final int CRYPTPROTECT_UI_FORBIDDEN = 1;

    // Windows native network resource structure.

    @Structure.FieldOrder({
        "dwScope",
        "dwType",
        "dwDisplayType",
        "dwUsage",
        "lpLocalName",
        "lpRemoteName",
        "lpComment",
        "lpProvider"
    })
    public static class NetworkResource extends Structure {

        public int dwScope;
        public int dwType;
        public int dwDisplayType;
        public int dwUsage;

        public WString lpLocalName;
        public WString lpRemoteName;
        public WString lpComment;
        public WString lpProvider;
    }

    public interface WindowsNetwork
            extends StdCallLibrary {

        WindowsNetwork INSTANCE =
                Native.load(
                        "Mpr",
                        WindowsNetwork.class
                );

        int WNetAddConnection2W(
                NetworkResource resource,
                Pointer password,
                WString username,
                int flags
        );
    }

    // ==========================================
    // VALIDATE SHARE ROOT
    // ==========================================

    public static String shareRoot(Path directory)
            throws IOException {

        Path normalized = directory.normalize();

        String value = normalized.toString();

        if (!value.startsWith("\\\\")
                || value.startsWith("\\\\?\\")
                || value.startsWith("\\\\.\\")
                || normalized.getRoot() == null) {

            throw new IOException(
                    "A valid UNC directory is required."
            );
        }

        String root =
                normalized.getRoot().toString();

        while (root.endsWith("\\")) {

            root = root.substring(
                    0,
                    root.length() - 1
            );
        }

        return root;
    }

    // ==========================================
    // ESTABLISH SMB CONNECTION
    // ==========================================

    public static synchronized void connect(
            Path directory,
            String username,
            char[] password
    ) throws IOException {

        if (username == null
                || username.isBlank()
                || username.length() > 256
                || username.indexOf('\0') >= 0
                || password == null
                || password.length == 0
                || password.length > 512) {

            throw new IOException(
                    "Valid network credentials are required."
            );
        }

        for (char character : password) {

            if (character == '\0') {
                throw new IOException(
                        "Invalid network password."
                );
            }
        }

        String root = shareRoot(directory);

        NetworkResource resource =
                new NetworkResource();

        resource.dwType = RESOURCETYPE_DISK;

        resource.lpRemoteName =
                new WString(root);

        // No local drive letter is assigned.

        resource.lpLocalName = null;

        int result;

        try (Memory secret = new Memory(
                (long) (password.length + 1)
                        * Native.WCHAR_SIZE)) {

            try {

                secret.clear();

                for (int i = 0; i < password.length; i++) {

                    secret.setChar(
                            (long) i * Native.WCHAR_SIZE,
                            password[i]
                    );
                }

                result = WindowsNetwork.INSTANCE
                        .WNetAddConnection2W(
                                resource,
                                secret,
                                new WString(username),
                                CONNECT_TEMPORARY
                        );

            } finally {

                secret.clear();
            }

        } catch (LinkageError ex) {

            throw new IOException(
                    "Windows network authentication library "
                    + "is unavailable.",
                    ex
            );
        }

        if (result == 0) {
            return;
        }

        switch (result) {

            case 5:
                throw new IOException(
                        "SMB access denied. Check share "
                        + "and NTFS permissions."
                );

            case 53:
            case 67:
                throw new IOException(
                        "Network share could not be reached: "
                        + root
                );

            case 86:
            case 1326:
                throw new IOException(
                        "Invalid Windows network credentials."
                );

            case 1219:
                throw new IOException(
                        "SMB credential conflict (1219). "
                        + "An existing connection uses "
                        + "different credentials."
                );

            default:
                throw new IOException(
                        "Windows SMB connection failed. "
                        + "Error code: " + result
                );
        }
    }

    // ==========================================
    // LOCAL PROTECTED CREDENTIAL STORAGE
    // ==========================================

    private static Path credentialFile(Path directory)
            throws Exception {

        String appData =
                System.getenv("LOCALAPPDATA");

        if (appData == null || appData.isBlank()) {

            throw new IOException(
                    "Windows user profile is unavailable."
            );
        }

        String root = shareRoot(directory)
                .toLowerCase(Locale.ROOT);

        byte[] hash = MessageDigest
                .getInstance("SHA-256")
                .digest(
                        root.getBytes(
                                StandardCharsets.UTF_8
                        )
                );

        String fileName =
                HexFormat.of().formatHex(hash)
                + ".dat";

        return Path.of(
                appData,
                "BCIPL",
                "Launcher",
                "credentials",
                fileName
        );
    }

    public static synchronized void remember(
            Path directory,
            String username,
            char[] password
    ) throws IOException {

        byte[] userBytes =
                username.getBytes(
                        StandardCharsets.UTF_8
                );

        byte[] plaintext = ByteBuffer.allocate(
                8 + userBytes.length
                + password.length * 2
        ).putInt(
                userBytes.length
        ).put(
                userBytes
        ).putInt(
                password.length
        ).array();

        ByteBuffer buffer =
                ByteBuffer.wrap(plaintext);

        buffer.position(
                8 + userBytes.length
        );

        for (char character : password) {

            buffer.putChar(character);
        }

        Path temp = null;

        try {

            // DPAPI protection under the current
            // Windows user, not machine-wide.

            byte[] encrypted =
                    Crypt32Util.cryptProtectData(
                            plaintext,
                            CRYPTPROTECT_UI_FORBIDDEN
                    );

            Path file = credentialFile(directory);

            Files.createDirectories(
                    file.getParent()
            );

            temp = Files.createTempFile(
                    file.getParent(),
                    "credential-",
                    ".tmp"
            );

            Files.write(temp, encrypted);

            try {

                Files.move(
                        temp,
                        file,
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE
                );

            } catch (AtomicMoveNotSupportedException ex) {

                Files.move(
                        temp,
                        file,
                        StandardCopyOption.REPLACE_EXISTING
                );
            }

        } catch (Exception ex) {

            throw new IOException(
                    "Unable to save protected "
                    + "network credentials.",
                    ex
            );

        } finally {

            Arrays.fill(plaintext, (byte) 0);

            if (temp != null) {

                Files.deleteIfExists(temp);
            }
        }
    }

    // ==========================================
    // RESTORE SMB ACCESS AFTER RESTART
    // ==========================================

    public static synchronized void restoreIfSaved(
            Path directory
    ) throws IOException {

        String value = directory.toString();

        if (!value.startsWith("\\\\")) {
            return;
        }

        Path file;

        try {

            file = credentialFile(directory);

        } catch (Exception ex) {

            throw new IOException(
                    "Unable to locate network credentials.",
                    ex
            );
        }

        if (!Files.isRegularFile(file)) {
            return;
        }

        // Existing Windows session already works.

        if (canReadConfig(directory)) {
            return;
        }

        byte[] plaintext = null;
        char[] password = null;

        try {

            if (Files.size(file) > 16384) {

                throw new IOException(
                        "Invalid credential storage file."
                );
            }

            plaintext =
                    Crypt32Util.cryptUnprotectData(
                            Files.readAllBytes(file),
                            CRYPTPROTECT_UI_FORBIDDEN
                    );

            ByteBuffer buffer =
                    ByteBuffer.wrap(plaintext);

            int usernameLength = buffer.getInt();

            if (usernameLength <= 0
                    || usernameLength > 1024
                    || buffer.remaining()
                            < usernameLength + 4) {

                throw new IOException(
                        "Invalid stored credentials."
                );
            }

            byte[] usernameBytes =
                    new byte[usernameLength];

            buffer.get(usernameBytes);

            String username = new String(
                    usernameBytes,
                    StandardCharsets.UTF_8
            );

            int passwordLength = buffer.getInt();

            if (passwordLength <= 0
                    || passwordLength > 512
                    || buffer.remaining()
                            != passwordLength * 2) {

                throw new IOException(
                        "Invalid stored password."
                );
            }

            password = new char[passwordLength];

            for (int i = 0; i < passwordLength; i++) {

                password[i] = buffer.getChar();
            }

            connect(
                    directory,
                    username,
                    password
            );

        } catch (Exception ex) {

            throw new IOException(
                    "Unable to restore SMB connection. "
                    + "Contact your BCIPL administrator.",
                    ex
            );

        } finally {

            if (plaintext != null) {

                Arrays.fill(
                        plaintext,
                        (byte) 0
                );
            }

            if (password != null) {

                Arrays.fill(
                        password,
                        '\0'
                );
            }
        }
    }

    private static boolean canReadConfig(
            Path directory
    ) {

        try (InputStream stream =
                     Files.newInputStream(
                             directory.resolve("config.pro")
                     )) {

            stream.read();

            return true;

        } catch (IOException ex) {

            return false;
        }
    }
}
