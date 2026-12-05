package eapdf;

import java.io.FilterInputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.filter.FilterFactory;
import org.apache.pdfbox.io.IOUtils;

final class XmpStreams {
  private static final long MAX_XMP_BYTES = 128L * 1024 * 1024;
  private static final String LIMIT_SETTING = "VALIDATOR_MAX_METADATA_BYTES";
  private static final Set<String> FILTERS = Set.of("FlateDecode", "Fl", "LZWDecode", "LZW",
      "ASCII85Decode", "A85", "ASCIIHexDecode", "AHx", "RunLengthDecode", "RL");

  static long limit() {
    String value = System.getProperty(LIMIT_SETTING, System.getenv(LIMIT_SETTING));
    if (value == null || value.isBlank()) {
      // Decoded XML is only part of the cost of building and retaining a DOM.
      return Math.min(MAX_XMP_BYTES, Math.max(1, Runtime.getRuntime().maxMemory() / 8));
    }
    long limit = Long.parseLong(value);
    if (limit <= 0) throw new IllegalArgumentException(LIMIT_SETTING + " must be a positive integer");
    return limit;
  }

  static final class Limit extends IOException {
    Limit(String message) { super(message); }
  }

  static InputStream open(COSStream stream) throws IOException {
    long maximum = limit();
    List<COSName> filters = filters(stream);
    if (filters.isEmpty()) return bounded(stream.createRawInputStream(), maximum);
    // COSStream.createInputStream() eagerly decodes. Bound each stage as its
    // filter writes, including intermediate data in a filter chain.
    Path previous = null;
    try {
      for (int index = 0; index < filters.size(); index++) {
        checkPredictor(stream, index, maximum);
        Path next = IOUtils.createProtectedTempFile(Path.of(System.getProperty("java.io.tmpdir")),
            "eapdf-xmp-", ".bin");
        boolean complete = false;
        try {
          try (InputStream input = previous == null ? stream.createRawInputStream() : Files.newInputStream(previous);
               OutputStream output = bounded(Files.newOutputStream(next), maximum)) {
            FilterFactory.INSTANCE.getFilter(filters.get(index)).decode(input, output, stream, index);
          }
          if (previous != null) Files.deleteIfExists(previous);
          previous = next;
          complete = true;
        } finally {
          if (!complete) Files.deleteIfExists(next);
        }
      }
      Path decoded = previous;
      InputStream input = Files.newInputStream(decoded);
      previous = null;
      return new FilterInputStream(input) {
        @Override public void close() throws IOException {
          try { super.close(); } finally { Files.deleteIfExists(decoded); }
        }
      };
    } finally {
      if (previous != null) Files.deleteIfExists(previous);
    }
  }

  private static List<COSName> filters(COSStream stream) throws IOException {
    List<COSName> filters = new ArrayList<>();
    COSBase filter = stream.getDictionaryObject(COSName.FILTER);
    if (filter instanceof COSName name) filters.add(name);
    else if (filter instanceof COSArray array) {
      for (int index = 0; index < array.size(); index++) {
        if (!(array.getObject(index) instanceof COSName name)) throw new IOException("Invalid XMP stream filter");
        filters.add(name);
      }
    } else if (filter != null) throw new IOException("Invalid XMP stream filter");
    for (COSName name : filters) {
      if (!FILTERS.contains(name.getName())) throw new Limit("Unsupported XMP stream filter: " + name.getName());
    }
    return filters;
  }

  private static void checkPredictor(COSStream stream, int index, long maximum) throws IOException {
    COSBase parameters = stream.getDictionaryObject(COSName.DECODE_PARMS, COSName.DP);
    if (parameters instanceof COSArray array) parameters = index < array.size() ? array.getObject(index) : null;
    if (!(parameters instanceof COSDictionary dictionary) || dictionary.getInt(COSName.PREDICTOR, 1) == 1) return;
    long columns = dictionary.getLong(COSName.COLUMNS, 1);
    long colors = dictionary.getLong(COSName.COLORS, 1);
    long bits = dictionary.getLong(COSName.BITS_PER_COMPONENT, 8);
    if (columns < 1 || colors < 1 || colors > 32 || bits < 1 || bits > 16
        || columns > Math.min(maximum, Integer.MAX_VALUE / 8L) * 8 / colors / bits) {
      throw new Limit("XMP predictor row exceeds the decoding limit");
    }
  }

  private static void checkCancelled() throws InterruptedIOException {
    if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("XMP inspection was cancelled");
  }

  private static Limit tooLarge(long maximum) {
    return new Limit("Decoded XMP exceeds the limit of " + maximum + " bytes");
  }

  private static InputStream bounded(InputStream raw, long maximum) {
    return new FilterInputStream(raw) {
      private long remaining = maximum;

      @Override public int read() throws IOException {
        checkCancelled();
        int value = in.read();
        if (value >= 0) {
          if (remaining == 0) throw tooLarge(maximum);
          remaining--;
        }
        return value;
      }

      @Override public int read(byte[] bytes, int offset, int length) throws IOException {
        checkCancelled();
        int count = in.read(bytes, offset, remaining < length ? (int) remaining + 1 : length);
        if (count > remaining) throw tooLarge(maximum);
        if (count > 0) remaining -= count;
        return count;
      }

      @Override public long skip(long count) throws IOException {
        checkCancelled();
        long skipped = in.skip(Math.min(count, remaining));
        remaining -= skipped;
        return skipped;
      }

      @Override public boolean markSupported() { return false; }
      @Override public synchronized void mark(int readLimit) { }
      @Override public synchronized void reset() throws IOException { throw new IOException("Mark is not supported"); }
    };
  }

  private static OutputStream bounded(OutputStream file, long maximum) {
    return new FilterOutputStream(file) {
      private long remaining = maximum;

      private void reserve(int length) throws IOException {
        checkCancelled();
        if (length > remaining) throw tooLarge(maximum);
        remaining -= length;
      }

      @Override public void write(int value) throws IOException {
        reserve(1);
        out.write(value);
      }

      @Override public void write(byte[] data, int offset, int length) throws IOException {
        reserve(length);
        out.write(data, offset, length);
      }
    };
  }
}
