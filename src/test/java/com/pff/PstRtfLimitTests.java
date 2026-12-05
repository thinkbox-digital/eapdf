package com.pff;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class PstRtfLimitTests {
  @Test
  void shortRtfHeaderIsRejectedBeforeDecoding() {
    byte[] header = new byte[15];
    var failure = assertThrows(IOException.class,
        () -> EaPdfPstProperties.checkRtfHeader(header, header.length, 1024));
    assertEquals("Truncated compressed RTF header", failure.getMessage());
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void checksEncodedAndDecodedLimitsForInlineAndExternalBodies(boolean external) throws Exception {
    String rtf = "{\\rtf1 Example body}";
    byte[] body = rtf.getBytes(StandardCharsets.US_ASCII);
    byte[] encoded = ByteBuffer.allocate(16 + body.length).order(ByteOrder.LITTLE_ENDIAN)
        .putInt(12 + body.length).putInt(body.length).putInt(0x414c454d).putInt(0).put(body).array();
    var file = new PSTFile("src/test/resources/eapdf/email/attached-message.pst");
    try {
      var message = (PSTMessage) PSTObject.detectAndLoadPSTObject(file, 2097188);
      var item = new PSTTableBCItem();
      var externalReads = new AtomicInteger();
      if (external) {
        item.entryValueReference = 1;
        message.localDescriptorItems = new HashMap<>();
        message.localDescriptorItems.put(item.entryValueReference, new PSTDescriptorItem(new byte[24], 0, file) {
          @Override public int getDataSize() {
            return encoded.length;
          }

          @Override public byte[] getData() {
            externalReads.incrementAndGet();
            return encoded;
          }
        });
      } else {
        item.data = encoded;
      }
      message.items.put(0x1009, item);

      var encodedFailure = assertThrows(IOException.class,
          () -> EaPdfPstProperties.boundedRtf(message, encoded.length - 1, body.length));
      assertEquals("Compressed RTF exceeds the message processing limit", encodedFailure.getMessage());
      assertEquals(0, externalReads.get());

      var decodedFailure = assertThrows(IOException.class,
          () -> EaPdfPstProperties.boundedRtf(message, encoded.length, body.length - 1));
      assertEquals("RTF expansion exceeds the body processing limit", decodedFailure.getMessage());
      assertEquals(rtf, EaPdfPstProperties.boundedRtf(message, encoded.length, body.length));
    } finally {
      file.close();
    }
  }
}
