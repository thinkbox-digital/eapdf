package eapdf;

import eapdf.dialog.KdeFileDialog;
import java.awt.FileDialog;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;

/** The system folder pickers for platforms where AWT has no public folder selection mode. */
final class NativeFolderDialog {
  private static final String OS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
  private static final String MAC_FOLDER_MODE = "apple.awt.fileDialogForDirectories";
  private static final String WINDOWS_PICKER = """
      $ErrorActionPreference = 'Stop'
      [Console]::OutputEncoding = New-Object System.Text.UTF8Encoding($false)
      try {
        Add-Type -AssemblyName System.Windows.Forms
        $dialog = New-Object System.Windows.Forms.FolderBrowserDialog
        try {
          $dialog.Description = $env:EAPDF_FOLDER_TITLE
          $dialog.SelectedPath = $env:EAPDF_FOLDER_START
          $dialog.ShowNewFolderButton = $true
          if ($dialog.ShowDialog() -ne [System.Windows.Forms.DialogResult]::OK) { exit 1 }
          [Console]::Write($dialog.SelectedPath)
        } finally {
          $dialog.Dispose()
        }
      } catch {
        [Console]::Error.WriteLine($_.Exception.Message)
        exit 2
      }
      """;

  private NativeFolderDialog() { }

  static boolean requiresWorker() {
    return !OS.startsWith("mac");
  }

  static Path choose(JFrame owner, String title, Path initialDirectory) throws IOException, InterruptedException {
    if (OS.startsWith("mac")) return chooseMac(owner, title, initialDirectory);
    if (OS.startsWith("win")) return chooseWindows(title, initialDirectory);
    if (OS.startsWith("linux")) return chooseLinux(title, initialDirectory);
    throw new IOException("There is no system folder picker for " + System.getProperty("os.name") + ".");
  }

  private static Path chooseMac(JFrame owner, String title, Path initialDirectory) throws IOException, InterruptedException {
    if (SwingUtilities.isEventDispatchThread()) return showMacDialog(owner, title, initialDirectory);
    var selected = new AtomicReference<Path>();
    try {
      SwingUtilities.invokeAndWait(() -> selected.set(showMacDialog(owner, title, initialDirectory)));
      return selected.get();
    } catch (InvocationTargetException failure) {
      throw new IOException("Could not show the macOS folder picker.", failure.getCause());
    }
  }

  private static Path showMacDialog(JFrame owner, String title, Path initialDirectory) {
    var dialog = new FileDialog(owner, title, FileDialog.LOAD);
    String priorMode = System.setProperty(MAC_FOLDER_MODE, "true");
    try {
      if (initialDirectory != null) dialog.setDirectory(initialDirectory.toString());
      dialog.setVisible(true);
      var selected = dialog.getFiles();
      return selected.length == 0 ? null : selected[0].toPath();
    } finally {
      if (priorMode == null) System.clearProperty(MAC_FOLDER_MODE);
      else System.setProperty(MAC_FOLDER_MODE, priorMode);
      dialog.dispose();
    }
  }

  private static Path chooseWindows(String title, Path initialDirectory) throws IOException, InterruptedException {
    String script = Base64.getEncoder().encodeToString(WINDOWS_PICKER.getBytes(StandardCharsets.UTF_16LE));
    String systemRoot = System.getenv("SystemRoot");
    if (systemRoot == null || systemRoot.isBlank()) throw new IOException("Windows did not provide its system directory.");
    Path powershell = Path.of(systemRoot, "System32", "WindowsPowerShell", "v1.0", "powershell.exe");
    var command = new ProcessBuilder(powershell.toString(), "-NoLogo", "-NoProfile", "-NonInteractive", "-STA",
        "-WindowStyle", "Hidden", "-EncodedCommand", script);
    command.environment().put("EAPDF_FOLDER_TITLE", title);
    command.environment().put("EAPDF_FOLDER_START", Objects.toString(initialDirectory, ""));
    String selected = show(command, "Windows PowerShell", false);
    return selected == null ? null : directory(selected, "Windows PowerShell");
  }

  private static Path chooseLinux(String title, Path initialDirectory) throws IOException, InterruptedException {
    if (KdeFileDialog.isKdeSession()) {
      return KdeFileDialog.choose(title, initialDirectory, KdeFileDialog.Mode.DIRECTORY, null);
    }
    Path zenity = zenityExecutable();
    if (zenity == null) {
      try {
        return KdeFileDialog.choose(title, initialDirectory, KdeFileDialog.Mode.DIRECTORY, null);
      } catch (IOException failure) {
        throw new IOException("Install Zenity or KDialog to open the system folder picker.\n" + failure.getMessage(), failure);
      }
    }
    String start = initialDirectory == null ? "" : initialDirectory.toAbsolutePath().toString();
    if (!start.isEmpty() && !start.endsWith("/")) start += "/";
    var command = new ProcessBuilder(zenity.toString(), "--file-selection", "--directory", "--title=" + title, "--filename=" + start);
    String selected;
    try {
      selected = show(command, "Zenity", true);
    } catch (IOException failure) {
      throw new IOException("Could not open the system folder picker. Make sure Zenity is installed and a graphical session is available.\n"
          + failure.getMessage(), failure);
    }
    if (selected == null) return null;
    // Zenity adds one line terminator. Preserve whitespace in the selected folder name.
    if (selected.endsWith("\n")) selected = selected.substring(0, selected.length() - 1);
    return directory(selected, "Zenity");
  }

  private static Path zenityExecutable() {
    for (String directory : System.getenv().getOrDefault("PATH", "/usr/bin:/bin").split(":")) {
      if (directory.isEmpty()) continue;
      Path candidate = Path.of(directory, "zenity");
      if (Files.isRegularFile(candidate) && Files.isExecutable(candidate)) return candidate.toAbsolutePath();
    }
    return null;
  }

  private static String show(ProcessBuilder command, String picker, boolean linux) throws IOException, InterruptedException {
    Process process;
    try {
      process = command.start();
    } catch (IOException failure) {
      throw new IOException("Could not start " + picker + ". " + failure.getMessage(), failure);
    }
    try (var input = process.getInputStream(); var errors = process.getErrorStream()) {
      var selection = new FutureTask<>(input::readAllBytes);
      var diagnostics = new FutureTask<>(() -> readDiagnostics(errors));
      try {
        process.getOutputStream().close();
        Thread.ofVirtual().start(selection);
        Thread.ofVirtual().start(diagnostics);
        int status = process.waitFor();
        String detail = new String(diagnostics.get(), StandardCharsets.UTF_8).strip();
        if (status == 0) return new String(selection.get(), StandardCharsets.UTF_8);
        if (status == 1 && (!linux || !unavailableDisplay(detail))) return null;
        throw new IOException(picker + " exited with status " + status + (detail.isEmpty() ? "." : ". " + detail));
      } finally {
        if (process.isAlive()) process.destroyForcibly();
      }
    } catch (ExecutionException failure) {
      throw new IOException("Could not read the response from " + picker + ".", failure.getCause());
    }
  }

  private static byte[] readDiagnostics(InputStream errors) throws IOException {
    byte[] detail = errors.readNBytes(4096);
    errors.transferTo(OutputStream.nullOutputStream());
    return detail;
  }

  private static boolean unavailableDisplay(String detail) {
    // GTK can log warnings even on cancellation. Distinguish a display or startup failure.
    String diagnostic = detail.toLowerCase(Locale.ROOT);
    return diagnostic.contains("cannot open display") || diagnostic.contains("unknown option")
        || diagnostic.contains("failed to create wl_display");
  }

  private static Path directory(String value, String picker) throws IOException {
    try {
      Path directory = Path.of(value);
      if (directory.isAbsolute() && Files.isDirectory(directory)) return directory;
    } catch (InvalidPathException failure) {
      throw new IOException(picker + " returned an invalid path.", failure);
    }
    throw new IOException(picker + " did not return a local folder.");
  }
}
