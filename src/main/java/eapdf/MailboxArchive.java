package eapdf;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.apache.pdfbox.pdmodel.PDDocument;

/** Original mailboxes and source files for messages the Creator could not display. */
final class MailboxArchive implements AutoCloseable {
  private record Problem(Path mailbox, String location, String details, Path payload, String filename) {}
  private record RetainedFile(Path path, String filename, String mime) {}

  private final Map<Path, EmailToPDFA.InputKind> mailboxes = new LinkedHashMap<>();
  private final ConcurrentLinkedQueue<Problem> problems = new ConcurrentLinkedQueue<>();
  private final List<RetainedFile> failedMessageFiles = new ArrayList<>();
  private final List<PdfConversionFindings.Finding> renderingFindings = new ArrayList<>();
  private final PayloadStore payloads;
  private final boolean embedCompleteMailbox;

  MailboxArchive(List<String> inputs, boolean retainSources) throws IOException {
    this(inputs, retainSources, false);
  }

  MailboxArchive(List<String> inputs, boolean retainSources, boolean embedCompleteMailbox) throws IOException {
    for (String input : inputs) {
      Path path = Path.of(input);
      EmailToPDFA.InputKind kind = EmailToPDFA.inputKind(path);
      if (kind == EmailToPDFA.InputKind.MBOX || kind == EmailToPDFA.InputKind.PST) mailboxes.put(path, kind);
    }
    this.payloads = retainSources ? new PayloadStore() : null;
    this.embedCompleteMailbox = embedCompleteMailbox;
  }

  EmailToPDFA.InputKind kind(String input) {
    return mailboxes.getOrDefault(Path.of(input), EmailToPDFA.InputKind.UNSUPPORTED);
  }

  boolean hasProblems() { return !problems.isEmpty(); }

  boolean hasRetainedFiles() {
    return !retainedFiles().isEmpty();
  }

  private Map<Path, EmailToPDFA.InputKind> completeMailboxesToRetain() {
    return embedCompleteMailbox || hasProblems() || !renderingFindings.isEmpty() ? mailboxes : Map.of();
  }

  boolean hasProblems(String input) {
    Path path = Path.of(input);
    return problems.stream().anyMatch(problem -> problem.mailbox.equals(path));
  }

  void unreadable(String source, String location, String reason) {
    problems.add(new Problem(Path.of(source), location, reason, null, ""));
  }

  void unreadableEntry(String source, String location, String reason, String filename, byte[] raw) throws IOException {
    Path payload = raw.length == 0 || payloads == null ? null : payloads.write(raw);
    problems.add(new Problem(Path.of(source), location, reason, payload, filename));
  }

  void retainFailedMessage(EmailRecord record, PdfCreationValidator.CheckFailure failure) throws IOException {
    List<String> retainedNames = new ArrayList<>();
    if (payloads != null) {
      for (AssociatedFile file : record.associatedFiles) {
        if (!("Source".equals(file.afRelationship) || file.sourceSetMember) || !file.hasData()) continue;
        ProcessingLimits.checkCancelled();
        Path retained = Files.createTempFile(payloads.directory, "source-", ".bin");
        try (var input = file.openData()) {
          long copied = Files.copy(input, retained, StandardCopyOption.REPLACE_EXISTING);
          if (copied != file.size()) throw new IOException("Could not retain the complete source message: " + file.filename);
        }
        String name = Common.collectionFilename(file.filename);
        failedMessageFiles.add(new RetainedFile(retained, name, Common.baseMimeType(Common.sourceContentType(file))));
        retainedNames.add(name);
      }
    }
    String details = ConversionDiagnostics.redactInfrastructure(record, failure.getMessage());
    renderingFindings.add(PdfConversionFindings.messageNotRendered(record, details, retainedNames));
    Common.sourceProblem(record, "The Creator could not display this message. " + details);
  }

  void archiveProfileFallback(PdfCreationValidator.CheckFailure failure) {
    renderingFindings.add(PdfConversionFindings.archiveProfileFallback(failure.getMessage()));
  }

  List<PdfConversionFindings.Finding> findings() {
    var findings = new ArrayList<>(problems.stream().sorted(Comparator.comparing((Problem problem) -> problem.mailbox.toString())
        .thenComparing(Problem::location)).map(problem -> {
          String label = problem.mailbox.getFileName().toString();
          if (!problem.location.isBlank()) label += " — " + problem.location;
          String details = Common.nz(problem.details).replace(problem.mailbox.toString(), problem.mailbox.getFileName().toString());
          return PdfConversionFindings.mailboxFinding(label, details, problem.payload == null ? "" : problem.filename,
              payloads != null);
        }).toList());
    findings.addAll(renderingFindings);
    return findings;
  }

  List<Path> retainedFiles() {
    if (payloads == null) return List.of();
    var files = new ArrayList<>(completeMailboxesToRetain().keySet());
    for (Problem problem : problems) if (problem.payload != null) files.add(problem.payload);
    for (RetainedFile file : failedMessageFiles) files.add(file.path);
    return files;
  }

  List<PdfMetadataWriter.Asset> embed(PDDocument doc) throws Exception {
    if (payloads == null) return List.of();
    var assets = new ArrayList<PdfMetadataWriter.Asset>();
    for (var source : completeMailboxesToRetain().entrySet()) {
      ProcessingLimits.checkCancelled();
      Path mailbox = source.getKey();
      String mime = source.getValue() == EmailToPDFA.InputKind.MBOX
          ? "application/mbox" : "application/vnd.ms-outlook-pst";
      assets.add(PdfAttachmentSupport.embedStandaloneCatalogFile(doc, mailbox, mailbox.getFileName().toString(),
          "Complete original mailbox", mime));
    }
    for (Problem problem : problems) if (problem.payload != null) {
      assets.add(PdfAttachmentSupport.embedStandaloneCatalogFile(doc, problem.payload, problem.filename,
          "Unreadable email from " + problem.mailbox.getFileName(), "application/octet-stream"));
    }
    for (RetainedFile file : failedMessageFiles) {
      assets.add(PdfAttachmentSupport.embedStandaloneCatalogFile(doc, file.path, file.filename,
          "Original source of an email that could not be displayed", file.mime));
    }
    return assets;
  }

  @Override public void close() throws IOException {
    if (payloads != null) payloads.close();
  }
}
