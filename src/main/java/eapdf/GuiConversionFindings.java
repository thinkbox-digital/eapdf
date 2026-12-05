package eapdf;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import eapdf.findings.ConversionWarningText;
import eapdf.findings.FindingsWindow;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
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
    String code = text(data, "code");
    String technical = text(data, "details");
    findings.add(new Finding(ConversionWarningText.summary(code, technical), text(data, "label"), location,
        code, technical));
  }

  void skipped(String input, String reason) {
    if (findings.stream().anyMatch(f -> f.code.equals("INPUT_SKIPPED") && f.affected.equals(input))) return;
    findings.add(new Finding(ConversionWarningText.summary("INPUT_SKIPPED", reason), input, "", "INPUT_SKIPPED", reason));
  }

  void failed(String error) {
    if (error != null && !error.isBlank())
      findings.add(new Finding("The conversion could not finish.", "", "", "CONVERSION_FAILED", error));
  }

  private static String text(JsonObject json, String key) {
    var value = json.get(key);
    return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
  }

  void operational(ConversionWarningText.Warning warning, String technical) {
    if (findings.stream().anyMatch(finding -> finding.code.equals(warning.code()) && finding.details.equals(technical))) return;
    findings.add(new Finding(warning.plain(), "", "", warning.code(), technical));
  }

  void show(JFrame owner) {
    List<Finding> rows = List.copyOf(findings);
    var table = new AbstractTableModel() {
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
    };
    String description = rows.isEmpty() ? "No conversion findings recorded."
        : rows.size() + (rows.size() == 1 ? " finding recorded." : " findings recorded.");
    FindingsWindow.show(owner, description, table, row -> technical(rows.get(row)), dialog -> download(dialog, rows));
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
