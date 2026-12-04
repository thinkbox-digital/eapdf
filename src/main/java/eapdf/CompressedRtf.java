package eapdf;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Validates Outlook RTF sizes before a decoder allocates the body. */
public final class CompressedRtf {
  private static final int HEADER_BYTES = 16;
  private static final int UNCOMPRESSED_SIGNATURE = 0x414c454d;

  private CompressedRtf() {}

  public static void checkHeader(byte[] header, long encodedSize, long maximumDecoded) throws IOException {
    if (header.length < HEADER_BYTES) {
      throw new IOException("Truncated compressed RTF header");
    }
    ByteBuffer fields = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
    long decodedSize = Integer.toUnsignedLong(fields.getInt(4));
    int signature = fields.getInt(8);
    if (decodedSize > maximumDecoded
        || (signature == UNCOMPRESSED_SIGNATURE && encodedSize - HEADER_BYTES > maximumDecoded)) {
      throw new IOException("RTF expansion exceeds the body processing limit");
    }
  }
}
