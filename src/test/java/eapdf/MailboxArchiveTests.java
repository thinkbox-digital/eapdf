package eapdf;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MailboxArchiveTests {
  @TempDir Path directory;

  @Test void anUnreadableMailboxEntryIsAnExactDownloadAndHasACoverNotice() throws Exception {
    String unreadable = "unrecognized message\n\n>From original body\n";
    String mbox = "From test@example.org Sat Jun  6 00:05:04 2015\n" + unreadable
        + "From test@example.org Sat Jun  6 00:06:04 2015\n"
        + "From: Test <test@example.org>\nTo: recipient@example.org\n"
        + "Date: Sat, 6 Jun 2015 00:06:04 +0000\nSubject: Readable message\n\nMessage body.\n";
    Path source = Files.writeString(directory.resolve("messages"), mbox);
    Path output = archive(source, "c");
    try (var doc = Loader.loadPDF(output.toFile())) {
      var files = doc.getDocumentCatalog().getNames().getEmbeddedFiles().getNames();
      var mailbox = files.get("messages").getEmbeddedFile();
      assertEquals("application/mbox", mailbox.getSubtype());
      assertArrayEquals(Files.readAllBytes(source), mailbox.toByteArray());
      assertArrayEquals(unreadable.getBytes(StandardCharsets.UTF_8),
          files.get("messages_000001.bin").getEmbeddedFile().toByteArray());
      var text = new PDFTextStripper().getText(doc).replaceAll("\\s+", " ");
      assertTrue(text.contains("This message could not be displayed."));
      assertTrue(text.contains("messages_000001.bin"));
      assertTrue(new String(doc.getDocumentCatalog().getMetadata().toByteArray(), StandardCharsets.UTF_8)
          .contains("MAILBOX_ENTRY_UNREADABLE"));
    }
  }

  @Test void anUnreadablePstStillHasOneOutputWithTheOriginalAttached() throws Exception {
    Path source = Files.writeString(directory.resolve("unreadable.pst"), "An unreadable PST");
    Path output = archive(source, "c");
    try (var doc = Loader.loadPDF(output.toFile())) {
      var files = doc.getDocumentCatalog().getNames().getEmbeddedFiles().getNames();
      assertArrayEquals(Files.readAllBytes(source), files.get("unreadable.pst").getEmbeddedFile().toByteArray());
      var text = new PDFTextStripper().getText(doc).replaceAll("\\s+", " ");
      assertTrue(text.contains("No emails could be displayed."));
    }
  }

  @Test void aDamagedEntryDoesNotHideReadableMessagesOnEitherSide() throws Exception {
    String unreadable = "unrecognized message\n\n>From original body\n";
    String unframed = "Subject: Missing header separator\n";
    String separator = "From test@example.org Sat Jun  6 00:06:04 2015\n";
    String headers = "From: test@example.org\nTo: recipient@example.org\nDate: Sat, 6 Jun 2015 00:06:04 +0000\n";
    Path source = Files.writeString(directory.resolve("partial.mbox"), separator + headers
        + "Message-ID: <first@example.org>\nSubject: First readable message\n\nFirst readable body.\n"
        + separator + unreadable + separator + unframed + separator + headers
        + "Message-ID: <last@example.org>\nSubject: Last readable message\n\nLast readable body.\n");

    try (var doc = Loader.loadPDF(archive(source, "m").toFile())) {
      var files = doc.getDocumentCatalog().getNames().getEmbeddedFiles().getNames();
      assertArrayEquals(Files.readAllBytes(source), files.get("partial.mbox").getEmbeddedFile().toByteArray());
      assertArrayEquals(unreadable.getBytes(StandardCharsets.UTF_8),
          files.get("partial_000002.bin").getEmbeddedFile().toByteArray());
      assertArrayEquals(unframed.getBytes(StandardCharsets.UTF_8),
          files.get("partial_000003.bin").getEmbeddedFile().toByteArray());
      String text = new PDFTextStripper().getText(doc).replaceAll("\\s+", " ");
      assertTrue(text.contains("First readable body."));
      assertTrue(text.contains("Last readable body."));
      assertTrue(text.contains("This message could not be displayed."));
    }
  }

  @Test void aFailedMessageCheckKeepsTheOtherCollectionMembersAndTheAvailableOriginal() throws Exception {
    for (String profile : List.of("c", "ci")) {
      byte[] original = Common.synthesizeEml(AttachmentProfilePolicyTests.record("Needs recovery"));
      EmailRecord failed = messageThatFailsCreationCheck(original);
      failed.folderMemberships.addAll(List.of("Inbox", "Saved"));
      Path output = directory.resolve("recovered_1" + profile + ".pdf");
      var first = AttachmentProfilePolicyTests.record("First readable email");
      var last = AttachmentProfilePolicyTests.record("Last readable email");
      PdfMailWriter.writeEaPdfCollection(output, List.of(first, failed, last), TestSupport.fontPath(),
          TestSupport.iccPath(), false, directory, profile);

      try (var doc = Loader.loadPDF(output.toFile())) {
        var files = doc.getDocumentCatalog().getNames().getEmbeddedFiles().getNames();
        assertEquals(2, files.keySet().stream().filter(name -> name.endsWith(".pdf")).count());
        if (profile.equals("c")) {
          assertArrayEquals(original, files.get("recover.eml").getEmbeddedFile().toByteArray());
        } else {
          assertFalse(files.containsKey("recover.eml"));
        }
        var metadata = TestSupport.metadataXml(doc);
        assertTrue(metadata.contains("MESSAGE_NOT_RENDERED"));
        assertTrue(metadata.contains("<conversion:status>INCOMPLETE</conversion:status>"));
        assertTrue(new PDFTextStripper().getText(doc).replaceAll("\\s+", " ").contains("2 messages archived."));
      }
    }
  }

  @Test void aFailedSingleMessageCheckPublishesAFindingsPdfWithItsOriginalSource() throws Exception {
    byte[] original = Common.synthesizeEml(AttachmentProfilePolicyTests.record("Needs recovery"));
    EmailRecord failed = messageThatFailsCreationCheck(original);
    Path output = directory.resolve("recovered.pdf");
    PdfMailWriter.writeEaPdfA3(output, failed, TestSupport.fontPath(), TestSupport.iccPath(), false, directory, 1);

    try (var doc = Loader.loadPDF(output.toFile())) {
      var files = doc.getDocumentCatalog().getNames().getEmbeddedFiles().getNames();
      assertArrayEquals(original, files.get("recover.eml").getEmbeddedFile().toByteArray());
      String xmp = TestSupport.metadataXml(doc);
      assertTrue(xmp.contains("MESSAGE_NOT_RENDERED"));
      assertFalse(xmp.contains("pdfmailid:conformance"));
    }
  }

  private EmailRecord messageThatFailsCreationCheck(byte[] original) throws Exception {
    var record = EmlReader.readRfc822Bytes(original, "recover.eml", "recover.eml", "", List.of(), false);
    record.associatedFiles.stream().filter(file -> file.emailAttachment).findFirst().orElseThrow()
        .rawContentType = "application/octet-stream; invalid-parameter";
    return record;
  }

  @Test void theOpeningPageGroupsSixAffectedFilesAndLeavesFiveIndividual() {
    var records = new ArrayList<EmailRecord>();
    var findings = new ArrayList<PdfConversionFindings.Finding>();
    for (int i = 1; i <= 6; i++) {
      var record = new EmailRecord();
      record.mailGuid = "message-" + i;
      record.sourceFilename = "file-" + i + ".eml";
      records.add(record);
      findings.add(new PdfConversionFindings.Finding("SOURCE_INCOMPLETE", record.mailGuid, "Subject " + i,
          "A verifiable sent date is missing from the source.", "", "", 0));
    }
    String warning = "The Creator could not determine when this email was sent.";
    for (boolean collection : List.of(false, true)) {
      String grouped = PdfConversionFindings.archiveSummary(records, findings, Map.of(), collection);
      assertEquals(1, grouped.split(java.util.regex.Pattern.quote(warning), -1).length - 1);
      assertTrue(grouped.indexOf(warning) < grouped.indexOf("file-1.eml"));
      for (EmailRecord record : records) assertTrue(grouped.contains(record.sourceFilename));
      String individual = PdfConversionFindings.archiveSummary(records, findings.subList(0, 5), Map.of(), collection);
      assertEquals(5, individual.split(java.util.regex.Pattern.quote(warning), -1).length - 1);
      assertFalse(individual.contains("<li>"));
      var additional = new PdfConversionFindings.Finding("REVIEW_REQUIRED", "message-1", "Subject 1",
          "Reduced CSS rendering", "", "", 0);
      var selected = List.of(findings.get(0), findings.get(1), findings.get(2), additional,
          PdfConversionFindings.mailboxFinding("mailbox.mbox", "Unreadable entry", ""));
      String summary = PdfConversionFindings.archiveSummary(records, selected, Map.of(), collection,
          Map.of("message-1", "file-1.eml"));
      assertTrue(summary.contains("3 archived messages have 4 conversion notices."), summary);
      var rows = Jsoup.parseBodyFragment(summary).select(".finding");
      assertEquals(4, rows.size());
      var first = rows.getFirst();
      assertEquals(1, first.select("a").size());
      assertEquals("file-1.eml", first.select("a").text());
      assertEquals("file-1.eml | Subject 1 " + additional.summary(), first.text());
      assertEquals(List.of(additional.summary()), first.select(".finding-details li").eachText());
      assertEquals("Applies to all 3 listed messages " + warning,
          Jsoup.parseBodyFragment(summary).select("h2 + .finding-group").text());
      assertEquals(1, summary.split(java.util.regex.Pattern.quote(warning), -1).length - 1);
      assertEquals("file-2.eml | Subject 2", rows.get(1).text());
      assertTrue(rows.get(1).select("li").isEmpty());

      var multiple = new ArrayList<>(selected);
      var extra = new PdfConversionFindings.Finding("REMOTE_ASSET_BLOCKED", "message-1", "Subject 1",
          "External resources were blocked.", "", "", 0);
      multiple.add(extra);
      String bulleted = PdfConversionFindings.archiveSummary(records, multiple, Map.of(), collection);
      var bulletRows = Jsoup.parseBodyFragment(bulleted).select(".finding-details li");
      assertEquals(List.of(additional.summary(), extra.summary()), bulletRows.eachText());
    }
  }

  private Path archive(Path source, String profile) throws Exception {
    Path output = directory.resolve("archive.pdf");
    EmailToPDFA.runArchive(List.of(source.toString()), directory.toString(), output.toString(),
        TestSupport.fontPath(), TestSupport.iccPath(), "", List.of(), false, directory.toString(), profile);
    return output;
  }
}
