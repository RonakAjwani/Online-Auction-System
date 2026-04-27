package client;

import common.*;

import javax.swing.*;
// javax.swing.border removed (unused)
import javax.swing.table.*;
import java.awt.*;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.Socket;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Swing GUI Client for the Online Auction System.
 *
 * Features:
 *   - Login / Register dialog
 *   - Live-updating auction items table (auto-refreshes every 3s)
 *   - Place Bid panel with item selection
 *   - Add New Item form (admin only)
 *   - Real-time notifications panel (stream-based, push updates)
 *
 * Light theme with black and white color scheme.
 */
public class AuctionGUI {

    // -- Connection Config --
    private static final String SERVER_HOST = "localhost";
    private static final int RMI_PORT = 1099;

    // -- Color Palette (Light Theme - Black & White) --
    private static final Color BG_WHITE      = new Color(255, 255, 255);
    private static final Color BG_LIGHT      = new Color(247, 247, 250);
    private static final Color BG_HEADER     = new Color(240, 240, 243);
    private static final Color BG_INPUT      = new Color(255, 255, 255);
    private static final Color BUTTON_BG     = new Color(25, 25, 25);
    private static final Color BUTTON_HOVER  = new Color(50, 50, 50);
    private static final Color TEXT_PRIMARY   = new Color(20, 20, 20);
    private static final Color TEXT_SECONDARY = new Color(100, 100, 110);
    private static final Color TEXT_DIM       = new Color(160, 160, 170);
    private static final Color BORDER_COLOR  = new Color(215, 215, 220);
    private static final Color STATUS_GREEN  = new Color(34, 139, 34);
    private static final Color STATUS_RED    = new Color(200, 50, 50);
    private static final Color BID_COLOR     = new Color(180, 120, 0);

    // -- Fonts --
    private static final Font FONT_TITLE   = new Font("Segoe UI", Font.BOLD, 20);
    private static final Font FONT_HEADING = new Font("Segoe UI", Font.BOLD, 14);
    private static final Font FONT_BODY    = new Font("Segoe UI", Font.PLAIN, 13);
    private static final Font FONT_SMALL   = new Font("Segoe UI", Font.PLAIN, 11);
    private static final Font FONT_MONO    = new Font("Consolas", Font.PLAIN, 12);

    // -- State --
    private AuctionService auctionService;
    private String bidderId;
    private String bidderName;
    private boolean isAdmin = false;

    // -- UI Components --
    private JFrame mainFrame;
    private JTable itemsTable;
    private DefaultTableModel tableModel;
    private JTextArea notificationArea;
    private JLabel statusLabel;
    private JComboBox<String> bidItemCombo;
    private JComboBox<String> historyCombo;
    private JComboBox<String> filterCombo;
    private DefaultTableModel historyTableModel;
    private Timer refreshTimer;
    private List<AuctionItem> cachedItems = new java.util.ArrayList<>();

    // Time sync: offset between server clock and local clock (ms)
    private volatile long serverTimeOffsetMs = 0;

    // Heartbeat watchdog: timestamp of the last received stream message
    private volatile long lastHeartbeatMs = System.currentTimeMillis();

    public static void main(String[] args) {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {}

        SwingUtilities.invokeLater(() -> new AuctionGUI().start());
    }

    /**
     * Entry point -- shows login dialog, then main window.
     */
    private void start() {
        if (!connectToServer()) {
            JOptionPane.showMessageDialog(null,
                "Cannot connect to Auction Server at " + SERVER_HOST + ":" + RMI_PORT + "\n" +
                "Please start the server first!",
                "Connection Error", JOptionPane.ERROR_MESSAGE);
            System.exit(1);
        }

        if (!showLoginDialog()) {
            System.exit(0);
        }

        // Check admin status
        try {
            isAdmin = auctionService.isAdmin(bidderId);
        } catch (Exception e) {
            isAdmin = false;
        }

        // Check for won auctions (winner notification on login)
        try {
            List<AuctionItem> wonItems = auctionService.getWonAuctions(bidderId);
            if (!wonItems.isEmpty()) {
                StringBuilder msg = new StringBuilder();
                msg.append("Congratulations! You have won the following auction(s):\n\n");
                for (AuctionItem item : wonItems) {
                    msg.append("  - ").append(item.getName())
                       .append(" (Rs.").append(String.format("%.2f", item.getCurrentHighestBid()))
                       .append(")\n");
                }
                JOptionPane.showMessageDialog(null, msg.toString(),
                    "You Won!", JOptionPane.INFORMATION_MESSAGE);
            }
        } catch (Exception e) {
            // Silently ignore -- non-critical
        }

        connectToStream();
        createMainWindow();
        startAutoRefresh();
    }

    // ================================================================
    //  RMI Connection
    // ================================================================

    private boolean connectToServer() {
        try {
            Registry registry = LocateRegistry.getRegistry(SERVER_HOST, RMI_PORT);
            auctionService = (AuctionService) registry.lookup("AuctionService");
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ================================================================
    //  Login / Register Dialog
    // ================================================================

    private boolean showLoginDialog() {
        JDialog dialog = new JDialog((JFrame) null, "Online Auction System", true);
        dialog.setSize(440, 420);
        dialog.setLocationRelativeTo(null);
        dialog.setResizable(false);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);

        JPanel mainPanel = new JPanel(new BorderLayout(0, 0));
        mainPanel.setBackground(BG_WHITE);
        mainPanel.setBorder(BorderFactory.createEmptyBorder(30, 40, 30, 40));

        // Title
        JPanel headerPanel = new JPanel();
        headerPanel.setLayout(new BoxLayout(headerPanel, BoxLayout.Y_AXIS));
        headerPanel.setOpaque(false);

        JLabel titleLabel = new JLabel("Online Auction System");
        titleLabel.setFont(FONT_TITLE);
        titleLabel.setForeground(TEXT_PRIMARY);
        titleLabel.setAlignmentX(Component.CENTER_ALIGNMENT);

        JLabel subtitleLabel = new JLabel("Distributed Computing Project");
        subtitleLabel.setFont(FONT_SMALL);
        subtitleLabel.setForeground(TEXT_SECONDARY);
        subtitleLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
        subtitleLabel.setBorder(BorderFactory.createEmptyBorder(3, 0, 20, 0));

        headerPanel.add(titleLabel);
        headerPanel.add(subtitleLabel);

        // Form
        JPanel formPanel = new JPanel(new GridBagLayout());
        formPanel.setOpaque(false);
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 0, 4, 0);
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.gridwidth = 2;
        gbc.weightx = 1.0;

        JTextField nameField = createStyledTextField();
        JPasswordField passField = createStyledPasswordField();

        gbc.gridx = 0; gbc.gridy = 0;
        formPanel.add(createFieldLabel("Username"), gbc);

        gbc.gridy = 1;
        gbc.insets = new Insets(4, 0, 10, 0);
        formPanel.add(nameField, gbc);

        gbc.gridy = 2;
        gbc.insets = new Insets(10, 0, 4, 0);
        formPanel.add(createFieldLabel("Password"), gbc);

        gbc.gridy = 3;
        gbc.insets = new Insets(4, 0, 10, 0);
        formPanel.add(passField, gbc);

        // Buttons
        JPanel buttonPanel = new JPanel(new GridLayout(1, 2, 12, 0));
        buttonPanel.setOpaque(false);
        buttonPanel.setBorder(BorderFactory.createEmptyBorder(15, 0, 0, 0));

        JButton registerBtn = createStyledButton("Register");
        JButton loginBtn = createStyledButton("Login");

        buttonPanel.add(registerBtn);
        buttonPanel.add(loginBtn);

        gbc.gridy = 4;
        gbc.insets = new Insets(15, 0, 5, 0);
        formPanel.add(buttonPanel, gbc);

        // Status message panel (styled, centered, wrapping)
        JPanel statusPanel = new JPanel(new BorderLayout());
        statusPanel.setOpaque(false);
        statusPanel.setPreferredSize(new Dimension(320, 36));
        JLabel authStatus = new JLabel(" ", SwingConstants.CENTER);
        authStatus.setFont(FONT_SMALL);
        authStatus.setForeground(STATUS_RED);
        statusPanel.add(authStatus, BorderLayout.CENTER);
        gbc.gridy = 5;
        gbc.insets = new Insets(10, 0, 0, 0);
        formPanel.add(statusPanel, gbc);

        mainPanel.add(headerPanel, BorderLayout.NORTH);
        mainPanel.add(formPanel, BorderLayout.CENTER);
        dialog.setContentPane(mainPanel);

        final boolean[] success = {false};

        // Register action
        registerBtn.addActionListener(e -> {
            String name = nameField.getText().trim();
            String pass = new String(passField.getPassword()).trim();
            if (name.isEmpty() || pass.isEmpty()) {
                authStatus.setText("<html><div style='text-align:center;width:280px'>Please fill in both fields.</div></html>");
                return;
            }
            try {
                String result = auctionService.registerBidder(name, pass);
                if (result.startsWith("ERROR:")) {
                    authStatus.setText("<html><div style='text-align:center;width:280px'>"+result.substring(6)+"</div></html>");
                } else {
                    bidderId = result;
                    bidderName = name;
                    success[0] = true;
                    dialog.dispose();
                }
            } catch (Exception ex) {
                authStatus.setText("<html><div style='text-align:center;width:280px'>Connection error.</div></html>");
            }
        });

        // Login action
        loginBtn.addActionListener(e -> {
            String name = nameField.getText().trim();
            String pass = new String(passField.getPassword()).trim();
            if (name.isEmpty() || pass.isEmpty()) {
                authStatus.setText("<html><div style='text-align:center;width:280px'>Please fill in both fields.</div></html>");
                return;
            }
            try {
                String result = auctionService.loginBidder(name, pass);
                if (result.startsWith("ERROR:")) {
                    authStatus.setText("<html><div style='text-align:center;width:280px'>"+result.substring(6)+"</div></html>");
                } else {
                    bidderId = result;
                    bidderName = name;
                    success[0] = true;
                    dialog.dispose();
                }
            } catch (Exception ex) {
                authStatus.setText("<html><div style='text-align:center;width:280px'>Connection error.</div></html>");
            }
        });

        // Enter key triggers login
        passField.addActionListener(e -> loginBtn.doClick());

        dialog.setVisible(true);
        return success[0];
    }

    // ================================================================
    //  Main Window
    // ================================================================

    private void createMainWindow() {
        String titleSuffix = isAdmin ? " [ADMIN]" : "";
        mainFrame = new JFrame("Online Auction System - " + bidderName + titleSuffix);
        mainFrame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        mainFrame.setSize(1000, 650);
        mainFrame.setLocationRelativeTo(null);
        mainFrame.setMinimumSize(new Dimension(800, 500));

        JPanel rootPanel = new JPanel(new BorderLayout());
        rootPanel.setBackground(BG_WHITE);

        rootPanel.add(createTopBar(), BorderLayout.NORTH);
        rootPanel.add(createTabbedPane(), BorderLayout.CENTER);
        rootPanel.add(createStatusBar(), BorderLayout.SOUTH);

        mainFrame.setContentPane(rootPanel);
        mainFrame.setVisible(true);
    }

    /**
     * Top bar with title and user info.
     */
    private JPanel createTopBar() {
        JPanel bar = new JPanel(new BorderLayout());
        bar.setBackground(BUTTON_BG);
        bar.setBorder(BorderFactory.createEmptyBorder(12, 20, 12, 20));

        JLabel title = new JLabel("Online Auction System");
        title.setFont(FONT_TITLE);
        title.setForeground(Color.WHITE);

        String role = isAdmin ? "  [ADMIN]" : "";
        JLabel userInfo = new JLabel("Logged in as: " + bidderName + role + "  (" + bidderId + ")");
        userInfo.setFont(FONT_SMALL);
        userInfo.setForeground(new Color(200, 200, 200));

        bar.add(title, BorderLayout.WEST);
        bar.add(userInfo, BorderLayout.EAST);

        return bar;
    }

    /**
     * Builds the tabbed pane with tabs.
     */
    private JTabbedPane createTabbedPane() {
        JTabbedPane tabs = new JTabbedPane();
        tabs.setBackground(BG_WHITE);
        tabs.setForeground(TEXT_PRIMARY);
        tabs.setFont(FONT_HEADING);

        tabs.addTab("  Auction Items  ", createItemsPanel());
        tabs.addTab("  Place Bid  ", createBidPanel());
        tabs.addTab("  Bid History  ", createBidHistoryPanel());

        if (isAdmin) {
            tabs.addTab("  Add Item [Admin]  ", createAddItemPanel());
        }

        tabs.addTab("  Live Feed  ", createNotificationPanel());

        return tabs;
    }

    // ================================================================
    //  Tab 1: Auction Items Table
    // ================================================================

    private JPanel createItemsPanel() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBackground(BG_WHITE);
        panel.setBorder(BorderFactory.createEmptyBorder(15, 15, 15, 15));

        // Table header row
        JPanel headerPanel = new JPanel(new BorderLayout(10, 0));
        headerPanel.setOpaque(false);
        headerPanel.setBorder(BorderFactory.createEmptyBorder(0, 2, 10, 2));

        JLabel heading = new JLabel("Auction Items");
        heading.setFont(FONT_HEADING);
        heading.setForeground(TEXT_PRIMARY);

        // Right-side controls: filter + refresh + end early (admin)
        JPanel controlsPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        controlsPanel.setOpaque(false);

        filterCombo = new JComboBox<>(new String[]{"All Items", "Active Only", "Closed Only"});
        filterCombo.setFont(FONT_SMALL);
        filterCombo.setBackground(BG_INPUT);
        filterCombo.setPreferredSize(new Dimension(120, 28));
        filterCombo.addActionListener(e -> applyFilter());

        JButton refreshBtn = createStyledButton("Refresh");
        refreshBtn.setFont(FONT_SMALL);
        refreshBtn.setPreferredSize(new Dimension(90, 28));
        refreshBtn.addActionListener(e -> refreshItems());

        controlsPanel.add(filterCombo);
        controlsPanel.add(refreshBtn);

        if (isAdmin) {
            JButton endEarlyBtn = createStyledButton("End Early");
            endEarlyBtn.setFont(FONT_SMALL);
            endEarlyBtn.setPreferredSize(new Dimension(100, 28));
            endEarlyBtn.addActionListener(e -> {
                int[] rows = itemsTable.getSelectedRows();
                if (rows.length == 0) {
                    JOptionPane.showMessageDialog(mainFrame, "Select one or more item rows first.", "No Selection", JOptionPane.WARNING_MESSAGE);
                    return;
                }
                int confirm = JOptionPane.showConfirmDialog(mainFrame,
                    "End auction early for " + rows.length + " item(s)?", "Confirm End Early", JOptionPane.YES_NO_OPTION);
                if (confirm != JOptionPane.YES_OPTION) return;

                SwingWorker<Void, String> worker = new SwingWorker<>() {
                    @Override
                    protected Void doInBackground() throws Exception {
                        for (int row : rows) {
                            String idStr = tableModel.getValueAt(row, 0).toString().replace("#", "").trim();
                            String result = auctionService.endAuctionEarly(Integer.parseInt(idStr), bidderId);
                            publish(result);
                        }
                        return null;
                    }
                    @Override
                    protected void done() {
                        refreshItems();
                    }
                };
                worker.execute();
            });
            controlsPanel.add(endEarlyBtn);

            JButton deleteBtn = createStyledButton("Delete");
            deleteBtn.setFont(FONT_SMALL);
            deleteBtn.setPreferredSize(new Dimension(90, 28));
            deleteBtn.addActionListener(e -> {
                int[] rows = itemsTable.getSelectedRows();
                if (rows.length == 0) {
                    JOptionPane.showMessageDialog(mainFrame, "Select one or more item rows first.", "No Selection", JOptionPane.WARNING_MESSAGE);
                    return;
                }
                int confirm = JOptionPane.showConfirmDialog(mainFrame,
                    "Permanently delete " + rows.length + " item(s)?\nThis cannot be undone.",
                    "Confirm Delete", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
                if (confirm != JOptionPane.YES_OPTION) return;

                SwingWorker<Void, String> worker = new SwingWorker<>() {
                    @Override
                    protected Void doInBackground() throws Exception {
                        for (int row : rows) {
                            String idStr = tableModel.getValueAt(row, 0).toString().replace("#", "").trim();
                            auctionService.deleteAuctionItem(Integer.parseInt(idStr), bidderId);
                        }
                        return null;
                    }
                    @Override
                    protected void done() {
                        refreshItems();
                    }
                };
                worker.execute();
            });
            controlsPanel.add(deleteBtn);
        }

        headerPanel.add(heading, BorderLayout.WEST);
        headerPanel.add(controlsPanel, BorderLayout.EAST);

        // Table model
        String[] columns = {"ID", "Name", "Starting Rs.", "Highest Bid", "Top Bidder", "Time Left", "Status"};
        tableModel = new DefaultTableModel(columns, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };

        itemsTable = new JTable(tableModel);
        itemsTable.setAutoCreateRowSorter(true);
        itemsTable.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        styleTable(itemsTable);

        // Double-click to view item details
        itemsTable.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2) {
                    int viewRow = itemsTable.getSelectedRow();
                    if (viewRow < 0) return;
                    String idStr = tableModel.getValueAt(viewRow, 0).toString().replace("#", "").trim();
                    showItemDetails(Integer.parseInt(idStr));
                }
            }
        });

        JScrollPane scrollPane = new JScrollPane(itemsTable);
        scrollPane.setBackground(BG_WHITE);
        scrollPane.getViewport().setBackground(BG_WHITE);
        scrollPane.setBorder(BorderFactory.createLineBorder(BORDER_COLOR));

        panel.add(headerPanel, BorderLayout.NORTH);
        panel.add(scrollPane, BorderLayout.CENTER);

        return panel;
    }

    /**
     * Applies light theme styling to the items table.
     */
    private void styleTable(JTable table) {
        table.setBackground(BG_WHITE);
        table.setForeground(TEXT_PRIMARY);
        table.setGridColor(BORDER_COLOR);
        table.setSelectionBackground(new Color(220, 220, 230));
        table.setSelectionForeground(TEXT_PRIMARY);
        table.setFont(FONT_BODY);
        table.setRowHeight(34);
        table.setShowHorizontalLines(true);
        table.setShowVerticalLines(false);
        table.setIntercellSpacing(new Dimension(0, 1));

        // Header styling
        JTableHeader header = table.getTableHeader();
        header.setBackground(BG_HEADER);
        header.setForeground(TEXT_SECONDARY);
        header.setFont(FONT_HEADING);
        header.setBorder(BorderFactory.createMatteBorder(0, 0, 2, 0, BUTTON_BG));
        header.setReorderingAllowed(false);

        // Cell renderer with conditional coloring
        table.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value,
                    boolean isSelected, boolean hasFocus, int row, int column) {
                Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);

                if (isSelected) {
                    c.setBackground(new Color(220, 220, 230));
                } else {
                    c.setBackground(row % 2 == 0 ? BG_WHITE : BG_LIGHT);
                }
                c.setForeground(TEXT_PRIMARY);
                setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 10));

                // Color the status column
                if (column == 6 && value != null) {
                    String status = value.toString();
                    if (status.equals("ACTIVE")) {
                        c.setForeground(STATUS_GREEN);
                    } else if (status.equals("SOLD")) {
                        c.setForeground(BID_COLOR);
                    } else if (status.equals("UNSOLD") || status.equals("CLOSED")) {
                        c.setForeground(STATUS_RED);
                    }
                }

                // Color the highest bid column
                if (column == 3 && value != null && !value.toString().equals("--")) {
                    c.setForeground(BID_COLOR);
                }

                return c;
            }
        });

        // Column widths (only for the 7-column items table)
        TableColumnModel cm = table.getColumnModel();
        if (cm.getColumnCount() >= 7) {
            cm.getColumn(0).setPreferredWidth(40);
            cm.getColumn(1).setPreferredWidth(200);
            cm.getColumn(2).setPreferredWidth(100);
            cm.getColumn(3).setPreferredWidth(120);
            cm.getColumn(4).setPreferredWidth(100);
            cm.getColumn(5).setPreferredWidth(100);
            cm.getColumn(6).setPreferredWidth(80);
        }
    }

    // ================================================================
    //  Tab 2: Place Bid
    // ================================================================

    private JPanel createBidPanel() {
        JPanel outerPanel = new JPanel(new GridBagLayout());
        outerPanel.setBackground(BG_LIGHT);

        // Card
        JPanel card = new JPanel(new BorderLayout(0, 0));
        card.setBackground(BG_WHITE);
        card.setPreferredSize(new Dimension(420, 310));
        card.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(BORDER_COLOR),
            BorderFactory.createEmptyBorder(20, 25, 20, 25)
        ));

        // Card title
        JLabel cardTitle = new JLabel("Place a Bid");
        cardTitle.setFont(FONT_HEADING);
        cardTitle.setForeground(TEXT_PRIMARY);
        cardTitle.setBorder(BorderFactory.createEmptyBorder(0, 0, 15, 0));

        // Form content
        JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(false);
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 0, 4, 0);
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.gridwidth = 1;
        gbc.weightx = 1.0;

        // Item selector
        gbc.gridx = 0; gbc.gridy = 0;
        form.add(createFieldLabel("Select Item"), gbc);

        bidItemCombo = new JComboBox<>();
        bidItemCombo.setBackground(BG_INPUT);
        bidItemCombo.setForeground(TEXT_PRIMARY);
        bidItemCombo.setFont(FONT_BODY);
        gbc.gridy = 1;
        form.add(bidItemCombo, gbc);

        // Bid amount
        gbc.gridy = 2;
        gbc.insets = new Insets(10, 0, 4, 0);
        form.add(createFieldLabel("Bid Amount (Rs.)"), gbc);

        JTextField amountField = createStyledTextField();
        gbc.gridy = 3;
        gbc.insets = new Insets(4, 0, 4, 0);
        form.add(amountField, gbc);

        // Submit button
        JButton bidBtn = createStyledButton("Place Bid");
        gbc.gridy = 4;
        gbc.insets = new Insets(15, 0, 4, 0);
        form.add(bidBtn, gbc);

        // Auto-Bid button
        JButton autoBidBtn = createStyledButton("Set Auto-Bid");
        gbc.gridy = 5;
        gbc.insets = new Insets(8, 0, 4, 0);
        form.add(autoBidBtn, gbc);

        // Result label
        JLabel resultLabel = new JLabel(" ", SwingConstants.CENTER);
        resultLabel.setFont(FONT_BODY);
        resultLabel.setForeground(TEXT_SECONDARY);
        gbc.gridy = 6;
        gbc.insets = new Insets(8, 0, 0, 0);
        form.add(resultLabel, gbc);

        card.add(cardTitle, BorderLayout.NORTH);
        card.add(form, BorderLayout.CENTER);

        bidBtn.addActionListener(e -> {
            String selected = (String) bidItemCombo.getSelectedItem();
            if (selected == null || selected.isEmpty()) {
                resultLabel.setForeground(STATUS_RED);
                resultLabel.setText("Please select an item.");
                return;
            }
            String amountText = amountField.getText().trim();
            if (amountText.isEmpty()) {
                resultLabel.setForeground(STATUS_RED);
                resultLabel.setText("Please enter an amount.");
                return;
            }
            try {
                int itemId = Integer.parseInt(selected.split(" -- ")[0].replace("#", "").trim());
                double amount = Double.parseDouble(amountText);
                String result = auctionService.placeBid(itemId, bidderId, amount);

                if (result.contains("[OK]")) {
                    resultLabel.setForeground(STATUS_GREEN);
                    amountField.setText("");
                } else {
                    resultLabel.setForeground(STATUS_RED);
                }
                resultLabel.setText(result);
                refreshItems();
            } catch (NumberFormatException ex) {
                resultLabel.setForeground(STATUS_RED);
                resultLabel.setText("Please enter a valid number.");
            } catch (Exception ex) {
                resultLabel.setForeground(STATUS_RED);
                resultLabel.setText("Error: " + ex.getMessage());
            }
        });

        autoBidBtn.addActionListener(e -> {
            String selected = (String) bidItemCombo.getSelectedItem();
            if (selected == null || selected.isEmpty()) {
                resultLabel.setForeground(STATUS_RED);
                resultLabel.setText("Please select an item first.");
                return;
            }
            String maxStr = JOptionPane.showInputDialog(mainFrame,
                "Set your maximum auto-bid limit (Rs.):\n" +
                "The server will automatically bid on your behalf\n" +
                "whenever you are outbid, up to this amount.",
                "Set Auto-Bid Limit", JOptionPane.QUESTION_MESSAGE);
            if (maxStr == null || maxStr.trim().isEmpty()) return;
            try {
                int itemId = Integer.parseInt(selected.split(" -- ")[0].replace("#", "").trim());
                double maxAmount = Double.parseDouble(maxStr.trim());
                String result = auctionService.setProxyBid(itemId, bidderId, maxAmount);
                if (result.startsWith("ERROR:")) {
                    resultLabel.setForeground(STATUS_RED);
                    resultLabel.setText(result.substring(6));
                } else {
                    resultLabel.setForeground(STATUS_GREEN);
                    resultLabel.setText(result);
                    refreshItems();
                }
            } catch (NumberFormatException ex) {
                resultLabel.setForeground(STATUS_RED);
                resultLabel.setText("Please enter a valid number.");
            } catch (Exception ex) {
                resultLabel.setForeground(STATUS_RED);
                resultLabel.setText("Error: " + ex.getMessage());
            }
        });

        outerPanel.add(card);
        return outerPanel;
    }

    // ================================================================
    //  Tab 3: Add New Item (Admin Only)
    // ================================================================

    private JPanel createAddItemPanel() {
        JPanel outerPanel = new JPanel(new GridBagLayout());
        outerPanel.setBackground(BG_LIGHT);

        // Card
        JPanel card = new JPanel(new BorderLayout(0, 0));
        card.setBackground(BG_WHITE);
        card.setPreferredSize(new Dimension(440, 410));
        card.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(BORDER_COLOR),
            BorderFactory.createEmptyBorder(20, 25, 20, 25)
        ));

        // Card title
        JLabel cardTitle = new JLabel("Add New Auction Item");
        cardTitle.setFont(FONT_HEADING);
        cardTitle.setForeground(TEXT_PRIMARY);
        cardTitle.setBorder(BorderFactory.createEmptyBorder(0, 0, 15, 0));

        // Form content
        JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(false);
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(3, 0, 3, 0);
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1.0;

        // Item name
        gbc.gridx = 0; gbc.gridy = 0;
        form.add(createFieldLabel("Item Name"), gbc);
        JTextField nameField = createStyledTextField();
        gbc.gridy = 1;
        form.add(nameField, gbc);

        // Description
        gbc.gridy = 2;
        gbc.insets = new Insets(8, 0, 3, 0);
        form.add(createFieldLabel("Description"), gbc);
        JTextArea descArea = new JTextArea(3, 20);
        descArea.setBackground(BG_INPUT);
        descArea.setForeground(TEXT_PRIMARY);
        descArea.setCaretColor(TEXT_PRIMARY);
        descArea.setFont(FONT_BODY);
        descArea.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(BORDER_COLOR),
            BorderFactory.createEmptyBorder(6, 8, 6, 8)
        ));
        descArea.setLineWrap(true);
        descArea.setWrapStyleWord(true);
        gbc.gridy = 3;
        gbc.insets = new Insets(3, 0, 3, 0);
        form.add(descArea, gbc);

        // Starting price
        gbc.gridy = 4;
        gbc.insets = new Insets(8, 0, 3, 0);
        form.add(createFieldLabel("Starting Price (Rs.)"), gbc);
        JTextField priceField = createStyledTextField();
        gbc.gridy = 5;
        gbc.insets = new Insets(3, 0, 3, 0);
        form.add(priceField, gbc);

        // Duration
        gbc.gridy = 6;
        gbc.insets = new Insets(8, 0, 3, 0);
        form.add(createFieldLabel("Duration (minutes)"), gbc);
        JTextField durationField = createStyledTextField();
        gbc.gridy = 7;
        gbc.insets = new Insets(3, 0, 3, 0);
        form.add(durationField, gbc);

        // Submit button
        JButton addBtn = createStyledButton("Add Item");
        gbc.gridy = 8;
        gbc.insets = new Insets(15, 0, 3, 0);
        form.add(addBtn, gbc);

        // Result label
        JLabel resultLabel = new JLabel(" ", SwingConstants.CENTER);
        resultLabel.setFont(FONT_BODY);
        resultLabel.setForeground(TEXT_SECONDARY);
        gbc.gridy = 9;
        gbc.insets = new Insets(6, 0, 0, 0);
        form.add(resultLabel, gbc);

        card.add(cardTitle, BorderLayout.NORTH);
        card.add(form, BorderLayout.CENTER);

        addBtn.addActionListener(e -> {
            String name = nameField.getText().trim();
            String desc = descArea.getText().trim();
            String priceText = priceField.getText().trim();
            String durText = durationField.getText().trim();

            if (name.isEmpty() || desc.isEmpty() || priceText.isEmpty() || durText.isEmpty()) {
                resultLabel.setForeground(STATUS_RED);
                resultLabel.setText("Please fill in all fields.");
                return;
            }

            try {
                double price = Double.parseDouble(priceText);
                int duration = Integer.parseInt(durText);

                String result = auctionService.addAuctionItem(name, desc, price, duration, bidderId);

                if (result.startsWith("ERROR:")) {
                    resultLabel.setForeground(STATUS_RED);
                    resultLabel.setText(result.substring(6));
                } else {
                    resultLabel.setForeground(STATUS_GREEN);
                    resultLabel.setText(result);
                    nameField.setText("");
                    descArea.setText("");
                    priceField.setText("");
                    durationField.setText("");
                    refreshItems();
                }
            } catch (NumberFormatException ex) {
                resultLabel.setForeground(STATUS_RED);
                resultLabel.setText("Please enter valid numbers for price and duration.");
            } catch (Exception ex) {
                resultLabel.setForeground(STATUS_RED);
                resultLabel.setText("Error: " + ex.getMessage());
            }
        });

        outerPanel.add(card);
        return outerPanel;
    }

    // ================================================================
    //  Tab 4: Live Notifications
    // ================================================================

    private JPanel createNotificationPanel() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBackground(BG_WHITE);
        panel.setBorder(BorderFactory.createEmptyBorder(15, 15, 15, 15));

        JPanel headerPanel = new JPanel(new BorderLayout());
        headerPanel.setOpaque(false);
        headerPanel.setBorder(BorderFactory.createEmptyBorder(0, 2, 10, 2));

        JLabel heading = new JLabel("Live Auction Feed");
        heading.setFont(FONT_HEADING);
        heading.setForeground(TEXT_PRIMARY);

        JLabel liveIndicator = new JLabel("[LIVE]");
        liveIndicator.setFont(FONT_SMALL);
        liveIndicator.setForeground(STATUS_GREEN);

        headerPanel.add(heading, BorderLayout.WEST);
        headerPanel.add(liveIndicator, BorderLayout.EAST);

        notificationArea = new JTextArea();
        notificationArea.setBackground(BG_LIGHT);
        notificationArea.setForeground(TEXT_PRIMARY);
        notificationArea.setCaretColor(TEXT_PRIMARY);
        notificationArea.setFont(FONT_MONO);
        notificationArea.setEditable(false);
        notificationArea.setLineWrap(true);
        notificationArea.setWrapStyleWord(true);
        notificationArea.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));

        JScrollPane scrollPane = new JScrollPane(notificationArea);
        scrollPane.setBackground(BG_WHITE);
        scrollPane.getViewport().setBackground(BG_LIGHT);
        scrollPane.setBorder(BorderFactory.createLineBorder(BORDER_COLOR));

        panel.add(headerPanel, BorderLayout.NORTH);
        panel.add(scrollPane, BorderLayout.CENTER);

        return panel;
    }

    // ================================================================
    //  Status Bar
    // ================================================================

    private JPanel createStatusBar() {
        JPanel bar = new JPanel(new BorderLayout());
        bar.setBackground(BG_HEADER);
        bar.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, BORDER_COLOR),
            BorderFactory.createEmptyBorder(5, 15, 5, 15)
        ));

        statusLabel = new JLabel("Connected to " + SERVER_HOST + ":" + RMI_PORT + "  |  Auto-refresh: 3s");
        statusLabel.setFont(FONT_SMALL);
        statusLabel.setForeground(TEXT_DIM);

        JLabel techLabel = new JLabel("RMI + Socket Stream  |  Java Distributed Computing");
        techLabel.setFont(FONT_SMALL);
        techLabel.setForeground(TEXT_DIM);

        bar.add(statusLabel, BorderLayout.WEST);
        bar.add(techLabel, BorderLayout.EAST);

        return bar;
    }

    // ================================================================
    //  Data Refresh
    // ================================================================

    /**
     * Refreshes the items from the server, caches them, then applies the active filter.
     * Also syncs the server clock to compensate for client clock drift.
     */
    private void refreshItems() {
        SwingWorker<List<AuctionItem>, Void> worker = new SwingWorker<>() {
            @Override
            protected List<AuctionItem> doInBackground() throws Exception {
                // Sync server clock before fetching items
                long fetchTime = System.currentTimeMillis();
                long serverTime = auctionService.getServerTime();
                // Offset = server time - local time (corrects drift)
                serverTimeOffsetMs = serverTime - fetchTime;
                return auctionService.getAuctionItems();
            }

            @Override
            protected void done() {
                try {
                    cachedItems = get();
                    applyFilter();
                    updateBidCombo(cachedItems);
                } catch (Exception e) {
                    statusLabel.setText("Failed to refresh: " + e.getMessage());
                }
            }
        };
        worker.execute();
    }

    /**
     * Applies the selected filter (All / Active / Closed) to the cached items list.
     */
    private void applyFilter() {
        String filter = filterCombo != null ? (String) filterCombo.getSelectedItem() : "All Items";
        List<AuctionItem> filtered = new java.util.ArrayList<>();
        for (AuctionItem item : cachedItems) {
            if ("Active Only".equals(filter) && item.getStatus() != AuctionItem.Status.ACTIVE) continue;
            if ("Closed Only".equals(filter) && item.getStatus() != AuctionItem.Status.CLOSED) continue;
            filtered.add(item);
        }
        updateTable(filtered);
    }

    private void updateTable(List<AuctionItem> items) {
        tableModel.setRowCount(0);
        // Use synchronized server time for accurate countdowns
        LocalDateTime now = LocalDateTime.now()
            .plus(serverTimeOffsetMs, ChronoUnit.MILLIS);

        for (AuctionItem item : items) {
            String highestBid = item.getCurrentHighestBid() > 0
                ? String.format("Rs.%.2f", item.getCurrentHighestBid())
                : "--";
            String topBidder = item.getHighestBidderName() != null
                ? item.getHighestBidderName()
                : "--";
            String timeLeft;
            String statusText;
            if (item.getStatus() == AuctionItem.Status.CLOSED) {
                timeLeft = "--";
                statusText = item.getHighestBidderName() != null ? "SOLD" : "UNSOLD";
            } else {
                statusText = "ACTIVE";
                long minutes = now.until(item.getEndTime(), ChronoUnit.MINUTES);
                long seconds = now.until(item.getEndTime(), ChronoUnit.SECONDS) % 60;
                if (minutes <= 0 && seconds <= 0) {
                    timeLeft = "Ending...";
                } else {
                    timeLeft = String.format("%dm %ds", minutes, seconds);
                }
            }

            tableModel.addRow(new Object[]{
                "#" + item.getId(),
                item.getName(),
                String.format("Rs.%.2f", item.getStartingPrice()),
                highestBid,
                topBidder,
                timeLeft,
                statusText
            });
        }
    }

    /**
     * Shows a detail dialog for the selected auction item.
     * Triggered by double-clicking a row in the items table.
     */
    private void showItemDetails(int itemId) {
        // Find the item in cachedItems
        AuctionItem target = null;
        for (AuctionItem item : cachedItems) {
            if (item.getId() == itemId) { target = item; break; }
        }
        if (target == null) return;

        // Build the detail panel
        JPanel detailPanel = new JPanel();
        detailPanel.setLayout(new BoxLayout(detailPanel, BoxLayout.Y_AXIS));
        detailPanel.setBackground(BG_WHITE);
        detailPanel.setBorder(BorderFactory.createEmptyBorder(10, 15, 10, 15));

        // Status
        String statusStr;
        if (target.getStatus() == AuctionItem.Status.CLOSED) {
            statusStr = target.getHighestBidderName() != null ? "SOLD" : "UNSOLD";
        } else {
            statusStr = "ACTIVE";
        }

        // Time remaining
        String timeInfo;
        if (target.getStatus() == AuctionItem.Status.CLOSED) {
            timeInfo = statusStr.equals("SOLD") ? "Auction ended (item sold)" : "Auction ended (no bids)";
        } else {
            LocalDateTime now = LocalDateTime.now().plus(serverTimeOffsetMs, ChronoUnit.MILLIS);
            long mins = now.until(target.getEndTime(), ChronoUnit.MINUTES);
            long secs = now.until(target.getEndTime(), ChronoUnit.SECONDS) % 60;
            timeInfo = mins > 0 || secs > 0 ? String.format("%dm %ds remaining", mins, secs) : "Ending soon...";
        }

        // Bid count
        int bidCount = 0;
        try {
            List<Bid> bids = auctionService.getBidHistory(itemId);
            bidCount = bids.size();
        } catch (Exception ignored) {}

        java.time.format.DateTimeFormatter fmt = java.time.format.DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm");

        String[][] rows = {
            {"Item ID",        "#" + target.getId()},
            {"Name",           target.getName()},
            {"Description",    target.getDescription()},
            {"Starting Price", String.format("Rs.%.2f", target.getStartingPrice())},
            {"Highest Bid",    target.getCurrentHighestBid() > 0 ? String.format("Rs.%.2f", target.getCurrentHighestBid()) : "No bids yet"},
            {"Top Bidder",     target.getHighestBidderName() != null ? target.getHighestBidderName() : "--"},
            {"Ends At",        target.getEndTime().format(fmt)},
            {"Time Left",      timeInfo},
            {"Status",         statusStr},
            {"Total Bids",     String.valueOf(bidCount)},
        };

        for (String[] row : rows) {
            JPanel rowPanel = new JPanel(new BorderLayout(10, 0));
            rowPanel.setOpaque(false);
            rowPanel.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));

            JLabel keyLabel = new JLabel(row[0] + ":");
            keyLabel.setFont(FONT_BODY.deriveFont(java.awt.Font.BOLD));
            keyLabel.setForeground(TEXT_SECONDARY);
            keyLabel.setPreferredSize(new Dimension(110, 20));

            JLabel valLabel = new JLabel("<html><body style='width:280px'>" + row[1] + "</body></html>");
            valLabel.setFont(FONT_BODY);
            valLabel.setForeground(TEXT_PRIMARY);

            rowPanel.add(keyLabel, BorderLayout.WEST);
            rowPanel.add(valLabel, BorderLayout.CENTER);
            detailPanel.add(rowPanel);
        }

        // Add a separator line before status
        JOptionPane.showMessageDialog(mainFrame, detailPanel,
            "Item Details: " + target.getName(), JOptionPane.PLAIN_MESSAGE);
    }

    private void updateBidCombo(List<AuctionItem> items) {
        String previousSelection = (String) bidItemCombo.getSelectedItem();
        bidItemCombo.removeAllItems();
        for (AuctionItem item : items) {
            if (item.getStatus() == AuctionItem.Status.ACTIVE) {
                String entry = "#" + item.getId() + " -- " + item.getName()
                    + " (Rs." + String.format("%.2f", item.getStartingPrice()) + ")";
                bidItemCombo.addItem(entry);
            }
        }
        if (previousSelection != null) {
            bidItemCombo.setSelectedItem(previousSelection);
        }

        // Also update history combo (all items, not just active)
        if (historyCombo != null) {
            String prevHistory = (String) historyCombo.getSelectedItem();
            historyCombo.removeAllItems();
            for (AuctionItem item : items) {
                String entry = "#" + item.getId() + " -- " + item.getName()
                    + " [" + item.getStatus() + "]";
                historyCombo.addItem(entry);
            }
            if (prevHistory != null) {
                historyCombo.setSelectedItem(prevHistory);
            }
        }
    }

    /**
     * Auto-refresh timer -- fetches items every 3 seconds.
     */
    private void startAutoRefresh() {
        refreshItems();
        refreshTimer = new Timer(3000, e -> refreshItems());
        refreshTimer.start();
    }

    // ================================================================
    //  Tab: Bid History
    // ================================================================

    private JPanel createBidHistoryPanel() {
        JPanel outerPanel = new JPanel(new BorderLayout());
        outerPanel.setBackground(BG_WHITE);
        outerPanel.setBorder(BorderFactory.createEmptyBorder(15, 15, 15, 15));

        // Header
        JPanel headerPanel = new JPanel(new BorderLayout());
        headerPanel.setOpaque(false);
        headerPanel.setBorder(BorderFactory.createEmptyBorder(0, 2, 10, 2));

        JLabel heading = new JLabel("Bid History");
        heading.setFont(FONT_HEADING);
        heading.setForeground(TEXT_PRIMARY);
        headerPanel.add(heading, BorderLayout.WEST);

        // Selector row
        JPanel selectorPanel = new JPanel(new BorderLayout(10, 0));
        selectorPanel.setOpaque(false);
        selectorPanel.setBorder(BorderFactory.createEmptyBorder(0, 0, 10, 0));

        historyCombo = new JComboBox<>();
        historyCombo.setBackground(BG_INPUT);
        historyCombo.setForeground(TEXT_PRIMARY);
        historyCombo.setFont(FONT_BODY);

        JButton viewHistoryBtn = createStyledButton("View History");
        viewHistoryBtn.setPreferredSize(new Dimension(130, 34));

        selectorPanel.add(historyCombo, BorderLayout.CENTER);
        selectorPanel.add(viewHistoryBtn, BorderLayout.EAST);

        // Top container
        JPanel topPanel = new JPanel(new BorderLayout());
        topPanel.setOpaque(false);
        topPanel.add(headerPanel, BorderLayout.NORTH);
        topPanel.add(selectorPanel, BorderLayout.SOUTH);

        // History table
        String[] columns = {"#", "Bidder", "Amount (Rs.)", "Time"};
        historyTableModel = new DefaultTableModel(columns, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };

        JTable historyTable = new JTable(historyTableModel);
        styleTable(historyTable);

        // Adjust column widths for history
        TableColumnModel cm = historyTable.getColumnModel();
        cm.getColumn(0).setPreferredWidth(40);
        cm.getColumn(1).setPreferredWidth(150);
        cm.getColumn(2).setPreferredWidth(130);
        cm.getColumn(3).setPreferredWidth(160);

        JScrollPane scrollPane = new JScrollPane(historyTable);
        scrollPane.setBackground(BG_WHITE);
        scrollPane.getViewport().setBackground(BG_WHITE);
        scrollPane.setBorder(BorderFactory.createLineBorder(BORDER_COLOR));

        outerPanel.add(topPanel, BorderLayout.NORTH);
        outerPanel.add(scrollPane, BorderLayout.CENTER);

        // Action
        viewHistoryBtn.addActionListener(e -> {
            String selected = (String) historyCombo.getSelectedItem();
            if (selected == null || selected.isEmpty()) return;

            SwingWorker<java.util.List<Bid>, Void> worker = new SwingWorker<>() {
                @Override
                protected java.util.List<Bid> doInBackground() throws Exception {
                    int itemId = Integer.parseInt(selected.split(" -- ")[0].replace("#", "").trim());
                    return auctionService.getBidHistory(itemId);
                }

                @Override
                protected void done() {
                    try {
                        java.util.List<Bid> history = get();
                        historyTableModel.setRowCount(0);
                        if (history.isEmpty()) {
                            historyTableModel.addRow(new Object[]{"--", "No bids yet", "--", "--"});
                        } else {
                            int count = 1;
                            for (Bid bid : history) {
                                historyTableModel.addRow(new Object[]{
                                    count++,
                                    bid.getBidderName(),
                                    String.format("Rs.%.2f", bid.getAmount()),
                                    bid.getTimestamp().format(
                                        DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm:ss"))
                                });
                            }
                        }
                    } catch (Exception ex) {
                        historyTableModel.setRowCount(0);
                        historyTableModel.addRow(new Object[]{"--", "Error: " + ex.getMessage(), "--", "--"});
                    }
                }
            };
            worker.execute();
        });

        return outerPanel;
    }

    // ================================================================
    //  Stream Listener (push-based notifications)
    //  Implements fault-tolerant reconnection with exponential backoff.
    // ================================================================

    private void connectToStream() {
        Thread streamThread = new Thread(() -> {
            long backoff = 2000;            // Start at 2 seconds
            final long MAX_BACKOFF = 30000; // Cap at 30 seconds

            while (true) {
                try {
                    int streamPort = auctionService.getStreamPort();
                    try (Socket socket = new Socket(SERVER_HOST, streamPort);
                         BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream()))) {

                        // Reset backoff + heartbeat on successful connection
                        backoff = 2000;
                        lastHeartbeatMs = System.currentTimeMillis();

                        SwingUtilities.invokeLater(() -> {
                            if (notificationArea != null) {
                                String ts = LocalDateTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"));
                                notificationArea.append("[" + ts + "]  [STREAM] Connected to live stream.\n");
                            }
                        });

                        String line;
                        while ((line = reader.readLine()) != null) {
                            // Always update heartbeat on any received message
                            lastHeartbeatMs = System.currentTimeMillis();

                            // Silently discard ping messages -- they are only for liveness
                            if (line.equals("[PING]")) continue;

                            final String msg = line;
                            SwingUtilities.invokeLater(() -> {
                                if (notificationArea != null) {
                                    String timestamp = LocalDateTime.now().format(
                                        DateTimeFormatter.ofPattern("HH:mm:ss"));
                                    notificationArea.append("[" + timestamp + "]  " + msg + "\n");
                                    notificationArea.setCaretPosition(notificationArea.getDocument().getLength());
                                }
                                refreshItems();
                            });
                        }
                    }
                } catch (Exception e) {
                    final long waitSec = backoff / 1000;
                    SwingUtilities.invokeLater(() -> {
                        if (notificationArea != null) {
                            String ts = LocalDateTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"));
                            notificationArea.append("[" + ts + "]  [STREAM] Connection lost. Reconnecting in " + waitSec + "s...\n");
                        }
                    });
                }

                // Wait before retrying with exponential backoff
                try {
                    Thread.sleep(backoff);
                    backoff = Math.min(backoff * 2, MAX_BACKOFF);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        });
        streamThread.setDaemon(true);
        streamThread.start();

        // Start the heartbeat watchdog alongside the stream listener
        startHeartbeatWatchdog();
    }

    /**
     * Watchdog daemon: checks every 2s if we received a server message
     * within the last 10 seconds. If not, logs a liveness alert in the
     * feed (the stream thread's own reconnect loop handles actual re-dial).
     *
     * Demonstrates: Heartbeat-based Failure Detection in distributed systems.
     */
    private void startHeartbeatWatchdog() {
        Thread watchdog = new Thread(() -> {
            final long STALE_THRESHOLD_MS = 10_000; // 10 seconds without ping = dead
            while (true) {
                try {
                    Thread.sleep(2000);
                    long staleSince = System.currentTimeMillis() - lastHeartbeatMs;
                    if (staleSince > STALE_THRESHOLD_MS) {
                        SwingUtilities.invokeLater(() -> {
                            if (notificationArea != null) {
                                String ts = LocalDateTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"));
                                notificationArea.append("[" + ts + "]  [WATCHDOG] No heartbeat for "
                                    + (staleSince / 1000) + "s -- server may be down.\n");
                            }
                        });
                        // Reset so we don't spam the feed
                        lastHeartbeatMs = System.currentTimeMillis();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        });
        watchdog.setDaemon(true);
        watchdog.setName("HeartbeatWatchdog");
        watchdog.start();
    }

    // ================================================================
    //  UI Helper Methods
    // ================================================================

    private JTextField createStyledTextField() {
        JTextField field = new JTextField(20);
        field.setBackground(BG_INPUT);
        field.setForeground(TEXT_PRIMARY);
        field.setCaretColor(TEXT_PRIMARY);
        field.setFont(FONT_BODY);
        field.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(BORDER_COLOR),
            BorderFactory.createEmptyBorder(7, 9, 7, 9)
        ));
        return field;
    }

    private JPasswordField createStyledPasswordField() {
        JPasswordField field = new JPasswordField(20);
        field.setBackground(BG_INPUT);
        field.setForeground(TEXT_PRIMARY);
        field.setCaretColor(TEXT_PRIMARY);
        field.setFont(FONT_BODY);
        field.setEchoChar('*');
        field.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(BORDER_COLOR),
            BorderFactory.createEmptyBorder(7, 9, 7, 9)
        ));
        return field;
    }

    private JButton createStyledButton(String text) {
        JButton button = new JButton(text) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2d = (Graphics2D) g.create();
                g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

                if (getModel().isPressed()) {
                    g2d.setColor(BUTTON_BG.darker());
                } else if (getModel().isRollover()) {
                    g2d.setColor(BUTTON_HOVER);
                } else {
                    g2d.setColor(BUTTON_BG);
                }
                g2d.fillRect(0, 0, getWidth(), getHeight());
                g2d.dispose();
                super.paintComponent(g);
            }
        };
        button.setForeground(Color.WHITE);
        button.setFont(FONT_BODY);
        button.setFocusPainted(false);
        button.setBorderPainted(false);
        button.setContentAreaFilled(false);
        button.setOpaque(false);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.setPreferredSize(new Dimension(0, 38));

        return button;
    }

    private JLabel createFieldLabel(String text) {
        JLabel label = new JLabel(text);
        label.setForeground(TEXT_SECONDARY);
        label.setFont(FONT_SMALL);
        return label;
    }
}
