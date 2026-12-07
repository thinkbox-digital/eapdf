package eapdf;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RemainingWorkflowTests {
  @TempDir
  Path tempDir;

  @Test
  void existingCliOptionsRejectUnknownMissingExtraAndInvalidNumericArguments() {
    for (String[] arguments : List.of(new String[]{"--ot", "out", "input.eml"}, new String[]{"--out"},
        new String[]{"--out", "--debug"}, new String[]{"one.eml", "two.eml"},
        new String[]{"--jobs", "zero", "input.eml"}, new String[]{"--jobs", "-1", "input.eml"},
        new String[]{"--jobs", "0", "input.eml"}, new String[]{"--archive-profile", "s", "input.eml"},
        new String[]{"--archive-output", "archive.pdf", "input.eml"},
        new String[]{"--embed-source-mailbox", "input.pst"},
        new String[]{"--embed-source-mailbox", "--archive-profile", "mi", "input.mbox"},
        new String[]{"--archive-profile", "ci", "--embed-source-mailbox", "input.pst"})) {
      Assertions.assertThrows(Common.UserFacingException.class, () -> EmailToPDFA.parseArgs(arguments));
    }
    Assertions.assertEquals(2, EmailToPDFA.parseArgs(new String[]{"-j", "2", "--email", "a@example.org", "input.eml"}).get("jobs"));
    for (String[] arguments : List.of(new String[]{"--unknown"}, new String[]{"--limit"}, new String[]{"--limit", "-1"},
        new String[]{"--limit", "not-a-number"}, new String[]{"unexpected"}, new String[]{"--archive-profile", "invalid"})) {
      Assertions.assertThrows(Common.UserFacingException.class, () -> GmailDownloadToPdf.parseArgs(arguments));
    }
    Assertions.assertEquals(0, GmailDownloadToPdf.parseArgs(new String[]{"--limit", "0"}).get("limit"));
    Assertions.assertThrows(Common.UserFacingException.class, () -> MonthlyFilenameArchiveToPdf.parseArgs(new String[]{"--out"}));
    Assertions.assertThrows(Common.UserFacingException.class, () -> MonthlyFilenameArchiveToPdf.parseArgs(new String[]{"one", "two"}));
    Assertions.assertEquals("input", MonthlyFilenameArchiveToPdf.parseArgs(new String[]{"--debug", "input"}).get("in"));
  }

  @Test
  void creatorCliOptionsRejectRemovedFontAndIccOverrides() {
    for (String option : List.of("--font", "--icc")) {
      String message = "unknown option: " + option;
      String[] localArguments = {option, "asset", "input"};
      String[] gmailArguments = {option, "asset"};
      Assertions.assertEquals(message, Assertions.assertThrows(Common.UserFacingException.class,
          () -> EmailToPDFA.parseArgs(localArguments)).getMessage());
      Assertions.assertEquals(message, Assertions.assertThrows(Common.UserFacingException.class,
          () -> GmailDownloadToPdf.parseArgs(gmailArguments)).getMessage());
      Assertions.assertEquals(message, Assertions.assertThrows(Common.UserFacingException.class,
          () -> MonthlyFilenameArchiveToPdf.parseArgs(localArguments)).getMessage());
    }
  }

  @Test
  void emptyAndUnsupportedFoldersFailWithSkippedFileReasons() throws Exception {
    Assertions.assertThrows(Common.UserFacingException.class, () -> EmailToPDFA.collectInputs(tempDir.toString()));
    Files.writeString(tempDir.resolve("notes.txt"), "not email");
    Files.writeString(tempDir.resolve("invalid.msg"), "not Outlook or RFC822");
    ByteArrayOutputStream messages = new ByteArrayOutputStream();
    PrintStream previous = System.out;
    try {
      System.setOut(new PrintStream(messages, true, StandardCharsets.UTF_8));
      Assertions.assertThrows(Common.UserFacingException.class, () -> EmailToPDFA.collectInputs(tempDir.toString()));
    } finally {
      System.setOut(previous);
    }
    Assertions.assertTrue(messages.toString(StandardCharsets.UTF_8).contains("unrecognized email format"));
    Assertions.assertTrue(messages.toString(StandardCharsets.UTF_8).contains("not an Outlook MSG or RFC 822 email"));
    Path email = tempDir.resolve("valid.eml");
    Files.writeString(email, "Date: Fri, 16 Oct 2026 12:00:00 +0000\r\nSubject: Valid\r\n\r\nBody");
    Assertions.assertEquals(List.of(email.toString()), EmailToPDFA.collectInputs(tempDir.toString()));
  }

  @Test
  void detectsThunderbirdMailboxesByTheirFirstSeparator() throws Exception {
    String message = "\uFEFFFrom - Fri Oct 23 12:00:00 2026\r\nX-Mozilla-Status: 0001\r\n"
        + "X-Mozilla-Status2: 00000000\r\nContent-Length: 9999\r\n"
        + "From: sender@example.org\r\nDate: Fri, 23 Oct 2026 12:00:00 +0000\r\nSubject: Saved mail\r\n\r\nBody\r\n"
        + "From - Fri Oct 23 12:05:00 2026\r\n"
        + "From: sender@example.org\r\nDate: Fri, 23 Oct 2026 12:05:00 +0000\r\nSubject: Another message\r\n\r\nBody\r\n";
    Path inbox = Files.writeString(tempDir.resolve("Inbox"), message);
    Path dottedName = Files.writeString(tempDir.resolve("Projects.2026"), message);
    Path index = Files.writeString(tempDir.resolve("Inbox.msf"), "// <!-- <mdb:mork:z v=\"1.4\"/> -->");
    Path note = Files.writeString(tempDir.resolve("notes"), "From an ordinary note\n");

    Assertions.assertEquals(List.of(inbox.toString(), dottedName.toString()), EmailToPDFA.collectInputs(tempDir.toString()));
    Assertions.assertEquals(Files.size(inbox) + Files.size(dottedName), PstJobBudget.inputBytes(tempDir));
    Assertions.assertThrows(Common.UserFacingException.class, () -> EmailToPDFA.readAny(index.toString(), "", List.of(), false));
    Assertions.assertThrows(Common.UserFacingException.class, () -> EmailToPDFA.readAny(note.toString(), "", List.of(), false));
    for (Path mailbox : List.of(inbox, dottedName)) {
      var records = EmailToPDFA.readAny(mailbox.toString(), "", List.of(), false);
      Assertions.assertEquals(2, records.size());
      Assertions.assertEquals("mbox", records.get(0).sourceType);
      Assertions.assertEquals(mailbox.getFileName().toString(), records.get(0).folderPath);
      Assertions.assertEquals("Saved mail", records.get(0).subject);
    }
  }

  @Test
  void localWorkerAdmissionUsesSizesForIndependentEmls() throws Exception {
    Path first = Files.writeString(tempDir.resolve("first.eml"), "Subject: One\r\n\r\nBody");
    Path second = Files.writeString(tempDir.resolve("second.EML"), "Subject: Two\r\n\r\nBody");
    List<String> messages = List.of(first.toString(), second.toString());
    Assertions.assertEquals(1, EmailToPDFA.localMessageWorkers(messages, 1));
    var runtime = Runtime.getRuntime();
    int expected = runtime.availableProcessors() >= 2 && runtime.maxMemory() >= 1024 * ConversionMemory.MIB ? 2 : 1;
    Assertions.assertEquals(expected, EmailToPDFA.localMessageWorkers(messages, 2));
    Assertions.assertEquals(1, PdfMailWriter.renderParallelism(4, 256 * ConversionMemory.MIB, 256 * ConversionMemory.MIB));
    Assertions.assertEquals(PdfMailWriter.renderParallelism(2),
        EmailToPDFA.localMessageWorkers(List.of(first.toString(), tempDir.resolve("missing.eml").toString()), 2));
    Assertions.assertEquals(PdfMailWriter.renderParallelism(2),
        EmailToPDFA.localMessageWorkers(List.of(first.toString(), tempDir.resolve("archive.mbox").toString()), 2));
  }

  @Test
  void archiveWorkersUseStagedMessageSizesAndFallBackWhenUnknown() throws Exception {
    Path first = Files.writeString(tempDir.resolve("first.eml"), "Subject: First\r\n\r\nBody");
    Path second = Files.writeString(tempDir.resolve("second.EML"), "Subject: Second\r\n\r\nLonger body");
    var inputs = List.of(first.toString(), second.toString());
    try (var job = Common.beginJob()) {
      job.workerLimit = 2;
      var batches = EmailToPDFA.readManyForArchive(inputs, "", List.of(), false);
      var records = List.of(batches.get(0).get(0), batches.get(1).get(0));
      Assertions.assertTrue(records.get(0).payloadStaged);
      Assertions.assertNull(records.get(0).sourceBytes);
      Assertions.assertEquals(EmailToPDFA.localMessageWorkers(inputs, 2), PdfMailWriter.archiveRenderWorkers(records));

      Path renamed = Files.copy(first, tempDir.resolve("mail.msg"));
      var other = EmlReader.readEml(renamed.toString(), "", List.of(), false);
      other.sourceType = "msg";
      Assertions.assertFalse(other.payloadStaged);
      Assertions.assertEquals(PdfMailWriter.renderParallelism(2),
          PdfMailWriter.archiveRenderWorkers(List.of(records.get(0), other)));

      Common.stageRecord(other);
      Assertions.assertEquals(EmailToPDFA.localMessageWorkers(inputs, 2),
          PdfMailWriter.archiveRenderWorkers(List.of(records.get(0), other)));

      // A large staged attachment counts even after its byte array has been released.
      var attachment = new AssociatedFile();
      attachment.storedSize = Integer.MAX_VALUE;
      other.associatedFiles.add(attachment);
      Assertions.assertEquals(PdfMailWriter.sizedMessageWorkers(2, Integer.MAX_VALUE),
          PdfMailWriter.archiveRenderWorkers(List.of(records.get(0), other)));

      job.workerLimit = 1;
      Assertions.assertEquals(1, PdfMailWriter.archiveRenderWorkers(records));
    }
  }

  @Test
  void parallelOutputsKeepTheSequentialInputToFilenameMapping() throws Exception {
    Path first = tempDir.resolve("first.eml");
    Path second = tempDir.resolve("second.eml");
    Files.writeString(first, "Date: Fri, 16 Oct 2026 12:00:00 +0000\r\nSubject: First\r\n\r\n" + "Larger body\r\n".repeat(150));
    Files.writeString(second, "Date: Fri, 16 Oct 2026 12:00:00 +0000\r\nSubject: Second\r\n\r\nSmall body");
    for (int run = 0; run < 2; run++) {
      Path output = tempDir.resolve("parallel" + run);
      Files.createDirectories(output);
      EmailToPDFA.runParallel(List.of(first.toString(), second.toString()), output.toString(), TestSupport.fontPath(), TestSupport.iccPath(), "", List.of(), false, tempDir.toString(), 2, true, false);
      for (String filename : List.of("first__First_000001.pdf", "second__Second_000002.pdf")) {
        try (PDDocument document = Loader.loadPDF(output.resolve(filename).toFile())) {
          byte[] source = AttachmentProfilePolicyTests.bytes(AttachmentProfilePolicyTests.files(document).values().iterator().next());
          Assertions.assertArrayEquals(Files.readAllBytes(filename.startsWith("first") ? first : second), source);
        }
      }
    }
  }

  @Test
  void failedAtomicWritePreservesPreviousOutputAndCleansTemporaryFile() throws Exception {
    Path output = tempDir.resolve("archive.pdf");
    Files.writeString(output, "previous complete archive");
    Assertions.assertThrows(java.io.IOException.class, () -> Common.writeAtomically(output, temporary -> {
      Files.writeString(temporary, "partial replacement");
      throw new java.io.IOException("interrupted write");
    }));
    Assertions.assertEquals("previous complete archive", Files.readString(output));
    try (var files = Files.list(tempDir)) {
      Assertions.assertEquals(List.of(output), files.toList());
    }
    Common.writeAtomically(output, "new complete archive".getBytes(StandardCharsets.UTF_8));
    Assertions.assertEquals("new complete archive", Files.readString(output));
  }

  @Test
  void configurationRejectsUnsupportedVersionsAndWrongTypesAndWarnsForUnknownKeys() throws Exception {
    Path config = tempDir.resolve("config.json");
    for (String json : List.of("[]", "{\"configVersion\":2}", "{\"configVersion\":1.5}",
        "{\"searchIndex\":{\"enabled\":\"false\"}}", "{\"searchIndex\":true}")) {
      Files.writeString(config, json);
      Assertions.assertThrows(RuntimeException.class, () -> EapdfConfig.load(config));
    }
    Files.writeString(config, "{\"configVersion\":1,\"searchIndex\":{\"enabled\":false,\"typo\":true},\"accessibility\":{\"experimental\":{\"altTextGeneratedImages\":true}}}");
    ByteArrayOutputStream warnings = new ByteArrayOutputStream();
    PrintStream previous = System.err;
    try {
      System.setErr(new PrintStream(warnings, true, StandardCharsets.UTF_8));
      Assertions.assertFalse(EapdfConfig.load(config).searchIndex.enabled);
    } finally {
      System.setErr(previous);
    }
    Assertions.assertTrue(warnings.toString(StandardCharsets.UTF_8).contains("searchIndex.typo"));
    Assertions.assertTrue(warnings.toString(StandardCharsets.UTF_8).contains("unavailable"));
  }

  @Test
  void collectionStartsWithStatisticsAndCollectionInstructions() throws Exception {
    {
      for (String profile : List.of("c", "ci")) {
        Path output = tempDir.resolve("minimal_1" + profile + ".pdf");
        EmailRecord record = AttachmentProfilePolicyTests.record("Optional features off");
        PdfMailWriter.writeEaPdfCollection(output, List.of(record), TestSupport.fontPath(), TestSupport.iccPath(), false, tempDir, profile);
        try (PDDocument document = Loader.loadPDF(output.toFile())) {
          String text = new PDFTextStripper().getText(document).replaceAll("\\s+", " ");
          Assertions.assertTrue(text.contains("Email Collection"));
          Assertions.assertFalse(text.contains("Optional features off"));
          Assertions.assertEquals(1, document.getNumberOfPages());
          Assertions.assertTrue(text.contains("EA-PDF 1" + profile));
          Assertions.assertTrue(text.contains("Messages 1"), text);
          Assertions.assertTrue(text.contains("Folders 1"), text);
          Assertions.assertTrue(text.contains("Attachments 1"), text);
          Assertions.assertTrue(text.contains("select a message in the Messages pane"), text);
          Assertions.assertEquals("ci".equals(profile), text.contains("Source email files and attachment contents are omitted"));
          Assertions.assertFalse(text.contains("Finding Aid"));
          Assertions.assertFalse(text.contains("Email converted by ThinkBox"));
          var files = AttachmentProfilePolicyTests.files(document);
          Assertions.assertFalse(files.keySet().stream().anyMatch(name -> name.endsWith(".xlsx") || name.equals("Finding_Aid.pdf")));
          PreservationRegressionTests.assertDPartTree(document);
          for (var file : files.values()) {
            if (!"Contained EA-PDF message".equals(file.getCOSObject().getString(org.apache.pdfbox.cos.COSName.DESC))) continue;
            try (PDDocument child = Loader.loadPDF(AttachmentProfilePolicyTests.bytes(file))) {
              Assertions.assertFalse(new PDFTextStripper().getText(child).contains("Email converted by ThinkBox"));
            }
          }
        }
        Assertions.assertFalse(Files.exists(output.resolveSibling(output.getFileName().toString().replace(".pdf", "_index.xlsx"))));
      }
    }
  }

  @Test
  void collectionSummaryCountsMessagesOnceAcrossFolderAliases() throws Exception {
    var first = AttachmentProfilePolicyTests.record("First subject must not appear on cover");
    first.folderMemberships.addAll(List.of("Collection/Inbox", "Collection/Sent"));
    var second = AttachmentProfilePolicyTests.record("Second subject must not appear on cover");
    second.folderMemberships.add("Collection/Sent");
    second.sourceProblems.add("Missing original data");
    try (var cover = new PayloadStore(); var document = PdfCollectionSupport.buildCollectionStartPage(
        List.of(first, second), "ci", TestSupport.fontPath(), false, cover.createPdf())) {
      String text = new PDFTextStripper().getText(document);
      Assertions.assertTrue(text.contains("Messages 2"), text);
      Assertions.assertTrue(text.contains("Folders 2"), text);
      Assertions.assertTrue(text.contains("Attachments 2"), text);
      Assertions.assertTrue(text.contains("INCOMPLETE SOURCE"), text);
      Assertions.assertTrue(text.contains("1 message(s) have source-data warnings"), text);
      Assertions.assertFalse(text.contains(first.subject));
      Assertions.assertFalse(text.contains(second.subject));
      Assertions.assertEquals(1, document.getNumberOfPages());
    }
  }

  @Test
  void structuredFolderMembershipsPreserveCommasAndDistinctSanitizedNames() throws Exception {
    EmailRecord pst = AttachmentProfilePolicyTests.record("PST folder");
    pst.folderPath = "Root/Team, Finance";
    pst.folderMemberships.add(pst.folderPath);
    EmailRecord similar = AttachmentProfilePolicyTests.record("Different folder");
    similar.folderPath = "Root_Team, Finance";
    similar.folderMemberships.add(similar.folderPath);
    EmailRecord gmail = AttachmentProfilePolicyTests.record("Gmail labels");
    gmail.folderMemberships.addAll(GmailDownloadToPdf.messageLabelNames(List.of("Label_1", "Label_2"), Map.of("Label_1", "Team, Finance", "Label_2", "Projects"), "ALL_MAIL"));
    Assertions.assertEquals(List.of("Root/Team, Finance"), PdfCollectionSupport.collectionGroupNames(pst));
    Assertions.assertEquals(List.of("Team, Finance", "Projects"), PdfMailWriter.collectionGroupNames(gmail));
    var sections = PdfCollectionSupport.buildFolderSections(List.of(pst, similar, gmail));
    Assertions.assertEquals(4, sections.size());
    var folders = PdfCollectionSupport.buildCollectionFolders(sections);
    Assertions.assertEquals(4, folders.stream().map(folder -> folder.name).distinct().count());
    Assertions.assertEquals(List.of("Root/Team, Finance", "Root_Team, Finance"), sections.stream().map(section -> section.folderName).filter(name -> name.startsWith("Root")).toList());
    for (String profile : List.of("c", "ci")) {
      Path output = tempDir.resolve("folder_identity_1" + profile + ".pdf");
      PdfMailWriter.writeEaPdfCollection(output, List.of(pst, similar), TestSupport.fontPath(), TestSupport.iccPath(), false, tempDir, profile);
      try (PDDocument document = Loader.loadPDF(output.toFile())) {
        Assertions.assertEquals(2, TestSupport.folderNames(document).size());
        Assertions.assertEquals(2, TestSupport.folderNames(document).stream().distinct().count());
        Assertions.assertEquals(2, AttachmentProfilePolicyTests.files(document).values().stream()
            .filter(file -> "Contained EA-PDF message".equals(file.getCOSObject().getString(org.apache.pdfbox.cos.COSName.DESC))).count());
      }
    }
  }

  @Test
  void collectionCompatibilityEntrypointsUseTheCompleteSharedSchema() throws Exception {
    try (PDDocument document = new PDDocument()) {
      PdfMailWriter.addTopLevelCollectionDictionary(document, List.of());
      List<String> required = List.of("To", "From", "Sent", "Subject", "Message-ID", "Cc", "Bcc", "Size", "Attachments");
      Assertions.assertTrue(TestSupport.schemaFieldNames(document).containsAll(required));
      PdfMailWriter.addMessageCollectionDictionary(document);
      Assertions.assertTrue(TestSupport.schemaFieldNames(document).containsAll(required));
    }
  }
}
