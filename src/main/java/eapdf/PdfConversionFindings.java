package eapdf;

import com.google.gson.JsonObject;
import eapdf.findings.ConversionWarningText;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionGoTo;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination;

/** Conversion history that travels with the PDF. Page numbers are one-based physical indices. */
final class PdfConversionFindings {
  static final String NAMESPACE = "https://thinkbox.digital/ns/eapdf/conversion/1.0/";
  private static final String LINK_BASE = "https://eapdf.invalid/conversion-page/";
  static final String SUMMARY_STYLES = """
      .finding { margin: 0 0 6px; }
      .finding-group { margin: 0 0 10px; }
      .finding-members { margin: 4px 0 0 14px; }
      .finding-details { margin: 3px 0 0; padding-left: 18px; }
      """;
  private static final String DIVIDER = " | ";
  private static final int MAX_DETAILS = 1600;
  static final String GUI_PREFIX = "[conversion-finding] ";

  record Finding(String code, String messageGuid, String label, String details,
                 String effect, String action, int page, String collectionKey) {
    Finding(String code, String messageGuid, String label, String details, String effect, String action, int page) {
      this(code, messageGuid, label, details, effect, action, page, "");
    }

    Finding atCollectionKey(Map<String, String> keys) {
      return new Finding(code, messageGuid, label, details, effect, action, page, keys.getOrDefault(messageGuid, ""));
    }

    String metadata() { return json().toString(); }

    JsonObject json() {
      JsonObject value = new JsonObject();
      value.addProperty("code", code);
      value.addProperty("mail_guid", messageGuid);
      value.addProperty("label", label);
      value.addProperty("summary", summary());
      value.addProperty("details", details);
      value.addProperty("effect", effect);
      value.addProperty("action", action);
      if (page > 0) value.addProperty("page", page);
      if (!collectionKey.isBlank()) value.addProperty("collection_key", collectionKey);
      return value;
    }

    String summary() { return ConversionWarningText.summary(code, details); }
  }

  private PdfConversionFindings() {}

  static List<Finding> message(EmailRecord record, int page) {
    List<Finding> findings = new ArrayList<>();
    var sourceWarnings = new java.util.HashSet<String>();
    for (String warning : record.conversionWarnings) {
      var code = record.diagnosticCodes.getOrDefault(warning, ConversionDiagnostic.Code.REVIEW_REQUIRED);
      if (code == ConversionDiagnostic.Code.SEARCH_INDEX_UNAVAILABLE) continue;
      if (code == ConversionDiagnostic.Code.SOURCE_INCOMPLETE) sourceWarnings.add(warning);
      String details = ConversionDiagnostics.redactInfrastructure(record, warning);
      findings.add(new Finding(code.name(), clean(record.mailGuid), label(record),
          clean(details), code.effect, code.action, page));
    }
    for (String problem : record.sourceProblems) {
      String warning = "INCOMPLETE SOURCE: " + problem;
      if (sourceWarnings.contains(warning)) continue;
      var code = ConversionDiagnostic.Code.SOURCE_INCOMPLETE;
      findings.add(new Finding(code.name(), clean(record.mailGuid), label(record),
          clean(ConversionDiagnostics.redactInfrastructure(record, warning)), code.effect, code.action, page));
    }
    return findings;
  }

  static List<Finding> collect(List<EmailRecord> records, Map<String, Integer> pages) {
    return collect(records, pages, Map.of());
  }

  static List<Finding> collect(List<EmailRecord> records, Map<String, Integer> pages, Map<String, String> skippedInputs) {
    List<Finding> findings = new ArrayList<>();
    for (var skipped : skippedInputs.entrySet()) {
      String basename = java.nio.file.Path.of(skipped.getKey()).getFileName().toString();
      findings.add(new Finding("INPUT_SKIPPED", "", clean(basename), skipped.getValue(),
          "The input produced no messages in this archive.", "Review the source and convert it separately if needed.", 1));
    }
    for (EmailRecord record : records) findings.addAll(message(record, pages.getOrDefault(record.mailGuid, 0)));
    return findings;
  }

  static List<Finding> collect(List<EmailRecord> records, Map<String, Integer> pages, Map<String, String> skippedInputs,
                               List<Finding> mailboxFindings) {
    var findings = new ArrayList<>(mailboxFindings);
    findings.addAll(collect(records, pages, skippedInputs));
    return findings;
  }

  static Finding mailboxFinding(String label, String details, String filename) {
    return mailboxFinding(label, details, filename, true);
  }

  static Finding mailboxFinding(String label, String details, String filename, boolean retainSource) {
    boolean separateFile = !filename.isBlank();
    if (separateFile) {
      label += " (" + filename + ")";
      details += "; Retained attachment: " + filename;
    }
    if (!retainSource) details += "; Source omitted by isolation policy.";
    return new Finding(separateFile ? "MAILBOX_ENTRY_UNREADABLE" : "MAILBOX_UNREADABLE", "", clean(label), clean(details),
        "Some email could not be displayed.", retainSource ? "Download the original material from Files or Attachments."
            : "Review the original mailbox.", 1);
  }

  static Finding messageNotRendered(EmailRecord record, String details, List<String> retainedNames) {
    String filename = String.join(", ", retainedNames);
    String label = filename.isBlank() ? label(record) : filename + " | " + label(record);
    if (!filename.isBlank()) details += "; Retained attachment: " + filename;
    return new Finding("MESSAGE_NOT_RENDERED", "", clean(label), clean(details),
        "This message could not be displayed.", filename.isBlank() ? "Review the original message."
            : "Download the original message from Files or Attachments.", 1);
  }

  static Finding archiveProfileFallback(String details) {
    return new Finding("ARCHIVE_PROFILE_FALLBACK", "", "Requested combined archive", clean(details),
        "The Creator used a collection of individual message PDFs.", "Open the collection to read the emails.", 1);
  }

  static boolean isArchiveInputFinding(Finding finding) {
    return switch (finding.code) {
      case "INPUT_SKIPPED", "MAILBOX_UNREADABLE", "MAILBOX_ENTRY_UNREADABLE", "MESSAGE_NOT_RENDERED" -> true;
      default -> false;
    };
  }

  static void reportPublished(java.nio.file.Path output, int messages, List<Finding> findings) {
    reportPublished(output, messages, findings, Map.of());
  }

  static void reportPublished(java.nio.file.Path output, int messages, List<Finding> findings,
                              Map<String, String> filenames) {
    if (findings.isEmpty()) return;
    System.out.println("PDF conversion findings: " + output.getFileName() + " — " + messages
        + (messages == 1 ? " archived message, " : " archived messages, ")
        + findings.size() + (findings.size() == 1 ? " finding." : " findings."));
    for (Finding finding : findings.stream().limit(20).toList()) {
      String line = finding.label + " — " + finding.summary();
      String location = finding.page > 0 ? " (page " + finding.page + ")" : "";
      System.out.println("  PDF finding: " + singleLine(line) + location);
    }
    if (findings.size() > 20) System.out.println("  PDF finding: More findings are recorded in the PDF.");
    if (Boolean.getBoolean("eapdf.guiConversionFindings")) for (Finding finding : findings) {
      JsonObject result = finding.json();
      result.addProperty("pdf", output.getFileName().toString());
      String filename = filenames.get(finding.messageGuid);
      if (filename != null && !filename.isBlank()) result.addProperty("filename", filename);
      System.out.println(GUI_PREFIX + result);
    }
  }

  static Map<String, String> sourceFilenames(List<EmailRecord> records) {
    var filenames = new HashMap<String, String>();
    for (EmailRecord record : records) {
      if (!Common.nz(record.sourceFilename).isBlank()) filenames.put(record.mailGuid, record.sourceFilename);
    }
    return filenames;
  }

  private static String singleLine(String text) {
    return text.replaceAll("\\s+", " ").strip();
  }

  static Map<String, String> skippedInputs() {
    Common.JobReport report = Common.ACTIVE_JOB.get();
    return report == null ? Map.of() : new TreeMap<>(report.skippedArchiveInputs);
  }

  static String messageNotice(EmailRecord record, String embeddedFilename) {
    return messageNotice(record, embeddedFilename, false);
  }

  static String messageNotice(EmailRecord record, String embeddedFilename, boolean plainTextFallback) {
    List<Finding> findings = message(record, 1);
    if (findings.isEmpty() && !plainTextFallback) return "";
    StringBuilder html = new StringBuilder("<div class='conversion-warning' data-eapdf-findings='true'><p class='warning-title'><strong>")
        .append(plainTextFallback ? "Displayed as plain text" : "Conversion notice")
        .append("</strong></p><div class='finding'>");
    String filename = embeddedFilename.isBlank() ? Common.nz(record.sourceFilename) : embeddedFilename;
    appendFileAndSubject(html, filename, label(record),
        embeddedFilename.isBlank() ? null : PdfAttachmentSupport.warningFileHref(record.mailGuid));
    html.append("</div>");
    for (String summary : findings.stream().map(Finding::summary).distinct().toList())
      html.append("<div class='finding'>").append(Common.escapeHtml(summary)).append("</div>");
    if (plainTextFallback) {
      html.append("<div class='finding'>The HTML body could not be rendered. Images, formatting, and links may be missing.</div>");
    }
    html.append("<p>").append(sourceAvailability(record)).append("</p>")
        .append("<p>Open Conversion Findings in the EA-PDF Viewer for technical details.</p></div>");
    return html.toString();
  }

  static String sourceAvailability(EmailRecord record) {
    return record.embedSourceMessage ? "See the embedded source message for the available original content."
        : "This isolated copy omits the source message and native attachment contents.";
  }

  static String archiveSummary(List<EmailRecord> records, List<Finding> findings,
                               Map<String, Integer> messagePages, boolean collection) {
    return archiveSummary(records, findings, messagePages, collection, Map.of());
  }

  static String archiveSummary(List<EmailRecord> records, List<Finding> findings,
                               Map<String, Integer> messagePages, boolean collection, Map<String, String> fileNames) {
    if (findings.isEmpty()) return "";
    long affected = findings.stream().map(Finding::messageGuid).filter(guid -> !guid.isBlank()).distinct().count();
    long notices = findings.stream().filter(finding -> !finding.messageGuid.isBlank()).count();
    long skipped = findings.stream().filter(finding -> finding.code.equals("INPUT_SKIPPED")).count();
    boolean unrendered = findings.stream().anyMatch(finding -> finding.code.startsWith("MAILBOX_")
        || finding.code.equals("MESSAGE_NOT_RENDERED"));
    boolean incomplete = skipped > 0 || unrendered
        || findings.stream().anyMatch(finding -> finding.code.equals("SOURCE_INCOMPLETE"));
    StringBuilder html = new StringBuilder("<div class='conversion-warning'><p class='warning-title'><strong>")
        .append(incomplete ? "Archive incomplete" : "Created with limitations")
        .append("</strong></p><p>").append(records.size()).append(" messages archived. ")
        .append(affected).append(affected == 1 ? " archived message has " : " archived messages have ");
    if (notices > affected) html.append(notices).append(" conversion notices.");
    else html.append(affected == 1 ? "a conversion notice." : "conversion notices.");
    if (skipped > 0) html.append(" ").append(skipped).append(skipped == 1 ? " input was skipped." : " inputs were skipped.");
    if (unrendered) html.append(" Some messages could not be displayed.");
    if (collection && affected > 0) html.append(" Notices also appear in the affected embedded messages.");
    html.append("</p></div>");
    var sourceFiles = sourceFilenames(records);
    var files = findingsByFile(findings);
    var shared = sharedMessageFindings(files);
    var groups = new HashMap<String, List<Finding>>();
    for (var entries : files) {
      if (entries.size() == 1) {
        Finding finding = entries.getFirst();
        groups.computeIfAbsent(groupKey(finding), ignored -> new ArrayList<>()).add(finding);
      }
    }
    sourceFiles.putAll(fileNames);
    html.append("<h2>Conversion findings</h2>");
    if (!shared.isEmpty()) {
      html.append("<div class='finding-group'><strong>Applies to all ").append(affected)
          .append(" listed messages</strong>");
      for (Finding finding : shared.values()) {
        html.append("<div>").append(Common.escapeHtml(finding.summary())).append("</div>");
      }
      html.append("</div>");
    }
    var shown = new HashSet<String>();
    for (var entries : files) {
      Finding finding = entries.getFirst();
      String key = groupKey(finding);
      var members = groups.getOrDefault(key, List.of());
      if (shared.isEmpty() && entries.size() == 1 && members.size() > 5) {
        if (!shown.add(key)) continue;
        html.append("<div class='finding-group'><strong>").append(Common.escapeHtml(finding.summary()))
            .append("</strong><div class='finding-members'>");
        for (Finding member : members) {
          html.append("<div class='finding'>");
          appendAffectedFile(html, member, sourceFiles, messagePages, fileNames);
          html.append("</div>");
        }
        html.append("</div></div>");
      } else {
        html.append("<div class='finding'>");
        appendAffectedFile(html, finding, sourceFiles, messagePages, fileNames);
        var specific = entries.stream()
            .filter(entry -> entry.messageGuid.isBlank() || !shared.containsKey(groupKey(entry)))
            .map(Finding::summary).distinct().toList();
        if (specific.size() == 1 && entries.stream().map(Finding::summary).allMatch(specific.getFirst()::equals)) {
          html.append(DIVIDER).append(Common.escapeHtml(specific.getFirst()));
        } else if (!specific.isEmpty()) {
          html.append("<ul class='finding-details'>");
          for (String summary : specific) html.append("<li>").append(Common.escapeHtml(summary)).append("</li>");
          html.append("</ul>");
        }
        html.append("</div>");
      }
    }
    return html.toString();
  }

  private static Map<String, Finding> sharedMessageFindings(List<List<Finding>> files) {
    var messages = files.stream().filter(entries -> !entries.getFirst().messageGuid.isBlank()).toList();
    if (messages.size() < 2 || messages.stream().allMatch(entries -> entries.size() == 1)) return Map.of();
    var shared = new LinkedHashMap<String, Finding>();
    for (Finding finding : messages.getFirst()) shared.putIfAbsent(groupKey(finding), finding);
    for (var entries : messages.subList(1, messages.size())) {
      var keys = new HashSet<String>();
      for (Finding finding : entries) keys.add(groupKey(finding));
      shared.keySet().retainAll(keys);
      if (shared.isEmpty()) return Map.of();
    }
    return shared;
  }

  private static List<List<Finding>> findingsByFile(List<Finding> findings) {
    var ordered = new ArrayList<List<Finding>>();
    var byMessage = new HashMap<String, List<Finding>>();
    for (Finding finding : findings) {
      if (finding.messageGuid.isBlank()) {
        ordered.add(List.of(finding));
      } else {
        byMessage.computeIfAbsent(finding.messageGuid, ignored -> {
          var entries = new ArrayList<Finding>();
          ordered.add(entries);
          return entries;
        }).add(finding);
      }
    }
    return ordered;
  }

  private static String groupKey(Finding finding) {
    return finding.code + "\n" + finding.summary();
  }

  private static void appendAffectedFile(StringBuilder html, Finding finding, Map<String, String> sourceFiles,
                                         Map<String, Integer> messagePages, Map<String, String> embeddedNames) {
    String filename = sourceFiles.getOrDefault(finding.messageGuid, "");
    String href = null;
    if (embeddedNames.containsKey(finding.messageGuid)) {
      href = PdfAttachmentSupport.warningFileHref(finding.messageGuid);
    } else {
      Integer messagePage = messagePages.get(finding.messageGuid);
      if (messagePage != null) href = LINK_BASE + messagePage;
    }
    appendFileAndSubject(html, filename, finding.label, href);
  }

  private static void appendFileAndSubject(StringBuilder html, String filename, String label, String href) {
    String subject = Common.escapeHtml(label);
    if (filename.isBlank()) {
      html.append("<strong>").append(subject).append("</strong>");
      return;
    }
    html.append("<strong>");
    if (href != null) html.append("<a href='").append(href).append("'>");
    html.append(Common.escapeHtml(filename));
    if (href != null) html.append("</a>");
    html.append("</strong>");
    if (!filename.equals(label)) html.append(DIVIDER).append(subject);
  }

  static void linkArchiveSummary(PDDocument document, int frontPages) throws java.io.IOException {
    if (frontPages == 0) return;
    for (int i = 0; i < frontPages; i++) {
      for (var annotation : document.getPage(i).getAnnotations()) {
        if (!(annotation instanceof PDAnnotationLink link) || !(link.getAction() instanceof PDActionURI action)
            || action.getURI() == null || !action.getURI().startsWith(LINK_BASE)) continue;
        int index = Integer.parseInt(action.getURI().substring(LINK_BASE.length())) - 1 + frontPages;
        var destination = new PDPageFitDestination();
        destination.setPage(document.getPage(index));
        var jump = new PDActionGoTo();
        jump.setDestination(destination);
        link.setAction(jump);
      }
    }
  }

  static String label(EmailRecord record) {
    String subject = clean(record.subject);
    return subject.isBlank() ? "Email without a subject" : subject;
  }

  private static String clean(String value) {
    String text = singleLine(Common.stripInvalidXml(Common.nz(value)));
    if (text.codePointCount(0, text.length()) <= MAX_DETAILS) return text;
    return text.substring(0, text.offsetByCodePoints(0, MAX_DETAILS)) + "…";
  }
}
