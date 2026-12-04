package com.bci.launcher;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.awt.image.BaseMultiResolutionImage;

import java.net.URL;
import java.nio.file.Path;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.Locale;
import java.util.Objects;
import java.util.Arrays;
import java.util.List;

import java.util.Set;
import java.util.HashSet;
import java.util.ArrayList;

public final class LauncherAccess extends JFrame {

    // =====================================================
    // BCIPL COMMON THEME
    // =====================================================
    private static final Color BG = new Color(10, 16, 31);
    private static final Color PANEL = new Color(18, 27, 47);
    private static final Color PANEL_ALT = new Color(23, 35, 59);
    private static final Color BLUE = new Color(48, 125, 246);
    private static final Color BLUE_HOVER = new Color(35, 103, 215);
    private static final Color TEXT = new Color(240, 245, 255);
    private static final Color MUTED = new Color(155, 169, 194);
    private static final Color BORDER = new Color(42, 57, 83);
    private static final Color GREEN = new Color(102, 220, 166);
    private static final Color RED = new Color(255, 135, 135);
    private static final Color ORANGE = new Color(255, 180, 100);
    private static final Color TITLE_BG = new Color(7, 12, 24);
    private static final Color CLOSE_HOVER = new Color(196, 43, 28);

    private static final int TITLE_BAR_HEIGHT = 36;
    private static final int HEADER_LOGO_SIZE = 80;
    private static final int BUTTON_RADIUS = 8;

    private static final String HOME = "HOME";
    private static final String LOGIN = "LOGIN";
    private static final String ADMIN = "ADMIN";

    // Development credentials only.
    private static final String ADMIN_USERNAME = "arun";
    private static final String ADMIN_PASSWORD = "arun";

    private final CardLayout cardLayout = new CardLayout();
    private final JPanel screens = new JPanel(cardLayout);

    private final JTextField usernameField = new JTextField(24);
    private final JPasswordField passwordField = new JPasswordField(24);
    private final JLabel loginStatus = new JLabel(" ");

    private final JTextField directoryField = new JTextField();

    private final JLabel configStatus
            = new JLabel("Select the directory containing config.pro");

    private final JLabel machineStatus
            = new JLabel("Network discovery not yet enabled");

    private final JLabel selectionStatus
            = new JLabel("0 machines selected");

    private final JCheckBox selectAll
            = new JCheckBox("Select All");

    private final JButton loginButton
            = createButton("Login", true);

    private final JButton browseButton
            = createButton("Browse", false);

    private final JButton createShareButton
            = createButton("Create Share", false);

    private boolean shareBusy = false;

    private boolean deploymentBusy = false;

    private final JButton validateButton
            = createButton("Validate", false);

    private final JButton refreshButton
            = createButton("Refresh Machines", false);

    private final JButton deployButton
            = createButton("Apply Configuration", true);

    private Path validatedDirectory;

    private LanConfigurationService.Admin lanAdmin;

    private List<LanConfigurationService.Machine> lanRows
            = new ArrayList<>();

    private final javax.swing.Timer machineRefreshTimer
            = new javax.swing.Timer(
                    2000,
                    e -> refreshMachineList()
            );

    private final JButton pairingButton = createButton("Pair Machines", false);
    private final JButton cancelPairingButton = createButton("Cancel Invitations", false);
    private final JTextField machineSearch = new JTextField(15);
    private final JComboBox<String> statusFilter = new JComboBox<>(new String[]{
        "All", "Not configured", "Pending", "Configured", "Failed", "Unconfirmed"});
    private final JComboBox<String> connectionFilter = new JComboBox<>(new String[]{"All", "Online", "Offline"});
    private final JTextField dateFrom = new JTextField(10);
    private final JTextField dateTo = new JTextField(10);
    private final JLabel filterStatus = new JLabel(" ");
    private final JLabel summaryStatus = new JLabel(" ");
    private final JLabel lastAppliedStatus = new JLabel("No recorded Admin deployment");
    private final JTabbedPane adminTabs = new JTabbedPane();
    private final DefaultTableModel historyModel = new DefaultTableModel(
            new Object[]{"Date / Time", "Event", "Machine", "IP Address", "Windows User", "Status", "Directory", "Details"}, 0) {
        @Override public boolean isCellEditable(int row, int column) { return false; }
    };
    private final JTable historyTable = new AdminTable(historyModel);
    private List<AdminDataStore.Event> historyRows = List.of();
    private List<AdminDataStore.Event> lastHistory = List.of();
    private List<LanConfigurationService.Machine> allMachines = List.of();
    private boolean rebuildingTable;
    private Rectangle homeBounds;
    private boolean adminScreen;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd-MM-uuuu").withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd-MM-uuuu HH:mm:ss");

    private boolean lanStartInProgress = false;
    private boolean lanRequested = false;

    private final DefaultTableModel machineModel
            = new DefaultTableModel(
                    new Object[]{
                        "Select",
                        "Machine Name",
                        "IP Address",
                        "Windows User",
                        "Configuration Status",
                        "Connection",
                        "Config. Date / Time",
                        "Last Connected",
                        "Configuration Directory",
                        "Details"
                    }, 0) {

        @Override
        public Class<?> getColumnClass(int column) {
            return column == 0
                    ? Boolean.class
                    : String.class;
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return column == 0 && row >= 0 && row < lanRows.size() && !deploymentBusy;
        }
    };

    private final JTable machineTable
            = new AdminTable(machineModel);

    private void startLanAdmin() {

        lanRequested = true;

        if (lanAdmin != null || lanStartInProgress) {
            return;
        }

        lanStartInProgress = true;

        machineStatus.setForeground(MUTED);

        machineStatus.setText(
                "Initializing network discovery..."
        );

        refreshButton.setEnabled(false);
        pairingButton.setEnabled(false);

        SwingWorker<LanConfigurationService.Admin, Void> worker
                = new SwingWorker<>() {

            @Override
            protected LanConfigurationService.Admin doInBackground()
                    throws Exception {

                return new LanConfigurationService.Admin();
            }

            @Override
            protected void done() {

                lanStartInProgress = false;

                try {

                    LanConfigurationService.Admin service = get();

                    if (!lanRequested || !isDisplayable()) {

                        service.close();

                        return;
                    }

                    lanAdmin = service;

                    pairingButton.setEnabled(true);
                    cancelPairingButton.setEnabled(true);
                    refreshButton.setEnabled(true);
                    restoreAdminDirectory(service);

                    refreshButton.setToolTipText(
                            "Refresh connected BCIPL clients"
                    );

                    deployButton.setToolTipText(
                            "Apply configuration to selected clients"
                    );

                    machineStatus.setForeground(GREEN);

                    machineStatus.setText(
                            "Network discovery active"
                    );

                    machineRefreshTimer.start();

                    refreshMachineList();

                } catch (Exception ex) {

                    if (!lanRequested || !isDisplayable()) {
                        return;
                    }

                    machineStatus.setForeground(RED);

                    machineStatus.setText(
                            "Network initialization failed"
                    );

                    JOptionPane.showMessageDialog(
                            LauncherAccess.this,
                            rootMessage(ex),
                            "Network Service",
                            JOptionPane.ERROR_MESSAGE
                    );
                }
            }
        };

        worker.execute();
    }

    private void generatePairingCode() {

        if (lanAdmin == null) {

            JOptionPane.showMessageDialog(
                    this,
                    "Network service is not running."
            );

            return;
        }

        if (validatedDirectory == null) {

            JOptionPane.showMessageDialog(
                    this,
                    "Select and validate the shared "
                    + "configuration directory first."
            );

            return;
        }

        JComboBox<String> mode = new JComboBox<>(new String[]{"Bulk pairing", "Single machine"});
        JSpinner count = new JSpinner(new SpinnerNumberModel(150, 1, 1000, 1));
        JSpinner validity = new JSpinner(new SpinnerNumberModel(60, 1, 1440, 1));
        mode.addActionListener(e -> {
            boolean bulk = mode.getSelectedIndex() == 0;
            count.setEnabled(bulk);
            count.setValue(bulk ? 150 : 1);
            validity.setValue(bulk ? 60 : 10);
        });
        JPanel options = new JPanel(new GridLayout(0, 1, 0, 6));
        options.add(new JLabel("Pairing mode")); options.add(mode);
        options.add(new JLabel("Maximum registrations")); options.add(count);
        options.add(new JLabel("Validity (minutes)")); options.add(validity);
        options.add(new JLabel("Share privately with authorized employees only."));
        if (JOptionPane.showConfirmDialog(this, options, "Pair Machines",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        try {
            count.commitEdit(); validity.commitEdit();
            int limit = mode.getSelectedIndex() == 0 ? (Integer) count.getValue() : 1;
            int minutes = (Integer) validity.getValue();
            String code = lanAdmin.createPairingCode(validatedDirectory, limit, minutes);

            JTextArea codeField = new JTextArea(code);

            codeField.setRows(4);
            codeField.setColumns(40);

            codeField.setLineWrap(true);
            codeField.setWrapStyleWord(true);
            codeField.setEditable(false);

            codeField.setBackground(BG);
            codeField.setForeground(TEXT);

            codeField.setFont(
                    new Font("Monospaced", Font.PLAIN, 12)
            );

            JPanel panel = new JPanel(
                    new BorderLayout(0, 10)
            );

            panel.add(
                    new JLabel(
                            "Share this code privately with authorized employees."
                    ),
                    BorderLayout.NORTH
            );

            panel.add(
                    new JScrollPane(codeField),
                    BorderLayout.CENTER
            );

            panel.add(
                    new JLabel(
                            "Up to " + limit + " registration(s) - valid for " + minutes + " minutes"
                    ),
                    BorderLayout.SOUTH
            );

            int option = JOptionPane.showOptionDialog(
                    this,
                    panel,
                    "Pair New Machine",
                    JOptionPane.DEFAULT_OPTION,
                    JOptionPane.INFORMATION_MESSAGE,
                    null,
                    new String[]{"Copy Code", "Close"},
                    "Copy Code"
            );

            if (option == 0) {

                java.awt.datatransfer.StringSelection selection
                        = new java.awt.datatransfer.StringSelection(
                                code
                        );

                Toolkit.getDefaultToolkit()
                        .getSystemClipboard()
                        .setContents(selection, null);
            }

        } catch (Exception ex) {

            JOptionPane.showMessageDialog(
                    this,
                    rootMessage(ex),
                    "Machine Pairing",
                    JOptionPane.ERROR_MESSAGE
            );
        }
    }

    private boolean pairUserMachine() {

        String code = JOptionPane.showInputDialog(
                this,
                "Enter the pairing code "
                + "provided by your administrator.",
                "Connect to BCIPL Administrator",
                JOptionPane.PLAIN_MESSAGE
        );

        if (code == null || code.isBlank()) {

            return false;
        }

        try {

            LanConfigurationService.savePairing(code);

            return true;

        } catch (Exception ex) {

            JOptionPane.showMessageDialog(
                    this,
                    rootMessage(ex),
                    "Invalid Pairing Code",
                    JOptionPane.ERROR_MESSAGE
            );

            return false;
        }
    }

    private void stopLanAdmin() {

        lanRequested = false;

        pairingButton.setEnabled(false);
        cancelPairingButton.setEnabled(false);
        machineRefreshTimer.stop();

        if (lanAdmin != null) {

            lanAdmin.close();
            lanAdmin = null;
        }

        lanRows = new ArrayList<>();
        allMachines = List.of();
        historyRows = List.of();
        lastHistory = List.of();
        machineModel.setRowCount(0);
        historyModel.setRowCount(0);
        directoryField.setText("");
        lastAppliedStatus.setText("No recorded Admin deployment");
        summaryStatus.setText(" ");

        refreshButton.setEnabled(false);
        deployButton.setEnabled(false);

        selectAll.setEnabled(false);
        selectAll.setSelected(false);
        validatedDirectory = null;
    }

    private static boolean eligible(LanConfigurationService.Machine machine) {
        return machine.online() && !"Pending".equals(machine.status());
    }

    private static String formatTime(long millis) {
        return millis <= 0 ? "" : DATE_TIME.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()));
    }

    private boolean matchesDate(long millis, LocalDate from, LocalDate to) {
        if (from == null && to == null) return true;
        if (millis <= 0) return false;
        LocalDate d = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate();
        return (from == null || !d.isBefore(from)) && (to == null || !d.isAfter(to));
    }

    private LocalDate parseDate(String value) {
        return value.isBlank() ? null : LocalDate.parse(value.trim(), DATE);
    }

    private boolean matchesSearch(String... values) {
        String q = machineSearch.getText().trim().toLowerCase(Locale.ROOT);
        return String.join(" ", values).toLowerCase(Locale.ROOT).contains(q);
    }

    private void restoreAdminDirectory(LanConfigurationService.Admin service) {
        String recorded = service.lastDirectory();
        lastAppliedStatus.setText(service.lastApplied() > 0
                ? "Last Admin configuration: " + formatTime(service.lastApplied())
                : "No deployment recorded in this version");
        if (!recorded.isBlank()) {
            if (directoryField.getText().isBlank()) {
                directoryField.setText(recorded);
                validateDirectory();
            }
            return;
        }
        new SwingWorker<String, Void>() {
            @Override protected String doInBackground() throws Exception {
                return CreoConfigManager.readUserDirectory();
            }
            @Override protected void done() {
                if (lanAdmin != service || !directoryField.getText().isBlank()) return;
                try {
                    String path = get();
                    if (path != null && !path.isBlank()) {
                        directoryField.setText(path);
                        validateDirectory();
                    }
                } catch (Exception ex) {
                    configStatus.setText("Could not restore previous directory; browse or enter it.");
                }
            }
        }.execute();
    }

    private void refreshMachineList() {
        if (lanAdmin == null || machineTable.isEditing()) return;
        allMachines = lanAdmin.snapshot();
        List<AdminDataStore.Event> history = lanAdmin.history();
        if (!history.equals(lastHistory)) lastHistory = history;
        long online = allMachines.stream().filter(LanConfigurationService.Machine::online).count();
        long configured = allMachines.stream().filter(m -> m.status().equals("Configured")).count();
        long pending = allMachines.stream().filter(m -> m.status().equals("Pending")).count();
        long failed = allMachines.stream().filter(m -> m.status().equals("Failed")).count();
        long unconfirmed = allMachines.stream().filter(m -> m.status().equals("Unconfirmed")).count();
        summaryStatus.setText("Registered: " + allMachines.size() + "    |    Online: " + online
                + "    |    Offline: " + (allMachines.size() - online) + "    |    Configured: "
                + configured + "    |    Pending: " + pending + "    |    Failed: " + failed
                + "    |    Unconfirmed: " + unconfirmed);
        String error = lanAdmin.auditError();
        machineStatus.setForeground(error.isEmpty() ? MUTED : RED);
        machineStatus.setText(error.isEmpty() ? online + " online | " + allMachines.size() + " registered client(s)" : error);
        applyFilters();
    }

    private void applyFilters() {
        if (rebuildingTable) return;
        if (machineTable.isEditing() && !machineTable.getCellEditor().stopCellEditing()) return;
        LocalDate from, to;
        try {
            from = parseDate(dateFrom.getText());
            to = parseDate(dateTo.getText());
            if (from != null && to != null && from.isAfter(to)) throw new IllegalArgumentException();
        } catch (RuntimeException ex) {
            filterStatus.setForeground(ORANGE);
            filterStatus.setText("Use DD-MM-YYYY; From must not be later than To.");
            rebuildingTable = true;
            try { lanRows = List.of(); machineModel.setRowCount(0); historyRows = List.of(); historyModel.setRowCount(0); }
            finally { rebuildingTable = false; }
            updateSelectionStatus();
            return;
        }
        String status = String.valueOf(statusFilter.getSelectedItem());
        String connection = String.valueOf(connectionFilter.getSelectedItem());
        List<LanConfigurationService.Machine> filtered = allMachines.stream()
                .filter(m -> (status.equals("All") || status.equals(m.status()))
                    && (connection.equals("All") || connection.equals(m.online() ? "Online" : "Offline"))
                    && matchesDate(m.configurationTime(), from, to)
                    && matchesSearch(m.name(), m.ip(), m.user()))
                .toList();
        Set<String> selectedIds = new HashSet<>();
        for (int row = 0; row < Math.min(machineModel.getRowCount(), lanRows.size()); row++) {
            if (Boolean.TRUE.equals(machineModel.getValueAt(row, 0))) selectedIds.add(lanRows.get(row).id());
        }
        boolean sameOrder = filtered.size() == lanRows.size();
        if (sameOrder) {
            for (int i = 0; i < filtered.size(); i++) {
                if (!filtered.get(i).id().equals(lanRows.get(i).id())) { sameOrder = false; break; }
            }
        }
        rebuildingTable = true;
        try {
            lanRows = filtered;
            if (!sameOrder || machineModel.getRowCount() != filtered.size()) machineModel.setRowCount(0);
            for (int i = 0; i < filtered.size(); i++) {
                LanConfigurationService.Machine m = filtered.get(i);
                Object[] row = {selectedIds.contains(m.id()), m.name(), m.ip(), m.user(),
                    m.status(), m.online() ? "Online" : "Offline", formatTime(m.configurationTime()),
                    formatTime(m.lastSeen()), m.directory(), m.detail()};
                if (i >= machineModel.getRowCount()) machineModel.addRow(row);
                else for (int col = 0; col < row.length; col++) {
                    if (!Objects.equals(machineModel.getValueAt(i, col), row[col]))
                        machineModel.setValueAt(row[col], i, col);
                }
            }
            List<AdminDataStore.Event> h = new ArrayList<>();
            for (int i = lastHistory.size() - 1; i >= 0; i--) {
                AdminDataStore.Event e = lastHistory.get(i);
                if ((status.equals("All") || status.equals(e.status())) && matchesDate(e.time(), from, to)
                        && matchesSearch(e.name(), e.ip(), e.user())) h.add(e);
            }
            if (!h.equals(historyRows)) {
                historyRows = List.copyOf(h);
                historyModel.setRowCount(0);
                for (AdminDataStore.Event e : h) historyModel.addRow(new Object[]{
                    formatTime(e.time()), e.type(), e.name(), e.ip(), e.user(), e.status(), e.directory(), e.detail()});
            }
        } finally { rebuildingTable = false; }
        filterStatus.setForeground(MUTED);
        filterStatus.setText(adminTabs.getSelectedIndex() == 1
                ? historyRows.size() + " history events | Connection filter applies to Machines only"
                : "Showing " + filtered.size() + " of " + allMachines.size() + " machines");
        updateSelectionStatus();
    }

    private void cancelInvitations() {
        if (lanAdmin == null) return;
        if (JOptionPane.showConfirmDialog(this, "Cancel all outstanding pairing codes? Existing registrations are retained.",
                "Cancel Invitations", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        try { lanAdmin.cancelInvitations(); refreshMachineList(); }
        catch (Exception ex) { JOptionPane.showMessageDialog(this, rootMessage(ex), "Pairing", JOptionPane.ERROR_MESSAGE); }
    }

    private void openLogs() {
        try {
            Files.createDirectories(AdminDataStore.folder());
            Desktop.getDesktop().open(AdminDataStore.folder().toFile());
        } catch (Exception ex) { JOptionPane.showMessageDialog(this, rootMessage(ex), "Open Logs", JOptionPane.ERROR_MESSAGE); }
    }

    private static String csv(String value) {
        // Prevent spreadsheet formula execution in untrusted machine/user names.
        if (!value.isEmpty() && "=+-@\t\r".indexOf(value.charAt(0)) >= 0) value = "'" + value;
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    private void exportHistory() {
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new java.io.File("BCIPL-deployment-history.csv"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        Path path = chooser.getSelectedFile().toPath();
        if (Files.exists(path) && JOptionPane.showConfirmDialog(this, "Replace existing export?",
                "Export History", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        List<AdminDataStore.Event> rows = List.copyOf(historyRows);
        new SwingWorker<Void, Void>() {
            @Override protected Void doInBackground() throws Exception {
                try (java.io.BufferedWriter out = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
                    out.write("\uFEFFDate / Time,Event,Machine,IP Address,Windows User,Job ID,Status,Directory,Details\r\n");
                    for (AdminDataStore.Event e : rows) {
                        out.write(String.join(",", csv(formatTime(e.time())), csv(e.type()), csv(e.name()),
                                csv(e.ip()), csv(e.user()), csv(e.job()), csv(e.status()), csv(e.directory()), csv(e.detail())));
                        out.write("\r\n");
                    }
                }
                return null;
            }
            @Override protected void done() {
                try { get(); JOptionPane.showMessageDialog(LauncherAccess.this, "Exported " + rows.size() + " history records."); }
                catch (Exception ex) { JOptionPane.showMessageDialog(LauncherAccess.this, rootMessage(ex), "Export failed", JOptionPane.ERROR_MESSAGE); }
            }
        }.execute();
    }

    private void showRecordDetails(JTable table) {
        int row = table.getSelectedRow();
        if (row < 0) return;
        StringBuilder text = new StringBuilder();
        for (int col = table == machineTable ? 1 : 0; col < table.getColumnCount(); col++) {
            text.append(table.getColumnName(col)).append(": ").append(table.getValueAt(row, col)).append("\n");
        }
        JTextArea area = new JTextArea(text.toString(), 12, 65);
        area.setEditable(false); area.setLineWrap(true); area.setWrapStyleWord(true);
        JOptionPane.showMessageDialog(this, new JScrollPane(area), "Record Details", JOptionPane.INFORMATION_MESSAGE);
    }

    private void deploySelectedConfiguration() {

        if (shareBusy || deploymentBusy) {
            return;
        }

        if (lanAdmin == null
                || validatedDirectory == null) {

            JOptionPane.showMessageDialog(
                    this,
                    "Validate the configuration directory first."
            );

            return;
        }

        Path directory = validatedDirectory;

        if (!NetworkShareManager.isNetworkPath(
                directory.toString())) {

            JOptionPane.showMessageDialog(
                    this,
                    "Select or create a shared directory."
            );

            return;
        }

        if (machineTable.isEditing()) {

            if (!machineTable.getCellEditor()
                    .stopCellEditing()) {
                return;
            }
        }

        List<LanConfigurationService.Machine> targets
                = new ArrayList<>();
        int skipped = 0;

        for (int row = 0;
                row < machineModel.getRowCount();
                row++) {

            if (row < lanRows.size() && Boolean.TRUE.equals(machineModel.getValueAt(row, 0))) {
                if (eligible(lanRows.get(row))) targets.add(lanRows.get(row));
                else skipped++;
            }
        }

        if (targets.isEmpty()) {
            return;
        }

        LanConfigurationService.Admin service
                = lanAdmin;

        // ==========================================
        // NETWORK AUTHENTICATION DIALOG
        // ==========================================
        JCheckBox useCredentials = new JCheckBox(
                "Use Windows network credentials",
                true
        );

        JTextField networkUserField
                = new JTextField(28);

        JPasswordField networkPasswordField
                = new JPasswordField(28);

        styleField(networkUserField);
        styleField(networkPasswordField);

        useCredentials.addActionListener(e -> {

            boolean enabled
                    = useCredentials.isSelected();

            networkUserField.setEnabled(enabled);
            networkPasswordField.setEnabled(enabled);

            if (!enabled) {

                networkPasswordField.setText("");
            }
        });

        JPanel panel = new JPanel(
                new GridLayout(0, 1, 0, 8)
        );

        panel.add(new JLabel(
                "Selected directory:"
        ));

        JTextField pathField
                = new JTextField(directory.toString());

        pathField.setEditable(false);

        panel.add(pathField);

        panel.add(new JLabel(
                targets.size() + " selected machine(s) ready to configure"
        ));
        if (skipped > 0) {
            panel.add(new JLabel(skipped + " selected offline/pending machine(s) will be skipped."));
        }

        panel.add(useCredentials);

        panel.add(new JLabel(
                "Windows network username"
        ));

        panel.add(networkUserField);

        panel.add(new JLabel(
                "Windows network password"
        ));

        panel.add(networkPasswordField);

        panel.add(new JLabel(
                "Use an authorized read-only account."
        ));

        int confirmation
                = JOptionPane.showConfirmDialog(
                        this,
                        panel,
                        "Configuration Deployment",
                        JOptionPane.OK_CANCEL_OPTION,
                        JOptionPane.PLAIN_MESSAGE
                );

        if (confirmation != JOptionPane.OK_OPTION
                || service != lanAdmin) {

            networkPasswordField.setText("");

            return;
        }

        final String networkUsername
                = useCredentials.isSelected()
                ? networkUserField.getText().trim()
                : "";

        final char[] networkPassword
                = useCredentials.isSelected()
                ? networkPasswordField.getPassword()
                : new char[0];

        networkPasswordField.setText("");

        if (useCredentials.isSelected()
                && (networkUsername.isBlank()
                || networkPassword.length == 0
                || networkUsername.length() > 256
                || networkPassword.length > 512)) {

            Arrays.fill(networkPassword, '\0');

            JOptionPane.showMessageDialog(
                    this,
                    "Valid network username and "
                    + "password are required."
            );

            return;
        }

        // ==========================================
        // DEPLOYMENT
        // ==========================================
        deploymentBusy = true;

        deployButton.setEnabled(false);
        createShareButton.setEnabled(false);
        directoryField.setEnabled(false);
        browseButton.setEnabled(false);
        validateButton.setEnabled(false);

        configStatus.setForeground(MUTED);

        configStatus.setText(
                "Preparing configuration deployment..."
        );

        record DeploymentSummary(int queued, String failures, String auditWarning) {}
        SwingWorker<DeploymentSummary, Void> worker = new SwingWorker<>() {
            @Override protected DeploymentSummary doInBackground() throws Exception {
                try {
                    Path saved;
                    try { saved = CreoConfigManager.saveConfigDirectory(directory); }
                    catch (Exception ex) {
                        try { service.recordAdminFailure(directory); }
                        catch (Exception audit) { ex.addSuppressed(audit); }
                        throw ex;
                    }
                    String warning = "";
                    try { service.recordAdminConfiguration(saved); }
                    catch (Exception ex) { warning = "Admin variable updated, but audit record failed: " + rootMessage(ex); }
                    int queued = 0;
                    StringBuilder failures = new StringBuilder();
                    for (LanConfigurationService.Machine target : targets) {
                        try {
                            if (service.queueConfiguration(target.id(), saved, networkUsername, networkPassword)) queued++;
                            else failures.append(target.name()).append(": Offline or pending\n");
                        } catch (Exception ex) {
                            failures.append(target.name()).append(": ").append(rootMessage(ex)).append("\n");
                        }
                    }
                    return new DeploymentSummary(queued, failures.toString(), warning);
                } finally { Arrays.fill(networkPassword, '\0'); }
            }
            @Override protected void done() {
                try {
                    DeploymentSummary result = get();
                    if (service != lanAdmin) return;
                    configStatus.setForeground(result.auditWarning().isEmpty() ? GREEN : ORANGE);
                    configStatus.setText(result.auditWarning().isEmpty() ? "Admin environment synchronized" : result.auditWarning());
                    lastAppliedStatus.setText("Last recorded Admin configuration: " + formatTime(service.lastApplied()));
                    refreshMachineList();
                    JOptionPane.showMessageDialog(LauncherAccess.this,
                            "Admin environment updated.\nClient deployments queued: " + result.queued()
                            + "\n" + result.failures() + "\n" + result.auditWarning()
                            + "\nCheck client status for confirmed results.",
                            "Configuration Deployment", JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception ex) {
                    configStatus.setForeground(RED);
                    configStatus.setText("Configuration deployment failed");
                    JOptionPane.showMessageDialog(LauncherAccess.this, rootMessage(ex),
                            "Deployment Failed", JOptionPane.ERROR_MESSAGE);
                } finally {
                    deploymentBusy = false;
                    createShareButton.setEnabled(true);
                    directoryField.setEnabled(true);
                    browseButton.setEnabled(true);
                    validateButton.setEnabled(true);
                    updateSelectionStatus();
                }
            }
        };
        worker.execute();
    }

    // =====================================================
    // APPLICATION CONSTRUCTOR
    // =====================================================
    public LauncherAccess() {

        super("BCIPL Launcher");

        addWindowListener(new java.awt.event.WindowAdapter() {

            @Override
            public void windowClosing(
                    java.awt.event.WindowEvent e) {

                stopLanAdmin();
            }
        });

        setDefaultCloseOperation(
                WindowConstants.EXIT_ON_CLOSE
        );

        setUndecorated(true);
        setResizable(false);

        Rectangle bounds = GraphicsEnvironment
                .getLocalGraphicsEnvironment()
                .getMaximumWindowBounds();

        setSize(
                Math.min(920, bounds.width),
                Math.min(750, bounds.height)
        );

        setLocationRelativeTo(null);

        Image logo = loadLogo();

        if (logo != null) {

            setIconImages(List.of(
                    scaleSmooth(logo, 16),
                    scaleSmooth(logo, 32),
                    scaleSmooth(logo, 64),
                    scaleSmooth(logo, 128),
                    scaleSmooth(logo, 256)
            ));
        }

        JPanel frame = new JPanel(new BorderLayout());

        frame.setBackground(BG);
        frame.setBorder(new LineBorder(BORDER, 1));

        frame.add(createTitleBar(), BorderLayout.NORTH);

        JPanel root = new JPanel(new BorderLayout(0, 14));

        root.setBackground(BG);

        root.setBorder(
                new EmptyBorder(16, 26, 16, 26)
        );

        root.add(createHeader(), BorderLayout.NORTH);

        screens.setBackground(BG);

        screens.add(createRoleScreen(), HOME);
        screens.add(createLoginScreen(), LOGIN);
        screens.add(createAdminScreen(), ADMIN);

        root.add(screens, BorderLayout.CENTER);

        frame.add(root, BorderLayout.CENTER);

        setContentPane(frame);

        showScreen(HOME);
    }

    // =====================================================
    // CUSTOM TITLE BAR
    // =====================================================
    private JPanel createTitleBar() {

        JPanel bar = new JPanel(new BorderLayout());

        bar.setBackground(TITLE_BG);

        bar.setPreferredSize(
                new Dimension(0, TITLE_BAR_HEIGHT)
        );

        JLabel title = new JLabel("BCIPL Launcher");

        title.setFont(
                new Font("SansSerif", Font.PLAIN, 12)
        );

        title.setForeground(
                new Color(200, 210, 228)
        );

        title.setBorder(
                new EmptyBorder(0, 14, 0, 0)
        );

        TitleButton minimize = new TitleButton(
                false,
                new Color(35, 50, 77)
        );

        minimize.setToolTipText("Minimize");

        minimize.addActionListener(
                e -> setState(Frame.ICONIFIED)
        );

        TitleButton close = new TitleButton(
                true,
                CLOSE_HOVER
        );

        close.setToolTipText("Close");

        close.addActionListener(
                e -> dispatchEvent(
                        new WindowEvent(
                                this,
                                WindowEvent.WINDOW_CLOSING
                        )
                )
        );

        JPanel controls = new JPanel(
                new FlowLayout(FlowLayout.RIGHT, 0, 0)
        );

        controls.setOpaque(false);

        controls.add(minimize);
        controls.add(close);

        bar.add(title, BorderLayout.CENTER);
        bar.add(controls, BorderLayout.EAST);

        MouseAdapter drag = new MouseAdapter() {

            private Point offset;

            @Override
            public void mousePressed(MouseEvent e) {

                offset = new Point(
                        e.getXOnScreen()
                        - LauncherAccess.this.getX(),
                        e.getYOnScreen()
                        - LauncherAccess.this.getY()
                );
            }

            @Override
            public void mouseDragged(MouseEvent e) {

                if (offset != null && !adminScreen) {

                    LauncherAccess.this.setLocation(
                            e.getXOnScreen() - offset.x,
                            e.getYOnScreen() - offset.y
                    );
                }
            }
        };

        bar.addMouseListener(drag);
        bar.addMouseMotionListener(drag);

        title.addMouseListener(drag);
        title.addMouseMotionListener(drag);

        return bar;
    }

    // =====================================================
    // COMMON APPLICATION HEADER
    // =====================================================
    private JPanel createHeader() {

        JPanel header = new JPanel(
                new BorderLayout(18, 0)
        );

        header.setOpaque(false);

        JPanel brand = new JPanel(
                new BorderLayout(15, 0)
        );

        brand.setOpaque(false);

        JLabel logoLabel = new JLabel();

        logoLabel.setPreferredSize(
                new Dimension(
                        HEADER_LOGO_SIZE,
                        HEADER_LOGO_SIZE
                )
        );

        logoLabel.setHorizontalAlignment(
                SwingConstants.CENTER
        );

        logoLabel.setVerticalAlignment(
                SwingConstants.CENTER
        );

        Image logo = loadLogo();

        if (logo != null) {

            // Independent high-resolution logo rendering.
            // No dependency on Main.crispImage().
            logoLabel.setIcon(
                    new ImageIcon(
                            crispImage(
                                    logo,
                                    HEADER_LOGO_SIZE
                            )
                    )
            );

        } else {

            logoLabel.setText("BCI");

            logoLabel.setFont(
                    new Font("SansSerif", Font.BOLD, 22)
            );

            logoLabel.setForeground(TEXT);
        }

        JPanel titles = verticalPanel();

        titles.add(Box.createVerticalGlue());

        titles.add(createLabel(
                "BCIPL Launcher",
                29,
                true,
                TEXT
        ));

        titles.add(Box.createVerticalStrut(6));

        titles.add(createLabel(
                "Your workspace for launching PTC Creo",
                13,
                false,
                MUTED
        ));

        titles.add(Box.createVerticalGlue());

        brand.add(logoLabel, BorderLayout.WEST);
        brand.add(titles, BorderLayout.CENTER);

        JLabel version = createLabel(
                "VERSION " + getInstalledVersion(),
                10,
                true,
                new Color(157, 194, 255)
        );

        version.setOpaque(true);

        version.setBackground(
                new Color(25, 49, 85)
        );

        version.setBorder(
                new EmptyBorder(7, 10, 7, 10)
        );

        JPanel versionPanel = new JPanel(
                new FlowLayout(FlowLayout.RIGHT, 0, 6)
        );

        versionPanel.setOpaque(false);
        versionPanel.add(version);

        header.add(brand, BorderLayout.CENTER);
        header.add(versionPanel, BorderLayout.EAST);

        return header;
    }

    // =====================================================
    // SCREEN 01 - ROLE SELECTION
    // =====================================================
    private JPanel createRoleScreen() {

        JPanel screen = new JPanel(
                new BorderLayout(0, 18)
        );

        screen.setOpaque(false);

        JPanel heading = verticalPanel();

        JLabel title = createLabel(
                "Select Access Mode",
                25,
                true,
                TEXT
        );

        title.setAlignmentX(
                Component.CENTER_ALIGNMENT
        );

        JLabel subtitle = createLabel(
                "Choose how you want to continue",
                13,
                false,
                MUTED
        );

        subtitle.setAlignmentX(
                Component.CENTER_ALIGNMENT
        );

        heading.add(Box.createVerticalStrut(25));
        heading.add(title);
        heading.add(Box.createVerticalStrut(8));
        heading.add(subtitle);

        JPanel cards = new JPanel(
                new GridLayout(1, 2, 20, 0)
        );

        cards.setOpaque(false);

        cards.add(createRoleCard(
                "ADMIN",
                "Administrator",
                "Manage connected machines",
                "Deploy Creo configuration",
                true,
                () -> showScreen(LOGIN)
        ));

        cards.add(createRoleCard(
                "USER",
                "User Workspace",
                "View installed Creo versions",
                "Launch your design workspace",
                false,
                this::openUserLauncher
        ));

        JPanel cardWrapper = new JPanel(
                new GridBagLayout()
        );

        cardWrapper.setOpaque(false);

        GridBagConstraints gbc
                = new GridBagConstraints();

        gbc.weightx = 1;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        cardWrapper.add(cards, gbc);

        screen.add(heading, BorderLayout.NORTH);
        screen.add(cardWrapper, BorderLayout.CENTER);

        JPanel accessFooter = new JPanel(
                new BorderLayout()
        );

        accessFooter.setOpaque(false);

        accessFooter.add(
                createLabel(
                        "BCIPL Launcher | Access Management",
                        12,
                        false,
                        MUTED
                ),
                BorderLayout.WEST
        );

        JButton repairButton
                = createButton("Pair / Re-pair User", false);

        repairButton.addActionListener(e -> {

            if (pairUserMachine()) {

                JOptionPane.showMessageDialog(
                        this,
                        "Pairing information saved.\n"
                        + "Continue as User to connect."
                );
            }
        });

        accessFooter.add(
                repairButton,
                BorderLayout.EAST
        );

        screen.add(
                accessFooter,
                BorderLayout.SOUTH
        );

        return screen;
    }

    private JPanel createRoleCard(
            String badgeText,
            String titleText,
            String description1,
            String description2,
            boolean admin,
            Runnable action
    ) {

        JPanel card = createCard();

        card.setLayout(
                new BoxLayout(card, BoxLayout.Y_AXIS)
        );

        JLabel badge = createLabel(
                badgeText,
                15,
                true,
                new Color(157, 194, 255)
        );

        badge.setOpaque(true);

        badge.setBackground(
                new Color(25, 49, 85)
        );

        badge.setBorder(
                new EmptyBorder(18, 22, 18, 22)
        );

        badge.setAlignmentX(
                Component.CENTER_ALIGNMENT
        );

        JLabel title = createLabel(
                titleText,
                22,
                true,
                TEXT
        );

        title.setAlignmentX(
                Component.CENTER_ALIGNMENT
        );

        JLabel descriptionA = createLabel(
                description1,
                13,
                false,
                MUTED
        );

        JLabel descriptionB = createLabel(
                description2,
                13,
                false,
                MUTED
        );

        descriptionA.setAlignmentX(
                Component.CENTER_ALIGNMENT
        );

        descriptionB.setAlignmentX(
                Component.CENTER_ALIGNMENT
        );

        // Both buttons use the same Launch Creo blue style.
        JButton button = createButton(
                admin
                        ? "Continue as Admin"
                        : "Continue as User",
                true
        );

        button.setAlignmentX(
                Component.CENTER_ALIGNMENT
        );

        button.setMaximumSize(
                new Dimension(Integer.MAX_VALUE, 44)
        );

        button.addActionListener(
                e -> action.run()
        );

        card.add(Box.createVerticalStrut(15));
        card.add(badge);
        card.add(Box.createVerticalStrut(20));
        card.add(title);
        card.add(Box.createVerticalStrut(12));
        card.add(descriptionA);
        card.add(Box.createVerticalStrut(6));
        card.add(descriptionB);
        card.add(Box.createVerticalStrut(24));
        card.add(button);
        card.add(Box.createVerticalStrut(10));

        return card;
    }

    // =====================================================
    // SCREEN 02 - ADMIN LOGIN
    // =====================================================
    private JPanel createLoginScreen() {

        JPanel screen = new JPanel(
                new BorderLayout()
        );

        screen.setOpaque(false);

        JPanel card = createCard();

        card.setLayout(
                new BoxLayout(card, BoxLayout.Y_AXIS)
        );

        card.setPreferredSize(
                new Dimension(370, 355)
        );

        JLabel title = createLabel(
                "Administrator Login",
                22,
                true,
                TEXT
        );

        JLabel subtitle = createLabel(
                "Enter administrator credentials",
                12,
                false,
                MUTED
        );

        styleField(usernameField);
        styleField(passwordField);

        usernameField.setMaximumSize(
                new Dimension(Integer.MAX_VALUE, 42)
        );

        passwordField.setMaximumSize(
                new Dimension(Integer.MAX_VALUE, 42)
        );

        loginStatus.setForeground(RED);

        loginStatus.setFont(
                new Font("SansSerif", Font.PLAIN, 12)
        );

        loginButton.setMaximumSize(
                new Dimension(Integer.MAX_VALUE, 44)
        );

        loginButton.addActionListener(
                e -> authenticateAdmin()
        );

        JButton backButton
                = createButton("Back", false);

        backButton.setMaximumSize(
                new Dimension(Integer.MAX_VALUE, 38)
        );

        backButton.addActionListener(
                e -> showScreen(HOME)
        );

        JComponent[] components = {
            title,
            subtitle,
            usernameField,
            passwordField,
            loginStatus,
            loginButton,
            backButton
        };

        for (JComponent component : components) {

            component.setAlignmentX(
                    Component.LEFT_ALIGNMENT
            );
        }

        card.add(title);
        card.add(Box.createVerticalStrut(6));
        card.add(subtitle);
        card.add(Box.createVerticalStrut(22));

        card.add(createLabel(
                "Username",
                12,
                true,
                TEXT
        ));

        card.add(Box.createVerticalStrut(6));
        card.add(usernameField);
        card.add(Box.createVerticalStrut(14));

        card.add(createLabel(
                "Password",
                12,
                true,
                TEXT
        ));

        card.add(Box.createVerticalStrut(6));
        card.add(passwordField);
        card.add(Box.createVerticalStrut(6));
        card.add(loginStatus);
        card.add(Box.createVerticalStrut(10));
        card.add(loginButton);
        card.add(Box.createVerticalStrut(8));
        card.add(backButton);

        JPanel center = new JPanel(
                new GridBagLayout()
        );

        center.setOpaque(false);
        center.add(card);

        screen.add(center, BorderLayout.CENTER);

        return screen;
    }

    private void authenticateAdmin() {

        String username = usernameField.getText();

        char[] password
                = passwordField.getPassword();

        char[] expected
                = ADMIN_PASSWORD.toCharArray();

        boolean valid
                = ADMIN_USERNAME.equals(username)
                && Arrays.equals(password, expected);

        Arrays.fill(password, '\0');
        Arrays.fill(expected, '\0');

        passwordField.setText("");

        if (!valid) {

            loginStatus.setText(
                    "Invalid username or password."
            );

            passwordField.requestFocusInWindow();

            return;
        }

        loginStatus.setText(" ");

        showScreen(ADMIN);

        startLanAdmin();
    }

    private void createNetworkShare() {

        if (shareBusy || deploymentBusy
                || !validateButton.isEnabled()) {
            return;
        }

        String directory
                = directoryField.getText().trim();

        if (directory.isBlank()) {

            JOptionPane.showMessageDialog(
                    this,
                    "Select the configuration directory first.",
                    "Create Network Share",
                    JOptionPane.WARNING_MESSAGE
            );

            return;
        }

// No need to share an existing UNC directory again.
        if (NetworkShareManager.isNetworkPath(directory)) {

            validateDirectory();

            return;
        }

        JTextField shareNameField = new JTextField(
                NetworkShareManager.getDefaultShareName()
        );

        JTextField accountField = new JTextField();

        styleField(shareNameField);
        styleField(accountField);

        JPanel inputPanel = new JPanel(
                new GridLayout(0, 1, 0, 8)
        );

        inputPanel.add(new JLabel(
                "Network share name"
        ));

        inputPanel.add(shareNameField);

        inputPanel.add(new JLabel(
                "Authorized Windows account or group"
        ));

        inputPanel.add(accountField);

        inputPanel.add(new JLabel(
                "Example: COMPANY/CreoUsers"
        ));

        inputPanel.add(new JLabel(
                "Access permission: Read only"
        ));

        int confirmation = JOptionPane.showConfirmDialog(
                this,
                inputPanel,
                "Create Creo Network Share",
                JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE
        );

        if (confirmation != JOptionPane.OK_OPTION) {
            return;
        }

        String shareName
                = shareNameField.getText().trim();

        String account
                = accountField.getText().trim();

        if (shareName.isBlank() || account.isBlank()) {

            JOptionPane.showMessageDialog(
                    this,
                    "Share name and authorized account "
                    + "are required.",
                    "Create Network Share",
                    JOptionPane.WARNING_MESSAGE
            );

            return;
        }

        shareBusy = true;

        validatedDirectory = null;

        directoryField.setEnabled(false);
        browseButton.setEnabled(false);
        validateButton.setEnabled(false);
        createShareButton.setEnabled(false);
        deployButton.setEnabled(false);

        configStatus.setForeground(MUTED);

        configStatus.setText(
                "Preparing network share..."
        );

        SwingWorker<Path, Void> worker
                = new SwingWorker<>() {

            @Override
            protected Path doInBackground()
                    throws Exception {

                return NetworkShareManager.createShare(
                        Path.of(directory),
                        shareName,
                        account
                );
            }

            @Override
            protected void done() {

                try {

                    Path networkPath = get();

// Populate the generated UNC path.
                    directoryField.setText(
                            networkPath.toString()
                    );

                    validatedDirectory = networkPath;

                    configStatus.setForeground(GREEN);

                    configStatus.setText(
                            "\u25CF Network share ready"
                    );

                    configStatus.setToolTipText(
                            networkPath.toString()
                    );

                    JOptionPane.showMessageDialog(
                            LauncherAccess.this,
                            "Network directory is ready.\n\n"
                            + networkPath
                            + "\n\nSelect client machines "
                            + "and apply configuration.",
                            "Network Sharing",
                            JOptionPane.INFORMATION_MESSAGE
                    );

                } catch (Exception ex) {

                    validatedDirectory = null;

                    configStatus.setForeground(RED);

                    configStatus.setText(
                            "Network share setup failed"
                    );

                    JOptionPane.showMessageDialog(
                            LauncherAccess.this,
                            rootMessage(ex),
                            "Network Sharing Failed",
                            JOptionPane.ERROR_MESSAGE
                    );

                } finally {

                    shareBusy = false;

                    directoryField.setEnabled(true);
                    browseButton.setEnabled(true);
                    validateButton.setEnabled(true);
                    createShareButton.setEnabled(true);

                    updateSelectionStatus();
                }
            }
        };

        worker.execute();
    }

    // =====================================================
    // SCREEN 03 - ADMIN DASHBOARD
    // =====================================================
    private JPanel createAdminScreen() {

        JPanel screen = new JPanel(
                new BorderLayout(0, 14)
        );

        screen.setOpaque(false);

        // Dashboard heading.
        JPanel heading = new JPanel(
                new BorderLayout(12, 0)
        );

        heading.setOpaque(false);

        JPanel titlePanel = verticalPanel();

        titlePanel.add(createLabel(
                "Admin Dashboard",
                22,
                true,
                TEXT
        ));

        titlePanel.add(Box.createVerticalStrut(5));

        titlePanel.add(createLabel(
                "Centralized Creo configuration management",
                12,
                false,
                MUTED
        ));

        JButton logout = createButton(
                "Logout",
                false
        );

        logout.addActionListener(
                e -> {
                    if (shareBusy || deploymentBusy || !validateButton.isEnabled()) {
                        JOptionPane.showMessageDialog(this, "Finish the current operation before logging out.");
                    } else showScreen(HOME);
                }
        );

        JPanel logoutPanel = new JPanel(
                new GridBagLayout()
        );

        logoutPanel.setOpaque(false);
        logoutPanel.add(logout);

        heading.add(titlePanel, BorderLayout.CENTER);
        heading.add(logoutPanel, BorderLayout.EAST);

        // Configuration directory card.
        JPanel configCard = new JPanel(
                new BorderLayout(10, 8)
        );

        configCard.setBackground(PANEL);

        configCard.setBorder(
                BorderFactory.createCompoundBorder(
                        new LineBorder(BORDER, 1, true),
                        new EmptyBorder(12, 16, 12, 16)
                )
        );

        JPanel configHeading = verticalPanel();

        configHeading.add(createLabel(
                "Creo Configuration Directory",
                15,
                true,
                TEXT
        ));

        configHeading.add(Box.createVerticalStrut(5));

        configHeading.add(createLabel(
                "BCIPL_CREO_CONFIG_DIR | Windows User Environment",
                11,
                false,
                MUTED
        ));

        styleField(directoryField);

        directoryField.setToolTipText(
                "Enter or browse for a configuration directory"
        );

        JPanel directoryButtons = new JPanel(
                new FlowLayout(FlowLayout.RIGHT, 8, 0)
        );

        directoryButtons.setOpaque(false);

        directoryButtons.add(browseButton);
        directoryButtons.add(validateButton);
        directoryButtons.add(createShareButton);

        createShareButton.addActionListener(
                e -> createNetworkShare()
        );

        JPanel directoryRow = new JPanel(
                new BorderLayout(10, 0)
        );

        directoryRow.setOpaque(false);

        directoryRow.add(
                directoryField,
                BorderLayout.CENTER
        );

        directoryRow.add(
                directoryButtons,
                BorderLayout.EAST
        );

        configStatus.setForeground(ORANGE);

        configStatus.setFont(
                new Font("SansSerif", Font.PLAIN, 11)
        );

        configCard.add(
                configHeading,
                BorderLayout.NORTH
        );

        configCard.add(
                directoryRow,
                BorderLayout.CENTER
        );

        JPanel configFooter = new JPanel(new BorderLayout(8, 0));
        configFooter.setOpaque(false);
        lastAppliedStatus.setForeground(MUTED);
        lastAppliedStatus.setFont(new Font("SansSerif", Font.PLAIN, 11));
        configFooter.add(configStatus, BorderLayout.CENTER);
        configFooter.add(lastAppliedStatus, BorderLayout.EAST);
        configCard.add(configFooter, BorderLayout.SOUTH);

        browseButton.addActionListener(
                e -> browseDirectory()
        );

        validateButton.addActionListener(
                e -> validateDirectory()
        );

        directoryField.addActionListener(
                e -> validateDirectory()
        );

        directoryField.getDocument()
                .addDocumentListener(
                        new DocumentListener() {

                    @Override
                    public void insertUpdate(DocumentEvent e) {
                        invalidateDirectory();
                    }

                    @Override
                    public void removeUpdate(DocumentEvent e) {
                        invalidateDirectory();
                    }

                    @Override
                    public void changedUpdate(DocumentEvent e) {
                        invalidateDirectory();
                    }
                });

        JPanel top = new JPanel(
                new BorderLayout(0, 14)
        );

        top.setOpaque(false);

        top.add(heading, BorderLayout.NORTH);
        top.add(configCard, BorderLayout.CENTER);

        AdminScrollPanel body = new AdminScrollPanel();
        body.add(top, BorderLayout.NORTH);

        // Connected machine section.
        JPanel machines = new JPanel(
                new BorderLayout(0, 10)
        );

        machines.setOpaque(false);

        JPanel machineHeader = new JPanel(
                new BorderLayout(10, 0)
        );

        machineHeader.setOpaque(false);

        machineHeader.add(createLabel(
                "Registered BCIPL Machines",
                17,
                true,
                TEXT
        ), BorderLayout.CENTER);

        refreshButton.setEnabled(false);
        refreshButton.addActionListener(e -> {

            if (machineTable.isEditing()) {

                machineTable.getCellEditor()
                        .stopCellEditing();
            }

            refreshMachineList();
        });

        refreshButton.setToolTipText(
                "Network discovery will be enabled in Phase 04"
        );

        JPanel networkButtons = new JPanel(
                new FlowLayout(FlowLayout.RIGHT, 8, 0)
        );

        networkButtons.setOpaque(false);

        pairingButton.setEnabled(false);

        pairingButton.addActionListener(
                e -> generatePairingCode()
        );

        cancelPairingButton.setEnabled(false);
        cancelPairingButton.addActionListener(e -> cancelInvitations());
        networkButtons.add(pairingButton);
        networkButtons.add(cancelPairingButton);
        networkButtons.add(refreshButton);

        machineHeader.add(
                networkButtons,
                BorderLayout.EAST
        );

        JPanel machineControls = new JPanel(
                new BorderLayout()
        );

        machineControls.setOpaque(false);

        styleCheckBox(selectAll);
        selectAll.setOpaque(false);
        selectAll.setForeground(TEXT);
        selectAll.setFocusPainted(false);
        selectAll.setEnabled(false);

        selectAll.setFont(
                new Font("SansSerif", Font.PLAIN, 12)
        );

        selectAll.addActionListener(e -> {

            if (machineTable.isEditing()) {
                machineTable.getCellEditor().stopCellEditing();
            }

            boolean checked = selectAll.isSelected();

            rebuildingTable = true;
            try {
                for (int row = 0; row < machineModel.getRowCount(); row++) {
                    machineModel.setValueAt(checked && row < lanRows.size(), row, 0);
                }
            } finally { rebuildingTable = false; }
            updateSelectionStatus();
        });

        selectionStatus.setForeground(MUTED);

        selectionStatus.setFont(
                new Font("SansSerif", Font.PLAIN, 12)
        );

        machineControls.add(
                selectAll,
                BorderLayout.WEST
        );

        machineControls.add(
                selectionStatus,
                BorderLayout.EAST
        );

        JPanel machineTop = new JPanel(
                new BorderLayout(0, 7)
        );

        machineTop.setOpaque(false);

        machineTop.add(
                machineHeader,
                BorderLayout.NORTH
        );

        JPanel controls = new JPanel(new BorderLayout(0, 5));
        controls.setOpaque(false);
        controls.add(createFilterPanel(), BorderLayout.NORTH);
        controls.add(machineControls, BorderLayout.SOUTH);
        machineTop.add(controls, BorderLayout.CENTER);
        summaryStatus.setForeground(GREEN);
        summaryStatus.setFont(new Font("SansSerif", Font.PLAIN, 12));
        machineTop.add(summaryStatus, BorderLayout.SOUTH);

        machines.add(
                machineTop,
                BorderLayout.NORTH
        );

        // Machine table.
        configureMachineTable();

        JScrollPane scroll = new TableScrollPane(machineTable);

        configureTableScroll(scroll, machineTable);

        configureHistoryTable();
        JScrollPane historyScroll = new TableScrollPane(historyTable);
        configureTableScroll(historyScroll, historyTable);
        styleAdminTabs();
        adminTabs.addTab("Machines", scroll);
        adminTabs.addTab("Deployment / Activity History", historyScroll);
        adminTabs.addChangeListener(e -> { applyFilters(); updateSelectionStatus(); });
        machines.add(adminTabs, BorderLayout.CENTER);

        machineStatus.setForeground(MUTED);

        machineStatus.setFont(
                new Font("SansSerif", Font.PLAIN, 12)
        );

        machines.add(
                machineStatus,
                BorderLayout.SOUTH
        );

        body.add(machines, BorderLayout.CENTER);
        JScrollPane dashboardScroll = new JScrollPane(body,
                ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        dashboardScroll.setBorder(null);
        dashboardScroll.setBackground(BG);
        dashboardScroll.getViewport().setBackground(BG);
        configureScrollBar(dashboardScroll);
        screen.add(dashboardScroll, BorderLayout.CENTER);

        // Dashboard footer.
        JPanel footer = new JPanel(
                new BorderLayout(10, 0)
        );

        footer.setOpaque(false);

        footer.add(createLabel(
                "Administrator Mode",
                12,
                true,
                GREEN
        ), BorderLayout.WEST);

        // Remain disabled until authenticated
        // network deployment is implemented.
        deployButton.setEnabled(false);
        deployButton.addActionListener(
                e -> deploySelectedConfiguration()
        );

        deployButton.setToolTipText(
                "Authenticated network deployment is not enabled"
        );

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        actions.setOpaque(false);
        JButton logs = createButton("Open Logs", false);
        logs.addActionListener(e -> openLogs());
        JButton export = createButton("Export History", false);
        export.addActionListener(e -> exportHistory());
        JButton details = createButton("View Details", false);
        details.addActionListener(e -> showRecordDetails(adminTabs.getSelectedIndex() == 1 ? historyTable : machineTable));
        actions.add(logs); actions.add(export); actions.add(details); actions.add(deployButton);
        footer.add(actions, BorderLayout.EAST);

        screen.add(
                footer,
                BorderLayout.SOUTH
        );

        return screen;
    }

    private JPanel createFilterPanel() {
        JPanel outer = new JPanel(new BorderLayout(0, 4));
        outer.setOpaque(false);
        JPanel first = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        JPanel second = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        first.setOpaque(false); second.setOpaque(false);
        for (JTextField field : List.of(machineSearch, dateFrom, dateTo)) {
            styleField(field);
            field.getDocument().addDocumentListener(new DocumentListener() {
                @Override public void insertUpdate(DocumentEvent e) { applyFilters(); }
                @Override public void removeUpdate(DocumentEvent e) { applyFilters(); }
                @Override public void changedUpdate(DocumentEvent e) { applyFilters(); }
            });
        }
        for (JComboBox<String> combo : List.of(statusFilter, connectionFilter)) {
            styleFilterCombo(combo);
            combo.addActionListener(e -> applyFilters());
        }
        first.add(createLabel("Search", 12, false, TEXT)); first.add(machineSearch);
        first.add(createLabel("Status", 12, false, TEXT)); first.add(statusFilter);
        first.add(createLabel("Connection", 12, false, TEXT)); first.add(connectionFilter);
        second.add(createLabel("From (DD-MM-YYYY)", 11, false, MUTED)); second.add(dateFrom);
        second.add(createLabel("To", 11, false, MUTED)); second.add(dateTo);
        JButton clear = createButton("Clear Filters", false);
        clear.addActionListener(e -> {
            machineSearch.setText(""); dateFrom.setText(""); dateTo.setText("");
            statusFilter.setSelectedIndex(0); connectionFilter.setSelectedIndex(0);
            applyFilters();
        });
        second.add(clear);
        filterStatus.setForeground(MUTED);
        second.add(filterStatus);
        outer.add(first, BorderLayout.NORTH); outer.add(second, BorderLayout.SOUTH);
        return outer;
    }

    private void configureHistoryTable() {
        historyTable.setBackground(PANEL); historyTable.setForeground(TEXT);
        historyTable.setGridColor(BORDER); historyTable.setRowHeight(ADMIN_ROW_HEIGHT);
        historyTable.setShowVerticalLines(false);
        historyTable.setShowHorizontalLines(true);
        historyTable.setIntercellSpacing(new Dimension(0, 1));
        historyTable.setFont(new Font("SansSerif", Font.PLAIN, 13));
        historyTable.setSelectionBackground(new Color(35, 65, 105));
        historyTable.setSelectionForeground(TEXT);
        historyTable.setFillsViewportHeight(true);
        historyTable.setAutoResizeMode(JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);
        historyTable.getTableHeader().setDefaultRenderer(machineTable.getTableHeader().getDefaultRenderer());
        styleTableHeader(historyTable);
        historyTable.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                    boolean focus, int row, int col) {
                super.getTableCellRendererComponent(table, value, selected, focus, row, col);
                setBackground(tableRowColor(row, selected)); setForeground(TEXT);
                if (col == 5) setForeground(statusColor(String.valueOf(value)));
                setToolTipText(value == null ? null : value.toString());
                setBorder(new EmptyBorder(4, 8, 4, 8));
                return this;
            }
        });
        setTableWidths(historyTable, new int[]{165, 125, 175, 115, 130, 120, 235, 265});
        historyTable.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) showRecordDetails(historyTable); }
        });
    }

    private static Color statusColor(String status) {
        return switch (status) {
            case "Configured", "Online" -> GREEN;
            case "Pending", "Unconfirmed" -> ORANGE;
            case "Failed" -> RED;
            case "Offline", "Not configured" -> MUTED;
            default -> TEXT;
        };
    }

    // =====================================================
    // CONFIGURATION DIRECTORY MANAGEMENT
    // =====================================================
    private void browseDirectory() {

        JFileChooser chooser = new JFileChooser();

        chooser.setDialogTitle(
                "Select Creo Configuration Directory"
        );

        chooser.setFileSelectionMode(
                JFileChooser.DIRECTORIES_ONLY
        );

        chooser.setAcceptAllFileFilterUsed(false);
        chooser.setMultiSelectionEnabled(false);

        int result = chooser.showOpenDialog(this);

        if (result == JFileChooser.APPROVE_OPTION) {

            directoryField.setText(
                    chooser.getSelectedFile()
                            .getAbsolutePath()
            );

            validateDirectory();
        }
    }

    private void invalidateDirectory() {

        validatedDirectory = null;

        configStatus.setForeground(ORANGE);

        configStatus.setText(
                "Configuration directory requires validation"
        );

        configStatus.setToolTipText(null);

        deployButton.setEnabled(false);
    }

    private void validateDirectory() {

        if (!validateButton.isEnabled()) {
            return;
        }

        if (shareBusy || deploymentBusy) {
            return;
        }

        String directory
                = directoryField.getText().trim();

        if (directory.isBlank()) {

            configStatus.setForeground(ORANGE);

            configStatus.setText(
                    "Please select a configuration directory"
            );

            return;
        }

        validatedDirectory = null;

        configStatus.setForeground(MUTED);

        configStatus.setText(
                "Checking configuration directory..."
        );

        directoryField.setEnabled(false);
        browseButton.setEnabled(false);
        validateButton.setEnabled(false);

        SwingWorker<Path, Void> worker
                = new SwingWorker<>() {

            @Override
            protected Path doInBackground()
                    throws Exception {

                return CreoConfigManager.validateDirectory(
                        directory
                );
            }

            @Override
            protected void done() {

                try {

                    validatedDirectory = get();

                    updateSelectionStatus();

                    configStatus.setForeground(GREEN);

                    configStatus.setText(
                            "\u25CF  config.pro available"
                    );

                    configStatus.setToolTipText(
                            validatedDirectory
                                    .resolve("config.pro")
                                    .toString()
                    );

                } catch (Exception ex) {

                    validatedDirectory = null;

                    configStatus.setForeground(RED);

                    configStatus.setText(
                            "\u25CF  Configuration unavailable"
                    );

                    configStatus.setToolTipText(
                            rootMessage(ex)
                    );

                    JOptionPane.showMessageDialog(
                            LauncherAccess.this,
                            rootMessage(ex),
                            "Configuration Validation",
                            JOptionPane.ERROR_MESSAGE
                    );

                } finally {

                    directoryField.setEnabled(true);
                    browseButton.setEnabled(true);
                    validateButton.setEnabled(true);
                    updateSelectionStatus();
                }
            }
        };

        worker.execute();
    }

    // =====================================================
    // DARK MACHINE TABLE
    // =====================================================
    private void configureMachineTable() {

        machineTable.setRowHeight(ADMIN_ROW_HEIGHT);

        machineTable.setBackground(PANEL);
        machineTable.setForeground(TEXT);
        machineTable.setGridColor(BORDER);

        machineTable.setSelectionBackground(
                new Color(35, 65, 105)
        );

        machineTable.setSelectionForeground(TEXT);

        machineTable.setFont(
                new Font("SansSerif", Font.PLAIN, 13)
        );

        machineTable.setShowVerticalLines(false);
        machineTable.setShowHorizontalLines(true);
        machineTable.setFillsViewportHeight(true);

        machineTable.setIntercellSpacing(
                new Dimension(0, 1)
        );

        machineTable.setRowSelectionAllowed(true);
        machineTable.setColumnSelectionAllowed(false);

        // Dark table header.
        // Custom renderer prevents Windows LookAndFeel
        // from painting the default white header.
        JTableHeader header
                = machineTable.getTableHeader();

        header.setOpaque(true);
        header.setBackground(PANEL_ALT);
        header.setForeground(TEXT);

        header.setReorderingAllowed(false);

        header.setFont(
                new Font("SansSerif", Font.BOLD, 12)
        );

        header.setPreferredSize(
                new Dimension(
                        header.getPreferredSize().width,
                        36
                )
        );

        header.setDefaultRenderer(
                new DefaultTableCellRenderer() {

            @Override
            public Component getTableCellRendererComponent(
                    JTable table,
                    Object value,
                    boolean isSelected,
                    boolean hasFocus,
                    int row,
                    int column
            ) {

                super.getTableCellRendererComponent(
                        table,
                        value,
                        false,
                        false,
                        row,
                        column
                );

                setOpaque(true);

                setBackground(PANEL_ALT);
                setForeground(TEXT);

                setFont(
                        new Font(
                                "SansSerif",
                                Font.BOLD,
                                13
                        )
                );

                setHorizontalAlignment(
                        column == 0
                                ? SwingConstants.CENTER
                                : SwingConstants.LEFT
                );

                setBorder(
                        BorderFactory.createCompoundBorder(
                                BorderFactory.createMatteBorder(
                                        0, 0, 1, 0, BORDER
                                ),
                                new EmptyBorder(
                                        8, 10, 8, 10
                                )
                        )
                );

                setToolTipText(value == null ? null : value.toString());
                return this;
            }
        });

        // Alternating dark table rows.
        machineTable.setDefaultRenderer(
                String.class,
                new DefaultTableCellRenderer() {

            @Override
            public Component getTableCellRendererComponent(
                    JTable table,
                    Object value,
                    boolean isSelected,
                    boolean hasFocus,
                    int row,
                    int column
            ) {

                super.getTableCellRendererComponent(
                        table,
                        value,
                        isSelected,
                        false,
                        row,
                        column
                );

                setOpaque(true);

                setFont(
                        new Font(
                                "SansSerif",
                                Font.PLAIN,
                                13
                        )
                );

                setBackground(
                        tableRowColor(row, isSelected)
                );

                setForeground(TEXT);

                setBorder(
                        new EmptyBorder(5, 10, 5, 10)
                );

                if ((column == 4 || column == 5) && value != null) {
                    setForeground(statusColor(value.toString()));
                }
                setToolTipText(value == null ? null : value.toString());
                return this;
            }
        });

        // Dark checkbox renderer.
        JCheckBox checkboxRenderer = new JCheckBox();
        styleCheckBox(checkboxRenderer);

        checkboxRenderer.setHorizontalAlignment(
                SwingConstants.CENTER
        );

        checkboxRenderer.setOpaque(true);
        checkboxRenderer.setBorderPainted(false);
        checkboxRenderer.setFocusPainted(false);

        machineTable.setDefaultRenderer(
                Boolean.class,
                (table, value, isSelected,
                        hasFocus, row, column) -> {

                    checkboxRenderer.setSelected(
                            Boolean.TRUE.equals(value)
                    );

                    checkboxRenderer.setBackground(
                            tableRowColor(row, isSelected)
                    );

                    checkboxRenderer.setForeground(TEXT);
                    checkboxRenderer.setEnabled(row < lanRows.size() && !deploymentBusy);
                    return checkboxRenderer;
                }
        );

        JCheckBox checkboxEditor = new JCheckBox();
        styleCheckBox(checkboxEditor);

        checkboxEditor.setOpaque(true);
        checkboxEditor.setBackground(PANEL);
        checkboxEditor.setForeground(TEXT);

        checkboxEditor.setHorizontalAlignment(
                SwingConstants.CENTER
        );

        machineTable.setDefaultEditor(
                Boolean.class,
                new DefaultCellEditor(checkboxEditor)
        );

        styleTableHeader(machineTable);
        machineTable.setAutoResizeMode(JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);
        setTableWidths(machineTable, new int[]{65, 195, 115, 125, 170, 100, 182, 160, 240, 200});
        machineTable.getColumnModel().getColumn(0).setMaxWidth(75);
        machineModel.addTableModelListener(e -> { if (!rebuildingTable) updateSelectionStatus(); });
        machineTable.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && machineTable.columnAtPoint(e.getPoint()) != 0) showRecordDetails(machineTable);
            }
        });
    }

    private static Color tableRowColor(
            int row,
            boolean selected
    ) {

        if (selected) {
            return new Color(35, 65, 105);
        }

        return row % 2 == 0
                ? PANEL
                : new Color(20, 31, 52);
    }

    private void updateSelectionStatus() {
        if (rebuildingTable) return;
        int selected = 0, eligibleSelected = 0;
        int count = Math.min(machineModel.getRowCount(), lanRows.size());
        for (int row = 0; row < count; row++) {
            if (Boolean.TRUE.equals(machineModel.getValueAt(row, 0))) {
                selected++;
                if (eligible(lanRows.get(row))) eligibleSelected++;
            }
        }
        boolean machinesTab = adminTabs.getSelectedIndex() != 1;
        selectionStatus.setText(selected + " selected / " + eligibleSelected + " ready to configure");
        selectAll.setEnabled(machinesTab && count > 0 && !deploymentBusy);
        selectAll.setSelected(count > 0 && selected == count);
        selectAll.setToolTipText("Select all visible machines, including offline records.");
        deployButton.setEnabled(machinesTab && lanAdmin != null && validatedDirectory != null
                && NetworkShareManager.isNetworkPath(validatedDirectory.toString())
                && eligibleSelected > 0 && !shareBusy && !deploymentBusy);
        deployButton.setToolTipText(selected > eligibleSelected
                ? "Only selected online machines without pending deployments can be configured."
                : "Apply configuration to selected online machines.");
        machineTable.repaint();
    }

    // =====================================================
    // SMOOTH DARK SCROLLBAR
    // =====================================================
    private static final int ADMIN_ROW_HEIGHT = 36;
    private static final int ADMIN_VISIBLE_ROWS = 10;
    private static final int ADMIN_HEADER_HEIGHT = 38;
    private static final int SCROLL_SIZE = 12;

    // Only the Admin body scrolls; the shared brand header and action footer stay fixed.
    private static final class AdminScrollPanel extends JPanel implements Scrollable {
        AdminScrollPanel() {
            super(new BorderLayout(0, 14));
            setOpaque(false);
            setBorder(new EmptyBorder(0, 0, 0, 10));
        }
        @Override public Dimension getPreferredSize() {
            Dimension d = super.getPreferredSize();
            return new Dimension(Math.max(minimumContentWidth(), d.width), d.height);
        }
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public boolean getScrollableTracksViewportWidth() {
            return getParent() instanceof JViewport v && v.getWidth() >= minimumContentWidth();
        }
        private int minimumContentWidth() { return Math.max(1000, super.getMinimumSize().width); }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
        @Override public int getScrollableUnitIncrement(Rectangle r, int orientation, int direction) { return 32; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int orientation, int direction) {
            return Math.max(32, (orientation == SwingConstants.VERTICAL ? r.height : r.width) - 32);
        }
    }

    // Fit available width without squeezing headers; retain horizontal scrolling on narrow screens.
    private static final class AdminTable extends JTable {
        AdminTable(DefaultTableModel model) { super(model); }
        private int preferredColumnsWidth() {
            int width = 0;
            for (int i = 0; i < getColumnCount(); i++) {
                width += getColumnModel().getColumn(i).getPreferredWidth();
            }
            return width;
        }
        @Override public boolean getScrollableTracksViewportWidth() {
            return getParent() instanceof JViewport v && v.getWidth() >= preferredColumnsWidth();
        }
        @Override public Dimension getPreferredSize() {
            Dimension d = super.getPreferredSize();
            if (!getScrollableTracksViewportWidth()) d.width = preferredColumnsWidth();
            return d;
        }
    }

    // At the table's vertical edge, continue scrolling the surrounding dashboard.
    private static final class TableScrollPane extends JScrollPane {
        TableScrollPane(JTable table) { super(table); }
        @Override protected void processMouseWheelEvent(java.awt.event.MouseWheelEvent e) {
            if (!e.isShiftDown() && e.getWheelRotation() != 0) {
                JScrollBar bar = getVerticalScrollBar();
                boolean atEdge = e.getWheelRotation() < 0
                        ? bar.getValue() <= bar.getMinimum()
                        : bar.getValue() + bar.getVisibleAmount() >= bar.getMaximum();
                if (atEdge) {
                    Container parent = getParent();
                    while (parent != null && !(parent instanceof JScrollPane)) parent = parent.getParent();
                    if (parent instanceof JScrollPane outer) {
                        JScrollBar outerBar = outer.getVerticalScrollBar();
                        outerBar.setValue(outerBar.getValue() + e.getWheelRotation() * 96);
                        e.consume();
                        return;
                    }
                }
            }
            super.processMouseWheelEvent(e);
        }
    }

    private static void setTableWidths(JTable table, int[] widths) {
        for (int i = 0; i < widths.length; i++) {
            javax.swing.table.TableColumn col = table.getColumnModel().getColumn(i);
            col.setMinWidth(widths[i]);
            col.setPreferredWidth(widths[i]);
        }
    }

    private static void styleTableHeader(JTable table) {
        JTableHeader header = table.getTableHeader();
        header.setOpaque(true);
        header.setBackground(PANEL_ALT);
        header.setForeground(TEXT);
        header.setFont(new Font("SansSerif", Font.BOLD, 13));
        header.setReorderingAllowed(false);
        header.setPreferredSize(new Dimension(header.getPreferredSize().width, ADMIN_HEADER_HEIGHT));
    }

    private void configureTableScroll(JScrollPane scroll, JTable table) {
        int rowsHeight = ADMIN_VISIBLE_ROWS * table.getRowHeight();
        table.setPreferredScrollableViewportSize(new Dimension(1000, rowsHeight));
        scroll.setBorder(new LineBorder(BORDER, 1));
        scroll.setViewportBorder(null);
        scroll.setBackground(PANEL);
        scroll.getViewport().setBackground(PANEL);
        scroll.setColumnHeaderView(table.getTableHeader());
        scroll.getColumnHeader().setOpaque(true);
        scroll.getColumnHeader().setBackground(PANEL_ALT);
        scroll.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS);
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_ALWAYS);
        for (String corner : new String[]{JScrollPane.UPPER_RIGHT_CORNER, JScrollPane.LOWER_RIGHT_CORNER,
                JScrollPane.LOWER_LEFT_CORNER, JScrollPane.UPPER_LEFT_CORNER}) {
            JPanel panel = new JPanel();
            panel.setBackground(PANEL_ALT);
            scroll.setCorner(corner, panel);
        }
        configureScrollBar(scroll);
        // Reserve ten full real-row slots even when there are fewer or zero machine records.
        Dimension size = new Dimension(1000, rowsHeight + ADMIN_HEADER_HEIGHT + SCROLL_SIZE + 2);
        scroll.setPreferredSize(size);
        scroll.setMinimumSize(new Dimension(0, size.height));
    }

    private static void styleFilterCombo(JComboBox<String> combo) {
        combo.setFont(new Font("SansSerif", Font.PLAIN, 13));
        combo.setOpaque(true);
        combo.setBackground(PANEL_ALT);
        combo.setForeground(TEXT);
        combo.setBorder(new LineBorder(BORDER, 1));
        combo.setUI(new javax.swing.plaf.basic.BasicComboBoxUI() {
            @Override protected JButton createArrowButton() {
                javax.swing.plaf.basic.BasicArrowButton button = new javax.swing.plaf.basic.BasicArrowButton(
                        SwingConstants.SOUTH, PANEL_ALT, PANEL_ALT, TEXT, PANEL_ALT);
                button.setBorder(new EmptyBorder(0, 0, 0, 0));
                button.setFocusable(false);
                return button;
            }
            @Override protected javax.swing.plaf.basic.ComboPopup createPopup() {
                javax.swing.plaf.basic.BasicComboPopup popup = new javax.swing.plaf.basic.BasicComboPopup(comboBox) {
                    @Override protected JScrollPane createScroller() {
                        JScrollPane scroller = super.createScroller();
                        scroller.setBorder(null);
                        scroller.getViewport().setBackground(PANEL_ALT);
                        styleScrollBar(scroller.getVerticalScrollBar());
                        return scroller;
                    }
                };
                popup.setBorder(new LineBorder(BORDER, 1));
                popup.getList().setBackground(PANEL_ALT);
                popup.getList().setForeground(TEXT);
                popup.getList().setSelectionBackground(BLUE_HOVER);
                popup.getList().setSelectionForeground(Color.WHITE);
                return popup;
            }
            @Override public void paintCurrentValueBackground(Graphics g, Rectangle bounds, boolean focus) {
                g.setColor(PANEL_ALT);
                g.fillRect(bounds.x, bounds.y, bounds.width, bounds.height);
            }
        });
        combo.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                    boolean selected, boolean focus) {
                super.getListCellRendererComponent(list, value, index, selected, false);
                setOpaque(true);
                setBackground(selected && index >= 0 ? BLUE_HOVER : PANEL_ALT);
                setForeground(combo.isEnabled() ? TEXT : MUTED);
                setFont(combo.getFont());
                setBorder(new EmptyBorder(5, 6, 5, 6));
                return this;
            }
        });
        combo.setPreferredSize(new Dimension(combo.getItemCount() > 3 ? 145 : 105, 30));
    }

    private static void styleCheckBox(JCheckBox box) {
        box.setFont(new Font("SansSerif", Font.PLAIN, 13));
        box.setForeground(TEXT);
        box.setFocusPainted(false);
        box.setBorderPainted(false);
        box.setContentAreaFilled(false);
        box.setRolloverEnabled(false);
        box.setIconTextGap(8);
        box.setIcon(new CheckIcon(false, true));
        box.setSelectedIcon(new CheckIcon(true, true));
        box.setDisabledIcon(new CheckIcon(false, false));
        box.setDisabledSelectedIcon(new CheckIcon(true, false));
    }

    private static final class CheckIcon implements Icon {
        private final boolean checked, enabled;
        CheckIcon(boolean checked, boolean enabled) { this.checked = checked; this.enabled = enabled; }
        @Override public int getIconWidth() { return 19; }
        @Override public int getIconHeight() { return 19; }
        @Override public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(checked ? (enabled ? BLUE : new Color(59, 84, 118)) : BG);
                g2.fillRoundRect(x+1, y+1, 17, 17, 5, 5);
                g2.setColor(checked && enabled ? BLUE : enabled ? new Color(133, 153, 184) : new Color(76, 91, 117));
                g2.drawRoundRect(x+1, y+1, 16, 16, 5, 5);
                if (checked) {
                    g2.setColor(enabled ? Color.WHITE : MUTED);
                    g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g2.drawPolyline(new int[]{x+5, x+8, x+14}, new int[]{y+10, y+13, y+6}, 3);
                }
            } finally { g2.dispose(); }
        }
    }

    private void styleAdminTabs() {
        adminTabs.setOpaque(true);
        adminTabs.setBackground(BG);
        adminTabs.setForeground(TEXT);
        adminTabs.setFont(new Font("SansSerif", Font.BOLD, 13));
        adminTabs.setUI(new javax.swing.plaf.basic.BasicTabbedPaneUI() {
            @Override protected void installDefaults() {
                super.installDefaults();
                tabInsets = new Insets(10, 18, 10, 18);
                selectedTabPadInsets = new Insets(0, 0, 0, 0);
                tabAreaInsets = new Insets(0, 0, 5, 0);
                contentBorderInsets = new Insets(0, 0, 0, 0);
            }
            @Override protected void paintTabBackground(Graphics g, int placement, int index,
                    int x, int y, int w, int h, boolean selected) {
                g.setColor(selected ? new Color(35, 65, 105) : PANEL_ALT);
                g.fillRect(x, y, w, h);
            }
            @Override protected void paintTabBorder(Graphics g, int placement, int index,
                    int x, int y, int w, int h, boolean selected) {
                g.setColor(selected ? BLUE : BORDER);
                g.drawRect(x, y, w - 1, h - 1);
                if (selected) g.fillRect(x, y+h-3, w, 3);
            }
            @Override protected void paintContentBorder(Graphics g, int placement, int selectedIndex) { }
            @Override protected void paintFocusIndicator(Graphics g, int placement, Rectangle[] rects,
                    int index, Rectangle iconRect, Rectangle textRect, boolean selected) { }
            @Override protected void paintText(Graphics g, int placement, Font font, FontMetrics metrics,
                    int index, String title, Rectangle textRect, boolean selected) {
                g.setFont(font);
                g.setColor(selected ? TEXT : MUTED);
                g.drawString(title, textRect.x, textRect.y + metrics.getAscent());
            }
        });
    }

    private void configureScrollBar(JScrollPane scroll) {
        scroll.setWheelScrollingEnabled(true);
        scroll.getViewport().setScrollMode(JViewport.BLIT_SCROLL_MODE);
        styleScrollBar(scroll.getVerticalScrollBar());
        styleScrollBar(scroll.getHorizontalScrollBar());
    }

    private static void styleScrollBar(JScrollBar bar) {
        bar.setBackground(PANEL);
        bar.setUnitIncrement(32);
        bar.setBlockIncrement(180);
        bar.setUI(new javax.swing.plaf.basic.BasicScrollBarUI() {
            @Override protected void configureScrollBarColors() {
                thumbColor = new Color(80, 104, 145);
                trackColor = PANEL;
            }
            @Override protected void paintThumb(Graphics g, JComponent c, Rectangle bounds) {
                if (bounds.isEmpty() || !bar.isEnabled()) return;
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(isDragging ? new Color(128, 161, 211)
                        : isThumbRollover() ? new Color(105, 137, 185) : thumbColor);
                g2.fillRoundRect(bounds.x+2, bounds.y+2, Math.max(1,bounds.width-4),
                        Math.max(1,bounds.height-4), 8, 8);
                g2.dispose();
            }
            @Override protected void paintTrack(Graphics g, JComponent c, Rectangle bounds) {
                g.setColor(PANEL);
                g.fillRect(bounds.x, bounds.y, bounds.width, bounds.height);
            }
            @Override protected JButton createDecreaseButton(int orientation) { return zeroButton(); }
            @Override protected JButton createIncreaseButton(int orientation) { return zeroButton(); }
            private JButton zeroButton() {
                JButton button = new JButton();
                Dimension zero = new Dimension(0, 0);
                button.setPreferredSize(zero);
                button.setMinimumSize(zero);
                button.setMaximumSize(zero);
                return button;
            }
        });
        bar.setPreferredSize(bar.getOrientation() == SwingConstants.VERTICAL
                ? new Dimension(SCROLL_SIZE, 0) : new Dimension(0, SCROLL_SIZE));
    }

    // =====================================================
    // SCREEN NAVIGATION
    // =====================================================
    private void showScreen(String screen) {

        if (ADMIN.equals(screen) && !adminScreen) {
            homeBounds = getBounds();
            adminScreen = true;
            GraphicsConfiguration gc = getGraphicsConfiguration();
            Rectangle screenBounds = new Rectangle(gc.getBounds());
            Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(gc);
            screenBounds.x += insets.left; screenBounds.y += insets.top;
            screenBounds.width -= insets.left + insets.right;
            screenBounds.height -= insets.top + insets.bottom;
            setBounds(screenBounds);
        } else if (!ADMIN.equals(screen) && adminScreen) {
            adminScreen = false;
            if (homeBounds != null) setBounds(homeBounds);
        }
        if (HOME.equals(screen)) {
            stopLanAdmin();
            usernameField.setText("");
            passwordField.setText("");
            loginStatus.setText(" ");
        }

        // Keep the standard access screens unchanged; move only Admin's outer
        // scrollbar closer to the right edge of the desktop.
        if (screens.getParent() instanceof JPanel root) {
            root.setBorder(new EmptyBorder(16, 26, 16, ADMIN.equals(screen) ? 6 : 26));
        }
        cardLayout.show(screens, screen);

        getRootPane().setDefaultButton(
                LOGIN.equals(screen)
                ? loginButton
                : null
        );

        if (LOGIN.equals(screen)) {

            SwingUtilities.invokeLater(
                    () -> usernameField.requestFocusInWindow()
            );
        }

        screens.revalidate();
        screens.repaint();
    }

    private void openUserLauncher() {

        boolean paired
                = LanConfigurationService.isPaired();

        if (!paired) {

            paired = pairUserMachine();
        }

        Main userLauncher = new Main();

        userLauncher.enableManagedMode();

        userLauncher.setVisible(true);

        if (paired) {

            try {

                LanConfigurationService.Client client
                        = new LanConfigurationService.Client(
                                () -> SwingUtilities.invokeLater(
                                        userLauncher::refreshAfterRemoteChange
                                )
                        );

                userLauncher.addWindowListener(
                        new java.awt.event.WindowAdapter() {

                    @Override
                    public void windowClosing(
                            java.awt.event.WindowEvent e
                    ) {

                        client.close();
                    }

                    @Override
                    public void windowClosed(
                            java.awt.event.WindowEvent e
                    ) {

                        client.close();
                    }
                });

            } catch (Exception ex) {

                JOptionPane.showMessageDialog(
                        userLauncher,
                        "Network configuration unavailable.\n"
                        + rootMessage(ex)
                        + "\n\nExisting saved configuration "
                        + "can still be used.",
                        "Network Service",
                        JOptionPane.WARNING_MESSAGE
                );
            }
        }

        dispose();
    }

    // =====================================================
    // COMMON UI UTILITIES
    // =====================================================
    private static JPanel verticalPanel() {

        JPanel panel = new JPanel();

        panel.setOpaque(false);

        panel.setLayout(
                new BoxLayout(panel, BoxLayout.Y_AXIS)
        );

        return panel;
    }

    private static JPanel createCard() {

        JPanel panel = new JPanel();

        panel.setBackground(PANEL);

        panel.setBorder(
                BorderFactory.createCompoundBorder(
                        new LineBorder(BORDER, 1, true),
                        new EmptyBorder(16, 20, 16, 20)
                )
        );

        return panel;
    }

    private static JLabel createLabel(
            String text,
            int size,
            boolean bold,
            Color color
    ) {

        JLabel label = new JLabel(text);

        label.setFont(new Font(
                "SansSerif",
                bold ? Font.BOLD : Font.PLAIN,
                size
        ));

        label.setForeground(color);

        return label;
    }

    private static void styleField(JTextField field) {

        field.setBackground(BG);
        field.setForeground(TEXT);
        field.setCaretColor(TEXT);

        field.setSelectionColor(BLUE);
        field.setSelectedTextColor(Color.WHITE);
        field.setDisabledTextColor(MUTED);

        field.setFont(
                new Font("SansSerif", Font.PLAIN, 13)
        );

        field.setBorder(
                BorderFactory.createCompoundBorder(
                        new LineBorder(BORDER, 1, true),
                        new EmptyBorder(9, 10, 9, 10)
                )
        );
    }

    // =====================================================
    // BUTTON STYLE - SAME AS USER WORKSPACE
    // =====================================================
    private static JButton createButton(
            String text,
            boolean primary
    ) {

        JButton button = new RoundedButton(
                text,
                BUTTON_RADIUS,
                primary
        );

        button.setFont(
                new Font("SansSerif", Font.BOLD, 12)
        );

        button.setForeground(
                primary ? Color.WHITE : TEXT
        );

        button.setFocusPainted(false);
        button.setBorderPainted(false);
        button.setContentAreaFilled(false);
        button.setOpaque(false);
        button.setRolloverEnabled(true);

        button.setCursor(
                Cursor.getPredefinedCursor(
                        Cursor.HAND_CURSOR
                )
        );

        button.setBorder(
                primary
                        ? new EmptyBorder(12, 17, 12, 17)
                        : new EmptyBorder(10, 15, 10, 15)
        );

        return button;
    }

    private static final class RoundedButton
            extends JButton {

        private final int radius;
        private final boolean primary;

        RoundedButton(
                String text,
                int radius,
                boolean primary
        ) {

            super(text);

            this.radius = radius;
            this.primary = primary;
        }

        @Override
        protected void paintComponent(Graphics g) {

            Graphics2D g2
                    = (Graphics2D) g.create();

            g2.setRenderingHint(
                    RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON
            );

            Color color;

            if (!isEnabled()) {

                color = new Color(42, 51, 70);

            } else if (getModel().isPressed()
                    || getModel().isRollover()) {

                color = primary
                        ? BLUE_HOVER
                        : new Color(35, 50, 77);

            } else {

                color = primary
                        ? BLUE
                        : PANEL_ALT;
            }

            g2.setColor(color);

            g2.fillRoundRect(
                    0,
                    0,
                    getWidth(),
                    getHeight(),
                    radius * 2,
                    radius * 2
            );

            if (!primary) {

                g2.setColor(BORDER);

                g2.drawRoundRect(
                        0,
                        0,
                        getWidth() - 1,
                        getHeight() - 1,
                        radius * 2,
                        radius * 2
                );
            }

            g2.dispose();

            super.paintComponent(g);
        }
    }

    // =====================================================
    // MINIMIZE / CLOSE BUTTONS
    // =====================================================
    private static final class TitleButton
            extends JButton {

        private final boolean closeButton;
        private final Color hoverColor;

        TitleButton(
                boolean closeButton,
                Color hoverColor
        ) {

            this.closeButton = closeButton;
            this.hoverColor = hoverColor;

            setPreferredSize(
                    new Dimension(46, TITLE_BAR_HEIGHT)
            );

            setFocusable(false);
            setFocusPainted(false);
            setBorderPainted(false);
            setContentAreaFilled(false);
            setOpaque(false);
            setRolloverEnabled(true);
        }

        @Override
        protected void paintComponent(Graphics g) {

            Graphics2D g2
                    = (Graphics2D) g.create();

            g2.setRenderingHint(
                    RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON
            );

            boolean active
                    = getModel().isRollover()
                    || getModel().isPressed();

            if (active) {

                g2.setColor(hoverColor);

                g2.fillRect(
                        0,
                        0,
                        getWidth(),
                        getHeight()
                );
            }

            g2.setColor(TEXT);

            g2.setStroke(
                    new BasicStroke(1.3f)
            );

            int cx = getWidth() / 2;
            int cy = getHeight() / 2;

            if (closeButton) {

                g2.drawLine(
                        cx - 5,
                        cy - 5,
                        cx + 5,
                        cy + 5
                );

                g2.drawLine(
                        cx - 5,
                        cy + 5,
                        cx + 5,
                        cy - 5
                );

            } else {

                g2.drawLine(
                        cx - 5,
                        cy,
                        cx + 5,
                        cy
                );
            }

            g2.dispose();
        }
    }

    // =====================================================
    // LOGO RESOURCE LOADING
    // =====================================================
    private Image loadLogo() {

        String[] resources = {
            "/resources/bci-icon_1.png",
            "/bci-icon_1.png"
        };

        for (String resource : resources) {

            URL url = getClass().getResource(resource);

            if (url != null) {

                return new ImageIcon(url).getImage();
            }
        }

        String[] paths = {
            "resources/bci-icon_1.png",
            "src/resources/bci-icon_1.png"
        };

        for (String path : paths) {

            java.io.File file = new java.io.File(path);

            if (file.isFile()) {

                return new ImageIcon(
                        file.getAbsolutePath()
                ).getImage();
            }
        }

        return null;
    }

    // =====================================================
    // HIGH-QUALITY IMAGE SCALING
    // Independent implementation matching Main.java.
    // =====================================================
    private static Image scaleSmooth(
            Image source,
            int size
    ) {

        int width = source.getWidth(null);
        int height = source.getHeight(null);

        if (width <= 0 || height <= 0) {
            return source;
        }

        BufferedImage current = new BufferedImage(
                width,
                height,
                BufferedImage.TYPE_INT_ARGB
        );

        Graphics2D g = current.createGraphics();

        g.drawImage(source, 0, 0, null);

        g.dispose();

        int cw = width;
        int ch = height;

        while (cw > size * 2 || ch > size * 2) {

            cw = Math.max(size, cw / 2);
            ch = Math.max(size, ch / 2);

            current = drawScaled(
                    current,
                    cw,
                    ch
            );
        }

        return drawScaled(
                current,
                size,
                size
        );
    }

    private static Image crispImage(
            Image source,
            int size
    ) {

        int[] sizes = {
            size,
            Math.round(size * 1.25f),
            Math.round(size * 1.5f),
            size * 2,
            size * 3
        };

        Image[] variants
                = new Image[sizes.length];

        for (int i = 0; i < sizes.length; i++) {

            variants[i] = scaleSmooth(
                    source,
                    sizes[i]
            );
        }

        return new BaseMultiResolutionImage(
                variants
        );
    }

    private static BufferedImage drawScaled(
            BufferedImage source,
            int width,
            int height
    ) {

        BufferedImage output = new BufferedImage(
                width,
                height,
                BufferedImage.TYPE_INT_ARGB
        );

        Graphics2D g = output.createGraphics();

        g.setRenderingHint(
                RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BICUBIC
        );

        g.setRenderingHint(
                RenderingHints.KEY_RENDERING,
                RenderingHints.VALUE_RENDER_QUALITY
        );

        g.setRenderingHint(
                RenderingHints.KEY_ANTIALIASING,
                RenderingHints.VALUE_ANTIALIAS_ON
        );

        g.drawImage(
                source,
                0,
                0,
                width,
                height,
                null
        );

        g.dispose();

        return output;
    }

    // =====================================================
    // APPLICATION VERSION
    // =====================================================
    private static String getInstalledVersion() {

        String version = System.getProperty(
                "jpackage.app-version"
        );

        if (version != null && !version.isBlank()) {

            return version.trim();
        }

        Package appPackage
                = LauncherAccess.class.getPackage();

        if (appPackage != null) {

            version
                    = appPackage.getImplementationVersion();

            if (version != null && !version.isBlank()) {

                return version.trim();
            }
        }

        return "DEV";
    }

    private static String rootMessage(Throwable error) {

        Throwable current = error;

        while (current.getCause() != null) {

            current = current.getCause();
        }

        return current.getMessage() == null
                ? current.toString()
                : current.getMessage();
    }
}
