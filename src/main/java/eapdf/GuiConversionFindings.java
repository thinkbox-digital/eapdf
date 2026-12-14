package eapdf;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import eapdf.dialog.KdeFileDialog;
import eapdf.dialog.KdeSwingDialog;
import eapdf.findings.ConversionWarningText;
import eapdf.findings.FindingsReport;
import eapdf.findings.FindingsReport.Location;
import eapdf.findings.FindingsReport.Row;
import eapdf.findings.FindingsWindow;
import java.awt.FileDialog;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JOptionPane;

/** Conversion findings for the current Creator run. */
final class GuiConversionFindings {
  private static final String DOWNLOAD_TITLE = "Download conversion findings";
  private static final String DOWNLOAD_NAME = "conversion-findings.txt";
  private final List<Row> findings = new ArrayList<>();

  void clear() { findings.clear(); }

  void read(String line) {
    var data = JsonParser.parseString(line.substring(PdfConversionFindings.GUI_PREFIX.length())).getAsJsonObject();
    String code = text(data, "code");
    String technical = text(data, "details");
    String label = text(data, "label");
    String filename = "INPUT_SKIPPED".equals(code) ? label : text(data, "filename");
    int page = data.has("page") ? data.get("page").getAsInt() : 0;
    var location = new Location(text(data, "pdf"), text(data, "mail_guid"), text(data, "collection_key"),
        page, filename, label);
    findings.add(new Row(location, code, ConversionWarningText.summary(code, technical), technical));
  }

  void skipped(String input, String reason) {
    if (findings.stream().anyMatch(f -> f.code().equals("INPUT_SKIPPED") && f.location().filename().equals(input))) return;
    findings.add(new Row(new Location("", "", "", 0, input, ""), "INPUT_SKIPPED",
        ConversionWarningText.summary("INPUT_SKIPPED", reason), reason));
  }

  void failed(String error) {
    if (error != null && !error.isBlank())
      findings.add(new Row(new Location("", "", "", 0, "", ""), "CONVERSION_FAILED",
          "The conversion could not finish.", error));
  }

  private static String text(JsonObject json, String key) {
    var value = json.get(key);
    return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
  }

  void operational(ConversionWarningText.Warning warning, String technical) {
    if (findings.stream().anyMatch(finding -> finding.code().equals(warning.code()) && finding.details().equals(technical))) return;
    findings.add(new Row(new Location("", "", "", 0, "", ""), warning.code(), warning.plain(), technical));
  }

  void show(JFrame owner) {
    List<Row> rows = List.copyOf(findings);
    var documents = rows.stream().map(row -> row.location().document()).filter(name -> !name.isBlank())
        .distinct().limit(2).toList();
    String filename = documents.size() == 1 ? documents.getFirst() : "";
    FindingsWindow.show(owner, filename, rows.isEmpty() ? "No conversion findings recorded." : "",
        rows.size(), rows, dialog -> download(dialog, rows));
  }

  private static void download(JDialog owner, List<Row> rows) {
    Path path;
    try { path = chooseDownload(owner); }
    catch (IOException error) {
      JOptionPane.showMessageDialog(owner, error.getMessage(), DOWNLOAD_TITLE, JOptionPane.ERROR_MESSAGE);
      return;
    }
    if (path == null) return;
    if (!path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".txt"))
      path = path.resolveSibling(path.getFileName() + ".txt");
    if (Files.exists(path) && JOptionPane.showConfirmDialog(owner, "Replace the existing report?",
        DOWNLOAD_TITLE, JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
    try {
      Common.writeAtomically(path, temporary -> {
        try (var writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
          writer.write("Conversion Findings\n\n");
          if (rows.isEmpty()) writer.write("No conversion findings recorded.\n");
          for (Row finding : rows) FindingsReport.writeRow(writer, finding);
        }
      });
    } catch (Exception error) {
      JOptionPane.showMessageDialog(owner, "Could not save the conversion findings.\n" + error.getMessage(),
          DOWNLOAD_TITLE, JOptionPane.ERROR_MESSAGE);
    }
  }

  private static Path chooseDownload(JDialog owner) throws IOException {
    if (KdeFileDialog.isKdeSession()) {
      return KdeSwingDialog.choose(owner, DOWNLOAD_TITLE, Path.of(DOWNLOAD_NAME), KdeFileDialog.Mode.SAVE, null);
    }
    var dialog = new FileDialog(owner, DOWNLOAD_TITLE, FileDialog.SAVE);
    try {
      dialog.setFile(DOWNLOAD_NAME);
      dialog.setVisible(true);
      String selected = dialog.getFile();
      return selected == null || selected.isEmpty() ? null : new File(dialog.getDirectory(), selected).toPath();
    } finally {
      dialog.dispose();
    }
  }
}
