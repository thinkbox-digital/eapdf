package eapdf;

import static org.junit.jupiter.api.Assertions.*;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;
import java.util.regex.Pattern;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.poi.poifs.filesystem.DirectoryNode;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class OutlookSourceTests {
  static byte[] source(String name) throws Exception {
    Path path = Path.of("..", "in", name);
    org.junit.jupiter.api.Assumptions.assumeTrue(Files.isRegularFile(path), "Optional source fixture absent: " + name);
    return Files.readAllBytes(path);
  }

  // Required synthetic fixture: missing resources fail instead of silently skipping coverage.
  static byte[] nativeReplyFixture() throws Exception {
    return Files.readAllBytes(Path.of("../src/test/resources/eapdf/outlook-regression/native-reply.msg"));
  }

  private static byte[] attachmentFixture(boolean transportHeaders) throws IOException {
    try (var storage = new POIFSFileSystem(); var output = new ByteArrayOutputStream()) {
      var root = storage.getRoot();
      var properties = ByteBuffer.allocate(48).order(ByteOrder.LITTLE_ENDIAN);
      properties.putInt(16, 1).putInt(20, 1); // One recipient and one attachment.
      long sent = (11644473600L + java.time.Instant.parse("2026-01-01T00:00:00Z").getEpochSecond()) * 10_000_000L;
      properties.position(32).putInt(0x00390040).putInt(6).putLong(sent); // PidTagClientSubmitTime
      root.createDocument("__properties_version1.0", new ByteArrayInputStream(properties.array()));
      writeMsgText(root, "001A", "IPM.Note");
      writeMsgText(root, "0037", "Attachment evidence");
      writeMsgText(root, "1035", "<attachment@example.org>");
      writeMsgText(root, "0E04", "Recipient");
      writeMsgText(root, "5D01", "sender@example.org");
      if (transportHeaders) writeMsgText(root, "007D", "Subject: Attachment evidence\r\n\r\n");

      var recipient = (DirectoryNode) root.createDirectory("__recip_version1.0_#00000000");
      var recipientProperties = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
      recipientProperties.position(8).putInt(0x0c150003).putInt(6).putInt(1); // PidTagRecipientType (To)
      recipient.createDocument("__properties_version1.0", new ByteArrayInputStream(recipientProperties.array()));
      writeMsgText(recipient, "3001", "Recipient");
      writeMsgText(recipient, "39FE", "recipient@example.org");

      var attachment = (DirectoryNode) root.createDirectory("__attach_version1.0_#00000000");
      var attachmentProperties = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
      attachmentProperties.position(8).putInt(0x37050003).putInt(6).putInt(1); // PidTagAttachMethod (by value)
      attachment.createDocument("__properties_version1.0", new ByteArrayInputStream(attachmentProperties.array()));
      writeMsgText(attachment, "3707", "example.txt");
      writeMsgText(attachment, "370E", "text/plain");
      writeMsgText(attachment, "3712", "unreferenced@example.org");
      attachment.createDocument("__substg1.0_37010102",
          new ByteArrayInputStream("Example attachment bytes".getBytes(StandardCharsets.UTF_8)));
      storage.writeFilesystem(output);
      return output.toByteArray();
    }
  }

  @Test void storageAtTheDepthLimitRetainsItsEvidence() throws Exception {
    byte[] withHeaders = nestedStorage(128, true);
    var evidence = OutlookSource.inspect(withHeaders);
    assertNotNull(evidence);
    assertEquals("Subject: Nested storage\r\n\r\n", new String(evidence.headers(), StandardCharsets.UTF_8));
    assertEquals(List.of(), evidence.attachments());

    byte[] withoutHeaders = nestedStorage(128, false);
    var core = OutlookSource.nativeCore(withoutHeaders);
    assertNotNull(core);
    assertEquals("Nested storage", core.text().get("Subject"));
    assertEquals(List.of(), core.attachments());
    assertEquals("", OutlookSource.standaloneContent(withoutHeaders).get("storage/".repeat(128)));
  }

  @Test void storageAboveTheDepthLimitLeavesSourceEvidenceUnavailable() throws Exception {
    byte[] withHeaders = nestedStorage(129, true);
    byte[] withoutHeaders = nestedStorage(129, false);
    assertNull(OutlookSource.inspect(withHeaders));
    assertNull(OutlookSource.nativeCore(withoutHeaders));
    assertEquals("MSG storage nesting exceeds the inspection limit",
        assertThrows(IOException.class, () -> OutlookSource.standaloneContent(withoutHeaders)).getMessage());

    var factory = javax.xml.parsers.DocumentBuilderFactory.newInstance();
    var document = factory.newDocumentBuilder().newDocument();
    var email = document.createElementNS(EaPdfChecks.RDF, "rdf:li");
    document.appendChild(email);
    nativeField(email, "Mail_GUID", "uuid:source");
    nativeField(email, "Sent", "2026-01-01T00:00:00Z");
    var spec = new COSDictionary();
    var file = new EaPdfChecks.Embedded("source.msg", spec, null, withoutHeaders,
        "source.msg", "application/vnd.ms-outlook", "", "Source");
    try (var report = new JavaValidation.Report("MSG storage depth")) {
      new MetadataChecks(report, List.of(file), List.of(spec), List.of(email), List.of(), List.of(), "s").emails();
      var findings = report.items.asList().stream().map(item -> item.getAsJsonObject()).toList();
      assertTrue(findings.stream().anyMatch(item -> "VALIDATION_INCOMPLETE".equals(item.get("code").getAsString())
          && "MESSAGE_SOURCE_COVERAGE".equals(item.getAsJsonObject("details").get("rule").getAsString())));
      assertTrue(findings.stream().noneMatch(item -> "FAIL".equals(item.get("level").getAsString())), findings.toString());
    }
  }

  private static byte[] nestedStorage(int depth, boolean transportHeaders) throws IOException {
    try (var storage = new POIFSFileSystem(); var output = new ByteArrayOutputStream()) {
      DirectoryNode root = storage.getRoot();
      root.createDocument("__properties_version1.0", new ByteArrayInputStream(new byte[32]));
      writeMsgText(root, "001A", "IPM.Note");
      writeMsgText(root, "0037", "Nested storage");
      if (transportHeaders) writeMsgText(root, "007D", "Subject: Nested storage\r\n\r\n");
      DirectoryNode parent = root;
      for (int level = 0; level < depth; level++) parent = (DirectoryNode) parent.createDirectory("storage");
      storage.writeFilesystem(output);
      return output.toByteArray();
    }
  }

  private static void writeMsgText(DirectoryNode directory, String tag, String value) throws IOException {
    directory.createDocument("__substg1.0_" + tag + "001F", new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_16LE)));
  }

  @Test void inlineReferenceIndexAgreesWithTheOriginalRegex() throws IOException {
    String[][] cases = {
        {"cid:two words>", "two words"}, {"cid:'a\"b'", "a\"b"}, {"cid:\"a'b\"", "a'b"},
        {"cid:'first>", "'first"}, {"cid:\"first>", "\"first"}, {"cid:''first>", "'first"},
        {"cid:<a>}", "<a>"}, {"cid:a\\b}", "a\\b"}, {"cid:a}b\\", "a}b"}, {"cid:name>", "name>"},
        {"x-cid:name", "name"}, {"cid:nameLong>", "name"}, {"cid:Name>", "name"}, {"CID:name>", "name"},
        {"cid:café>", "café"}, {"cid:name\u0085", "name"}, {"cid:name\u0085later", "name"},
        {"cid:name\u2028", "name"}, {"cid:name\u2029", "name"}, {"cid:name\u00a0", "name"},
        {"cid:name\r\n", "name"}, {"cid:name\u000b!", "name"}, {"cid:", "a"}, {"cid:'", "a"},
        {"", "name"}, {"cid:", ""}, {"cid:a cid:b>", "b"}
    };
    for (String[] pair : cases) assertInlineAgreement(pair[0], pair[1]);

    var random = new Random(0x434944);
    String[] prefixes = {"cid:", "cid:'", "cid:\"", "CID:", "x-cid:", ""};
    String[] endings = {"", "'", "\"", " ", "\r\n", ">", "\\", "}", "x", "\u0085", "\u00a0"};
    for (int trial = 0; trial < 4000; trial++) {
      String reference = randomCidText(random);
      var body = new StringBuilder(randomCidText(random));
      int occurrences = random.nextInt(8);
      for (int index = 0; index < occurrences; index++) {
        body.append(prefixes[random.nextInt(prefixes.length)]);
        body.append(random.nextBoolean() ? reference : randomCidText(random));
        body.append(endings[random.nextInt(endings.length)]);
      }
      assertInlineAgreement(body.toString(), reference);
    }
  }

  @Test void inlineReferenceBudgetIsSharedAcrossLookups() throws IOException {
    var references = new OutlookSource.InlineReferences("cid:a cid:b", 4);
    assertTrue(references.contains("a"));
    assertEquals("MSG inline attachment reference scan exceeds the inspection limit",
        assertThrows(IOException.class, () -> references.contains("b")).getMessage());
  }

  private static void assertInlineAgreement(String body, String reference) throws IOException {
    boolean original = !reference.isEmpty() && reference.codePoints().noneMatch(c -> c > 127)
        && Pattern.compile("cid:['\"]?" + Pattern.quote(reference) + "(?=['\"\\s>\\\\}]|$)").matcher(body).find();
    assertEquals(original, new OutlookSource.InlineReferences(body, 4096).contains(reference),
        () -> "Body [" + body + "], reference [" + reference + "]");
  }

  private static String randomCidText(Random random) {
    String alphabet = "aAbB09 :'\"<>\\}\t\r\n\f\u000b\u0085\u00a0ü";
    int length = random.nextInt(10);
    var text = new StringBuilder(length);
    for (int index = 0; index < length; index++) text.append(alphabet.charAt(random.nextInt(alphabet.length())));
    return text.toString();
  }

  @Test void originalStoredHeadersAndBodyTypesAreAvailable() throws Exception {
    var evidence = OutlookSource.inspect(source("TxtSampleEmail.msg"));
    assertNotNull(evidence);
    assertTrue(new String(evidence.headers(), StandardCharsets.UTF_8).contains("Subject: TxtSampleEmail"));
    assertEquals(List.of("text/plain", "text/rtf"), evidence.bodyTypes());
    assertTrue(evidence.attachments().isEmpty());
  }

  @Test void exactByValuePayloadIsInspectedWithoutInventingMissingMimeType() throws Exception {
    byte[] bytes = source("TxtSampleEmailWithAttachment.msg");
    var evidence = OutlookSource.inspect(bytes);
    assertNotNull(evidence); assertEquals(1, evidence.attachments().size());
    var attachment = evidence.attachments().getFirst();
    assertEquals(List.of("SampleAttachment.pdf"), attachment.names());
    assertEquals("", attachment.contentType());
    try (var storage = new POIFSFileSystem(new ByteArrayInputStream(bytes));
         var stream = ((org.apache.poi.poifs.filesystem.DirectoryNode) storage.getRoot().getEntry("__attach_version1.0_#00000000"))
             .createDocumentInputStream("__substg1.0_37010102")) {
      byte[] original = stream.readAllBytes();
      assertEquals(original.length, attachment.size());
      assertEquals(HexFormat.of().formatHex(java.security.MessageDigest.getInstance("MD5").digest(original)), attachment.md5());
    }
  }

  @Test void unsupportedEvidenceDoesNotBecomeAPass() throws Exception {
    assertNull(OutlookSource.inspect(attachmentFixture(false)));
    assertNull(OutlookSource.inspect(source("sample.eml")));
  }

  @ParameterizedTest @CsvSource({"Subject,Wrong,MESSAGE_METADATA_MATCH_SOURCE", "SizeInBytes,1,MESSAGE_METADATA_MATCH_SOURCE",
      "Sent,2026-01-01T00:00:00Z,MESSAGE_METADATA_MATCH_SOURCE", "messageid,wrong-id,MESSAGE_METADATA_MATCH_SOURCE"})
  void sourceContradictionsAreRejected(String property, String value, String code) throws Exception {
    var report = compare(property, value);
    assertTrue(report.items.asList().stream().map(item -> item.getAsJsonObject()).anyMatch(item ->
        code.equals(item.get("code").getAsString()) && "FAIL".equals(item.get("level").getAsString())), report.items.toString());
  }

  @Test void originalMetadataBindsToTheMsgAndPasses() throws Exception {
    var report = compare("Subject", "TxtSampleEmail");
    assertTrue(report.items.asList().stream().map(item -> item.getAsJsonObject()).anyMatch(item ->
        "MESSAGE_SOURCE_COVERAGE".equals(item.get("code").getAsString()) && "PASS".equals(item.get("level").getAsString())));
    assertTrue(report.items.asList().stream().map(item -> item.getAsJsonObject()).noneMatch(item ->
        "FAIL".equals(item.get("level").getAsString())), report.items.toString());
  }

  private JavaValidation.Report compare(String property, String value) throws Exception {
    byte[] bytes = source("TxtSampleEmail.msg");
    String xml = "<rdf:RDF xmlns:rdf='" + EaPdfChecks.RDF + "' xmlns:m='" + EaPdfChecks.MAIL + "' xmlns:foaf='" + EaPdfChecks.FOAF + "'>"
        + "<rdf:li rdf:parseType='Resource'><m:Mail_GUID>uuid:source</m:Mail_GUID><m:Subject>TxtSampleEmail</m:Subject>"
        + "<m:messageid>&lt;6BA412B7BBD2FD42861293C22F31BF8F1AECAB77@pifmbx04.Leeds.gov.uk&gt;</m:messageid>"
        + "<m:Sent>2017-10-23T08:31:27+01:00</m:Sent><m:SizeInBytes>" + bytes.length + "</m:SizeInBytes>"
        + "<m:To><rdf:Seq><rdf:li rdf:parseType='Resource'><foaf:mbox rdf:resource='mailto:Chris.Wilson@leeds.gov.uk'/></rdf:li></rdf:Seq></m:To>"
        + "<m:From><rdf:Seq><rdf:li rdf:parseType='Resource'><foaf:mbox rdf:resource='mailto:Chris.Wilson@leeds.gov.uk'/></rdf:li></rdf:Seq></m:From>"
        + "</rdf:li></rdf:RDF>";
    var factory = javax.xml.parsers.DocumentBuilderFactory.newInstance(); factory.setNamespaceAware(true);
    var document = factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    var email = (org.w3c.dom.Element) document.getDocumentElement().getFirstChild();
    ((org.w3c.dom.Element) email.getElementsByTagNameNS(EaPdfChecks.MAIL, property).item(0)).setTextContent(value);
    var spec = new COSDictionary();
    var file = new EaPdfChecks.Embedded("source.msg", spec, null, bytes, "source.msg", "application/vnd.ms-outlook",
        HexFormat.of().formatHex(java.security.MessageDigest.getInstance("MD5").digest(bytes)), "Source");
    var report = new JavaValidation.Report("MSG comparison");
    new MetadataChecks(report, List.of(file), List.of(spec), List.of(email), List.of(), List.of(), "s").emails();
    return report;
  }

  @Test void nativeCorePreservesTheStoredSubmissionInstantAndDoesNotClaimHeaders() throws Exception {
    var core = OutlookSource.nativeCore(nativeReplyFixture());
    assertNotNull(core);
    assertEquals(java.time.Instant.parse("2019-10-08T14:07:48.3287079Z"), core.sent());
    assertEquals("Synthetic Outlook regression", core.text().get("Subject"));
    assertEquals(nativeReplyFixture().length, core.size());
    assertEquals("<parent@example.org>", core.reply());
    assertTrue(core.attachments().isEmpty());
    assertFalse(core.addresses().containsKey("From"), "An unresolved represented author must not borrow the delegate mailbox");
    assertNull(OutlookSource.inspect(nativeReplyFixture()));
    assertNull(OutlookSource.nativeCore(source("TxtSampleEmail.msg")));
    assertEquals(1, OutlookSource.nativeCore(attachmentFixture(false)).attachments().size());
  }

  @ParameterizedTest @CsvSource({"Subject,Wrong,MESSAGE_METADATA_MATCH_SOURCE", "SizeInBytes,1,MESSAGE_METADATA_MATCH_SOURCE",
      "Sent,2019-10-16T12:40:52Z,MESSAGE_METADATA_MATCH_SOURCE", "Sent,2019-10-08T14:07:48Z,MESSAGE_METADATA_MATCH_SOURCE", "NumberAttachments,1,MESSAGE_METADATA_MATCH_SOURCE"})
  void nativeCoreRejectsDefiniteContradictions(String property, String value, String code) throws Exception {
    var report = nativeReplyComparison(property, value);
    assertTrue(report.items.asList().stream().map(item -> item.getAsJsonObject()).anyMatch(item ->
        code.equals(item.get("code").getAsString()) && "FAIL".equals(item.get("level").getAsString())), report.items.toString());
    assertTrue(report.items.asList().stream().map(item -> item.getAsJsonObject()).anyMatch(item ->
        "MESSAGE_SOURCE_COVERAGE".equals(item.get("code").getAsString()) && "PASS".equals(item.get("level").getAsString())), report.items.toString());
  }

  @Test void matchingSyntheticNativeMetadataHasNoContradictions() throws Exception {
    var report = nativeReplyComparison(null, null);
    assertFalse(report.items.asList().stream().anyMatch(item ->
        "FAIL".equals(item.getAsJsonObject().get("level").getAsString())), report.items.toString());
    assertTrue(report.items.asList().stream().anyMatch(item ->
        "MESSAGE_SOURCE_COVERAGE".equals(item.getAsJsonObject().get("code").getAsString())
        && "PASS".equals(item.getAsJsonObject().get("level").getAsString())), report.items.toString());
  }

  private JavaValidation.Report nativeReplyComparison(String property, String value) throws Exception {
    byte[] bytes = nativeReplyFixture();
    String xml = "<rdf:RDF xmlns:rdf='" + EaPdfChecks.RDF + "' xmlns:m='" + EaPdfChecks.MAIL + "' xmlns:foaf='" + EaPdfChecks.FOAF + "'>"
        + "<rdf:li rdf:parseType='Resource'><m:Mail_GUID>uuid:source</m:Mail_GUID><m:Subject>Synthetic Outlook regression</m:Subject>"
        + "<m:messageid>&lt;synthetic-outlook@example.org&gt;</m:messageid>"
        + "<m:Sent>2019-10-08T14:07:48.3287079Z</m:Sent><m:SizeInBytes>" + bytes.length + "</m:SizeInBytes>"
        + "<m:To><rdf:Seq><rdf:li rdf:parseType='Resource'><foaf:Agent foaf:mbox='mailto:first@example.org'/></rdf:li></rdf:Seq></m:To>"
        + "<m:In-Reply-To><rdf:Bag><rdf:li>&lt;parent@example.org&gt;</rdf:li></rdf:Bag></m:In-Reply-To>"
        + "<m:NumberAttachments>0</m:NumberAttachments></rdf:li></rdf:RDF>";
    var factory = javax.xml.parsers.DocumentBuilderFactory.newInstance(); factory.setNamespaceAware(true);
    var document = factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    var email = (org.w3c.dom.Element) document.getDocumentElement().getFirstChild();
    if (property != null) ((org.w3c.dom.Element) email.getElementsByTagNameNS(EaPdfChecks.MAIL, property).item(0)).setTextContent(value);
    var spec = new COSDictionary();
    var file = new EaPdfChecks.Embedded("source.msg", spec, null, bytes, "source.msg", "application/vnd.ms-outlook", "", "Source");
    var report = new JavaValidation.Report("synthetic native MSG comparison");
    new MetadataChecks(report, List.of(file), List.of(spec), List.of(email), List.of(), List.of(), "s").emails();
    return report;
  }

  @Test void redirectAnnotationsAreComparedUsingTheirStoredDestinations() {
    var destinations = PageContentChecks.annotationUriCandidates("https://webmail.example.org/redirect?URL=http%3a%2f%2fwww.example.org%2f");
    assertTrue(PageContentChecks.urlHasMatchingAnnotation("www.example.org", destinations, "www.example.org"));
    assertFalse(PageContentChecks.urlHasMatchingAnnotation("www.other.org", destinations, "www.other.org"));
    assertFalse(PageContentChecks.annotationUriCandidates("https://webmail.example.org/?ignored=http%3a%2f%2fwww.other.org%2f").contains("http://www.other.org"));
    assertTrue(PageContentChecks.urlHasMatchingAnnotation("https://example.org/path", java.util.Set.of("https://example.org/path/continued"),
        "https://example.org/path\n/continued\n"));
  }

  @ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(strings = {"missing", "wrong", "duplicate", "local-case"})
  void nativeRecipientContradictionsAreRejected(String change) throws Exception {
    var report = nativeComparison((email, attachment) -> {
      var to = (org.w3c.dom.Element) email.getElementsByTagNameNS(EaPdfChecks.MAIL, "To").item(0);
      var seq = (org.w3c.dom.Element) to.getFirstChild();
      var agent = (org.w3c.dom.Element) to.getElementsByTagNameNS(EaPdfChecks.FOAF, "Agent").item(0);
      if ("missing".equals(change)) email.removeChild(to);
      else if ("duplicate".equals(change)) seq.appendChild(seq.getFirstChild().cloneNode(true));
      else {
        String mailbox = agent.getAttributeNS(EaPdfChecks.FOAF, "mbox");
        if ("local-case".equals(change)) {
          int at = mailbox.lastIndexOf('@');
          mailbox = mailbox.substring(0, at).toUpperCase(java.util.Locale.ROOT) + mailbox.substring(at);
        } else mailbox = "mailto:wrong@example.org";
        agent.setAttributeNS(EaPdfChecks.FOAF, "foaf:mbox", mailbox);
      }
    });
    assertFailure(report, "missing".equals(change) ? "MESSAGE_CORE_FIELDS_SOURCE_REQUIRED" : "MESSAGE_METADATA_MATCH_SOURCE");
  }

  @ParameterizedTest @CsvSource({"CheckSum,00000000000000000000000000000000", "SizeInBytes,1", "Filename,wrong.bin"})
  void originalAttachmentFactsDoNotPretendToValidateAbsentStoredBytes(String property, String value) throws Exception {
    var report = nativeComparison((email, attachment) ->
        ((org.w3c.dom.Element) attachment.getElementsByTagNameNS(EaPdfChecks.MAIL, property).item(0)).setTextContent(value));
    if ("Filename".equals(property)) assertFailure(report, "ATTACHMENT_XMP_FILENAME_MATCH_SOURCE");
    else assertFalse(report.items.asList().stream().anyMatch(item -> java.util.Set.of("ATTACHMENT_XMP_SIZE_MATCH", "ATTACHMENT_XMP_CHECKSUM_MATCH").contains(item.getAsJsonObject().get("code").getAsString())
        && "FAIL".equals(item.getAsJsonObject().get("level").getAsString())), "Only original metadata was compared; no stored native bytes were supplied to this helper.");
  }

  @Test void matchingNativeAddressesAndAttachmentsDoNotPretendHeadersWereAvailable() throws Exception {
    var report = nativeComparison((email, attachment) -> {
      var to = (org.w3c.dom.Element) email.getElementsByTagNameNS(EaPdfChecks.MAIL, "To").item(0);
      var agent = (org.w3c.dom.Element) to.getElementsByTagNameNS(EaPdfChecks.FOAF, "Agent").item(0);
      String mailbox = agent.getAttributeNS(EaPdfChecks.FOAF, "mbox");
      int at = mailbox.lastIndexOf('@');
      agent.setAttributeNS(EaPdfChecks.FOAF, "foaf:mbox", mailbox.substring(0, at) + mailbox.substring(at).toUpperCase(java.util.Locale.ROOT));
    });
    assertTrue(report.items.asList().stream().noneMatch(item -> "FAIL".equals(item.getAsJsonObject().get("level").getAsString())), report.items.toString());
    assertFalse(report.items.asList().stream().anyMatch(item -> "ATTACHMENT_XMP_CONTENTTYPE_MATCH".equals(item.getAsJsonObject().get("code").getAsString())
        && "WARN".equals(item.getAsJsonObject().get("level").getAsString())), report.items.toString());
    assertTrue(report.items.asList().stream().anyMatch(item -> "MESSAGE_SOURCE_COVERAGE".equals(item.getAsJsonObject().get("code").getAsString())
        && "PASS".equals(item.getAsJsonObject().get("level").getAsString())));
  }

  @Test void unknownRecipientTypeAndDifferentRepresentedAuthorRemainUnknown() throws Exception {
    try (var storage = new POIFSFileSystem(new ByteArrayInputStream(attachmentFixture(false)))) {
      var directory = (org.apache.poi.poifs.filesystem.DirectoryNode) storage.getRoot().getEntry("__recip_version1.0_#00000000");
      byte[] bytes;
      try (var input = directory.createDocumentInputStream("__properties_version1.0")) { bytes = input.readAllBytes(); }
      var buffer = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN);
      for (int index = 8; index + 16 <= bytes.length; index += 16) if (buffer.getInt(index) == 0x0c150003) buffer.putInt(index + 8, 99);
      directory.getEntry("__properties_version1.0").delete();
      directory.createDocument("__properties_version1.0", new ByteArrayInputStream(bytes));
      var output = new java.io.ByteArrayOutputStream(); storage.writeFilesystem(output);
      var core = OutlookSource.nativeCore(output.toByteArray()); assertNotNull(core);
      assertFalse(core.addresses().containsKey("To")); assertFalse(core.addresses().containsKey("Cc")); assertFalse(core.addresses().containsKey("Bcc"));
      assertTrue(core.addresses().containsKey("From"));
    }
    assertFalse(OutlookSource.nativeCore(nativeReplyFixture()).addresses().containsKey("From"));
  }

  @Test void emptyRawTextCannotReplaceKnownNativeMailboxes() throws Exception {
    assertFailure(nativeComparison((email, attachment) -> nativeField(email, "Raw-To", "")), "MESSAGE_METADATA_MATCH_SOURCE");
  }

  @Test void nestedMessagesHaveContentEvidenceAndCidIsNotAlwaysInline() throws Exception {
    var nested = OutlookSource.nativeCore(source("EmailWithInnerMailAndAttachments.MSG"));
    assertNotNull(nested); assertNotNull(nested.attachments());
    assertTrue(nested.attachments().stream().anyMatch(a -> !a.nestedContent().isEmpty()));
    var ordinary = OutlookSource.inspect(attachmentFixture(true));
    assertNotNull(ordinary); assertNotNull(ordinary.attachments());
    assertEquals(List.of("example.txt"), ordinary.attachments().getFirst().names());
  }

  private static void assertFailure(JavaValidation.Report report, String code) {
    assertTrue(report.items.asList().stream().anyMatch(item -> code.equals(item.getAsJsonObject().get("code").getAsString())
        && "FAIL".equals(item.getAsJsonObject().get("level").getAsString())), report.items.toString());
  }

  private JavaValidation.Report nativeComparison(java.util.function.BiConsumer<org.w3c.dom.Element, org.w3c.dom.Element> change) throws Exception {
    byte[] bytes = attachmentFixture(false); var core = OutlookSource.nativeCore(bytes); assertNotNull(core);
    var factory = javax.xml.parsers.DocumentBuilderFactory.newInstance(); factory.setNamespaceAware(true);
    var document = factory.newDocumentBuilder().newDocument();
    var email = document.createElementNS(EaPdfChecks.RDF, "rdf:li"); document.appendChild(email);
    var values = new java.util.HashMap<>(core.text());
    values.put("Mail_GUID", "uuid:source"); values.put("Sent", core.sent().toString());
    values.put("SizeInBytes", String.valueOf(core.size())); values.put("NumberAttachments", String.valueOf(core.attachments().size()));
    for (var entry : values.entrySet()) nativeField(email, entry.getKey(), entry.getValue());
    if (!core.reply().isEmpty()) {
      var property = nativeField(email, "In-Reply-To", "");
      var bag = document.createElementNS(EaPdfChecks.RDF, "rdf:Bag"); property.appendChild(bag);
      var item = document.createElementNS(EaPdfChecks.RDF, "rdf:li"); item.setTextContent(core.reply()); bag.appendChild(item);
    }
    for (var entry : core.addresses().entrySet()) {
      var property = nativeField(email, entry.getKey(), "");
      var seq = document.createElementNS(EaPdfChecks.RDF, "rdf:Seq"); property.appendChild(seq);
      for (String address : entry.getValue()) {
        var item = document.createElementNS(EaPdfChecks.RDF, "rdf:li"); seq.appendChild(item);
        var agent = document.createElementNS(EaPdfChecks.FOAF, "foaf:Agent"); item.appendChild(agent);
        agent.setAttributeNS(EaPdfChecks.FOAF, "foaf:mbox", "mailto:" + address);
      }
    }
    var attachment = document.createElementNS(EaPdfChecks.RDF, "rdf:li");
    var original = core.attachments().getFirst();
    nativeField(attachment, "Filename", original.names().getFirst()); nativeField(attachment, "SizeInBytes", String.valueOf(original.size()));
    nativeField(attachment, "Content-Type", original.contentType()); nativeField(attachment, "CheckSum", original.md5());
    nativeField(attachment, "Mail_GUID", "uuid:source");
    change.accept(email, attachment);
    var spec = new COSDictionary();
    var file = new EaPdfChecks.Embedded("source.msg", spec, null, bytes, "source.msg", "application/vnd.ms-outlook", "", "Source");
    var report = new JavaValidation.Report("native MSG address and attachment comparison");
    new MetadataChecks(report, List.of(file), List.of(spec), List.of(email), List.of(), List.of(attachment), "s").emails();
    return report;
  }

  private static org.w3c.dom.Element nativeField(org.w3c.dom.Element parent, String field, String value) {
    var element = parent.getOwnerDocument().createElementNS(EaPdfChecks.MAIL, "m:" + field);
    element.setTextContent(value); parent.appendChild(element); return element;
  }

}
