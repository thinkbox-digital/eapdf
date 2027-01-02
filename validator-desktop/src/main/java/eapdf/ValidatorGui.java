package eapdf;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import eapdf.dialog.KdeFileDialog;
import eapdf.dialog.KdeSwingDialog;
import eapdf.findings.ConversionWarningText;
import eapdf.findings.FindingsReport;
import eapdf.findings.FindingsReport.Location;
import eapdf.findings.FindingsReport.Row;
import eapdf.findings.FindingsWindow;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.FileDialog;
import java.awt.FlowLayout;
import java.awt.Insets;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.BasicStroke;
import java.awt.RenderingHints;
import java.awt.Font;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.RowFilter;
import javax.swing.JTabbedPane;
import javax.swing.Icon;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.ListSelectionModel;
import javax.swing.KeyStroke;
import javax.swing.SwingWorker;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableColumn;
import javax.swing.table.TableRowSorter;
import javax.swing.plaf.FontUIResource;

/** Desktop interface for checking one EA-PDF with the bundled Java validation engine. */
public final class ValidatorGui {
  static final float GUI_FONT_SIZE = 16f;
  private static final float LARGE_TEXT_FONT_SIZE = 26f;

  static String projectVersion() {
    try (InputStream resource = ValidatorGui.class.getResourceAsStream("/eapdf-validator-build.properties")) {
      if (resource != null) {
        Properties metadata = new Properties();
        metadata.load(resource);
        String version = metadata.getProperty("version", "").trim();
        if (!version.isBlank() && !version.contains("${")) return version;
      }
    } catch (IOException ignored) {
    }
    return "dev";
  }

  private void configureFonts() {
    for (Object key : new ArrayList<>(UIManager.getDefaults().keySet())) {
      Object value = UIManager.get(key);
      if (value instanceof Font font) {
        Font resized = largeText ? font.deriveFont(Font.PLAIN, LARGE_TEXT_FONT_SIZE) : font.deriveFont(GUI_FONT_SIZE);
        UIManager.put(key, new FontUIResource(resized));
      }
    }
  }

  public static void main(String[] args) {
    launch(args, false);
  }

  public static final class LargeText {
    private LargeText() {}

    public static void main(String[] args) {
      launch(args, true);
    }
  }

  private static void launch(String[] args, boolean largeText) {
    if (JavaValidation.helpRequested(args)) {
      System.out.print(JavaValidation.CLI_USAGE);
      return;
    }
    if (java.awt.GraphicsEnvironment.isHeadless()) {
      System.err.println("EA-PDF Validator needs a graphical desktop.");
      System.exit(1);
    }
    SwingUtilities.invokeLater(() -> {
      try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); }
      catch (Exception ignored) { }
      new ValidatorGui(new JavaValidatorEngine(), largeText).show();
    });
  }
  private static final class ResultIcon implements Icon {
    private final String state;
    ResultIcon(String state) { this.state = state; }
    @Override public int getIconWidth() { return 20; }
    @Override public int getIconHeight() { return 20; }
    @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
      Graphics2D g = (Graphics2D) graphics.create();
      try {
        g.translate(x, y); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(!component.isEnabled() ? new Color(170, 175, 180) : switch (state) {
          case "PASS" -> new Color(65, 145, 75); case "FAIL", "STOP" -> new Color(192, 65, 45);
          case "WARN" -> new Color(190, 135, 20); default -> new Color(120, 128, 135);
        });
        if ("STOP".equals(state)) { g.fillRect(3, 3, 14, 14); return; }
        if ("FAIL".equals(state) || "WARN".equals(state)) g.fillPolygon(new int[]{10, 0, 20}, new int[]{0, 19, 19}, 3);
        else g.fillOval(0, 0, 20, 20);
        g.setColor(Color.WHITE); g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        if ("PASS".equals(state)) { g.drawLine(5, 10, 9, 14); g.drawLine(9, 14, 15, 6); }
        else if ("FAIL".equals(state) || "WARN".equals(state)) { g.drawLine(10, 6, 10, 11); g.fillOval(9, 14, 2, 2); }
        else g.drawLine(5, 10, 15, 10);
      } finally { g.dispose(); }
    }
  }

  private final JButton conversionButton = new JButton("Conversion Findings");
  private List<Finding> conversionFindings = List.of();

  private static Row conversionRow(Finding finding) {
    var fields = finding.details().isBlank() ? new JsonObject() : JsonParser.parseString(finding.details()).getAsJsonObject();
    String code = finding.code().substring("CONVERSION_".length());
    String plain = ConversionWarningText.summary(code, finding.message());
    String page = JavaValidation.text(fields, "page");
    String label = JavaValidation.text(fields, "label");
    String filename = "INPUT_SKIPPED".equals(code) ? label : JavaValidation.text(fields, "filename");
    var location = new Location("", JavaValidation.text(fields, "mail_guid"), JavaValidation.text(fields, "collection_key"),
        page.matches("[1-9][0-9]{0,8}") ? Integer.parseInt(page) : 0, filename, label);
    return new Row(location, code, plain, finding.message());
  }

  private String conversionDescription() {
    return switch (result.conversionHistory()) {
      case "RECORDED" -> "The Creator recorded no conversion limitations.";
      case "INCOMPLETE" -> "The Creator recorded missing input or source information.";
      case "LIMITATIONS" -> "The Creator recorded conversion limitations.";
      case "PARTIAL" -> "Part of the conversion history could not be read.";
      default -> "Conversion history unavailable.";
    };
  }

  private void showConversionFindings() {
    if (result == null || running) return;
    int total = conversionFindings.size();
    var displayed = conversionFindings.stream().limit(2000).map(ValidatorGui::conversionRow).toList();
    String guidance = total > 0 && "LIMITATIONS".equals(result.conversionHistory()) ? "" : conversionDescription();
    FindingsWindow.show(frame, checkedInput.getFileName().toString(), guidance, total, displayed,
        this::downloadConversionFindings);
  }

  private void downloadConversionFindings(JDialog owner) {
    Path file = choosePath(owner, "Download conversion findings", FileDialog.SAVE, ".txt",
        Path.of("conversion-findings.txt"));
    if (file == null) return;
    if (!file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".txt"))
      file = file.resolveSibling(file.getFileName() + ".txt");
    try {
      if (Files.exists(file) && Files.isSameFile(file, checkedInput))
        throw new IOException("Choose a different file for the findings report.");
      if (Files.exists(file) && JOptionPane.showConfirmDialog(owner, "Replace the existing report?",
          "Download conversion findings", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
      Path temporary = Files.createTempFile(file.getParent(), ".conversion-findings-", ".txt");
      try {
        try (var writer = Files.newBufferedWriter(temporary)) {
          writer.write("Conversion Findings\n" + checkedInput.getFileName() + "\n" + conversionDescription() + "\n\n");
          for (var entry : conversionFindings) FindingsReport.writeRow(writer, conversionRow(entry));
        }
        ValidationSession.replace(temporary, file);
      } finally {
        Files.deleteIfExists(temporary);
      }
    } catch (IOException error) {
      JOptionPane.showMessageDialog(owner, "Could not save the conversion findings.\n" + error.getMessage(),
          "Download conversion findings", JOptionPane.ERROR_MESSAGE);
    }
  }

  private void showOutcome() {
    String state = result.status();
    status.setText("Result: " + state + "    PDF/A: " + result.pdfaStatus()
        + (result.profile().isBlank() ? "" : "    EA-PDF: " + result.profile()));
    status.setBackground(switch (state) {
      case "PASS" -> new Color(49, 118, 51);
      case "FAIL" -> new Color(172, 49, 39);
      default -> new Color(143, 99, 15);
    });
    status.setForeground(Color.WHITE);
    status.setOpaque(true);
    long count = groups.stream().filter(group -> "WARN".equals(group.level())).mapToLong(FindingGroup::count).sum();
    warnings.setText("Show warnings (" + count + ")");
    warnings.setVisible(count > 0);
  }

  interface Engine {
    Result validate(Path input) throws Exception;
    void cancel();
    default void progress(java.util.function.Consumer<String> listener) { }
  }

  record Finding(String level, String code, String message, String details) {
    Integer ruleNumber() { return JavaValidation.ruleNumber(code); }
  }

  record FindingDetail(String text, int expectedHeading, int foundHeading, int footer,
                       List<Integer> observationHeadings) { }

  record FindingGroup(String level, String code, String message, List<Finding> occurrences) {
    FindingGroup { occurrences = java.util.Collections.unmodifiableList(occurrences); }
    Integer ruleNumber() { return JavaValidation.ruleNumber(code); }
    int count() { return occurrences.size(); }
    String detailText() { return detail().text(); }

    FindingDetail detail() {
      StringBuilder text = new StringBuilder(ruleNumber() == null ? "" : "Rule " + ruleNumber() + " — ")
          .append(code).append(" — ").append(level);
      var details = new LinkedHashMap<String, Integer>();
      int displayed = 0, characters = 0, withoutDetails = 0;
      for (Finding occurrence : occurrences) {
        if (displayed >= 1000 || characters > 1_000_000) break;
        displayed++;
        if (!occurrence.details().isEmpty()) {
          details.merge(occurrence.details(), 1, Integer::sum);
          characters += occurrence.details().length();
        } else withoutDetails++;
      }
      boolean outcomeMessage = "WARN".equals(level) || "N/A".equals(level) || details.isEmpty()
          || "OPEN".equals(code) || "PDFA_FIRST_PASS".equals(code) || "ISO32005_UPSTREAM".equals(code);
      var rule = JavaValidation.RULES.getAsJsonObject(code);
      String expected = switch (code) {
        case "OPEN" -> "The input opens as a readable PDF.";
        case "PDFA_FIRST_PASS" -> "Pass PDF/A-3a, PDF/A-3u, PDF/A-4, PDF/A-4f or PDF/A-4e validation.";
        case "ISO32005_UPSTREAM" -> "Pass the applicable ISO 32005 logical structure checks.";
        default -> outcomeMessage && rule != null ? JavaValidation.text(rule, "spec_excerpt") : message;
      };
      text.append("\n\n");
      int expectedHeading = text.length();
      text.append("Expected\n").append(expected).append("\n\n");
      int foundHeading = text.length();
      text.append("Found");
      if (outcomeMessage && !message.equals(expected)) text.append("\n").append(message);
      if (withoutDetails == displayed && (!outcomeMessage || message.equals(expected)))
        text.append("\n").append(switch (level) {
          case "PASS" -> "The check passed.";
          case "N/A" -> "The check did not apply.";
          default -> "The report records no additional observation.";
        });
      var observationHeadings = new ArrayList<Integer>();
      for (var entry : details.entrySet()) {
        if (details.size() > 1 || withoutDetails > 0) {
          text.append("\n\n");
          observationHeadings.add(text.length());
          text.append("Observation ").append(observationHeadings.size());
          if (entry.getValue() > 1) text.append(" (").append(entry.getValue()).append(" occurrences)");
        }
        text.append("\n").append(entry.getKey());
      }
      if (withoutDetails > 0 && !details.isEmpty())
        text.append("\n\nOccurrences without additional observations: ").append(withoutDetails);
      text.append("\n\n");
      int footer = text.length();
      text.append("Occurrences: ").append(count());
      if (displayed < occurrences.size()) text.append("\nShowing details for the first ").append(displayed)
          .append(" occurrences. Save the report for every occurrence.");
      return new FindingDetail(text.toString(), expectedHeading, foundHeading, footer, observationHeadings);
    }
  }

  static List<FindingGroup> groupFindings(List<Finding> findings) {
    if (findings instanceof ReportFindings stored) return stored.groups();
    record Key(String level, String code, String message) {}
    var grouped = new LinkedHashMap<Key, List<Finding>>();
    for (Finding finding : findings)
      grouped.computeIfAbsent(new Key(finding.level(), finding.code(), finding.message()), key -> new ArrayList<>()).add(finding);
    List<FindingGroup> groups = new ArrayList<>();
    grouped.forEach((key, values) -> groups.add(new FindingGroup(key.level(), key.code(), key.message(), values)));
    return sortGroups(groups);
  }

  static List<FindingGroup> sortGroups(List<FindingGroup> groups) {
    groups.sort(Comparator.comparingInt((FindingGroup group) -> "PDFA_FIRST_PASS".equals(group.code()) ? -2
        : "ISO32005_UPSTREAM".equals(group.code()) ? -1 : group.ruleNumber() == null ? Integer.MAX_VALUE : group.ruleNumber()));
    return List.copyOf(groups);
  }

  static boolean matchesRule(String code, String keyword) {
    String rule = code.toLowerCase(Locale.ROOT);
    for (String word : keyword.strip().toLowerCase(Locale.ROOT).split("\\s+"))
      if (!rule.contains(word)) return false;
    return true;
  }

  record Result(String status, String pdfaStatus, String profile, String scope,
                List<Finding> findings, String json, String conversionHistory) {
    Result(String status, String pdfaStatus, String profile, String scope, List<Finding> findings, String json) {
      this(status, pdfaStatus, profile, scope, findings, json, "UNAVAILABLE");
    }

    Result {
      if (!(findings instanceof ReportFindings)) findings = List.copyOf(findings);
    }

    static Result parse(String json) throws IOException { return ValidationReportReader.parse(json); }
    static Result parse(Path report) throws IOException { return ValidationReportReader.parse(report); }
    static Finding finding(JsonObject item) { return ValidationReportReader.finding(item); }

    void save(Path destination) throws IOException {
      if (findings instanceof ReportFindings stored) stored.save(destination);
      else Files.writeString(destination, json);
    }
    void close() {
      if (findings instanceof ReportFindings stored) try { stored.close(); }
      catch (IOException error) { System.err.println("Unable to remove report scratch: " + error.getMessage()); }
    }


  }

  private final Engine engine;
  private final boolean largeText;
  private final Consumer<FileDialog> showFileDialog;
  private final boolean useKdeDialog;
  private final JFrame frame = new JFrame("EA-PDF Validator");
  private final JTextField file = new JTextField(12);
  private final JButton browse = new JButton("Browse…");
  private final JButton validate = new JButton("Validate");
  private final JButton stop = new JButton("Stop");
  private final JButton save = new JButton("Save Report…");
  private final JLabel status = new JLabel("Ready. Choose a PDF to validate.");
  private final JProgressBar progress = new JProgressBar();
  private final JProgressBar groupProgress = new JProgressBar();
  private final JToggleButton warnings = new JToggleButton();
  private final JTextField ruleFilter = new JTextField();
  private final JLabel visibleCount = new JLabel();
  private final DefaultTableModel rows = new DefaultTableModel(new String[]{"Result", "Rule #", "Rule", "Finding"}, 0) {
    @Override public boolean isCellEditable(int row, int column) { return false; }
    @Override public Class<?> getColumnClass(int column) { return column == 1 ? Integer.class : String.class; }
  };
  private final JTable table = new JTable(rows);
  private final TableRowSorter<DefaultTableModel> sorter = new TableRowSorter<>(rows);
  private final FindingPane detail = new FindingPane();
  private final SpecificationPane specification = new SpecificationPane();
  private Result result;
  private List<FindingGroup> groups = List.of();
  private boolean running;
  private volatile boolean stopRequested;
  private boolean closeRequested;
  private Path checkedInput;

  ValidatorGui(Engine engine) {
    this(engine, false);
  }

  private ValidatorGui(Engine engine, boolean largeText) {
    this(engine, largeText, dialog -> dialog.setVisible(true), KdeFileDialog.isKdeSession());
  }

  ValidatorGui(Engine engine, Consumer<FileDialog> showFileDialog) {
    this(engine, false, showFileDialog, false);
  }

  private ValidatorGui(Engine engine, boolean largeText, Consumer<FileDialog> showFileDialog, boolean useKdeDialog) {
    this.engine = engine;
    this.largeText = largeText;
    this.showFileDialog = showFileDialog;
    this.useKdeDialog = useKdeDialog;
  }

  void show() {
    configureFonts();
    frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
    frame.addWindowListener(new WindowAdapter() {
      @Override public void windowClosing(WindowEvent event) {
        if (running) {
          closeRequested = true;
          requestStop();
        } else { clear(); frame.dispose(); }
      }
    });
    JPanel content = new JPanel(new BorderLayout(8, 8));
    content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
    JPanel pathRow = new JPanel(new BorderLayout(10, 0));
    JLabel pdfLabel = new JLabel("PDF:"); pdfLabel.setLabelFor(file);
    pathRow.add(pdfLabel, BorderLayout.WEST);
    pathRow.add(file, BorderLayout.CENTER);
    JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    actions.add(browse); actions.add(validate); actions.add(stop); actions.add(save);
    conversionButton.setEnabled(false);
    conversionButton.addActionListener(event -> showConversionFindings());
    actions.add(conversionButton);
    var inputLayout = new BorderLayout(8, 8);
    JPanel input = new JPanel(inputLayout);
    input.add(pathRow, BorderLayout.CENTER);
    input.add(actions, BorderLayout.EAST);
    input.addComponentListener(new ComponentAdapter() {
      @Override public void componentResized(ComponentEvent event) {
        int oneRowWidth = pathRow.getPreferredSize().width + inputLayout.getHgap() + actions.getPreferredSize().width;
        String position = input.getWidth() < oneRowWidth ? BorderLayout.SOUTH : BorderLayout.EAST;
        if (inputLayout.getLayoutComponent(position) != actions) {
          input.add(actions, position);
          input.revalidate();
        }
      }
    });
    validate.setIcon(new ResultIcon("PASS")); stop.setIcon(new ResultIcon("STOP"));
    save.setIcon(UIManager.getIcon("FileView.floppyDriveIcon"));
    validate.setBackground(new Color(47, 110, 163)); validate.setForeground(Color.WHITE);
    validate.setOpaque(true);
    for (JButton action : List.of(browse, validate, stop, save)) action.setMargin(new Insets(8, 12, 8, 12));
    file.setToolTipText("Path to the PDF to validate. Press Enter to start.");
    browse.setToolTipText("Choose a PDF and start validation immediately.");
    validate.setToolTipText("Run EA-PDF, PDF/A and applicable ISO 32005 checks locally.");
    stop.setToolTipText("Stop validation and retain the available findings.");
    save.setToolTipText("Save the complete validation report as JSON.");
    ruleFilter.setToolTipText("Filter rule names with case-insensitive keywords. Press Escape to clear filters.");
    warnings.setToolTipText("Toggle warnings-only view. Rule keywords still apply.");
    warnings.setVisible(false);
    status.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
    status.setFont(largeText ? status.getFont().deriveFont(Font.PLAIN, LARGE_TEXT_FONT_SIZE)
        : status.getFont().deriveFont(Font.BOLD, GUI_FONT_SIZE));
    status.addPropertyChangeListener("text", event -> status.setToolTipText(status.getText()));
    JPanel validationSummary = new JPanel(new BorderLayout(8, 0));
    validationSummary.add(status, BorderLayout.CENTER);
    validationSummary.add(warnings, BorderLayout.EAST);
    JPanel header = new JPanel(new BorderLayout(0, 10));
    header.add(input, BorderLayout.NORTH);
    header.add(validationSummary, BorderLayout.CENTER);
    header.add(new JLabel("EA-PDF, PDF/A and applicable ISO 32005 checks run locally."), BorderLayout.SOUTH);
    content.add(header, BorderLayout.NORTH);
    table.setRowSorter(sorter);
    DefaultTableCellRenderer renderer = new DefaultTableCellRenderer() {
      { putClientProperty("html.disable", Boolean.TRUE); }
      @Override public Component getTableCellRendererComponent(JTable owner, Object value, boolean selected,
          boolean focused, int row, int column) {
        super.getTableCellRendererComponent(owner, value, selected, focused, row, column);
        setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        setBackground(selected ? owner.getSelectionBackground() : row % 2 == 0 ? Color.WHITE : new Color(241, 243, 245));
        setForeground(selected ? owner.getSelectionForeground() : new Color(35, 39, 43));
        setHorizontalAlignment(column == 1 ? CENTER : LEFT);
        setIcon(column == 0 ? new ResultIcon(String.valueOf(value)) : null);
        if (column == 0) setText(switch (String.valueOf(value)) {
          case "PASS" -> "Pass"; case "FAIL" -> "Fail"; case "WARN" -> "Warning"; default -> "N/A";
        });
        return this;
      }
    };
    table.setDefaultRenderer(Object.class, renderer);
    table.setDefaultRenderer(Integer.class, renderer);
    table.setSelectionBackground(new Color(79, 142, 199));
    table.setSelectionForeground(Color.WHITE);
    table.setShowHorizontalLines(false); table.setShowVerticalLines(true);
    table.setGridColor(new Color(210, 214, 218)); table.setFillsViewportHeight(true);
    table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    table.getColumnModel().getColumn(2).setPreferredWidth(260);
    table.getColumnModel().getColumn(3).setPreferredWidth(560);
    JScrollPane findingPane = new JScrollPane(detail);
    JTabbedPane findingTabs = new JTabbedPane(); findingTabs.addTab("Finding", findingPane);
    JScrollPane specificationPane = new JScrollPane(specification);
    JTabbedPane specificationTabs = new JTabbedPane(); specificationTabs.addTab("Specification", specificationPane);
    JSplitPane information = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, findingTabs, specificationTabs);
    information.setContinuousLayout(true); information.setDividerSize(9);
    information.setResizeWeight(0.4);
    JPanel findings = new JPanel(new BorderLayout(8, 8));
    JPanel filter = new JPanel(new BorderLayout(8, 8));
    filter.setBorder(BorderFactory.createTitledBorder("Search / Filter"));
    JLabel keywordLabel = new JLabel("Keyword in Rule:"); keywordLabel.setLabelFor(ruleFilter);
    filter.add(keywordLabel, BorderLayout.WEST);
    filter.add(ruleFilter, BorderLayout.CENTER);
    JPanel groupStatus = new JPanel(new BorderLayout(8, 0));
    groupStatus.setBorder(BorderFactory.createTitledBorder("Groups / Progress"));
    groupProgress.setPreferredSize(new Dimension(130, 18));
    groupStatus.add(groupProgress, BorderLayout.WEST); groupStatus.add(visibleCount, BorderLayout.CENTER);
    JPanel filters = new JPanel(new BorderLayout(8, 0));
    filters.add(filter, BorderLayout.CENTER); filters.add(groupStatus, BorderLayout.EAST);
    findings.add(filters, BorderLayout.NORTH);
    findings.add(new JScrollPane(table), BorderLayout.CENTER);
    JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, findings, information);
    split.setResizeWeight(0.55);
    split.setContinuousLayout(true); split.setDividerSize(9);
    content.add(split, BorderLayout.CENTER);
    JPanel footer = new JPanel(new BorderLayout(8, 8));
    footer.add(new JLabel("Version " + projectVersion()), BorderLayout.WEST);
    progress.setPreferredSize(new Dimension(0, 8));
    footer.add(progress, BorderLayout.SOUTH);
    content.add(footer, BorderLayout.SOUTH);
    browse.addActionListener(event -> choose());
    validate.addActionListener(event -> start());
    file.addActionListener(event -> start());
    file.getDocument().addDocumentListener(new DocumentListener() {
      @Override public void insertUpdate(DocumentEvent event) { changed(); }
      @Override public void removeUpdate(DocumentEvent event) { changed(); }
      @Override public void changedUpdate(DocumentEvent event) { changed(); }
      private void changed() {
        if (!running) {
          clear();
          status.setText("Choose one PDF to validate.");
        }
      }
    });
    stop.addActionListener(event -> requestStop());
    save.addActionListener(event -> save());
    warnings.addActionListener(event -> {
      filterRules();
      if (table.getRowCount() > 0) table.setRowSelectionInterval(0, 0);
    });
    table.getSelectionModel().addListSelectionListener(event -> {
      if (!event.getValueIsAdjusting()) selectedFinding();
    });
    ruleFilter.getDocument().addDocumentListener(new DocumentListener() {
      @Override public void insertUpdate(DocumentEvent event) { filterRules(); }
      @Override public void removeUpdate(DocumentEvent event) { filterRules(); }
      @Override public void changedUpdate(DocumentEvent event) { filterRules(); }
    });
    var escape = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);
    var clearFilter = new AbstractAction() {
      @Override public void actionPerformed(ActionEvent event) {
        warnings.setSelected(false);
        if (ruleFilter.getText().isEmpty()) filterRules();
        else ruleFilter.setText("");
        ruleFilter.requestFocusInWindow();
      }
    };
    frame.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(escape, "clear-rule-filter");
    frame.getRootPane().getActionMap().put("clear-rule-filter", clearFilter);
    ruleFilter.getInputMap(JComponent.WHEN_FOCUSED).put(escape, "clear-rule-filter");
    ruleFilter.getActionMap().put("clear-rule-filter", clearFilter);
    table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(escape, "clear-rule-filter");
    table.getActionMap().put("clear-rule-filter", clearFilter);
    stop.setEnabled(false);
    save.setEnabled(false);
    frame.setContentPane(content);
    SwingUtilities.updateComponentTreeUI(frame);
    table.setRowHeight(table.getFontMetrics(table.getFont()).getHeight() + 8);
    sizeTableColumns(renderer);
    var screen = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
    frame.setMinimumSize(new Dimension(Math.min(1050, screen.width), Math.min(650, screen.height)));
    frame.setSize(new Dimension(Math.min(2000, screen.width - 40), Math.min(1100, screen.height - 60)));
    frame.setLocationRelativeTo(null);
    frame.setVisible(true);
    split.setDividerLocation(0.55);
    information.setDividerLocation(0.4);
    filterRules();
  }

  private void sizeTableColumns(DefaultTableCellRenderer renderer) {
    TableColumn resultColumn = table.getColumnModel().getColumn(0);
    int resultWidth = renderer.getTableCellRendererComponent(table, "WARN", false, false, 0, 0)
        .getPreferredSize().width + 4;
    resultColumn.setMinWidth(resultWidth);
    resultColumn.setPreferredWidth(resultWidth + 8);
    resultColumn.setMaxWidth(resultWidth + 16);
    var tableHeader = table.getTableHeader();
    TableColumn ruleNumber = table.getColumnModel().getColumn(1);
    int headerWidth = tableHeader.getDefaultRenderer().getTableCellRendererComponent(
        table, ruleNumber.getHeaderValue(), false, false, -1, 1).getPreferredSize().width;
    Icon sortIcon = UIManager.getIcon("Table.ascendingSortIcon");
    int ruleWidth = headerWidth + (sortIcon == null ? 0 : sortIcon.getIconWidth()) + 12;
    ruleNumber.setMinWidth(ruleWidth);
    ruleNumber.setPreferredWidth(ruleWidth);
    ruleNumber.setMaxWidth(ruleWidth + 16);
  }

  private void selectedFinding() {
    if (result == null || table.getSelectedRow() < 0) {
      detail.showMessage(""); specification.showRule(null); return;
    }
    FindingGroup finding = groups.get(table.convertRowIndexToModel(table.getSelectedRow()));
    detail.showFinding(finding);
    specification.showRule(finding.code());
  }

  private void filterRules() {
    boolean warningsOnly = warnings.isSelected();
    sorter.setRowFilter(new RowFilter<DefaultTableModel, Integer>() {
      @Override public boolean include(Entry<? extends DefaultTableModel, ? extends Integer> entry) {
        return (!warningsOnly || "WARN".equals(entry.getStringValue(0)))
            && matchesRule(entry.getStringValue(2), ruleFilter.getText());
      }
    });
    visibleCount.setText(running && result == null ? "Validating…" : table.getRowCount() + " / " + rows.getRowCount() + " groups");
    visibleCount.setToolTipText(result == null ? "Finding groups shown after validation." : result.findings().size() + " individual findings; the table groups repeated results.");
    groupProgress.setMaximum(Math.max(1, rows.getRowCount())); groupProgress.setValue(table.getRowCount());
    groupProgress.setToolTipText("Visible finding groups / all finding groups. This is not a percentage of validation work.");
    selectedFinding();
  }

  private void choose() {
    Path initial = null;
    if (!file.getText().isBlank()) {
      try { initial = Path.of(file.getText().strip()).toAbsolutePath().normalize(); }
      catch (InvalidPathException ignored) { /* Browse can recover from invalid manual input. */ }
    }
    Path selected = choosePath(frame, "Open PDF", FileDialog.LOAD, ".pdf", initial);
    if (selected != null) {
      file.setText(selected.toString());
      start();
    }
  }

  private void clear() {
    if (result != null) result.close();
    result = null;
    groups = List.of();
    checkedInput = null;
    warnings.setSelected(false);
    warnings.setVisible(false);
    status.setOpaque(false);
    status.setForeground(UIManager.getColor("Label.foreground"));
    rows.setRowCount(0);
    conversionFindings = List.of();
    conversionButton.setText("Conversion Findings");
    conversionButton.setEnabled(false);
    filterRules();
    detail.showMessage("");
    save.setEnabled(false);
    progress.setValue(0); groupProgress.setValue(0);
  }

  private void start() {
    if (running) return;
    clear();
    Path input;
    try {
      if (file.getText().isBlank()) throw new IOException("Choose a PDF first.");
      input = Path.of(file.getText().strip()).toAbsolutePath().normalize();
      if (!Files.isRegularFile(input) || !Files.isReadable(input)) throw new IOException("The PDF cannot be read.");
    } catch (Exception error) {
      status.setText("Validation did not start.");
      detail.showMessage(error.getMessage());
      return;
    }
    running = true;
    stopRequested = false;
    setRunning(true);
    status.setText("Validating " + input.getFileName() + "…");
    engine.progress(message -> SwingUtilities.invokeLater(() -> { if (running && !stopRequested) status.setText(message); }));
    new SwingWorker<Result, Void>() {
      @Override protected Result doInBackground() throws Exception { return engine.validate(input); }
      @Override protected void done() {
        try {
          Result checked = get();
          {
            result = checked;
            checkedInput = input;
            List<FindingGroup> allGroups = groupFindings(result.findings());
            groups = allGroups.stream().filter(group -> !group.code().startsWith("CONVERSION_")).toList();
            conversionFindings = result.findings() instanceof ReportFindings stored ? stored.conversionFindings()
                : result.findings().stream().filter(finding -> finding.code().startsWith("CONVERSION_")).toList();
            int total = conversionFindings.size();
            if (total > 0) conversionButton.setText("Conversion Findings (" + total + ")");
            conversionButton.setEnabled(true);
            for (FindingGroup finding : groups) rows.addRow(new Object[]{finding.level(), finding.ruleNumber(), finding.code(), finding.message()});
            filterRules();
            detail.showMessage(result.scope());
            save.setEnabled(true);
            showOutcome();
          }
        } catch (InterruptedException error) {
          Thread.currentThread().interrupt();
          failed(error);
        } catch (ExecutionException error) {
          if (stopRequested && error.getCause() instanceof CancellationException) status.setText("Stopped. Validation was not completed.");
          else failed(error.getCause());
        } catch (CancellationException error) {
          status.setText("Stopped. Validation was not completed.");
        } finally {
          running = false;
          setRunning(false);
          if (closeRequested) { clear(); frame.dispose(); }
        }
      }
    }.execute();
  }

  private void failed(Throwable error) {
    status.setText("Validation could not finish.");
    detail.showMessage(error.getMessage() == null ? error.toString() : error.getMessage());
  }

  private void setRunning(boolean value) {
    file.setEnabled(!value);
    browse.setEnabled(!value);
    validate.setEnabled(!value);
    stop.setEnabled(value);
    progress.setIndeterminate(value); groupProgress.setIndeterminate(value);
    if (value) visibleCount.setText("Validating…");
    else {
      progress.setValue(result == null ? 0 : 100); filterRules();
      if (result != null && table.getRowCount() > 0 && table.getSelectedRow() < 0) table.setRowSelectionInterval(0, 0);
    }
  }

  private void requestStop() {
    stopRequested = true;
    stop.setEnabled(false);
    status.setText("Stopping…");
    engine.cancel();
  }

  private void save() {
    if (result == null) return;
    Path destination = choosePath(frame, "Save Report", FileDialog.SAVE, ".json", Path.of("validation-report.json"));
    if (destination == null) return;
    if (!destination.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json")) {
      destination = destination.resolveSibling(destination.getFileName() + ".json");
    }
    try {
      if (Files.exists(destination) && Files.isSameFile(destination, checkedInput)) {
        throw new IOException("The input PDF cannot be replaced by a report.");
      }
    } catch (IOException error) {
      JOptionPane.showMessageDialog(frame, error.getMessage(), "Could not save report", JOptionPane.ERROR_MESSAGE);
      return;
    }
    if (Files.exists(destination) && JOptionPane.showConfirmDialog(frame, "Replace the existing report?",
        "Save report", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
    try { result.save(destination); }
    catch (IOException error) { JOptionPane.showMessageDialog(frame, error.getMessage(), "Could not save report", JOptionPane.ERROR_MESSAGE); }
  }

  private Path choosePath(Window owner, String title, int mode, String extension, Path initial) {
    if (useKdeDialog) {
      boolean open = mode == FileDialog.LOAD;
      String filter = switch (extension) {
        case ".pdf" -> "*.pdf *.PDF|PDF files";
        case ".json" -> "*.json *.JSON|JSON reports";
        case ".txt" -> "*.txt *.TXT|Text reports";
        default -> throw new IllegalArgumentException("Unsupported file extension " + extension);
      };
      try {
        return KdeSwingDialog.choose(owner, title, initial, open ? KdeFileDialog.Mode.OPEN : KdeFileDialog.Mode.SAVE,
            filter);
      } catch (IOException error) {
        JOptionPane.showMessageDialog(owner, error.getMessage(), "Could not open KDE file picker", JOptionPane.ERROR_MESSAGE);
        return null;
      }
    }
    var dialog = owner instanceof Dialog dialogOwner ? new FileDialog(dialogOwner, title, mode)
        : new FileDialog(frame, title, mode);
    try {
      dialog.setFilenameFilter((directory, name) -> name.toLowerCase(Locale.ROOT).endsWith(extension));
      if (initial != null) {
        if (Files.isDirectory(initial)) dialog.setDirectory(initial.toString());
        else {
          if (initial.getParent() != null) dialog.setDirectory(initial.getParent().toString());
          if (initial.getFileName() != null) dialog.setFile(initial.getFileName().toString());
        }
      }
      showFileDialog.accept(dialog);
      String filename = dialog.getFile();
      return filename == null || filename.isEmpty() ? null
          : new File(dialog.getDirectory(), filename).toPath().toAbsolutePath().normalize();
    } finally {
      dialog.dispose();
    }
  }
}
