package eapdf;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import static org.junit.jupiter.api.Assertions.*;

class InputFormatHardeningTests {
  @TempDir Path directory;
  private static final String UTF8_BOM = "efbbbf";

  @Test
  void emlFileBomPreservesSenderRenderedBodyAndEmbeddedOriginal() throws Exception {
    byte[] raw = prepend(UTF8_BOM,
        TextDecodeWarningTests.message("text/plain; charset=UTF-8", bytes("Café", "UTF-8")));
    Path source = Files.write(directory.resolve("bom.eml"), raw);
    EmailRecord record = EmlReader.readEml(source.toString(), "", List.of(), false);
    assertEquals("sender@example.org", record.rawFrom);
    assertEquals("message/rfc822", record.sourceMime);
    byte[] pdf = PdfMailWriter.buildSingleMessagePdf(directory.resolve("mail.pdf"), record,
        TestSupport.fontPath(), TestSupport.iccPath(), false, directory, 1, "s").pdfBytes;
    try (var document = Loader.loadPDF(pdf)) {
      String text = new PDFTextStripper().getText(document);
      assertTrue(text.contains("sender@example.org"));
      assertTrue(text.contains("Café"));
      var sources = AttachmentProfilePolicyTests.files(document);
      assertEquals(1, sources.size());
      assertArrayEquals(raw, AttachmentProfilePolicyTests.bytes(sources.values().iterator().next()));
    }
  }

  @ParameterizedTest
  @CsvSource({"UTF-8,efbbbf", "UTF-16BE,feff", "UTF-16LE,fffe", "UTF-32BE,0000feff", "UTF-32LE,fffe0000"})
  void undeclaredMimeCharsetRecoversFromBomWithoutLosingInteriorFeff(String charset, String bom) throws Exception {
    String body = "Café\ufeff郵件";
    byte[] wireBody = Base64.getEncoder().encode(prepend(bom, bytes(body, charset)));
    var record = TextDecodeWarningTests.parse("text/plain\r\nContent-Transfer-Encoding: base64", wireBody);
    assertEquals(body, record.textBody);
    assertTrue(record.conversionWarnings.stream().anyMatch(warning -> warning.contains(charset)
        && warning.contains("no declared charset")));
  }

  @Test
  void compatibleCharsetUsesMarkAndConflictingOrUnknownCharsetIsReported() throws Exception {
    byte[] payload = prepend("fffe", bytes("Café", "UTF-16LE"));
    var compatible = TextDecodeWarningTests.parse("text/plain; charset=UTF-16", payload);
    assertEquals("Café", compatible.textBody);
    assertTrue(compatible.conversionWarnings.isEmpty());

    var conflict = TextDecodeWarningTests.parse("text/plain; charset=UTF-16BE", payload);
    assertEquals("Café", conflict.textBody);
    assertTrue(conflict.conversionWarnings.stream().anyMatch(warning -> warning.contains("conflicts") && warning.contains("UTF-16LE")));

    var unknown = TextDecodeWarningTests.parse("text/plain; charset=unknown-charset", payload);
    assertEquals("Café", unknown.textBody);
    assertTrue(unknown.conversionWarnings.stream().anyMatch(warning -> warning.contains("Unsupported MIME charset") && warning.contains("UTF-16LE")));

    var truncated = TextDecodeWarningTests.parse("text/plain; charset=UTF-16LE", prepend("fffe", new byte[]{65}));
    assertEquals("\ufffd", truncated.textBody);
    assertTrue(truncated.conversionWarnings.stream().anyMatch(warning -> warning.contains("invalid byte sequences")));
  }

  @ParameterizedTest
  @CsvSource({"UTF-16BE,feff", "UTF-16LE,fffe", "UTF-32BE,0000feff", "UTF-32LE,fffe0000"})
  void wideMailFramingFailsWithOrWithoutBom(String charset, String bom) {
    for (String prefix : List.of("", bom)) {
      byte[] message = prepend(prefix, bytes("From: sender@example.org\r\n\r\nCafé", charset));
      var eml = assertThrows(Common.UserFacingException.class,
          () -> EmlReader.readRfc822Bytes(message, "wide.eml", "wide.eml", "", List.of(), false));
      assertTrue(eml.getMessage().contains("EML framing cannot be read as " + charset));

      byte[] mailbox = prepend(prefix, bytes(MboxPreservationTests.ENVELOPE + "Subject: Example\n\nBody", charset));
      var mbox = assertThrows(Common.UserFacingException.class,
          () -> MboxParser.read(new ByteArrayInputStream(mailbox), "auto", ignored -> fail("Unexpected message")));
      assertTrue(mbox.getMessage().contains("MBOX framing cannot be read as " + charset));
    }
  }

  @Test
  void mboxBomPreservesContainerHashOffsetsAndFirstLengthHeader() throws Exception {
    String envelope = MboxPreservationTests.ENVELOPE;
    byte[] first = prepend(UTF8_BOM, bytes("Content-Length: 4\nSubject: First\n\nBody", "UTF-8"));
    byte[] second = bytes("Subject: Second\n\nLast", "UTF-8");
    byte[] raw = prepend(UTF8_BOM, concat(bytes(envelope, "UTF-8"), first, bytes("\n" + envelope, "UTF-8"), second));
    var exported = new ArrayList<byte[]>();
    var parsed = MboxParser.read(new ByteArrayInputStream(raw), "auto", exported::add);

    assertEquals(raw.length, parsed.containerSize());
    assertEquals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw)), parsed.containerSha256());
    assertEquals(2, parsed.entries().size());
    assertEquals(0, parsed.entries().getFirst().envelopeOffset());
    assertEquals(3 + envelope.length(), parsed.entries().getFirst().messageOffset());
    assertEquals("Content-Length", parsed.entries().getFirst().framing());
    assertEquals(4 + envelope.length() + first.length, parsed.entries().getLast().envelopeOffset());
    assertArrayEquals(first, exported.getFirst());
    assertArrayEquals(second, exported.getLast());
  }

  @Test
  void malformedMsgHeadersFailBeforeOpeningCompoundStorage() throws Exception {
    Path source = directory.resolve("message.msg");
    MsgBodySelectionTests.writeMsg(source, 1, false);
    byte[] original = Files.readAllBytes(source);
    assertEquals("application/vnd.ms-outlook", EmailToPDFA.detectMsgInputKind(source));

    for (int field : new int[]{26, 28, 30, 32, 48}) {
      byte[] damaged = original.clone();
      ByteBuffer.wrap(damaged).order(ByteOrder.LITTLE_ENDIAN).putShort(field, (short) 0xaffe);
      Files.write(source, damaged);
      var error = assertThrows(IOException.class, () -> EmailToPDFA.detectMsgInputKind(source));
      assertTrue(error.getMessage().contains("byte " + field), error::getMessage);
      assertTrue(assertThrows(IOException.class, () -> MsgReader.checkCompressedRtf(source))
          .getMessage().contains("byte " + field));
    }
    Files.write(source, Arrays.copyOf(original, 511));
    assertTrue(assertThrows(IOException.class, () -> EmailToPDFA.detectMsgInputKind(source))
        .getMessage().contains("Truncated MSG compound file header"));
  }

  @Test
  void malformedPstHeaderAndIndexRootsFailWithFieldOffsets() throws Exception {
    byte[] original = Files.readAllBytes(TestSupport.fixturePath("attached-message.pst"));
    Path source = directory.resolve("message.pst");
    byte[] damaged = original.clone();
    ByteBuffer fields = ByteBuffer.wrap(damaged).order(ByteOrder.LITTLE_ENDIAN);
    fields.putShort(10, (short) 0x1700);
    Files.write(source, damaged);
    assertTrue(assertThrows(com.pff.PSTException.class, () -> com.pff.EaPdfPstFile.open(source))
        .getMessage().contains("PST version at byte 10"));

    Files.write(source, Arrays.copyOf(original, 511));
    assertTrue(assertThrows(com.pff.PSTException.class, () -> com.pff.EaPdfPstFile.open(source))
        .getMessage().contains("Truncated PST header"));

    for (int field : new int[]{224, 240}) {
      System.arraycopy(original, 0, damaged, 0, original.length);
      fields.putLong(field, original.length - 1L);
      Files.write(source, damaged);
      assertTrue(assertThrows(com.pff.PSTException.class, () -> com.pff.EaPdfPstFile.open(source))
          .getMessage().contains("index root at byte " + field));
    }
  }

  private static byte[] bytes(String text, String charset) {
    return text.getBytes(Charset.forName(charset));
  }

  private static byte[] prepend(String prefix, byte[] bytes) {
    return concat(HexFormat.of().parseHex(prefix), bytes);
  }

  private static byte[] concat(byte[]... chunks) {
    var output = new java.io.ByteArrayOutputStream();
    for (byte[] chunk : chunks) output.writeBytes(chunk);
    return output.toByteArray();
  }
}
