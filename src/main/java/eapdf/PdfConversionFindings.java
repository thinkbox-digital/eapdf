package eapdf;

import com.google.gson.JsonObject;
import java.util.ArrayList;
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

    String summary() {
      return switch (code) {
        case "INPUT_SKIPPED" -> "This file could not be included in the archive.";
        case "SOURCE_INCOMPLETE" -> incompleteSummary(details);
        case "TEXT_RECOVERED" -> "Some characters in the PDF may differ from the original email.";
        case "DATE_PRECISION_REDUCED" -> "The time is shown in whole seconds. The original may be more precise.";
        case "REMOTE_ASSET_BLOCKED" -> "Some images or formatting from the internet may be missing.";
        case "BODY_FALLBACK" -> details.contains("plain-text") || details.contains("plain text")
            ? "This copy shows plain text. Images and formatting may be missing."
            : "The Creator used another version of the email body. It may look different.";
        case "SIGNATURE_UNVERIFIED" -> "The Creator did not verify the email signature.";
        case "ATTACHMENT_REFERENCE_UNRESOLVED" -> "An image or attachment may be missing from where it appeared in the email.";
        case "ATTACHMENT_TYPE_RECOVERED" -> "An attachment’s file type differs from what the email says.";
        case "HEADER_CONFLICT" -> "The original email gives conflicting values for a message detail.";
        case "RENDERING_REDUCED" -> "Some of the email’s appearance could not be reproduced.";
        default -> generalSummary(details);
      };
    }
  }

  private static String incompleteSummary(String details) {
    if (details.contains("sent date is missing")) return "The Creator could not determine when this email was sent.";
    if (details.contains("unsupported header characters")) return "Some characters were removed from the message headers.";
    if (details.contains("transfer encoding")) return "Part of the email or an attachment could not be read and is missing from this copy.";
    if (details.contains("attachment") || details.contains("Attachment")) return "An attachment could not be fully recovered.";
    if (details.contains("Attached email") || details.contains("Embedded PST email")) return "An attached email could not be fully recovered.";
    if (details.contains("complete boundary")) return "The Creator recovered the parts of the email after repairing how they were separated.";
    if (details.contains("malformed Content-")) return "Some information describing part of the email could not be read.";
    return "Some content could not be recovered from the original email.";
  }

  private static String generalSummary(String details) {
    if (details.startsWith("Missing font glyph")) return "Some characters could not be displayed and were replaced.";
    if (details.startsWith("Reduced CSS rendering")) return "Some of the original styling may be missing.";
    if (details.startsWith("Skipped malformed inline data image")) return "An image in the email could not be displayed.";
    if (details.startsWith("Could not apply photo orientation")) return "An image may appear rotated.";
    if (details.startsWith("Email content was wider")) return "Some content may be cut off at the right edge.";
    if (details.contains("no source alternative text")) return "A generic description was added to an image.";
    if (details.contains("Encrypted email body")) return "The email body is encrypted and could not be displayed.";
    if (details.contains("Unsupported email body")) return "The Creator could not display the email body.";
    return "This copy may differ from the original email.";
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

  static void reportPublished(java.nio.file.Path output, int messages, List<Finding> findings) {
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
      System.out.println(GUI_PREFIX + result);
    }
  }

  private static String singleLine(String text) {
    return text.replaceAll("\\s+", " ").strip();
  }

  static Map<String, String> skippedInputs() {
    Common.JobReport report = Common.ACTIVE_JOB.get();
    return report == null ? Map.of() : new TreeMap<>(report.skippedArchiveInputs);
  }

  static String messageNotice(EmailRecord record) {
    List<Finding> findings = message(record, 1);
    if (findings.isEmpty()) return "";
    StringBuilder html = new StringBuilder("<div class='conversion-warning' data-eapdf-findings='true'><p class='warning-title'>"
        + "<strong>Conversion notice</strong></p><ul>");
    for (String summary : findings.stream().map(Finding::summary).distinct().toList())
      html.append("<li>").append(Common.escapeHtml(summary)).append("</li>");
    html.append("</ul><p>").append(sourceAvailability(record)).append("</p>")
        .append("<p>Open Conversion Findings in the EA-PDF Viewer for technical details.</p></div>");
    return html.toString();
  }

  static String sourceAvailability(EmailRecord record) {
    return record.embedSourceMessage ? "See the embedded source message for the available original content."
        : "This isolated copy omits the source message and native attachment contents.";
  }

  static String archiveSummary(List<EmailRecord> records, List<Finding> findings,
                               Map<String, Integer> messagePages, boolean collection) {
    if (findings.isEmpty()) return "";
    long affected = records.stream().filter(record -> !message(record, 1).isEmpty()).count();
    long skipped = findings.stream().filter(finding -> finding.code.equals("INPUT_SKIPPED")).count();
    boolean incomplete = skipped > 0 || findings.stream().anyMatch(finding -> finding.code.equals("SOURCE_INCOMPLETE"));
    StringBuilder html = new StringBuilder("<div class='conversion-warning'><p class='warning-title'><strong>")
        .append(incomplete ? "Archive incomplete" : "Created with limitations")
        .append("</strong></p><p>").append(records.size()).append(" messages archived. ")
        .append(affected).append(affected == 1 ? " archived message has a conversion notice."
            : " archived messages have conversion notices.");
    if (skipped > 0) html.append(" ").append(skipped).append(skipped == 1 ? " input was skipped." : " inputs were skipped.");
    if (collection && affected > 0) html.append(" Review the notices in the embedded messages.");
    html.append("</p></div>");
    if (collection && skipped == 0) return html.toString();
    html.append(collection ? "<h2>Skipped inputs</h2><ul>" : "<h2>Conversion findings</h2><ul>");
    for (Finding finding : findings) {
      if (collection && !finding.code.equals("INPUT_SKIPPED")) continue;
      html.append("<li><strong>").append(Common.escapeHtml(finding.label)).append("</strong> ")
          .append(Common.escapeHtml(finding.summary()));
      Integer messagePage = messagePages.get(finding.messageGuid);
      if (messagePage != null) html.append(" <a href='").append(LINK_BASE).append(messagePage)
          .append("'>Open message</a>");
      html.append("</li>");
    }
    return html.append("</ul>").toString();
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
