package eapdf;

import java.io.IOException;

final class ContainedPdfDepth {
  static final int MAX_CONTAINED_DEPTH = 32;
  static final String EXCEEDS_DEPTH = "Contained EA-PDF nesting exceeds the supported depth";

  static void check(int depth) throws IOException {
    if (depth > MAX_CONTAINED_DEPTH) throw new IOException(EXCEEDS_DEPTH);
  }
}
