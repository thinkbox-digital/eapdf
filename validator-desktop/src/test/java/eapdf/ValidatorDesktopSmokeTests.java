package eapdf;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Container;
import java.awt.FileDialog;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.text.StyleConstants;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/** Run on a real graphical desktop with -Deapdf.validator.uiTest=true. */
@EnabledIfSystemProperty(named = "eapdf.validator.uiTest", matches = "true")
class ValidatorDesktopSmokeTests {
  @org.junit.jupiter.api.io.TempDir Path temporary;
  @Test void windowValidatesARealFileAndStopsASecondRunWithoutLeavingWorkFiles() throws Exception {
    assertFalse(GraphicsEnvironment.isHeadless(), "A graphical desktop is required for this test");
    Set<Path> before = workspaces();
    AtomicReference<ValidatorGui> reference = new AtomicReference<>();
    AtomicReference<Consumer<FileDialog>> fileSelection = new AtomicReference<>();
    SwingUtilities.invokeAndWait(() -> {
      ValidatorGui gui = new ValidatorGui(new JavaValidatorEngine(), dialog -> {
        var selection = fileSelection.getAndSet(null);
        assertNotNull(selection, "Unexpected file dialog");
        selection.accept(dialog);
      });
      reference.set(gui);
      gui.show();
    });
    ValidatorGui gui = reference.get();
    JFrame frame = field(gui, "frame", JFrame.class);
    JTextField file = field(gui, "file", JTextField.class);
    JButton browse = field(gui, "browse", JButton.class);
    JButton validate = field(gui, "validate", JButton.class);
    JButton stop = field(gui, "stop", JButton.class);
    JButton save = field(gui, "save", JButton.class);
    JLabel status = field(gui, "status", JLabel.class);
    JToggleButton warnings = field(gui, "warnings", JToggleButton.class);
    JTable table = field(gui, "table", JTable.class);
    JTextPane specification = field(gui, "specification", JTextPane.class);
    JTextPane detail = field(gui, "detail", JTextPane.class);
    JTextField ruleFilter = field(gui, "ruleFilter", JTextField.class);
    try {
      SwingUtilities.invokeAndWait(() -> {
        file.setText(temporary.resolve("missing.pdf").toString());validate.doClick();
        assertEquals("Validation did not start.",status.getText());
        assertTrue(detail.getText().contains("cannot be read"));assertFalse(stop.isEnabled());
      });
      selectFile(fileSelection, frame, browse, FileDialog.LOAD, "Open PDF", "missing.pdf", null);
      assertEquals(temporary.resolve("missing.pdf").toString(), file.getText());
      assertEquals("Validation did not start.", status.getText());

      Path sample = Path.of("..", "examples", "eml", "eml_Agenda_and_timeline_slides_archive_1c.pdf").toAbsolutePath().normalize();
      selectFile(fileSelection, frame, browse, FileDialog.LOAD, "Open PDF", "missing.pdf", sample);
      await(() -> status.getText().startsWith("Result:"));
      SwingUtilities.invokeAndWait(() -> {
        assertTrue(status.getText().startsWith("Result: PASS"));
        assertTrue(status.getText().contains("PDF/A: PASS"));
        assertTrue(table.getRowCount() >= JavaValidation.RULES.size());
        assertEquals(4, table.getColumnCount());
        var screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        assertTrue(frame.getWidth() <= screen.width);
        assertEquals(Math.clamp(screen.height - 60, Math.min(650, screen.height), 1320), frame.getHeight());
        assertTrue(status.isShowing());
        assertTrue(status.isOpaque());
        assertTrue(SwingUtilities.convertPoint(status, 0, 0, frame).y < SwingUtilities.convertPoint(table, 0, 0, frame).y);
        for (var component : java.util.List.of(file, validate, stop, status, table,
            table.getTableHeader(), specification, detail, ruleFilter))
          assertEquals(ValidatorGui.GUI_FONT_SIZE, component.getFont().getSize2D(), component.getClass().getName());
        assertTrue(table.getRowHeight() > table.getFontMetrics(table.getFont()).getHeight());
        int embeddedRows = 0, embedded = -1;
        for (int row = 0; row < table.getRowCount(); row++) if ("EMBEDDED_STREAM".equals(table.getValueAt(row, 2))) { embeddedRows++; embedded = row; }
        assertEquals(1, embeddedRows);
        table.setRowSelectionInterval(embedded, embedded);
        var result = fieldUnchecked(gui, "result", ValidatorGui.Result.class);
        long occurrences = result.findings().stream().filter(f -> "EMBEDDED_STREAM".equals(f.code())).count();
        assertTrue(occurrences > 1);
        assertTrue(detail.getText().contains("Occurrences: " + occurrences));
        String finding = detail.getText();
        int expectedHeading = finding.indexOf("\nExpected\n") + 1;
        int foundHeading = finding.indexOf("\nFound\n") + 1;
        assertTrue(expectedHeading > 0 && foundHeading > expectedHeading);
        var document = detail.getStyledDocument();
        assertTrue(StyleConstants.isBold(document.getCharacterElement(expectedHeading).getAttributes()));
        assertTrue(StyleConstants.isBold(document.getCharacterElement(foundHeading).getAttributes()));
        assertFalse(StyleConstants.isBold(document.getCharacterElement(expectedHeading + "Expected\n".length()).getAttributes()));
        assertFalse(detail.isEditable());
        assertTrue(validate.isEnabled()); assertFalse(stop.isEnabled());
        table.getRowSorter().toggleSortOrder(1);
        int selected = -1;
        for (int row = 0; row < table.getRowCount(); row++) {
          if ("CATALOG_PIECEINFO".equals(table.getValueAt(row, 2))) { selected = row; break; }
        }
        assertTrue(selected >= 0);
        table.setRowSelectionInterval(selected, selected);
        assertTrue(specification.getText().contains("Section 9.1; printed page(s) 62; PDF page(s) 69"));
        assertEquals(JavaValidation.ruleNumber("CATALOG_PIECEINFO"), table.getValueAt(selected, 1));
        assertTrue(detail.getText().startsWith("Rule " + JavaValidation.ruleNumber("CATALOG_PIECEINFO")));
        assertTrue(detail.isShowing()); assertTrue(specification.isShowing());
      });
      await(() -> {
        var document = specification.getStyledDocument();
        for (int offset = 0; offset < document.getLength();) {
          var element = document.getCharacterElement(offset);
          var icon = StyleConstants.getIcon(element.getAttributes());
          if (icon != null) return icon.getIconWidth() > 0 && icon.getIconHeight() > 0;
          offset = element.getEndOffset();
        }
        return false;
      });
      SwingUtilities.invokeAndWait(() -> {
        assertTrue(specification.getText().contains("Printed page 62 / PDF page 69"));
        assertFalse(specification.getText().contains("SHALL NOT contain a PieceInfo"));
        int total = table.getRowCount();
        assertTrue(warnings.isShowing());
        warnings.doClick();
        assertTrue(warnings.isSelected());
        assertTrue(table.getRowCount() > 0 && table.getRowCount() < total);
        for (int row = 0; row < table.getRowCount(); row++) assertEquals("WARN", table.getValueAt(row, 0));
        warnings.doClick();
        assertEquals(total, table.getRowCount());
        ruleFilter.setText("CaTaLoG pieceinfo");
        assertTrue(table.getRowCount() > 0 && table.getRowCount() < total);
        assertEquals("CATALOG_PIECEINFO", table.getValueAt(0, 2));
        table.setRowSelectionInterval(0, 0);
        assertTrue(detail.getText().contains("CATALOG_PIECEINFO"));
        ruleFilter.setText("[no such rule]");
        assertEquals(0, table.getRowCount()); assertEquals("", detail.getText()); assertEquals("", specification.getText());
        ruleFilter.setText("");
        assertEquals(total, table.getRowCount());
        ruleFilter.setText("catalog pieceinfo");
        warnings.doClick();
        var escape = javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0);
        Object action = ruleFilter.getInputMap(javax.swing.JComponent.WHEN_FOCUSED).get(escape);
        assertNotNull(action);
        ruleFilter.getActionMap().get(action).actionPerformed(new java.awt.event.ActionEvent(ruleFilter, 0, "Escape"));
        assertEquals("", ruleFilter.getText());
        assertFalse(warnings.isSelected());
        assertEquals(total, table.getRowCount());
        assertNotNull(frame.getRootPane().getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW).get(escape));
        assertNotNull(table.getInputMap(javax.swing.JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).get(escape));
        ruleFilter.setText("eapdf");
        for (int row = 0; row < table.getRowCount(); row++) if ("EAPDF_REV".equals(table.getValueAt(row, 2))) {
          assertTrue(table.getValueAt(row, 3).toString().contains("XMP integer 2024"));
          table.setRowSelectionInterval(row, row);
        }
        ruleFilter.setText("ASSET_NUMBERMESSAGES_MATCH_RENDERED");
        assertEquals(1, table.getRowCount()); table.setRowSelectionInterval(0, 0);
        assertTrue(specification.getText().contains("This rule checks:"));
        assertTrue(specification.getText().contains("particular source-asset occurrence"));
        assertTrue(specification.getText().contains("Linked source context"));
        assertTrue(detail.getText().contains("Rendered messages"));
        assertTrue(detail.getText().contains("Declared"));
      });
      SwingUtilities.invokeAndWait(() -> {
        ruleFilter.setText("");
        for (int row = 0; row < table.getRowCount(); row++) if ("ASSET_NUMBERMESSAGES_MATCH_RENDERED".equals(table.getValueAt(row, 2))) {
          table.setRowSelectionInterval(row, row); table.scrollRectToVisible(table.getCellRect(row, 0, true)); break;
        }
        assertTrue(fieldUnchecked(gui, "browse", JButton.class).getLocationOnScreen().y >= file.getLocationOnScreen().y - 4);
        assertNotNull(validate.getIcon());
      });
      selectFile(fileSelection, frame, save, FileDialog.SAVE, "Save Report", "validation-report.json", null);
      Path savedReport=temporary.resolve("desktop-report.json");
      assertFalse(Files.exists(savedReport));
      selectFile(fileSelection, frame, save, FileDialog.SAVE, "Save Report", "validation-report.json",
          temporary.resolve("desktop-report"));
      assertTrue(Files.isRegularFile(savedReport));
      assertEquals("PASS",ValidatorGui.Result.parse(Files.readString(savedReport)).status());
      Path conversionReport = temporary.resolve("conversion-report.txt");
      checkConversionFindingsDownload(gui, frame, fileSelection, conversionReport);
      assertTrue(Files.readString(conversionReport).contains(sample.getFileName().toString()));
      String evidence=System.getProperty("eapdf.ui.evidence");
      if(evidence!=null){Path retained=Files.createDirectories(Path.of(evidence));Files.copy(savedReport,retained.resolve("desktop-report.json"),java.nio.file.StandardCopyOption.REPLACE_EXISTING);}

      Path screenshot = Path.of(System.getProperty("java.io.tmpdir"), "eapdf-validator-native", "window.png");
      Files.createDirectories(screenshot.getParent());
      BufferedImage picture = new BufferedImage(frame.getWidth(), frame.getHeight(), BufferedImage.TYPE_INT_RGB);
      SwingUtilities.invokeAndWait(() -> {
        var graphics = picture.createGraphics();
        try { frame.printAll(graphics); } finally { graphics.dispose(); }
      });
      ImageIO.write(picture, "png", screenshot.toFile());
      SwingUtilities.invokeAndWait(() -> {
        ruleFilter.setText("");
        file.setText(sample.toString()); validate.doClick();
      });
      Object engine = field(gui, "engine", Object.class);
      @SuppressWarnings("unchecked") AtomicReference<Object> run = field(engine, "current", AtomicReference.class);
      await(() -> {
        try { Process process = field(run.get(), "process", Process.class); return process != null && process.isAlive(); }
        catch (Exception error) { throw new IllegalStateException(error); }
      });
      SwingUtilities.invokeAndWait(stop::doClick);
      await(() -> status.getText().startsWith("Result: INCOMPLETE"));
      SwingUtilities.invokeAndWait(() -> {
        assertTrue(table.getRowCount() > 0); assertTrue(validate.isEnabled());
        var stopped = fieldUnchecked(gui, "result", ValidatorGui.Result.class);
        assertEquals("INCOMPLETE", stopped.status());
        assertTrue(stopped.findings().stream().anyMatch(f -> "VALIDATION_INCOMPLETE".equals(f.code())));
        frame.dispatchEvent(new java.awt.event.WindowEvent(frame, java.awt.event.WindowEvent.WINDOW_CLOSING));
      });
      assertEquals(before, workspaces(), "The validation worker must remove its own temporary workspace");
    } finally { SwingUtilities.invokeAndWait(frame::dispose); }
  }

  private static void checkConversionFindingsDownload(ValidatorGui gui, JFrame frame,
      AtomicReference<Consumer<FileDialog>> fileSelection, Path report) throws Exception {
    JButton conversionButton = field(gui, "conversionButton", JButton.class);
    SwingUtilities.invokeAndWait(() -> {
      var timer = new Timer(100, event -> {
        for (var window : frame.getOwnedWindows()) {
          if (!(window instanceof JDialog findings) || !findings.isShowing()) continue;
          ((Timer) event.getSource()).stop();
          try {
            fileSelection.set(dialog -> {
              assertSame(findings, dialog.getOwner());
              assertEquals(FileDialog.SAVE, dialog.getMode());
              assertEquals("conversion-findings.txt", dialog.getFile());
              dialog.setDirectory(report.getParent().toString());
              dialog.setFile("conversion-report");
            });
            findDownloadButton(findings).doClick();
          } finally {
            findings.dispose();
          }
        }
      });
      timer.setRepeats(false);
      timer.start();
      try { conversionButton.doClick(); }
      finally { timer.stop(); }
    });
  }

  private static JButton findDownloadButton(Container container) {
    for (var component : container.getComponents()) {
      if (component instanceof JButton button && "Download report…".equals(button.getText())) return button;
      if (component instanceof Container child) {
        JButton button = findDownloadButton(child);
        if (button != null) return button;
      }
    }
    return null;
  }

  private static void selectFile(AtomicReference<Consumer<FileDialog>> fileSelection, JFrame owner, JButton action,
                                 int mode, String title, String initialName, Path selection) throws Exception {
    SwingUtilities.invokeAndWait(() -> {
      fileSelection.set(dialog -> {
        assertSame(owner, dialog.getOwner());
        assertTrue(dialog.isModal());
        assertEquals(mode, dialog.getMode());
        assertEquals(title, dialog.getTitle());
        assertFalse(dialog.isMultipleMode());
        assertEquals(initialName, dialog.getFile());
        if (selection != null) dialog.setDirectory(selection.getParent().toString());
        dialog.setFile(selection == null ? null : selection.getFileName().toString());
      });
      action.doClick();
      assertNull(fileSelection.get(), "The requested native file dialog should be created");
    });
  }

  private static <T> T field(Object object, String name, Class<T> type) throws Exception {
    var field = object.getClass().getDeclaredField(name); field.setAccessible(true); return type.cast(field.get(object));
  }
  private static <T> T fieldUnchecked(Object object, String name, Class<T> type) {
    try { return field(object, name, type); }
    catch (Exception error) { throw new AssertionError(error); }
  }
  private static void await(BooleanSupplier condition) throws Exception {
    long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(45);
    while (System.nanoTime() < deadline) {
      AtomicReference<Boolean> ready = new AtomicReference<>();
      SwingUtilities.invokeAndWait(() -> ready.set(condition.getAsBoolean()));
      if (ready.get()) return;
      Thread.sleep(100);
    }
    fail("The desktop validation action did not finish");
  }
  private static Set<Path> workspaces() throws Exception {
    try (var paths = Files.list(Path.of(System.getProperty("java.io.tmpdir")))) {
      return paths.filter(path -> path.getFileName().toString().startsWith("eapdf-validator-")
          && !Set.of("eapdf-validator-native", "eapdf-validator-build", "eapdf-validator-desktop-build").contains(path.getFileName().toString())).collect(Collectors.toSet());
    }
  }
}
