package com.pff;

import eapdf.CompressedRtf;
import java.io.IOException;

/** Access to native fields without public getters in java-libpst 0.9.3. */
public final class EaPdfPstProperties {
  private EaPdfPstProperties() {}

  // EAPDF PATCH: Read native References through the protected string decoder.
  public static String internetReferences(PSTMessage message) {
    // Use the library's own Unicode/code-page and external-value decoding.
    return message.getStringItem(0x1039);
  }

  // EAPDF PATCH: Detect the missing property before the attachment API dereferences it.
  public static boolean hasAttachmentPayload(PSTAttachment attachment) {
    return attachment.items.containsKey(0x3701);
  }

  // EAPDF PATCH: Preserve the existing RTF validation entry point.
  public static void checkRtfHeader(byte[] header, long encodedSize, long maximumDecoded) throws IOException {
    CompressedRtf.checkHeader(header, encodedSize, maximumDecoded);
  }

  // EAPDF PATCH: Enforce limits using raw PST properties before materializing or decoding the body.
  public static String boundedRtf(PSTMessage message, long maximumEncoded, long maximumDecoded) throws IOException, PSTException {
    var item = message.items.get(0x1009);
    if (item == null) return "";
    byte[] data = item.data;
    if (data.length == 0) {
      var descriptor = message.localDescriptorItems.get(item.entryValueReference);
      if (descriptor == null) return "";
      if (descriptor.getDataSize() < 0 || descriptor.getDataSize() > maximumEncoded)
        throw new IOException("Compressed RTF exceeds the message processing limit");
      data = descriptor.getData();
    }
    if (data.length > maximumEncoded) throw new IOException("Compressed RTF exceeds the message processing limit");
    checkRtfHeader(data, data.length, maximumDecoded);
    return LZFu.decode(data);
  }
}
