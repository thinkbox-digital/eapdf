package eapdf;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Captures conversion warnings and errors for one PDF and writes its log sidecar. */
final class PerFileLog implements AutoCloseable {
  private static final Object INSTALL_LOCK = new Object();
  private static final InheritableThreadLocal<PerFileLog> ACTIVE = new InheritableThreadLocal<>();
  private static volatile boolean installed;

  private static final int MAX_SUMMARY_KEYS = 128;
  private static final java.util.regex.Pattern URI_IN_LOG = java.util.regex.Pattern.compile("(?i)\\b(?:https?|file|gmail|mailto):\\S+");
  private final Path pdfOut;
  private final Path logPath;
  private final StringBuilder pendingLine = new StringBuilder();
  private final Date generatedAt = new Date();
  private final Map<String, Integer> warningCounts = new LinkedHashMap<>();
  private final Map<String, Integer> errorCounts = new LinkedHashMap<>();
  private final Set<UUID> blockedAssets = new HashSet<>();
  private long blockedAssetEncounters;

  static PerFileLog begin(Path pdfOut) {
    ensureInstalled();
    return new PerFileLog(pdfOut);
  }

  @FunctionalInterface
  interface Conversion {
    void run() throws Exception;
  }

  static void capture(Path pdfOut, Conversion conversion) throws Exception {
    try (PerFileLog capture = begin(pdfOut)) {
      try {
        conversion.run();
      } catch (Exception failure) {
        if (!(failure instanceof InterruptedException || failure instanceof java.util.concurrent.CancellationException)
            && !Thread.currentThread().isInterrupted()) {
          capture.recordFailure(failure);
        }
        throw failure;
      }
    }
  }

  private static void ensureInstalled() {
    if (installed) return;
    synchronized (INSTALL_LOCK) {
      if (installed) return;
      PrintStream originalOut = System.out;
      PrintStream originalErr = System.err;
      System.setOut(new PrintStream(new TeeLoggingOutputStream(originalOut), true, StandardCharsets.UTF_8));
      System.setErr(new PrintStream(new TeeLoggingOutputStream(originalErr), true, StandardCharsets.UTF_8));
      installed = true;
    }
  }

  private PerFileLog(Path pdfOut) {
    this.pdfOut = pdfOut;
    Path parent = pdfOut.getParent() == null ? Paths.get("out") : pdfOut.getParent();
    Path logsDir = parent.resolve("logs");
    String filename = pdfOut.getFileName() == null ? "output.log" : pdfOut.getFileName().toString().replaceFirst("(?i)\\.pdf$", "") + ".log";
    this.logPath = logsDir.resolve(filename);
    ACTIVE.set(this);
  }

  void append(String text) {
    if (text == null || text.isEmpty()) return;
    synchronized (this) {
      pendingLine.append(text);
      int newline;
      while ((newline = indexOfLineBreak(pendingLine)) >= 0) {
        String line = pendingLine.substring(0, newline);
        int consume = newline;
        if (newline < pendingLine.length() && pendingLine.charAt(newline) == '\r') consume++;
        if (consume < pendingLine.length() && pendingLine.charAt(consume) == '\n') consume++;
        else if (newline < pendingLine.length() && pendingLine.charAt(newline) == '\n') consume++;
        pendingLine.delete(0, consume);
        recordLine(line);
      }
    }
  }

  private void recordBlockedAsset(String url) {
    synchronized (this) {
      blockedAssetEncounters++;
      if (blockedAssets.size() < MAX_SUMMARY_KEYS) {
        blockedAssets.add(UUID.nameUUIDFromBytes(url.getBytes(StandardCharsets.UTF_8)));
      }
    }
  }

  private synchronized void recordFailure(Exception failure) {
    String message = failure.getMessage();
    recordLine("error: " + failure.getClass().getSimpleName()
        + (message == null || message.isBlank() ? "" : ": " + message));
  }

  @Override
  public void close() {
    ACTIVE.remove();
    try {
      synchronized (this) {
        if (pendingLine.length() > 0) recordLine(pendingLine.toString());
        if (warningCounts.isEmpty() && errorCounts.isEmpty() && blockedAssetEncounters == 0) return;
        Files.createDirectories(logPath.getParent());
        Common.writeAtomically(logPath, temporary -> Files.writeString(temporary, renderSummary(), StandardCharsets.UTF_8));
      }
    } catch (Exception error) {
      System.err.println("Unable to write conversion summary: " + error.getClass().getSimpleName());
    }
  }

  private static int indexOfLineBreak(StringBuilder sb) {
    for (int i = 0; i < sb.length(); i++) {
      char ch = sb.charAt(i);
      if (ch == '\n' || ch == '\r') return i;
    }
    return -1;
  }

  private static boolean shouldSkipLogLine(String line) {
    String value = line == null ? "" : line.trim();
    if (value.isEmpty()) return false;
    if (value.startsWith("com.openhtmltopdf.") && value.contains(" INFO::")) return true;
    if (value.startsWith("com.openhtmltopdf.css-parse") && value.contains(" WARNING::")) return true;
    return value.startsWith("ERROR StatusLogger Log4j2 could not find a logging implementation.");
  }

  private void recordLine(String line) {
    String value = line == null ? "" : line.trim();
    if (value.isEmpty() || shouldSkipLogLine(value)) return;
    LogSummaryEntry entry = summarizeLogLine(value);
    if (entry == null) return;
    Map<String, Integer> target = entry.error ? errorCounts : warningCounts;
    String key = target.size() < MAX_SUMMARY_KEYS || target.containsKey(entry.message)
        ? entry.message : "Additional messages";
    target.merge(key, 1, Integer::sum);
  }

  private String renderSummary() {
    int warningTotal = totalCount(warningCounts);
    int errorTotal = totalCount(errorCounts);
    StringBuilder out = new StringBuilder();
    out.append("Generated: ").append(generatedAt).append(System.lineSeparator()).append(System.lineSeparator());
    out.append("Warnings recorded: ").append(warningTotal).append(System.lineSeparator());
    out.append("Errors recorded: ").append(errorTotal).append(System.lineSeparator());
    out.append("Blocked remote asset encounters: ").append(blockedAssetEncounters).append(System.lineSeparator());
    out.append("Distinct blocked remote assets tracked: ").append(blockedAssets.size()).append(System.lineSeparator());

    if (!warningCounts.isEmpty()) appendCountSection(out, "Warning Summary", warningCounts);
    if (!errorCounts.isEmpty()) appendCountSection(out, "Error Summary", errorCounts);
    return out.toString();
  }

  private static void appendCountSection(StringBuilder out, String title, Map<String, Integer> counts) {
    out.append(System.lineSeparator()).append(title).append(System.lineSeparator());
    for (Map.Entry<String, Integer> entry : counts.entrySet()) {
      out.append("- ").append(entry.getValue()).append("x ").append(entry.getKey()).append(System.lineSeparator());
    }
  }

  private static int totalCount(Map<String, Integer> counts) {
    int total = 0;
    for (int value : counts.values()) total += value;
    return total;
  }

  private static LogSummaryEntry summarizeLogLine(String line) {
    String value = Common.nz(line).trim();
    if (value.isEmpty() || value.startsWith("[debug]")) return null;

    String extracted = extractSeverityMessage(value, "SEVERE::");
    if (extracted != null) return new LogSummaryEntry(true, extracted);

    extracted = extractSeverityMessage(value, "ERROR::");
    if (extracted != null) return new LogSummaryEntry(true, extracted);

    extracted = extractSeverityMessage(value, "SEVERE:");
    if (extracted != null) return new LogSummaryEntry(true, extracted);

    extracted = extractSeverityMessage(value, "ERROR:");
    if (extracted != null) return new LogSummaryEntry(true, extracted);

    extracted = extractSeverityMessage(value, "WARNING::");
    if (extracted != null) return new LogSummaryEntry(false, extracted);

    extracted = extractSeverityMessage(value, "WARN::");
    if (extracted != null) return new LogSummaryEntry(false, extracted);

    extracted = extractSeverityMessage(value, "WARNING:");
    if (extracted != null) return new LogSummaryEntry(false, extracted);

    extracted = extractSeverityMessage(value, "WARN:");
    if (extracted != null) return new LogSummaryEntry(false, extracted);

    String upper = value.toUpperCase(Locale.ROOT);
    if (upper.startsWith("ERROR ")) return new LogSummaryEntry(true, summarizeValue(value.substring("ERROR ".length())));
    if (upper.startsWith("WARN ")) return new LogSummaryEntry(false, summarizeValue(value.substring("WARN ".length())));
    if (upper.startsWith("EXCEPTION IN THREAD")) return new LogSummaryEntry(true, summarizeValue(value));
    return null;
  }

  private static String extractSeverityMessage(String line, String token) {
    String upper = line.toUpperCase(Locale.ROOT);
    String upperToken = token.toUpperCase(Locale.ROOT);
    int idx = upper.indexOf(upperToken);
    if (idx < 0) return null;
    return summarizeValue(line.substring(idx + token.length()));
  }

  private static String summarizeValue(String value) {
    String out = redactUris(value).replaceAll("\\s+", " ").trim();
    return out.length() > 240 ? out.substring(0, 237) + "..." : out;
  }

  static String redactUris(String value) {
    return URI_IN_LOG.matcher(Common.nz(value)).replaceAll("[URI]");
  }

  private static final class LogSummaryEntry {
    final boolean error;
    final String message;

    LogSummaryEntry(boolean error, String message) {
      this.error = error;
      this.message = message;
    }
  }

  static Path currentOutput() {
    PerFileLog capture = ACTIVE.get();
    return capture == null ? null : capture.pdfOut;
  }

  static void recordBlockedRemoteAsset(String url) {
    PerFileLog capture = ACTIVE.get();
    if (capture != null) capture.recordBlockedAsset(url);
  }

  private static final class TeeLoggingOutputStream extends OutputStream {
    final PrintStream delegate;

    TeeLoggingOutputStream(PrintStream delegate) {
      this.delegate = delegate;
    }

    @Override
    public void write(int b) throws IOException {
      delegate.write(b);
      PerFileLog capture = ACTIVE.get();
      if (capture != null) capture.append(new String(new byte[]{(byte)b}, StandardCharsets.UTF_8));
    }

    @Override
    public void write(byte[] b, int off, int len) throws IOException {
      delegate.write(b, off, len);
      PerFileLog capture = ACTIVE.get();
      if (capture != null && len > 0) {
        capture.append(new String(b, off, len, StandardCharsets.UTF_8));
      }
    }

    @Override
    public void flush() throws IOException {
      delegate.flush();
    }
  }
}
