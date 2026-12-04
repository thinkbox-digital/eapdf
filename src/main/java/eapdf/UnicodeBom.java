package eapdf;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;

enum UnicodeBom {
  // UTF-32LE shares its first two bytes with UTF-16LE.
  UTF32_BE("0000feff", Charset.forName("UTF-32BE")),
  UTF32_LE("fffe0000", Charset.forName("UTF-32LE")),
  UTF8("efbbbf", StandardCharsets.UTF_8),
  UTF16_BE("feff", StandardCharsets.UTF_16BE),
  UTF16_LE("fffe", StandardCharsets.UTF_16LE);

  private static final UnicodeBom[] MARKS = values();
  final Charset charset;
  private final byte[] mark;

  UnicodeBom(String hex, Charset charset) {
    this.mark = HexFormat.of().parseHex(hex);
    this.charset = charset;
  }

  int length() {
    return mark.length;
  }

  static UnicodeBom detect(byte[] bytes) {
    for (UnicodeBom bom : MARKS) {
      if (bytes.length >= bom.length()
          && Arrays.equals(bytes, 0, bom.length(), bom.mark, 0, bom.length())) return bom;
    }
    return null;
  }

  static int utf8PrefixLength(byte[] bytes) {
    return detect(bytes) == UTF8 ? UTF8.length() : 0;
  }

  static int messagePrefixLength(byte[] bytes, String format) {
    UnicodeBom bom = detect(bytes);
    if (bom == UTF8) return bom.length();
    for (UnicodeBom encoding : MARKS) {
      if (encoding == bom || (bom == null && encoding.hasWideAsciiPrefix(bytes))) {
        throw Common.fail(format + " framing cannot be read as " + encoding.charset.name()
            + ". Export the message or mailbox in its original mail format.");
      }
    }
    return 0;
  }

  private boolean hasWideAsciiPrefix(byte[] bytes) {
    if (this == UTF8) return false;
    int width = length();
    if (bytes.length < 3 * width) return false;
    int ascii = this == UTF32_BE || this == UTF16_BE ? width - 1 : 0;
    // Mail framing begins with ASCII header or separator characters.
    for (int offset = 0; offset < 3 * width; offset += width) {
      for (int index = 0; index < width; index++) {
        int value = Byte.toUnsignedInt(bytes[offset + index]);
        if (index == ascii ? value < 0x21 || value > 0x7e : value != 0) return false;
      }
    }
    return true;
  }

  boolean matches(Charset declared) {
    return declared.equals(charset)
        || (length() == 2 && declared.equals(StandardCharsets.UTF_16))
        || (length() == 4 && declared.name().equals("UTF-32"));
  }
}
