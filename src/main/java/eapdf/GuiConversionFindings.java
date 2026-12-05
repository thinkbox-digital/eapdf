package eapdf;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;

/** Technical findings for the current Creator run, separate from its plain-language summary. */
final class GuiConversionFindings {
  private final List<Finding> findings = new ArrayList<>();

  private record Finding(String summary, String affected, String location, String code, String details) {}

  void clear() { findings.clear(); }

  void read(String line) {
    var data = JsonParser.parseString(line.substring(PdfConversionFindings.GUI_PREFIX.length())).getAsJsonObject();
    String pdf = text(data, "pdf");
    String page = text(data, "page");
    String location = page.isBlank() ? pdf : pdf + " · Page " + page;
    findings.add(new Finding(text(data, "summary"), text(data, "label"), location,
        text(data, "code"), text(data, "details")));
  }

  void skipped(String input, String reason) {
    if (findings.stream().anyMatch(f -> f.code.equals("INPUT_SKIPPED") && f.affected.equals(input))) return;
    findings.add(new Finding("This file could not be included in the conversion.", input, "", "INPUT_SKIPPED", reason));
  }

  void failed(String error) {
    if (error != null && !error.isBlank())
      findings.add(new Finding("The conversion could not finish.", "", "", "CONVERSION_FAILED", error));
  }

  private static String text(JsonObject json, String key) {
    var value = json.get(key);
    return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
  }

  void show(JFrame owner) {
    List<Finding> rows = List.copyOf(findings);
    var dialog = new JDialog(owner, "Conversion Findings", true);
    var info = new JLabel(rows.isEmpty() ? "No conversion findings recorded."
        : rows.size() + (rows.size() == 1 ? " finding recorded." : " findings recorded."));
    var table = new JTable(new AbstractTableModel() {
      private final List<String> columns = List.of("What happened", "Affected message or input", "PDF and page");

      @Override public int getRowCount() { return rows.size(); }
      @Override public int getColumnCount() { return columns.size(); }
      @Override public String getColumnName(int column) { return columns.get(column); }
      @Override public Object getValueAt(int row, int column) {
        Finding finding = rows.get(row);
        return switch (column) {
          case 0 -> finding.summary;
          case 1 -> finding.affected;
          default -> finding.location;
        };
      }
    });
    table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    table.getColumnModel().getColumn(0).setPreferredWidth(380);
    var detail = new JTextArea(5, 60);
    detail.setEditable(false);
    detail.setLineWrap(true);
    detail.setWrapStyleWord(true);
    detail.setMargin(new java.awt.Insets(6, 8, 6, 8));
    table.getSelectionModel().addListSelectionListener(event -> {
      if (event.getValueIsAdjusting()) return;
      int row = table.getSelectedRow();
      detail.setText(row < 0 ? "" : technical(rows.get(row)));
      detail.setCaretPosition(0);
    });
    var technical = new JScrollPane(detail);
    technical.setBorder(BorderFactory.createTitledBorder("Technical description"));
    var split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(table), technical);
    split.setResizeWeight(0.65);
    var download = new JButton("Download…");
    download.addActionListener(event -> download(dialog, rows));
    var close = new JButton("Close");
    close.addActionListener(event -> dialog.dispose());
    var actions = new JPanel(new FlowLayout(FlowLayout.RIGHT));
    actions.add(download);
    actions.add(close);
    var panel = new JPanel(new BorderLayout(8, 8));
    panel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
    panel.add(info, BorderLayout.NORTH);
    panel.add(split, BorderLayout.CENTER);
    panel.add(actions, BorderLayout.SOUTH);
    panel.setPreferredSize(new Dimension(940, 530));
    dialog.setContentPane(panel);
    dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
    dialog.getRootPane().setDefaultButton(close);
    if (!rows.isEmpty()) table.setRowSelectionInterval(0, 0);
    dialog.pack();
    dialog.setLocationRelativeTo(owner);
    dialog.setVisible(true);
  }

  private static String technical(Finding finding) {
    return finding.code + "\n" + finding.details;
  }

  private static void download(JDialog owner, List<Finding> rows) {
    var chooser = new JFileChooser();
    chooser.setDialogTitle("Download conversion findings");
    chooser.setSelectedFile(new java.io.File("conversion-findings.txt"));
    if (chooser.showSaveDialog(owner) != JFileChooser.APPROVE_OPTION) return;
    Path path = chooser.getSelectedFile().toPath();
    if (!path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".txt"))
      path = path.resolveSibling(path.getFileName() + ".txt");
    if (Files.exists(path) && JOptionPane.showConfirmDialog(owner, "Replace the existing report?",
        "Download conversion findings", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
    try {
      Common.writeAtomically(path, temporary -> {
        try (var writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
          writer.write("Conversion Findings\n\n");
          if (rows.isEmpty()) writer.write("No conversion findings recorded.\n");
          for (Finding finding : rows) {
            writer.write(finding.summary + "\n");
            if (!finding.affected.isBlank()) writer.write(finding.affected + "\n");
            if (!finding.location.isBlank()) writer.write(finding.location + "\n");
            writer.write("Technical description\n" + technical(finding) + "\n\n");
          }
        }
      });
    } catch (Exception error) {
      JOptionPane.showMessageDialog(owner, "Could not save the conversion findings.\n" + error.getMessage(),
          "Download conversion findings", JOptionPane.ERROR_MESSAGE);
    }
  }
}
