package com.bci.launcher;

import javax.net.ssl.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.X509Certificate;
import java.security.cert.CertificateException;
import java.util.*;
import java.util.concurrent.*;

public final class LanConfigurationService {

    private static final int UDP_PORT = 45831;
    private static final int TCP_PORT = 45832;

    private static final String DISCOVER
            = "BCIPL_DISCOVER_V2";

    private static final String RESPONSE
            = "BCIPL_ADMIN_V2";

    private static final String PROTOCOL
            = "BCIPL_CONFIG_V3";

    private static final long OFFLINE_TIMEOUT = 20000;

    private static final SecureRandom RANDOM
            = new SecureRandom();

    private LanConfigurationService() {
    }

    // ==========================================
    // MACHINE MODEL
    // ==========================================
    public record Machine(
            String id,
            String name,
            String ip,
            String user,
            String status,
            boolean online,
            long lastSeen,
            long configurationTime,
            String directory,
            String detail) {

    }

    private record Job(
            String id,
            String directory,
            String networkUsername,
            char[] networkPassword,
            long expires) {

        Job copy() {

            return new Job(
                    id,
                    directory,
                    networkUsername,
                    networkPassword.clone(),
                    expires
            );
        }

        void clearPassword() {

            Arrays.fill(
                    networkPassword,
                    '\0'
            );
        }
    }

    private static void clearPendingJob(
            ClientState state
    ) {

        if (state.pendingJob != null) {

            state.pendingJob.clearPassword();

            state.pendingJob = null;
        }
    }

    private record Invitation(String root, long expires, int remaining) {}

    private record Identity(
            SSLContext context,
            String fingerprint) {

    }

    private record Pairing(
            String fingerprint,
            String credential,
            String invitation,
            String root) {

    }

    private static final class ClientState {

        String id;
        String name;
        String ip;
        String user;
        String status = "Not configured";
        String directory = "";
        String detail = "";
        long configurationTime;
        long lastPersisted;
        long liveSeen;

        long lastSeen;

        Job pendingJob;

        boolean isOnline() {

            return System.currentTimeMillis()
                    - liveSeen < OFFLINE_TIMEOUT && liveSeen > 0;
        }
    }

    // ==========================================
    // LOCAL APPLICATION STORAGE
    // ==========================================
    private static Path storage() {

        String appData = System.getenv("LOCALAPPDATA");

        if (appData == null || appData.isBlank()) {
            appData = System.getProperty("user.home");
        }

        return Path.of(
                appData,
                "BCIPL",
                "Launcher",
                "lan-v2"
        );
    }

    private static Properties readProperties(
            Path file
    ) throws IOException {

        Properties properties = new Properties();

        if (Files.exists(file)) {

            try (InputStream in
                    = Files.newInputStream(file)) {

                properties.load(in);
            }
        }

        return properties;
    }

    private static void writeProperties(
            Path file,
            Properties properties
    ) throws IOException {

        Files.createDirectories(file.getParent());

        Path temp = Files.createTempFile(
                file.getParent(),
                "bcipl-",
                ".tmp"
        );

        try {

            try (OutputStream out
                    = Files.newOutputStream(temp)) {

                properties.store(out, "BCIPL Launcher");
            }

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

        } finally {

            Files.deleteIfExists(temp);
        }
    }

    private static String encode(byte[] bytes) {

        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(bytes);
    }

    private static byte[] decode(String value) {

        return Base64.getUrlDecoder().decode(value);
    }

    private static String randomSecret() {

        byte[] bytes = new byte[32];

        RANDOM.nextBytes(bytes);

        return encode(bytes);
    }

    private static String sha256(byte[] data)
            throws GeneralSecurityException {

        return encode(
                MessageDigest.getInstance("SHA-256")
                        .digest(data)
        );
    }

    private static String hashSecret(String value)
            throws GeneralSecurityException {

        return sha256(
                value.getBytes(StandardCharsets.UTF_8)
        );
    }

    private static boolean validSecret(String value) {

        try {

            return value != null
                    && value.length() == 43
                    && decode(value).length == 32;

        } catch (IllegalArgumentException ex) {

            return false;
        }
    }

    private static Thread daemon(
            Runnable task,
            String name
    ) {

        Thread thread = new Thread(task, name);

        thread.setDaemon(true);

        return thread;
    }

    // ==========================================
    // NETWORK DIRECTORY VALIDATION
    // ==========================================
    private static Path networkDirectory(String value)
            throws IOException {

        if (value == null
                || !value.startsWith("\\\\")
                || value.startsWith("\\\\?\\")
                || value.startsWith("\\\\.\\")) {

            throw new IOException(
                    "Select a shared UNC network directory."
            );
        }

        try {

            Path path = Path.of(value).normalize();

            if (!path.isAbsolute()
                    || path.getRoot() == null) {

                throw new IOException(
                        "Invalid network directory."
                );
            }

            return path;

        } catch (InvalidPathException ex) {

            throw new IOException(
                    "Invalid network directory.",
                    ex
            );
        }
    }

    private static void checkApprovedDirectory(
            Path path,
            String root
    ) throws IOException {

        Path approved = networkDirectory(root);

        if (!path.startsWith(approved)) {

            throw new IOException(
                    "Directory is outside the approved network share."
            );
        }
    }

    // ==========================================
    // AUTOMATIC ADMIN SECURITY INITIALIZATION
    // ==========================================
    private static String findKeytool() {

        Path executable = Path.of(
                System.getProperty("java.home"),
                "bin",
                "keytool.exe"
        );

        if (Files.isRegularFile(executable)) {
            return executable.toString();
        }

        String javaHome = System.getenv("JAVA_HOME");

        if (javaHome != null && !javaHome.isBlank()) {

            executable = Path.of(
                    javaHome,
                    "bin",
                    "keytool.exe"
            );

            if (Files.isRegularFile(executable)) {
                return executable.toString();
            }
        }

        return "keytool.exe";
    }

    private static synchronized Identity adminIdentity()
            throws Exception {

        Path folder = storage();

        Files.createDirectories(folder);

        Path keystore = folder.resolve("admin.p12");
        Path passwordFile = folder.resolve("admin.secret");

        if (Files.exists(keystore)
                && !Files.exists(passwordFile)) {

            throw new IOException(
                    "Admin identity password file is missing."
            );
        }

        if (!Files.exists(passwordFile)) {

            Files.writeString(
                    passwordFile,
                    randomSecret(),
                    StandardOpenOption.CREATE_NEW
            );
        }

        String password
                = Files.readString(passwordFile).trim();

        // Automatically create the Admin identity
        // during the first launch.
        if (!Files.exists(keystore)) {

            Path temp = Files.createTempFile(
                    folder,
                    "admin-",
                    ".p12"
            );

            Files.delete(temp);

            try {

                ProcessBuilder builder = new ProcessBuilder(
                        findKeytool(),
                        "-genkeypair",
                        "-alias", "admin",
                        "-keyalg", "RSA",
                        "-keysize", "3072",
                        "-validity", "1095",
                        "-storetype", "PKCS12",
                        "-keystore", temp.toString(),
                        "-dname", "CN=BCIPL-Admin",
                        "-ext", "EKU=serverAuth",
                        "-storepass:env", "BCIPL_TEMP_PASSWORD",
                        "-noprompt"
                );

                // Temporary process environment only.
                // No Windows user environment variable is created.
                builder.environment().put(
                        "BCIPL_TEMP_PASSWORD",
                        password
                );

                builder.redirectErrorStream(true);

                builder.redirectOutput(
                        folder.resolve("identity.log").toFile()
                );

                Process process;

                try {

                    process = builder.start();

                } catch (IOException ex) {

                    throw new IOException(
                            "Java keytool is unavailable. "
                            + "Use the full JDK runtime for Admin mode.",
                            ex
                    );
                }

                if (!process.waitFor(
                        30,
                        TimeUnit.SECONDS
                )) {

                    process.destroyForcibly();

                    throw new IOException(
                            "Admin identity initialization timed out."
                    );
                }

                if (process.exitValue() != 0) {

                    throw new IOException(
                            "Unable to initialize Admin identity. "
                            + "Check identity.log."
                    );
                }

                Files.move(
                        temp,
                        keystore,
                        StandardCopyOption.REPLACE_EXISTING
                );

            } finally {

                Files.deleteIfExists(temp);
            }
        }

        char[] secret = password.toCharArray();

        try {

            KeyStore store
                    = KeyStore.getInstance("PKCS12");

            try (InputStream in
                    = Files.newInputStream(keystore)) {

                store.load(in, secret);
            }

            KeyManagerFactory kmf
                    = KeyManagerFactory.getInstance(
                            KeyManagerFactory.getDefaultAlgorithm()
                    );

            kmf.init(store, secret);

            X509Certificate certificate
                    = (X509Certificate) store.getCertificate(
                            "admin"
                    );

            certificate.checkValidity();

            SSLContext context
                    = SSLContext.getInstance("TLS");

            context.init(
                    kmf.getKeyManagers(),
                    null,
                    RANDOM
            );

            return new Identity(
                    context,
                    sha256(certificate.getEncoded())
            );

        } finally {

            Arrays.fill(secret, '\0');
        }
    }

    // ==========================================
    // USER PAIRING
    // ==========================================
    public static boolean isPaired() {

        return Files.isRegularFile(
                storage().resolve("client.properties")
        );
    }

    public static void savePairing(String code)
            throws Exception {

        String[] parts = code.trim().split("\\.", -1);

        if (parts.length != 4
                || !"BCIPL2".equals(parts[0])
                || !validSecret(parts[1])
                || !validSecret(parts[2])) {

            throw new IOException(
                    "Invalid BCIPL pairing code."
            );
        }

        String root = new String(
                decode(parts[3]),
                StandardCharsets.UTF_8
        );

        networkDirectory(root);

        Pairing pairing = new Pairing(
                parts[1],
                randomSecret(),
                parts[2],
                root
        );

        persistPairing(pairing);
    }

    private static void persistPairing(Pairing pairing)
            throws IOException {

        Properties properties = new Properties();

        properties.setProperty(
                "fingerprint",
                pairing.fingerprint()
        );

        properties.setProperty(
                "credential",
                pairing.credential()
        );

        properties.setProperty(
                "invitation",
                pairing.invitation()
        );

        properties.setProperty(
                "root",
                pairing.root()
        );

        writeProperties(
                storage().resolve("client.properties"),
                properties
        );
    }

    private static Pairing readPairing()
            throws IOException {

        Properties properties = readProperties(
                storage().resolve("client.properties")
        );

        String pin = properties.getProperty(
                "fingerprint", ""
        );

        String credential = properties.getProperty(
                "credential", ""
        );

        String invitation = properties.getProperty(
                "invitation", ""
        );

        String root = properties.getProperty(
                "root", ""
        );

        if (!validSecret(pin)
                || !validSecret(credential)) {

            throw new IOException(
                    "User machine is not paired."
            );
        }

        networkDirectory(root);

        return new Pairing(
                pin,
                credential,
                invitation,
                root
        );
    }

    // ==========================================
    // TRUST ONLY THE PAIRED ADMIN
    // ==========================================
    private static SSLContext clientContext(
            String expectedFingerprint
    ) throws Exception {

        X509TrustManager trust
                = new X509TrustManager() {

            @Override
            public void checkServerTrusted(
                    X509Certificate[] chain,
                    String authType
            ) throws CertificateException {

                if (chain == null
                        || chain.length == 0) {

                    throw new CertificateException(
                            "Missing Admin identity."
                    );
                }

                try {

                    chain[0].checkValidity();

                    String actual
                            = sha256(chain[0].getEncoded());

                    if (!MessageDigest.isEqual(
                            decode(expectedFingerprint),
                            decode(actual))) {

                        throw new CertificateException(
                                "Untrusted Admin identity."
                        );
                    }

                } catch (GeneralSecurityException ex) {

                    throw new CertificateException(ex);
                }
            }

            @Override
            public void checkClientTrusted(
                    X509Certificate[] chain,
                    String authType
            ) throws CertificateException {

                throw new CertificateException(
                        "Client certificate authentication "
                        + "is not supported here."
                );
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {

                return new X509Certificate[0];
            }
        };

        SSLContext context
                = SSLContext.getInstance("TLS");

        context.init(
                null,
                new TrustManager[]{trust},
                RANDOM
        );

        return context;
    }

    // ==========================================
    // ADMIN SERVICE
    // ==========================================
    public static final class Admin
            implements AutoCloseable {

        private final Identity identity;

        private final DatagramSocket udp;
        private final SSLServerSocket tcp;

        private final Properties registry;
        private final AdminDataStore data;
        private String auditError = "";

        private final Map<String, Invitation> invitations
                = new HashMap<>();

        private final Map<String, ClientState> clients
                = new LinkedHashMap<>();

        private final Set<SSLSocket> connections
                = ConcurrentHashMap.newKeySet();

        private final ExecutorService workers
                = new ThreadPoolExecutor(
                        24, 24, 0,
                        TimeUnit.SECONDS,
                        new ArrayBlockingQueue<>(512),
                        r -> daemon(r, "BCIPL-Connection")
                );

        private volatile boolean closed;

        public Admin() throws Exception {

            identity = adminIdentity();

            registry = readProperties(
                    storage().resolve(
                            "authorized-clients.properties"
                    )
            );

            SSLServerSocket server
                    = (SSLServerSocket) identity.context()
                            .getServerSocketFactory()
                            .createServerSocket();

            DatagramSocket discovery = null;

            try {

                server.setEnabledProtocols(
                        new String[]{"TLSv1.3", "TLSv1.2"}
                );

                server.setNeedClientAuth(false);

                server.bind(new InetSocketAddress(TCP_PORT), 512);

                discovery = new DatagramSocket(UDP_PORT);
                data = new AdminDataStore();
                restoreMachines();
                data.add("ADMIN_SESSION", "", adminMachine(), "", adminUser(),
                        "", "", "Started", "Admin network service started");

            } catch (Exception ex) {

                server.close();

                if (discovery != null) {
                    discovery.close();
                }

                workers.shutdownNow();

                throw ex;
            }

            tcp = server;
            udp = discovery;

            daemon(
                    this::listenDiscovery,
                    "BCIPL-Discovery"
            ).start();

            daemon(
                    this::acceptClients,
                    "BCIPL-Admin"
            ).start();
        }

        public synchronized String createPairingCode(Path directory) throws Exception {
            return createPairingCode(directory, 1, 10);
        }

        public synchronized String createPairingCode(Path directory, int limit, int minutes) throws Exception {
            if (closed) throw new IOException("Admin service closed.");
            if (limit < 1 || limit > 1000 || minutes < 1 || minutes > 1440)
                throw new IOException("Invalid invitation limit or validity.");
            String root = networkDirectory(directory.toString()).getRoot().toString();
            long now = System.currentTimeMillis();
            invitations.entrySet().removeIf(entry -> entry.getValue().expires() <= now);
            String token = randomSecret();
            data.add("PAIRING", "", adminMachine(), "", adminUser(), "", root, "Invitation created",
                    "Maximum registrations: " + limit + "; validity minutes: " + minutes);
            invitations.put(hashSecret(token), new Invitation(root,
                    now + TimeUnit.MINUTES.toMillis(minutes), limit));
            return "BCIPL2." + identity.fingerprint() + "." + token + "."
                    + encode(root.getBytes(StandardCharsets.UTF_8));
        }

        public synchronized void cancelInvitations() throws IOException {
            int count = invitations.size();
            invitations.clear();
            data.add("PAIRING", "", adminMachine(), "", adminUser(), "", "", "Cancelled",
                    count + " invitation(s) cancelled");
        }

        public synchronized String lastDirectory() { return data.lastDirectory(); }
        public synchronized long lastApplied() { return data.lastApplied(); }
        public synchronized List<AdminDataStore.Event> history() { return data.history(); }
        public synchronized String auditError() { return auditError.isEmpty() ? data.auditError() : auditError; }

        private static String adminMachine() {
            return System.getenv().getOrDefault("COMPUTERNAME", "Unknown");
        }
        private static String adminUser() { return System.getProperty("user.name", "Unknown"); }

        public synchronized void recordAdminConfiguration(Path directory) throws IOException {
            if (closed) throw new IOException("Admin service closed.");
            data.add("ADMIN_CONFIG", "", adminMachine(), "", adminUser(), "",
                    directory.toString(), "Configured", "Admin user environment verified");
        }

        public synchronized void recordAdminFailure(Path directory) throws IOException {
            if (!closed) data.add("ADMIN_CONFIG", "", adminMachine(), "", adminUser(), "",
                    directory.toString(), "Failed", "Admin environment update or verification failed");
        }

        private void restoreMachines() throws IOException {
            Map<String, AdminDataStore.Event> seen = data.machines();
            Map<String, AdminDataStore.Event> latest = data.latestDeployments();
            for (String id : registry.stringPropertyNames()) {
                ClientState state = new ClientState();
                state.id = id;
                state.name = "Previously paired (" + id.substring(0, Math.min(8, id.length())) + ")";
                state.ip = "";
                state.user = "";
                AdminDataStore.Event e = seen.get(id);
                if (e != null) {
                    state.name = e.name(); state.ip = e.ip(); state.user = e.user();
                    state.lastSeen = e.time(); state.lastPersisted = e.time();
                }
                e = latest.get(id);
                if (e != null) {
                    if ("Pending".equals(e.status())) {
                        e = data.add("DEPLOYMENT", id, state.name, state.ip, state.user, e.job(),
                                e.directory(), "Unconfirmed", "Admin restarted before acknowledgement");
                    }
                    state.status = e.status(); state.directory = e.directory();
                    state.detail = e.detail(); state.configurationTime = e.time();
                }
                clients.put(id, state);
            }
        }

        private void finishJob(ClientState state, String status, String detail) throws IOException {
            Job job = state.pendingJob;
            if (job == null) return;
            AdminDataStore.Event e = data.add("DEPLOYMENT", state.id, state.name, state.ip,
                    state.user, job.id(), job.directory(), status, detail);
            state.status = e.status(); state.directory = e.directory();
            state.detail = e.detail(); state.configurationTime = e.time();
            clearPendingJob(state);
        }

        private void expirePendingJob(ClientState state) {
            if (state.pendingJob != null && System.currentTimeMillis() >= state.pendingJob.expires()) {
                try {
                    finishJob(state, "Unconfirmed", "Deployment expired without client acknowledgement");
                } catch (IOException ex) {
                    // Do not retain credentials after expiration even if disk writes fail.
                    clearPendingJob(state);
                    state.status = "Unconfirmed";
                    state.detail = "Deployment expired; audit write failed";
                    auditError = "Cannot write admin log";
                }
            }
        }

        // Do not persist arbitrary remote error text or credentials.
        private static String failureDetail(String message) {
            String m = message.toLowerCase(Locale.ROOT);
            if (m.contains("1219") || m.contains("credential conflict")) return "SMB credential conflict (1219)";
            if (m.contains("invalid windows network credentials")) return "Invalid Windows network credentials";
            if (m.contains("access denied")) return "SMB or file access denied";
            if (m.contains("outside")) return "Directory outside approved share";
            if (m.contains("could not be reached") || m.contains("network path")) return "Network share unreachable";
            if (m.contains("protected") || m.contains("restore smb")) return "Protected credential storage or reconnect failed";
            if (m.contains("environment") || m.contains("powershell")) return "User environment update or verification failed";
            if (m.contains("config.pro")) return "config.pro missing or unreadable";
            return "Client could not validate or apply configuration; check client diagnostics";
        }

        private synchronized boolean authorize(
                String credential,
                String invitation
        ) throws Exception {

            if (closed || !validSecret(credential)) {
                return false;
            }

            String clientId = hashSecret(credential);

            if (registry.containsKey(clientId)) {
                return true;
            }

            if (!validSecret(invitation)) {
                return false;
            }

            String invitationId
                    = hashSecret(invitation);

            Invitation pending
                    = invitations.get(invitationId);

            if (pending == null
                    || pending.expires()
                    <= System.currentTimeMillis() || pending.remaining() <= 0) {

                return false;
            }

            Properties updated = new Properties();

            updated.putAll(registry);

            updated.setProperty(
                    clientId,
                    pending.root()
            );

            writeProperties(
                    storage().resolve(
                            "authorized-clients.properties"
                    ),
                    updated
            );

            registry.setProperty(
                    clientId,
                    pending.root()
            );

            // Consume one registration only; retries of the same credential do not consume another.
            if (pending.remaining() == 1) invitations.remove(invitationId);
            else invitations.put(invitationId, new Invitation(pending.root(), pending.expires(), pending.remaining() - 1));

            return true;
        }

        private void listenDiscovery() {

            while (!closed) {

                try {

                    byte[] buffer = new byte[128];

                    DatagramPacket packet
                            = new DatagramPacket(
                                    buffer,
                                    buffer.length
                            );

                    udp.receive(packet);

                    String request = new String(
                            packet.getData(),
                            packet.getOffset(),
                            packet.getLength(),
                            StandardCharsets.UTF_8
                    );

                    if (!DISCOVER.equals(request)) {
                        continue;
                    }

                    byte[] reply = RESPONSE.getBytes(
                            StandardCharsets.UTF_8
                    );

                    udp.send(
                            new DatagramPacket(
                                    reply,
                                    reply.length,
                                    packet.getAddress(),
                                    packet.getPort()
                            )
                    );

                } catch (IOException ex) {

                    if (!closed) {
                        System.err.println(ex.getMessage());
                    }

                    break;
                }
            }
        }

        private void acceptClients() {

            while (!closed) {

                try {

                    SSLSocket socket
                            = (SSLSocket) tcp.accept();

                    connections.add(socket);

                    try {

                        workers.execute(
                                () -> handleClient(socket)
                        );

                    } catch (RejectedExecutionException ex) {

                        connections.remove(socket);
                        socket.close();
                    }

                } catch (IOException ex) {

                    if (!closed) {
                        System.err.println(ex.getMessage());
                    }

                    break;
                }
            }
        }

        private void handleClient(SSLSocket socket) {

            try (socket) {

                socket.setSoTimeout(5000);

                socket.startHandshake();

                DataInputStream in
                        = new DataInputStream(
                                socket.getInputStream()
                        );

                DataOutputStream out
                        = new DataOutputStream(
                                socket.getOutputStream()
                        );

                if (!PROTOCOL.equals(in.readUTF())) {
                    return;
                }

                String credential = in.readUTF();
                String invitation = in.readUTF();

                String name = in.readUTF();
                String user = in.readUTF();

                String acknowledgedJob = in.readUTF();
                String result = in.readUTF();
                String message = in.readUTF();

                if (name.length() > 200
                        || user.length() > 200
                        || message.length() > 2000) {

                    return;
                }

                if (!authorize(credential, invitation)) {

                    out.writeUTF("DENIED");
                    out.flush();

                    return;
                }

                String clientId
                        = hashSecret(credential);

                Job job;

                synchronized (this) {

                    if (closed) {
                        return;
                    }

                    ClientState state
                            = clients.computeIfAbsent(
                                    clientId,
                                    id -> new ClientState()
                            );

                    long now = System.currentTimeMillis();
                    boolean reconnecting = !state.isOnline();
                    boolean newMetadata = state.lastPersisted == 0
                            || !Objects.equals(state.name, name) || !Objects.equals(state.user, user)
                            || !Objects.equals(state.ip, socket.getInetAddress().getHostAddress());
                    state.id = clientId;
                    state.name = name;
                    state.user = user;
                    state.ip = socket.getInetAddress().getHostAddress();
                    state.lastSeen = now;
                    state.liveSeen = now;
                    if (newMetadata || reconnecting || now - state.lastPersisted >= 300000) {
                        data.add("CLIENT", clientId, name, state.ip, user, "", "", "", "Last contact");
                        state.lastPersisted = now;
                        if (newMetadata) data.add("PAIRING", clientId, name, state.ip, user,
                                "", "", "Registered/updated", "Authenticated client metadata");
                    }

                    // Process a matching acknowledgement before expiring it.
                    if (state.pendingJob != null && state.pendingJob.id().equals(acknowledgedJob)) {
                        if ("SUCCESS".equals(result)) {
                            finishJob(state, "Configured", "SMB access and user environment verified by client");
                        } else if ("FAILED".equals(result)) {
                            finishJob(state, "Failed", failureDetail(message));
                        }
                    }
                    expirePendingJob(state);

                    job = state.pendingJob == null
                            ? null
                            : state.pendingJob.copy();
                }

                try {

                    out.writeUTF(PROTOCOL);

                    out.writeUTF(
                            job == null ? "" : job.id()
                    );

                    out.writeUTF(
                            job == null ? "" : job.directory()
                    );

                    out.writeUTF(
                            job == null
                                    ? ""
                                    : job.networkUsername()
                    );

                    if (job == null) {

                        out.writeShort(0);

                    } else {

                        char[] password
                                = job.networkPassword();

                        out.writeShort(password.length);

                        for (char character : password) {

                            out.writeChar(character);
                        }
                    }

                    out.flush();

                } finally {

                    if (job != null) {

                        job.clearPassword();
                    }
                }

            } catch (Exception ex) {

                if (!closed) {

                    if (ex instanceof IOException && !(ex instanceof SocketException)
                            && !(ex instanceof SSLException) && !(ex instanceof EOFException)
                            && !(ex instanceof SocketTimeoutException)) {
                        // Detailed errors remain local; never print incoming credentials.
                        System.err.println("BCIPL connection or storage error: " + ex.getClass().getSimpleName());
                    } else {
                        System.err.println("BCIPL connection: " + ex.getClass().getSimpleName());
                    }
                }

            } finally {

                connections.remove(socket);
            }
        }

        public synchronized List<Machine> snapshot() {

            List<Machine> machines = new ArrayList<>();

            for (ClientState state : clients.values()) {

                expirePendingJob(state);

                boolean online = state.isOnline();

                machines.add(new Machine(
                        state.id,
                        state.name,
                        state.ip,
                        state.user,
                        state.status,
                        online, state.lastSeen, state.configurationTime, state.directory, state.detail
                ));
            }

            machines.sort(
                    Comparator.comparing(Machine::name)
                            .thenComparing(Machine::user)
                            .thenComparing(Machine::id)
            );

            return machines;
        }

        public synchronized boolean queueConfiguration(
                String clientId,
                Path directory
        ) throws IOException {

            return queueConfiguration(
                    clientId,
                    directory,
                    "",
                    new char[0]
            );
        }

        public synchronized boolean queueConfiguration(
                String clientId,
                Path directory,
                String networkUsername,
                char[] networkPassword
        ) throws IOException {

            ClientState state = clients.get(clientId);

            if (closed || state == null) {
                return false;
            }

            expirePendingJob(state);

            if (!state.isOnline()
                    || state.pendingJob != null) {

                return false;
            }

            Path path = networkDirectory(
                    directory.toString()
            );

            checkApprovedDirectory(
                    path,
                    registry.getProperty(clientId)
            );

            if (networkUsername == null
                    || networkPassword == null
                    || networkUsername.length() > 256
                    || networkPassword.length > 512
                    || networkUsername.isBlank()
                    != (networkPassword.length == 0)) {

                throw new IOException(
                        "Invalid network credentials."
                );
            }

            String jobId = UUID.randomUUID().toString();
            AdminDataStore.Event e = data.add("DEPLOYMENT", state.id, state.name, state.ip,
                    state.user, jobId, path.toString(), "Pending", "Queued for authenticated client");
            state.pendingJob = new Job(jobId, path.toString(), networkUsername,
                    networkPassword.clone(), System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(2));
            state.status = "Pending";
            state.directory = e.directory();
            state.detail = e.detail();
            state.configurationTime = e.time();

            return true;
        }

        @Override
        public void close() {

            closed = true;

            synchronized (this) {

                for (ClientState state : clients.values()) {
                    try {
                        if (state.pendingJob != null)
                            finishJob(state, "Unconfirmed", "Admin stopped before acknowledgement");
                        if (state.lastSeen > state.lastPersisted)
                            data.add("CLIENT", state.id, state.name, state.ip, state.user, "", "", "", "Last contact");
                    } catch (IOException ex) {
                        auditError = "Cannot write admin log";
                    } finally {
                        clearPendingJob(state);
                    }
                }
                invitations.clear();
                try {
                    data.add("ADMIN_SESSION", "", adminMachine(), "", adminUser(), "", "", "Stopped", "Admin network service stopped");
                } catch (IOException ex) {
                    auditError = "Cannot write admin log";
                }
            }

            udp.close();

            try {
                tcp.close();
            } catch (IOException ignored) {
            }

            for (SSLSocket socket : connections) {

                try {
                    socket.close();
                } catch (IOException ignored) {
                }
            }

            workers.shutdownNow();
        }
    }

    // ==========================================
    // CLIENT SERVICE
    // ==========================================
    public static final class Client
            implements AutoCloseable {

        private Pairing pairing;

        private final SSLContext tls;

        private final Runnable onConfigurationChanged;

        private final ScheduledExecutorService scheduler
                = Executors.newSingleThreadScheduledExecutor(
                        r -> daemon(r, "BCIPL-Client")
                );

        private InetAddress adminAddress;

        private String lastJob = "";
        private String lastResult = "";
        private String lastMessage = "";

        private volatile boolean closed;

        public Client(
                Runnable onConfigurationChanged
        ) throws Exception {

            pairing = readPairing();

            tls = clientContext(
                    pairing.fingerprint()
            );

            this.onConfigurationChanged
                    = onConfigurationChanged;

            scheduler.schedule(this::pollAgain, RANDOM.nextInt(4000), TimeUnit.MILLISECONDS);
        }

        private void pollAgain() {
            try { synchronize(); }
            finally {
                if (!closed) {
                    try {
                        scheduler.schedule(this::pollAgain, 3500 + RANDOM.nextInt(3000), TimeUnit.MILLISECONDS);
                    } catch (RejectedExecutionException ignored) {}
                }
            }
        }

        // Find Admin on connected networks.
        private InetAddress discoverAdmin()
                throws IOException {

            try (DatagramSocket socket
                    = new DatagramSocket()) {

                socket.setBroadcast(true);
                socket.setSoTimeout(1500);

                byte[] request = DISCOVER.getBytes(
                        StandardCharsets.UTF_8
                );

                Set<InetAddress> addresses
                        = new LinkedHashSet<>();

                addresses.add(
                        InetAddress.getByName(
                                "255.255.255.255"
                        )
                );

                Enumeration<NetworkInterface> interfaces
                        = NetworkInterface.getNetworkInterfaces();

                while (interfaces != null
                        && interfaces.hasMoreElements()) {

                    NetworkInterface network
                            = interfaces.nextElement();

                    if (!network.isUp()
                            || network.isLoopback()) {

                        continue;
                    }

                    for (InterfaceAddress address
                            : network.getInterfaceAddresses()) {

                        if (address.getBroadcast() != null) {

                            addresses.add(
                                    address.getBroadcast()
                            );
                        }
                    }
                }

                for (InetAddress address : addresses) {

                    try {

                        socket.send(
                                new DatagramPacket(
                                        request,
                                        request.length,
                                        address,
                                        UDP_PORT
                                )
                        );

                    } catch (IOException ignored) {
                    }
                }

                byte[] buffer = new byte[128];

                DatagramPacket reply
                        = new DatagramPacket(
                                buffer,
                                buffer.length
                        );

                try {

                    socket.receive(reply);

                } catch (SocketTimeoutException ex) {

                    return null;
                }

                String response = new String(
                        reply.getData(),
                        reply.getOffset(),
                        reply.getLength(),
                        StandardCharsets.UTF_8
                );

                return RESPONSE.equals(response)
                        ? reply.getAddress()
                        : null;
            }
        }

        private void synchronize() {

            if (closed) {
                return;
            }
            char[] networkPassword = null;
            try {

                if (adminAddress == null) {
                    adminAddress = discoverAdmin();
                }

                if (adminAddress == null) {
                    return;
                }

                String jobId;
                String directory;
                String networkUsername;
                try (SSLSocket socket
                        = (SSLSocket) tls
                                .getSocketFactory()
                                .createSocket()) {

                            socket.setEnabledProtocols(
                                    new String[]{"TLSv1.3", "TLSv1.2"}
                            );

                            socket.connect(
                                    new InetSocketAddress(
                                            adminAddress,
                                            TCP_PORT
                                    ),
                                    3000
                            );

                            socket.setSoTimeout(5000);

                            // Verifies paired Admin identity.
                            socket.startHandshake();

                            DataOutputStream out
                                    = new DataOutputStream(
                                            socket.getOutputStream()
                                    );

                            DataInputStream in
                                    = new DataInputStream(
                                            socket.getInputStream()
                                    );

                            String machine
                                    = System.getenv("COMPUTERNAME");

                            if (machine == null) {
                                machine = "Unknown";
                            }

                            out.writeUTF(PROTOCOL);

                            out.writeUTF(pairing.credential());
                            out.writeUTF(pairing.invitation());

                            out.writeUTF(machine);

                            out.writeUTF(
                                    System.getProperty(
                                            "user.name",
                                            "Unknown"
                                    )
                            );

                            out.writeUTF(lastJob);
                            out.writeUTF(lastResult);
                            out.writeUTF(lastMessage);

                            out.flush();

                            String response = in.readUTF();

                            if (!PROTOCOL.equals(response)) {

                                throw new IOException(
                                        "Client authorization rejected. "
                                        + "Check or renew pairing."
                                );
                            }

                            jobId = in.readUTF();

                            directory = in.readUTF();

                            networkUsername = in.readUTF();

                            int passwordLength
                                    = in.readUnsignedShort();

                            if (passwordLength > 512) {

                                throw new IOException(
                                        "Invalid credential payload."
                                );
                            }

                            networkPassword
                                    = new char[passwordLength];

                            for (int i = 0; i < passwordLength; i++) {

                                networkPassword[i] = in.readChar();
                            }
                        }

                        // Enrollment completed.
                        // Remove the one-time invitation locally.
                        if (!pairing.invitation().isEmpty()) {

                            Pairing updated = new Pairing(
                                    pairing.fingerprint(),
                                    pairing.credential(),
                                    "",
                                    pairing.root()
                            );

                            persistPairing(updated);

                            pairing = updated;
                        }

                        if (!closed
                                && !jobId.isBlank()
                                && !jobId.equals(lastJob)) {

                            applyConfiguration(
                                    jobId,
                                    directory,
                                    networkUsername,
                                    networkPassword
                            );
                        }

            } catch (Exception ex) {

                adminAddress = null;

                if (!closed) {

                    System.err.println(
                            "BCIPL network: "
                            + ex.getMessage()
                    );
                }
            } finally {

                if (networkPassword != null) {

                    Arrays.fill(
                            networkPassword,
                            '\0'
                    );
                }
            }
        }

        private void applyConfiguration(
                String jobId,
                String directory,
                String networkUsername,
                char[] networkPassword
        ) {

            lastJob = jobId;

            try {

                Path path = networkDirectory(directory);

                // Verify the authorized share before
                // sending any credentials to it.
                checkApprovedDirectory(
                        path,
                        pairing.root()
                );

                boolean useCredentials
                        = networkUsername != null
                        && !networkUsername.isBlank()
                        && networkPassword != null
                        && networkPassword.length > 0;

                if (useCredentials) {

                    NetworkCredentialManager.connect(
                            path,
                            networkUsername,
                            networkPassword
                    );

                } else {

                    NetworkCredentialManager.restoreIfSaved(
                            path
                    );
                }

                // Validate the actual directory and file.
                Path approvedReal
                        = networkDirectory(pairing.root())
                                .toRealPath();

                Path actualDirectory
                        = path.toRealPath();

                Path actualConfig
                        = path.resolve("config.pro")
                                .toRealPath();

                if (!actualDirectory.startsWith(approvedReal)
                        || !actualConfig.startsWith(approvedReal)) {

                    throw new IOException(
                            "Configuration is outside "
                            + "the approved network share."
                    );
                }

                CreoConfigManager.validateDirectory(
                        path.toString()
                );

                if (closed) {

                    throw new IOException(
                            "Client service is closed."
                    );
                }

                // Remember credentials only after the
                // configuration directory is validated.
                if (useCredentials) {

                    NetworkCredentialManager.remember(
                            path,
                            networkUsername,
                            networkPassword
                    );
                }

                // Existing user environment functionality.
                CreoConfigManager.saveConfigDirectory(path);

                lastResult = "SUCCESS";

                lastMessage
                        = "SMB access verified and "
                        + "user environment updated.";

            } catch (Exception ex) {

                lastResult = "FAILED";

                String message = ex.getMessage();

                if (message == null) {
                    message = ex.toString();
                }

                lastMessage = message.substring(
                        0,
                        Math.min(message.length(), 1500)
                );

                return;
            }

            if (onConfigurationChanged != null) {

                try {

                    onConfigurationChanged.run();

                } catch (RuntimeException ex) {

                    System.err.println(
                            "Configuration UI refresh failed."
                    );
                }
            }
        }

        @Override
        public void close() {

            closed = true;

            scheduler.shutdownNow();
        }
    }
}
