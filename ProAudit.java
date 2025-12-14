import javax.swing.*;
import javax.swing.table.*;
import java.awt.*;
import java.awt.event.*;
import java.sql.*;
import java.util.*;
import java.text.SimpleDateFormat;
import java.io.*;

import org.jfree.chart.ChartFactory;
import org.jfree.chart.JFreeChart;
import org.jfree.data.general.DefaultPieDataset;
import org.jfree.data.category.DefaultCategoryDataset;
import org.jfree.chart.ChartPanel;

import com.toedter.calendar.JDateChooser;

public class ProAudit extends JFrame {
    private JLabel totalLbl;
    private JTable table;
    private DefaultTableModel model;
    private TableRowSorter<TableModel> sorter;
    private JComboBox<String> categoryBox;
    private JTextField amountField, notesField;
    private ChartPanel chartPanel;
    private JDateChooser dateChooser;

    private JComboBox<String> monthSelector;
    private JComboBox<String> yearSelector;

    private final Map<String, DefaultPieDataset> monthChartCache =
            Collections.synchronizedMap(new HashMap<>());

    private final Map<String, DefaultCategoryDataset> monthTrendCache =
            Collections.synchronizedMap(new HashMap<>());
    private final Map<String, DefaultCategoryDataset> yearTrendCache =
            Collections.synchronizedMap(new HashMap<>());

    private enum ChartMode { PIE, TREND_MONTHLY, TREND_YEARLY }
    private ChartMode currentMode = ChartMode.PIE;

    public ProAudit() {
        setTitle("ProAudit");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setLayout(new BorderLayout());
        add(createInsightsBanner(), BorderLayout.SOUTH);
        setMinimumSize(new Dimension(950, 600));

        DBHelper.initialize();
        ensureIsoDates();

        initMenuBar();
        initFormPanel();
        initTablePanel();
        initChartPanel();

        new Thread(this::loadExpensesAsync).start();
        new Thread(this::refreshMonthYearSelectorsAsync).start();

        pack();
        setLocationRelativeTo(null);
    }

    /* MENU BAR */
    private void initMenuBar() {
        JMenuBar menuBar = new JMenuBar();
        JMenu fileMenu = new JMenu("File");

        JMenuItem saveCsv = new JMenuItem("Save as CSV");
        saveCsv.addActionListener(e -> saveAsCSVWithChooser());

        JMenuItem importCsv = new JMenuItem("Import CSV");
        importCsv.addActionListener(e -> importCSVWithChooser());

        JMenuItem resetDb = new JMenuItem("Reset");
        resetDb.addActionListener(e -> {
            int confirm = JOptionPane.showConfirmDialog(this,
                    "This will DELETE all records and reset IDs back to 1.\nAre you sure?",
                    "Confirm Reset",
                    JOptionPane.YES_NO_OPTION);
            if (confirm == JOptionPane.YES_OPTION) {
                new Thread(() -> {
                    resetIds();
                    SwingUtilities.invokeLater(() -> {
                        monthChartCache.clear();
                        monthTrendCache.clear();
                        yearTrendCache.clear();
                        loadExpensesAsync();
                        refreshMonthYearSelectorsAsync();
                        updateChartAsync();
                        refreshInsightsBanner();
                    });
                }).start();
            }
        });

        JMenuItem exitItem = new JMenuItem("Exit");
        exitItem.addActionListener(e -> System.exit(0));

        fileMenu.add(saveCsv);
        fileMenu.add(importCsv);
        fileMenu.add(resetDb);
        fileMenu.addSeparator();
        fileMenu.add(exitItem);

        JMenu chartsMenu = new JMenu("Charts");
        JMenuItem pieItem = new JMenuItem("Pie Chart");
        JMenuItem trendMonthlyItem = new JMenuItem("Daily Trend");
        JMenuItem trendYearlyItem = new JMenuItem("Monthly Trend");

        pieItem.addActionListener(e -> {
            currentMode = ChartMode.PIE;
            updateChartAsync();
        });
        trendMonthlyItem.addActionListener(e -> {
            currentMode = ChartMode.TREND_MONTHLY;
            updateChartAsync();
        });
        trendYearlyItem.addActionListener(e -> {
            currentMode = ChartMode.TREND_YEARLY;
            updateChartAsync();
        });

        chartsMenu.add(pieItem);
        chartsMenu.add(trendMonthlyItem);
        chartsMenu.add(trendYearlyItem);

        menuBar.add(fileMenu);
        menuBar.add(chartsMenu);
        setJMenuBar(menuBar);
    }

    /* CSV IMPORT */
    private void importCSVWithChooser() {
        JFileChooser chooser = new JFileChooser();
        int result = chooser.showOpenDialog(this);
        if (result != JFileChooser.APPROVE_OPTION) return;

        File file = chooser.getSelectedFile();
        new Thread(() -> {
            java.util.List<String[]> rowsToInsert = new java.util.ArrayList<>();
            try (BufferedReader br = new BufferedReader(new FileReader(file))) {
                String line;
                boolean firstLine = true;
                while ((line = br.readLine()) != null) {
                    if (firstLine) { firstLine = false; continue; }
                    String[] parts = line.split(",");
                    if (parts.length < 4) continue;
                    rowsToInsert.add(parts);
                }
            } catch (Exception ex) {
                logError("CSV read failed", ex);
                SwingUtilities.invokeLater(() ->
                        JOptionPane.showMessageDialog(this, "Failed to read CSV: " + ex.getMessage()));
                return;
            }

            if (rowsToInsert.isEmpty()) {
                SwingUtilities.invokeLater(() ->
                        JOptionPane.showMessageDialog(this, "No valid rows found in CSV."));
                return;
            }

            try (Connection conn = DBHelper.connect()) {
                conn.setAutoCommit(false);
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO expenses (date, amount, category, notes) VALUES (?, ?, ?, ?)")) {
                    for (String[] parts : rowsToInsert) {
                        try {
                            String date = parts[0].trim();
                            double amount = Double.parseDouble(parts[1].trim());
                            String category = parts[2].trim();
                            String notes = parts[3].trim();
                            ps.setString(1, date);
                            ps.setDouble(2, amount);
                            ps.setString(3, category);
                            ps.setString(4, notes);
                            ps.addBatch();
                        } catch (Exception e) {
                            logError("Skipping malformed CSV row", e);
                        }
                    }
                    ps.executeBatch();
                }
                conn.commit();
            } catch (Exception ex) {
                logError("CSV import DB failed", ex);
                SwingUtilities.invokeLater(() ->
                        JOptionPane.showMessageDialog(this, "Failed to import CSV: " + ex.getMessage()));
                return;
            }

            SwingUtilities.invokeLater(() -> {
                monthChartCache.clear();
                monthTrendCache.clear();
                yearTrendCache.clear();
                loadExpensesAsync();
                refreshMonthYearSelectorsAsync();
                updateChartAsync();
                updateInsightsTotalAsync();
                JOptionPane.showMessageDialog(this, "CSV import complete.");
            });
        }).start();
    }

    private void refreshInsightsBanner() {
        add(createInsightsBanner(), BorderLayout.SOUTH);
        revalidate();
        repaint();
    }

    private JPanel createInsightsBanner() {
        JPanel banner = new JPanel(new GridLayout(1, 1));
        banner.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        totalLbl = new JLabel("Total Expenses: $0");
        totalLbl.setFont(totalLbl.getFont().deriveFont(Font.BOLD));
        banner.add(totalLbl);

        updateInsightsTotalAsync();
        return banner;
    }

    private void updateInsightsTotalAsync() {
    new Thread(() -> {
        String month = (monthSelector.getSelectedItem() != null)
                ? (String) monthSelector.getSelectedItem()
                : new SimpleDateFormat("MM").format(new java.util.Date());
        String year = (yearSelector.getSelectedItem() != null)
                ? (String) yearSelector.getSelectedItem()
                : new SimpleDateFormat("yyyy").format(new java.util.Date());

        double total = 0;

        try (Connection conn = DBHelper.connect()) {
            PreparedStatement ps1 = conn.prepareStatement(
                "SELECT SUM(amount) FROM expenses WHERE strftime('%m', date)=? AND strftime('%Y', date)=?"
            );
            ps1.setString(1, month);
            ps1.setString(2, year);
            ResultSet r1 = ps1.executeQuery();
            total = r1.next() ? r1.getDouble(1) : 0;
        } catch (Exception ignored) {}

        final double t = total;
        SwingUtilities.invokeLater(() ->
                totalLbl.setText("Total Expenses (" + month + "/" + year + "): $" + t));
    }).start();
}
    private void initFormPanel() {
        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(6, 6, 6, 6);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        JLabel dateLabel = new JLabel("Date");
        dateChooser = new JDateChooser();
        dateChooser.setDateFormatString("yyyy-MM-dd");
        dateChooser.setDate(new java.util.Date());

        JLabel categoryLabel = new JLabel("Category");
        categoryBox = new JComboBox<>(new String[]{
            "Food","Transport","Shopping","Travel","Bills",
            "Rent","Internet/Phone Bill","Utilities","Medical",
            "Sports","Education","Savings","Loans","Miscellaneous"
        });

        JLabel amountLabel = new JLabel("Amount");
        amountField = new JTextField();

        JLabel notesLabel = new JLabel("Notes");
        notesField = new JTextField();

        JButton submitBtn = new JButton("Submit");
        submitBtn.addActionListener(e -> insertExpenseAsync());

        JButton deleteBtn = new JButton("Delete");
        deleteBtn.addActionListener(e -> deleteExpenseAsync());

        int row = 0;
        gbc.gridx = 0; gbc.gridy = row;
        form.add(dateLabel, gbc);
        gbc.gridx = 1; gbc.weightx = 1;
        form.add(dateChooser, gbc);

        gbc.gridx = 2;
        form.add(categoryLabel, gbc);
        gbc.gridx = 3; gbc.weightx = 1;
        form.add(categoryBox, gbc);

        gbc.gridx = 4;
        form.add(amountLabel, gbc);
        gbc.gridx = 5; gbc.weightx = 1;
        form.add(amountField, gbc);

        row++;
        gbc.gridx = 0; gbc.gridy = row;
        form.add(notesLabel, gbc);
        gbc.gridx = 1; gbc.gridwidth = 3; gbc.weightx = 1;
        form.add(notesField, gbc);
        gbc.gridwidth = 1;

        gbc.gridx = 4; gbc.gridy = row;
        form.add(submitBtn, gbc);
        gbc.gridx = 5;
        form.add(deleteBtn, gbc);

        add(form, BorderLayout.NORTH);
    }

    /* TABLE */
    private void initTablePanel() {
        model = new DefaultTableModel(new String[]{"ID", "Date", "Amount", "Category", "Notes"}, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
            @Override public Class<?> getColumnClass(int columnIndex) {
                switch (columnIndex) {
                    case 0: return Integer.class;
                    case 2: return Double.class;
                    default: return String.class;
                }
            }
        };
        table = new JTable(model);

        InputMap im = table.getInputMap(JComponent.WHEN_FOCUSED);
        ActionMap am = table.getActionMap();
        im.put(KeyStroke.getKeyStroke("control A"), "selectAllRows");
        am.put("selectAllRows", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                if (model.getRowCount() > 0) {
                    table.setRowSelectionInterval(0, model.getRowCount() - 1);
                }
            }
        });

        sorter = new TableRowSorter<>(model);
        table.setRowSorter(sorter);
        sorter.setSortKeys(Collections.singletonList(new RowSorter.SortKey(0, SortOrder.ASCENDING)));

        table.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                    int viewRow = table.getSelectedRow();
                    if (viewRow == -1) return;
                    int modelRow = table.convertRowIndexToModel(viewRow);
                    openEditDialog(modelRow);
                }
            }
        });

        JPanel leftPanel = new JPanel(new BorderLayout());

        /* Search Bar */
        JPanel searchPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        JLabel searchLabel = new JLabel("Search:");
        JTextField searchField = new JTextField(18);
        searchPanel.add(searchLabel);
        searchPanel.add(searchField);
        leftPanel.add(searchPanel, BorderLayout.NORTH);

        searchField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {

            private void filter() {
                String text = searchField.getText().trim();
                if (text.isEmpty()) {
                    sorter.setRowFilter(null);
                } else {
                    sorter.setRowFilter(RowFilter.regexFilter("(?i)" + text));
                }
            }

            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent e) { filter(); }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent e) { filter(); }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent e) { filter(); }
        });

        JScrollPane tableScrollPane = new JScrollPane(table);
        leftPanel.add(tableScrollPane, BorderLayout.CENTER);

        add(leftPanel, BorderLayout.CENTER);
    }

    /* CHART */
    private void initChartPanel() {
        JPanel rightPanel = new JPanel(new BorderLayout());
        rightPanel.setPreferredSize(new Dimension(380, 0));

        JPanel selectors = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 8));
        monthSelector = new JComboBox<>();
        monthSelector.setPrototypeDisplayValue("12");
        monthSelector.addActionListener(e -> { 
            updateChartAsync(); 
            updateInsightsTotalAsync(); 
        });

        yearSelector = new JComboBox<>();
        yearSelector.setPrototypeDisplayValue("2025");
        yearSelector.addActionListener(e -> { 
            updateChartAsync(); 
            updateInsightsTotalAsync(); 
        });

        selectors.add(new JLabel("Month:"));
        selectors.add(monthSelector);
        selectors.add(new JLabel("Year:"));
        selectors.add(yearSelector);

        chartPanel = new ChartPanel(null);
        chartPanel.setPreferredSize(new Dimension(360, 360));

        rightPanel.add(selectors, BorderLayout.NORTH);
        rightPanel.add(chartPanel, BorderLayout.CENTER);

        add(rightPanel, BorderLayout.EAST);
    }

    /* LOAD EXPENSES */
    private void loadExpensesAsync() {
        new Thread(() -> {
            SwingUtilities.invokeLater(() -> model.setRowCount(0));
            try (Connection conn = DBHelper.connect();
                 Statement stmt = conn.createStatement();
                 ResultSet rs = stmt.executeQuery("SELECT * FROM expenses ORDER BY id ASC")) {
                while (rs.next()) {
                    Object[] row = {
                        rs.getInt("id"),
                        rs.getString("date"),
                        rs.getDouble("amount"),
                        rs.getString("category"),
                        rs.getString("notes")
                    };
                    SwingUtilities.invokeLater(() -> model.addRow(row));
                }
            } catch (SQLException e) { logError("Load expenses failed", e); }
        }).start();
    }

    private void refreshMonthYearSelectorsAsync() {
        new Thread(() -> {
            String[] months = getMonthList();
            String[] years = getAvailableYears();
            SwingUtilities.invokeLater(() -> {
                monthSelector.setModel(new DefaultComboBoxModel<>(months));
                yearSelector.setModel(new DefaultComboBoxModel<>(years));

                String currentMonth = new SimpleDateFormat("MM").format(new java.util.Date());
                if (Arrays.asList(months).contains(currentMonth)) {
                    monthSelector.setSelectedItem(currentMonth);
                } else if (months.length > 0) {
                    monthSelector.setSelectedIndex(0);
                }

                String currentYear = new SimpleDateFormat("yyyy").format(new java.util.Date());
                if (Arrays.asList(years).contains(currentYear)) {
                    yearSelector.setSelectedItem(currentYear);
                } else if (years.length > 0) {
                    yearSelector.setSelectedIndex(0);
                }

                updateChartAsync();
            });
        }).start();
    }

    private String[] getMonthList() {
        String[] months = new String[12];
        for (int i = 1; i <= 12; i++) {
            months[i-1] = String.format("%02d", i);
        }
        return months;
    }

    private void updateChartAsync() {
    new Thread(() -> {
        try {
            switch (currentMode) {
    case PIE -> {
        String selectedMonth = (String) monthSelector.getSelectedItem();
        String selectedYear = (String) yearSelector.getSelectedItem();
        if (selectedMonth == null) selectedMonth = new SimpleDateFormat("MM").format(new java.util.Date());
        if (selectedYear == null) selectedYear = new SimpleDateFormat("yyyy").format(new java.util.Date());

        final String monthFinal = selectedMonth;
        final String yearFinal = selectedYear;

        String key = yearFinal + "-" + monthFinal;
        DefaultPieDataset dataset = monthChartCache.get(key);
        if (dataset == null) {
            dataset = fetchPieChartDataForMonth(monthFinal, yearFinal);
            monthChartCache.put(key, dataset);
        }

        final DefaultPieDataset ds = dataset;
        SwingUtilities.invokeLater(() -> {
            String title = "Expense Distribution (" + monthName(Integer.parseInt(monthFinal)) + " " + yearFinal + ")";
            JFreeChart chart = ChartFactory.createPieChart(title, ds, true, true, false);
            chartPanel.setChart(chart);
            chartPanel.revalidate();
            chartPanel.repaint();
        });
    }

    case TREND_MONTHLY -> {
        String selectedMonth = (String) monthSelector.getSelectedItem();
        String selectedYear = (String) yearSelector.getSelectedItem();
        if (selectedMonth == null) selectedMonth = new SimpleDateFormat("MM").format(new java.util.Date());
        if (selectedYear == null) selectedYear = new SimpleDateFormat("yyyy").format(new java.util.Date());

        final String monthFinal = selectedMonth;
        final String yearFinal = selectedYear;

        String key = yearFinal + "-" + monthFinal;
        DefaultCategoryDataset dataset = monthTrendCache.get(key);
        if (dataset == null) {
            dataset = fetchDailyTotalsForMonth(monthFinal, yearFinal);
            monthTrendCache.put(key, dataset);
        }

        final DefaultCategoryDataset ds = dataset;
        SwingUtilities.invokeLater(() -> {
            String title = "Daily Spending";
            JFreeChart chart = ChartFactory.createLineChart(
                    title,
                    "Day",
                    "Amount",
                    ds
            );
            chartPanel.setChart(chart);
            chartPanel.revalidate();
            chartPanel.repaint();
        });
    }

    case TREND_YEARLY -> {
        String selectedYear = (String) yearSelector.getSelectedItem();
        if (selectedYear == null) selectedYear = new SimpleDateFormat("yyyy").format(new java.util.Date());

        final String yearFinal = selectedYear;

        DefaultCategoryDataset dataset = yearTrendCache.get(yearFinal);
        if (dataset == null) {
            dataset = fetchMonthlyTotalsForYear(yearFinal);
            yearTrendCache.put(yearFinal, dataset);
        }

        final DefaultCategoryDataset ds = dataset;
        SwingUtilities.invokeLater(() -> {
            String title = "Monthly Spending";
            JFreeChart chart = ChartFactory.createLineChart(
                    title,
                    "Month",
                    "Amount",
                    ds
            );
            chartPanel.setChart(chart);
            chartPanel.revalidate();
            chartPanel.repaint();
        });
    }
}
        } catch (Exception ex) {
            logError("Chart update failed", ex);
        }
    }).start();
}

private String monthName(int mm) {
    return new java.text.DateFormatSymbols().getMonths()[mm - 1];
}
    private DefaultPieDataset fetchPieChartDataForMonth(String month, String year) {
    Map<String, Double> totals = new LinkedHashMap<>();
    try (Connection conn = DBHelper.connect();
         PreparedStatement ps = conn.prepareStatement(
                 "SELECT category, SUM(amount) AS total " +
                         "FROM expenses WHERE strftime('%m', date) = ? AND strftime('%Y', date) = ? " +
                         "GROUP BY category ORDER BY total DESC")) {
        ps.setString(1, month);
        ps.setString(2, year);
        ResultSet rs = ps.executeQuery();
        while (rs.next()) totals.put(rs.getString("category"), rs.getDouble("total"));
    } catch (SQLException ex) {
        logError("Pie chart query failed", ex);
    }

    DefaultPieDataset ds = new DefaultPieDataset();
    if (totals.isEmpty()) ds.setValue("No data", 1);
    else totals.forEach(ds::setValue);
    return ds;
}

    private DefaultCategoryDataset fetchDailyTotalsForMonth(String month, String year) {
    DefaultCategoryDataset ds = new DefaultCategoryDataset();
    Map<Integer, Double> dayTotals = new TreeMap<>();
    try (Connection conn = DBHelper.connect();
         PreparedStatement ps = conn.prepareStatement(
                 "SELECT strftime('%d', date) AS d, SUM(amount) AS total " +
                         "FROM expenses WHERE strftime('%m', date) = ? AND strftime('%Y', date) = ? " +
                         "GROUP BY d ORDER BY d")) {
        ps.setString(1, month);
        ps.setString(2, year);
        ResultSet rs = ps.executeQuery();
        while (rs.next()) {
            int day = Integer.parseInt(rs.getString("d"));
            double total = rs.getDouble("total");
            dayTotals.put(day, total);
        }
    } catch (SQLException ex) {
        logError("Daily trend query failed", ex);
    }

    int mm = Integer.parseInt(month);
    int yyyy = Integer.parseInt(year);
    int daysInMonth = daysInMonth(mm, yyyy);
    for (int d = 1; d <= daysInMonth; d++) {
        double val = dayTotals.getOrDefault(d, 0.0);
        ds.addValue(val, "Amount", String.format("%02d", d));
    }
    return ds;
}


    private DefaultCategoryDataset fetchMonthlyTotalsForYear(String year) {
    DefaultCategoryDataset ds = new DefaultCategoryDataset();
    Map<Integer, Double> monthTotals = new TreeMap<>();
    try (Connection conn = DBHelper.connect();
         PreparedStatement ps = conn.prepareStatement(
                 "SELECT strftime('%m', date) AS m, SUM(amount) AS total " +
                         "FROM expenses WHERE strftime('%Y', date) = ? " +
                         "GROUP BY m ORDER BY m")) {
        ps.setString(1, year);
        ResultSet rs = ps.executeQuery();
        while (rs.next()) {
            int m = Integer.parseInt(rs.getString("m"));
            double total = rs.getDouble("total");
            monthTotals.put(m, total);
        }
    } catch (SQLException ex) {
        logError("Monthly trend query failed", ex);
    }

    for (int m = 1; m <= 12; m++) {
        double val = monthTotals.getOrDefault(m, 0.0);
        ds.addValue(val, "Amount", String.format("%02d", m));
    }
    return ds;
}

    private int daysInMonth(int mm, int yyyy) {
        switch (mm) {
            case 1: case 3: case 5: case 7: case 8: case 10: case 12: return 31;
            case 4: case 6: case 9: case 11: return 30;
            case 2:
                if ((yyyy % 4 == 0 && yyyy % 100 != 0) || (yyyy % 400 == 0)) return 29;
                return 28;
            default: return 31;
        }
    }

    /* EDIT */
    private void openEditDialog(int modelRow) {
        int id = (int) model.getValueAt(modelRow, 0);
        String curDate = (String) model.getValueAt(modelRow, 1);
        Double curAmount = (Double) model.getValueAt(modelRow, 2);
        String curCategory = (String) model.getValueAt(modelRow, 3);
        String curNotes = (String) model.getValueAt(modelRow, 4);

        JDialog d = new JDialog(this, "Edit Entry ID: " + id, true);
        d.setLayout(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(6,6,6,6);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        gbc.gridx = 0; gbc.gridy = 0;
        d.add(new JLabel("Date (yyyy-MM-dd)"), gbc);
        gbc.gridx = 1;
        JDateChooser editDate = new JDateChooser();
        editDate.setDateFormatString("yyyy-MM-dd");
        try {
            java.util.Date parsed = new SimpleDateFormat("yyyy-MM-dd").parse(curDate);
            editDate.setDate(parsed);
        } catch (Exception ignored) { editDate.setDate(new java.util.Date()); }
        d.add(editDate, gbc);

        gbc.gridx = 0; gbc.gridy = 1;
        d.add(new JLabel("Category"), gbc);
        gbc.gridx = 1;
        JComboBox<String> editCategory = new JComboBox<>(new String[]{
            "Food","Transport","Shopping","Travel","Bills",
            "Rent","Internet/Phone Bill","Utilities","Medical",
            "Sports","Education","Savings","Loans","Miscellaneous"
        });
        editCategory.setSelectedItem(curCategory);
        d.add(editCategory, gbc);

        gbc.gridx = 0; gbc.gridy = 2;
        d.add(new JLabel("Amount"), gbc);
        gbc.gridx = 1;
        JTextField editAmount = new JTextField(curAmount == null ? "" : String.valueOf(curAmount));
        d.add(editAmount, gbc);

        gbc.gridx = 0; gbc.gridy = 3;
        d.add(new JLabel("Notes"), gbc);
        gbc.gridx = 1;
        JTextField editNotes = new JTextField(curNotes == null ? "" : curNotes);
        d.add(editNotes, gbc);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton saveBtn = new JButton("Save");
        JButton cancelBtn = new JButton("Cancel");
        btns.add(saveBtn);
        btns.add(cancelBtn);

        gbc.gridx = 0; gbc.gridy = 4; gbc.gridwidth = 2;
        d.add(btns, gbc);

        saveBtn.addActionListener(ae -> {
            java.util.Date selected = editDate.getDate();
            if (selected == null) {
                JOptionPane.showMessageDialog(d, "Please select a valid date.");
                return;
            }
            String dateIso = new SimpleDateFormat("yyyy-MM-dd").format(selected);

            String cat = (String) editCategory.getSelectedItem();
            if (cat == null || cat.isEmpty()) {
                JOptionPane.showMessageDialog(d, "Please select a category.");
                return;
            }

            String amtText = editAmount.getText().trim();
            double amt;
            try { amt = Double.parseDouble(amtText); }
            catch (NumberFormatException nfe) { JOptionPane.showMessageDialog(d, "Amount must be a number."); return; }
            if (amt <= 0) { JOptionPane.showMessageDialog(d, "Amount must be > 0."); return; }

            String notes = editNotes.getText().trim();
            if (notes.length() > 500) { JOptionPane.showMessageDialog(d, "Notes too long."); return; }

            new Thread(() -> {
                try (Connection conn = DBHelper.connect();
                     PreparedStatement ps = conn.prepareStatement(
                             "UPDATE expenses SET date = ?, amount = ?, category = ?, notes = ? WHERE id = ?")) {
                    ps.setString(1, dateIso);
                    ps.setDouble(2, amt);
                    ps.setString(3, cat);
                    ps.setString(4, notes);
                    ps.setInt(5, id);
                    int updated = ps.executeUpdate();
                    if (updated == 0) {
                        throw new SQLException("No row updated (id " + id + ")");
                    }
                } catch (SQLException ex) {
                    logError("Update failed", ex);
                    SwingUtilities.invokeLater(() ->
                            JOptionPane.showMessageDialog(d, "Failed to update: " + ex.getMessage()));
                    return;
                }

                SwingUtilities.invokeLater(() -> {
                    monthChartCache.clear();
                    monthTrendCache.clear();
                    yearTrendCache.clear();
                    loadExpensesAsync();
                    refreshMonthYearSelectorsAsync();
                    updateChartAsync();
                    d.dispose();
                });
            }).start();
        });

        cancelBtn.addActionListener(ae -> d.dispose());

        d.pack();
        d.setLocationRelativeTo(this);
        d.setVisible(true);
    }

    /* INSERT */
    private void insertExpenseAsync() {
        java.util.Date selectedDate = dateChooser.getDate();
        if (selectedDate == null) { JOptionPane.showMessageDialog(this, "Please select a date."); return; }
        String dateIso = new SimpleDateFormat("yyyy-MM-dd").format(selectedDate);

        String category = (String) categoryBox.getSelectedItem();
        if (category == null || category.isEmpty()) { JOptionPane.showMessageDialog(this, "Please select a category."); return; }

        String amountText = amountField.getText().trim();
        if (amountText.isEmpty()) { JOptionPane.showMessageDialog(this, "Please enter an amount."); return; }
        double amount;
        try { amount = Double.parseDouble(amountText); }
        catch (NumberFormatException nfe) { JOptionPane.showMessageDialog(this, "Amount must be a number."); return; }
        if (amount <= 0) { JOptionPane.showMessageDialog(this, "Amount must be greater than 0."); return; }

        String notes = notesField.getText().trim();
        if (notes.length() > 500) { JOptionPane.showMessageDialog(this, "Notes too long (max 500 chars)."); return; }

        new Thread(() -> {
            try (Connection conn = DBHelper.connect();
                 PreparedStatement ps = conn.prepareStatement(
                         "INSERT INTO expenses (date, amount, category, notes) VALUES (?, ?, ?, ?)")) {
                ps.setString(1, dateIso);
                ps.setDouble(2, amount);
                ps.setString(3, category);
                ps.setString(4, notes);
                ps.executeUpdate();
            } catch (SQLException ex) {
                logError("Insert failed", ex);
                SwingUtilities.invokeLater(() ->
                        JOptionPane.showMessageDialog(ProAudit.this, "Failed to insert expense."));
            }

            SwingUtilities.invokeLater(() -> {
                amountField.setText("");
                notesField.setText("");
                dateChooser.setDate(new java.util.Date());
                monthChartCache.clear();
                monthTrendCache.clear();
                yearTrendCache.clear();
                loadExpensesAsync();
                refreshMonthYearSelectorsAsync();
                updateInsightsTotalAsync();
            });
        }).start();
    }

    /* DELETE */
    private void deleteExpenseAsync() {
        int selectedRowView = table.getSelectedRow();
        if (selectedRowView == -1) { JOptionPane.showMessageDialog(this, "Please select a row to delete."); return; }
        int selectedRowModel = table.convertRowIndexToModel(selectedRowView);
        int id = (int) model.getValueAt(selectedRowModel, 0);

        new Thread(() -> {
            try (Connection conn = DBHelper.connect();
                 PreparedStatement ps = conn.prepareStatement("DELETE FROM expenses WHERE id = ?")) {
                ps.setInt(1, id);
                ps.executeUpdate();
            } catch (SQLException ex) {
                logError("Delete failed", ex);
                SwingUtilities.invokeLater(() ->
                        JOptionPane.showMessageDialog(ProAudit.this, "Failed to delete expense."));
            }

            SwingUtilities.invokeLater(() -> {
                model.removeRow(selectedRowModel);
                monthChartCache.clear();
                monthTrendCache.clear();
                yearTrendCache.clear();
                refreshMonthYearSelectorsAsync();
                updateInsightsTotalAsync();
                refreshInsightsBanner();
            });
        }).start();
    }

    /* CSV EXPORT */
    private void saveAsCSVWithChooser() {
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new File("expenses.csv"));
        int result = chooser.showSaveDialog(this);
        if (result != JFileChooser.APPROVE_OPTION) return;

        File file = chooser.getSelectedFile();
        if (file.isDirectory()) {
            JOptionPane.showMessageDialog(this, "Please choose a file, not a folder.");
            return;
        }

        new Thread(() -> {
            try (FileWriter writer = new FileWriter(file)) {
                for (int j = 0; j < model.getColumnCount(); j++) {
                    writer.write(model.getColumnName(j));
                    if (j < model.getColumnCount() - 1) writer.write(",");
                }
                writer.write("\n");

                for (int i = 0; i < model.getRowCount(); i++) {
                    StringBuilder sb = new StringBuilder();
                    for (int j = 0; j < model.getColumnCount(); j++) {
                        Object value = model.getValueAt(i, j);
                        String s = value == null ? "" : value.toString();
                        if (s.contains(",") || s.contains("\"") || s.contains("\n")) {
                            s = "\"" + s.replace("\"", "\"\"") + "\"";
                        }
                        sb.append(s);
                        if (j < model.getColumnCount() - 1) sb.append(",");
                    }
                    writer.write(sb.toString() + "\n");
                }

            } catch (IOException ex) {
                logError("CSV export failed", ex);
                SwingUtilities.invokeLater(() ->
                        JOptionPane.showMessageDialog(ProAudit.this, "Failed to export CSV."));
            }

            SwingUtilities.invokeLater(() ->
                    JOptionPane.showMessageDialog(ProAudit.this, "Saved: " + file.getAbsolutePath()));
        }).start();
    }

    /* RESET ID's */
    private void resetIds() {
        try (Connection conn = DBHelper.connect();
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("DELETE FROM expenses");
            stmt.executeUpdate("DELETE FROM sqlite_sequence WHERE name='expenses'");
        } catch (SQLException e) {
            logError("Reset IDs failed", e);
        }
    }

    private String[] getAvailableYears() {
        LinkedHashSet<String> years = new LinkedHashSet<>();
        try (Connection conn = DBHelper.connect();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(
                     "SELECT DISTINCT strftime('%Y', date) AS y " +
                             "FROM expenses WHERE date IS NOT NULL ORDER BY y")) {
            while (rs.next()) years.add(rs.getString("y"));
        } catch (SQLException e) { logError("Get years failed", e); }
        if (years.isEmpty()) years.add(new SimpleDateFormat("yyyy").format(new java.util.Date()));
        return years.toArray(new String[0]);
    }

    private void ensureIsoDates() {
        try (Connection conn = DBHelper.connect();
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate(
                    "UPDATE expenses " +
                            "SET date = substr(date,7,4) || '-' || substr(date,1,2) || '-' || substr(date,4,2) " +
                            "WHERE date LIKE '__/__/____' AND instr(date,'-') = 0");
        } catch (SQLException e) { /* ignore */ }
    }

    private void logError(String msg, Exception ex) {
        System.err.println(msg + ": " + ex.getMessage());
    }

    /* MAIN */
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new ProAudit().setVisible(true));
    }
}