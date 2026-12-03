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

    private final JButton pairingButton
            = createButton("Pair New Machine", false);

    private boolean lanStartInProgress = false;
    private boolean lanRequested = false;

    private final DefaultTableModel machineModel
            = new DefaultTableModel(
                    new Object[]{
                        "Select",
                        "Machine Name",
                        "IP Address",
                        "Windows User",
                        "Status"
                    }, 0) {

        @Override
        public Class<?> getColumnClass(int column) {
            return column == 0
                    ? Boolean.class
                    : String.class;
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return column == 0;
        }
    };

    private final JTable machineTable
            = new JTable(machineModel);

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
                    refreshButton.setEnabled(true);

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

        try {

            String code = lanAdmin.createPairingCode(
                    validatedDirectory
            );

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
                            "Share this code privately with "
                            + "the selected employee."
                    ),
                    BorderLayout.NORTH
            );

            panel.add(
                    new JScrollPane(codeField),
                    BorderLayout.CENTER
            );

            panel.add(
                    new JLabel(
                            "One-time code - valid for 10 minutes"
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
                "Enter the one-time pairing code "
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

        machineRefreshTimer.stop();

        if (lanAdmin != null) {

            lanAdmin.close();
            lanAdmin = null;
        }

        lanRows = new ArrayList<>();

        machineModel.setRowCount(0);

        refreshButton.setEnabled(false);
        deployButton.setEnabled(false);

        selectAll.setEnabled(false);
        selectAll.setSelected(false);
    }

    private void refreshMachineList() {

        if (lanAdmin == null
                || machineTable.isEditing()) {
            return;
        }

        List<LanConfigurationService.Machine> machines
                = lanAdmin.snapshot();

        if (machines.equals(lanRows)) {
            return;
        }

        // Preserve selections while refreshing.
        Set<String> selectedIds = new HashSet<>();

        for (int row = 0;
                row < machineModel.getRowCount();
                row++) {

            if (Boolean.TRUE.equals(
                    machineModel.getValueAt(row, 0))
                    && row < lanRows.size()) {

                selectedIds.add(
                        lanRows.get(row).id()
                );
            }
        }

        lanRows = machines;

        machineModel.setRowCount(0);

        int online = 0;

        for (LanConfigurationService.Machine machine
                : machines) {

            if (machine.online()) {
                online++;
            }

            machineModel.addRow(new Object[]{
                selectedIds.contains(machine.id()),
                machine.name(),
                machine.ip(),
                machine.user(),
                machine.status()
            });
        }

        machineStatus.setForeground(MUTED);

        machineStatus.setText(
                online + " online | "
                + machines.size() + " discovered client(s)"
        );

        updateSelectionStatus();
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

// Deployment requires a shared network path.
        if (!NetworkShareManager.isNetworkPath(
                directory.toString())) {

            JOptionPane.showMessageDialog(
                    this,
                    "Click Create Share to prepare "
                    + "the network directory first.",
                    "Network Directory Required",
                    JOptionPane.WARNING_MESSAGE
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

        for (int row = 0;
                row < machineModel.getRowCount();
                row++) {

            if (row < lanRows.size()
                    && Boolean.TRUE.equals(
                            machineModel.getValueAt(row, 0))) {

                targets.add(lanRows.get(row));
            }
        }

        if (targets.isEmpty()) {
            return;
        }

        LanConfigurationService.Admin service = lanAdmin;

        int confirmation = JOptionPane.showConfirmDialog(
                this,
                "Apply the same configuration directory to:\n\n"
                + "Admin machine\n"
                + targets.size() + " selected client(s)\n\n"
                + directory,
                "Confirm Configuration Deployment",
                JOptionPane.YES_NO_OPTION
        );

        if (confirmation != JOptionPane.YES_OPTION
                || service != lanAdmin) {
            return;
        }

        deploymentBusy = true;

        deployButton.setEnabled(false);
        createShareButton.setEnabled(false);
        directoryField.setEnabled(false);
        browseButton.setEnabled(false);
        validateButton.setEnabled(false);

        configStatus.setForeground(MUTED);

        configStatus.setText(
                "Updating Admin environment variable..."
        );

// Save configuration in Admin's current
// Windows user environment first.
        SwingWorker<Path, Void> worker
                = new SwingWorker<>() {

            @Override
            protected Path doInBackground()
                    throws Exception {

                return CreoConfigManager.saveConfigDirectory(
                        directory
                );
            }

            @Override
            protected void done() {

                try {

                    Path savedDirectory = get();

                    if (service != lanAdmin) {
                        return;
                    }

                    int queued = 0;

                    StringBuilder failures
                            = new StringBuilder();

// Send the same directory to selected clients.
                    for (LanConfigurationService.Machine target
                            : targets) {

                        try {

                            boolean accepted
                                    = service.queueConfiguration(
                                            target.id(),
                                            savedDirectory
                                    );

                            if (accepted) {

                                queued++;

                            } else {

                                failures.append(target.name())
                                        .append(
                                                ": Offline or already pending"
                                        )
                                        .append("\n");
                            }

                        } catch (Exception ex) {

                            failures.append(target.name())
                                    .append(": ")
                                    .append(rootMessage(ex))
                                    .append("\n");
                        }
                    }

                    configStatus.setForeground(GREEN);

                    configStatus.setText(
                            "\u25CF Admin environment synchronized"
                    );

                    refreshMachineList();

                    JOptionPane.showMessageDialog(
                            LauncherAccess.this,
                            "Admin environment: Updated\n\n"
                            + "Configuration directory:\n"
                            + savedDirectory
                            + "\n\nClient deployments queued: "
                            + queued
                            + "\n"
                            + failures
                            + "\nCheck the Status column "
                            + "for confirmed client results.",
                            "Configuration Deployment",
                            JOptionPane.INFORMATION_MESSAGE
                    );

                } catch (Exception ex) {

                    configStatus.setForeground(RED);

                    configStatus.setText(
                            "Admin environment update failed"
                    );

                    JOptionPane.showMessageDialog(
                            LauncherAccess.this,
                            rootMessage(ex),
                            "Configuration Deployment Failed",
                            JOptionPane.ERROR_MESSAGE
                    );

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

                if (offset != null) {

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
                e -> showScreen(HOME)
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

        configCard.add(
                configStatus,
                BorderLayout.SOUTH
        );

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

        screen.add(top, BorderLayout.NORTH);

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
                "Connected BCIPL Machines",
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

        networkButtons.add(pairingButton);
        networkButtons.add(refreshButton);

        machineHeader.add(
                networkButtons,
                BorderLayout.EAST
        );

        JPanel machineControls = new JPanel(
                new BorderLayout()
        );

        machineControls.setOpaque(false);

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

            for (int row = 0;
                    row < machineModel.getRowCount();
                    row++) {

                machineModel.setValueAt(
                        checked,
                        row,
                        0
                );
            }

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

        machineTop.add(
                machineControls,
                BorderLayout.SOUTH
        );

        machines.add(
                machineTop,
                BorderLayout.NORTH
        );

        // Machine table.
        configureMachineTable();

        JScrollPane scroll
                = new JScrollPane(machineTable);

        scroll.setBorder(
                new LineBorder(BORDER, 1)
        );

        scroll.setBackground(PANEL);

        scroll.getViewport().setBackground(PANEL);

        // Explicitly initialize the table column header.
        scroll.setColumnHeaderView(
                machineTable.getTableHeader()
        );

        // Apply the dark theme safely.
        if (scroll.getColumnHeader() != null) {
            scroll.getColumnHeader().setBackground(PANEL_ALT);
            scroll.getColumnHeader().setOpaque(true);
        }

        JPanel corner = new JPanel();

        corner.setBackground(PANEL_ALT);

        scroll.setCorner(
                JScrollPane.UPPER_RIGHT_CORNER,
                corner
        );

        scroll.setHorizontalScrollBarPolicy(
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED
        );

        scroll.setVerticalScrollBarPolicy(
                ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED
        );

        configureScrollBar(scroll);

        machines.add(scroll, BorderLayout.CENTER);

        machineStatus.setForeground(MUTED);

        machineStatus.setFont(
                new Font("SansSerif", Font.PLAIN, 12)
        );

        machines.add(
                machineStatus,
                BorderLayout.SOUTH
        );

        screen.add(
                machines,
                BorderLayout.CENTER
        );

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

        footer.add(
                deployButton,
                BorderLayout.EAST
        );

        screen.add(
                footer,
                BorderLayout.SOUTH
        );

        return screen;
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
                }
            }
        };

        worker.execute();
    }

    // =====================================================
    // DARK MACHINE TABLE
    // =====================================================
    private void configureMachineTable() {

        machineTable.setRowHeight(40);

        machineTable.setBackground(PANEL);
        machineTable.setForeground(TEXT);
        machineTable.setGridColor(BORDER);

        machineTable.setSelectionBackground(
                new Color(35, 65, 105)
        );

        machineTable.setSelectionForeground(TEXT);

        machineTable.setFont(
                new Font("SansSerif", Font.PLAIN, 12)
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
                                12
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
                                12
                        )
                );

                setBackground(
                        tableRowColor(row, isSelected)
                );

                setForeground(TEXT);

                setBorder(
                        new EmptyBorder(5, 10, 5, 10)
                );

                // Status column.
                if (column == 4 && value != null) {

                    String status = value.toString();

                    if ("Online".equalsIgnoreCase(status)
                            || "Configured".equalsIgnoreCase(status)) {

                        setForeground(GREEN);

                    } else if ("Offline".equalsIgnoreCase(status)
                            || "Failed".equalsIgnoreCase(status)) {

                        setForeground(RED);

                    } else if ("Pending".equalsIgnoreCase(status)) {

                        setForeground(ORANGE);
                    }
                }

                return this;
            }
        });

        // Dark checkbox renderer.
        JCheckBox checkboxRenderer
                = new JCheckBox();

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

                    return checkboxRenderer;
                }
        );

        JCheckBox checkboxEditor
                = new JCheckBox();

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

        // Column widths.
        machineTable.getColumnModel()
                .getColumn(0)
                .setPreferredWidth(65);

        machineTable.getColumnModel()
                .getColumn(0)
                .setMinWidth(60);

        machineTable.getColumnModel()
                .getColumn(0)
                .setMaxWidth(75);

        machineTable.getColumnModel()
                .getColumn(1)
                .setPreferredWidth(210);

        machineTable.getColumnModel()
                .getColumn(2)
                .setPreferredWidth(125);

        machineTable.getColumnModel()
                .getColumn(3)
                .setPreferredWidth(150);

        machineTable.getColumnModel()
                .getColumn(4)
                .setPreferredWidth(140);

        machineModel.addTableModelListener(
                e -> updateSelectionStatus()
        );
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

        int selected = 0;

        int count = machineModel.getRowCount();

        for (int row = 0; row < count; row++) {

            if (Boolean.TRUE.equals(
                    machineModel.getValueAt(row, 0))) {

                selected++;
            }
        }

        selectionStatus.setText(
                selected + " machine(s) selected"
        );

        selectAll.setEnabled(count > 0);

        selectAll.setSelected(
                count > 0 && selected == count
        );

        // Network deployment remains disabled.
        deployButton.setEnabled(
                lanAdmin != null
                && validatedDirectory != null
                && NetworkShareManager.isNetworkPath(
                        validatedDirectory.toString()
                )
                && selected > 0
                && !shareBusy
                && !deploymentBusy
        );
    }

    // =====================================================
    // SMOOTH DARK SCROLLBAR
    // =====================================================
    private void configureScrollBar(JScrollPane scroll) {

        scroll.setWheelScrollingEnabled(true);

        scroll.getViewport().setScrollMode(
                JViewport.BLIT_SCROLL_MODE
        );

        JScrollBar scrollbar
                = scroll.getVerticalScrollBar();

        scrollbar.setUnitIncrement(28);
        scrollbar.setBlockIncrement(180);

        scrollbar.setPreferredSize(
                new Dimension(9, 0)
        );

        scrollbar.setUI(
                new javax.swing.plaf.basic.BasicScrollBarUI() {

            @Override
            protected void configureScrollBarColors() {

                thumbColor = new Color(65, 86, 123);
                trackColor = PANEL;
            }

            @Override
            protected void paintThumb(
                    Graphics g,
                    JComponent c,
                    Rectangle bounds
            ) {

                if (bounds.isEmpty()
                        || !scrollbar.isEnabled()) {
                    return;
                }

                Graphics2D g2
                        = (Graphics2D) g.create();

                g2.setRenderingHint(
                        RenderingHints.KEY_ANTIALIASING,
                        RenderingHints.VALUE_ANTIALIAS_ON
                );

                Color color = isDragging
                        ? new Color(110, 145, 195)
                        : isThumbRollover()
                                ? new Color(85, 115, 160)
                                : new Color(65, 86, 123);

                g2.setColor(color);

                g2.fillRoundRect(
                        bounds.x + 1,
                        bounds.y + 1,
                        Math.max(1, bounds.width - 2),
                        Math.max(1, bounds.height - 2),
                        8,
                        8
                );

                g2.dispose();
            }

            @Override
            protected void paintTrack(
                    Graphics g,
                    JComponent c,
                    Rectangle bounds
            ) {

                g.setColor(PANEL);

                g.fillRect(
                        bounds.x,
                        bounds.y,
                        bounds.width,
                        bounds.height
                );
            }

            @Override
            protected JButton createDecreaseButton(
                    int orientation
            ) {
                return zeroButton();
            }

            @Override
            protected JButton createIncreaseButton(
                    int orientation
            ) {
                return zeroButton();
            }

            private JButton zeroButton() {

                JButton button = new JButton();

                Dimension zero = new Dimension(0, 0);

                button.setPreferredSize(zero);
                button.setMinimumSize(zero);
                button.setMaximumSize(zero);

                return button;
            }
        });
    }

    // =====================================================
    // SCREEN NAVIGATION
    // =====================================================
    private void showScreen(String screen) {

        if (HOME.equals(screen)) {
            stopLanAdmin();
            usernameField.setText("");
            passwordField.setText("");
            loginStatus.setText(" ");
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
