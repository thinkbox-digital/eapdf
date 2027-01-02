package eapdf.dialog;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

/** Invokes KDE's file and folder picker from the desktop apps. */
public final class KdeFileDialog {
  public enum Mode {
    OPEN("--getopenfilename"), SAVE("--getsavefilename"), DIRECTORY("--getexistingdirectory");

    private final String option;

    Mode(String option) { this.option = option; }
  }

  private KdeFileDialog() { }

  public static boolean isKdeSession() {
    if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("linux")) return false;
    if ("true".equalsIgnoreCase(System.getenv("KDE_FULL_SESSION"))) return true;
    for (String key : List.of("XDG_CURRENT_DESKTOP", "XDG_SESSION_DESKTOP", "DESKTOP_SESSION")) {
      String value = System.getenv(key);
      if (value == null) continue;
      for (String name : value.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
        if (name.equals("kde") || name.equals("plasma") || name.equals("plasmawayland")) return true;
      }
    }
    return false;
  }

  /** Returns the selected local path, or null if the dialog is canceled. Call off the UI thread. */
  public static Path choose(String title, Path initial, Mode mode, String filter) throws IOException, InterruptedException {
    var command = new ArrayList<>(List.of("kdialog", "--title", title, mode.option,
        initial == null ? "" : initial.toAbsolutePath().toString()));
    if (mode != Mode.DIRECTORY && filter != null) command.add(filter);

    Process process;
    try {
      process = new ProcessBuilder(command).start();
    } catch (IOException error) {
      throw new IOException("Could not start the KDE file picker. Check that KDialog is installed and on PATH.", error);
    }

    try (var input = process.getInputStream(); var errors = process.getErrorStream(); var output = process.getOutputStream()) {
      output.close();
      var selected = new FutureTask<>(input::readAllBytes);
      var diagnostics = new FutureTask<>(() -> {
        byte[] prefix = errors.readNBytes(4096);
        errors.transferTo(OutputStream.nullOutputStream());
        return new String(prefix, StandardCharsets.UTF_8).strip();
      });
      Thread.ofVirtual().start(selected);
      Thread.ofVirtual().start(diagnostics);
      int status = process.waitFor();
      String detail = diagnostics.get();
      String diagnostic = detail.toLowerCase(Locale.ROOT);
      if (status == 1 && !diagnostic.contains("could not connect to display")
          && !diagnostic.contains("could not load the qt platform plugin") && !diagnostic.contains("unknown option")) return null;
      if (status != 0) throw new IOException("The KDE file picker exited with status " + status
          + (detail.isEmpty() ? "." : ". " + detail));

      String path = new String(selected.get(), StandardCharsets.UTF_8);
      if (path.endsWith("\n")) path = path.substring(0, path.length() - 1);
      try {
        Path result = Path.of(path);
        if (result.isAbsolute()) return result;
      } catch (InvalidPathException error) {
        throw new IOException("The KDE file picker returned an invalid path.", error);
      }
      throw new IOException("The KDE file picker did not return a local path.");
    } catch (ExecutionException error) {
      throw new IOException("Could not read the selected path from the KDE file picker.", error.getCause());
    } finally {
      if (process.isAlive()) process.destroyForcibly();
    }
  }
}
