package eapdf;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.nio.charset.StandardCharsets;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

final class MboxParser {
  static final Pattern ENVELOPE = Pattern.compile("From \\S+\\s+(?:Mon|Tue|Wed|Thu|Fri|Sat|Sun)\\s+"
      + "(?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)\\s+\\d{1,2}\\s+"
      + "\\d{1,2}:\\d{2}(?::\\d{2})?\\s+(?:\\S+\\s+)?\\d{4}(?:\\s.*)?");

  interface MessageConsumer {
    void accept(byte[] message) throws Exception;
  }

  interface EntryConsumer {
    void accept(Entry entry, byte[] raw, byte[] exported) throws Exception;
  }

  interface UnreadableEntryConsumer {
    void accept(int ordinal, byte[] raw, String reason) throws Exception;
  }

  static final class FramingException extends Common.UserFacingException {
    FramingException(String message) { super(message); }
  }

  record Entry(int ordinal, long envelopeOffset, long messageOffset, long rawSize, String rawSha256,
               long exportedSize, String exportedSha256, long paddingSize, String framing, String quoting) {}
  record ReadResult(String requestedFormat, long containerSize, String containerSha256, List<Entry> entries) {}

  static ReadResult read(InputStream source, String format, MessageConsumer consumer) throws Exception {
    return readEntries(source, format, (entry, raw, exported) -> consumer.accept(exported));
  }

  static ReadResult readEntries(InputStream source, String format, EntryConsumer consumer) throws Exception {
    return readEntries(source, format, consumer, null);
  }

  static ReadResult readEntries(InputStream source, String format, EntryConsumer consumer,
                                UnreadableEntryConsumer unreadable) throws Exception {
    if (!Set.of("auto", "mboxo", "mboxrd", "mboxcl", "mboxcl2").contains(format)) throw Common.fail("unsupported mailbox format: " + format);
    MessageDigest digest = MessageDigest.getInstance("SHA-256");
    LineInput input = new LineInput(new DigestInputStream(source, digest));
    List<Entry> entries = new ArrayList<>();
    byte[] envelope = input.line();
    int envelopePrefix = envelope == null ? 0 : messagePrefix(envelope, "MBOX");
    long envelopeOffset = input.lastLineOffset;
    int count = 0;
    boolean autoLength = format.equals("auto");
    entries:
    while (envelope != null) {
      ProcessingLimits.checkCount(++count);
      String separator = text(envelope, envelopePrefix);
      if (!ENVELOPE.matcher(separator).matches())
        throw new FramingException("invalid mailbox separator at byte " + envelopeOffset);
      envelopePrefix = 0;
      long messageOffset = Math.addExact(envelopeOffset, envelope.length);
      long nextEnvelopeOffset = 0;
      ByteArrayOutputStream message = new ByteArrayOutputStream();
      byte[] line;
      int headerPrefix = 0;
      boolean bodyStarted = false;
      while ((line = input.line()) != null) {
        if (isEnvelope(line)) {
          String reason = "mailbox message has no header/body separator before entry at byte " + input.lastLineOffset;
          if (unreadable == null) throw new FramingException(reason);
          unreadable.accept(count, message.toByteArray(), reason);
          envelope = line;
          envelopeOffset = input.lastLineOffset;
          continue entries;
        }
        if (message.size() == 0) headerPrefix = messagePrefix(line, "MBOX message");
        ProcessingLimits.checkMessage((long)message.size() + line.length, "mailbox headers");
        message.write(line);
        if (text(line).isEmpty()) {
          bodyStarted = true;
          break;
        }
      }
      if (!bodyStarted) {
        String reason = "mailbox message has no header/body separator";
        if (unreadable == null) throw new FramingException(reason);
        unreadable.accept(count, message.toByteArray(), reason);
        break;
      }
      String headers = message.toString(StandardCharsets.ISO_8859_1);
      // Native Thunderbird mailboxes use separators even when a message retains an old Content-Length.
      if (count == 1 && autoLength && separator.startsWith("From - ")
          && !MboxReader.headerValue(headers, headerPrefix, headers.length(), "X-Mozilla-Status").isBlank()
          && !MboxReader.headerValue(headers, headerPrefix, headers.length(), "X-Mozilla-Status2").isBlank()) {
        autoLength = false;
      }
      String declared = MboxReader.headerValue(headers, headerPrefix, headers.length(), "Content-Length");
      boolean lengthDelimited = format.equals("mboxcl") || format.equals("mboxcl2") || (autoLength && !declared.isBlank());
      if (lengthDelimited) {
        long remaining;
        try {
          remaining = Long.parseLong(declared);
          if (remaining < 0) throw new NumberFormatException();
        } catch (NumberFormatException exception) {
          throw new FramingException("invalid or missing mailbox Content-Length: " + declared);
        }
        byte[] buffer = new byte[8192];
        long budget = ProcessingLimits.messageBytes();
        if (remaining > budget - message.size()) throw Common.fail("Mailbox Content-Length exceeds the message byte limit");
        while (remaining > 0) {
          ProcessingLimits.checkCancelled();
          int read = input.readBody(buffer, (int)Math.min(remaining, buffer.length));
          if (read < 0) throw new FramingException("truncated mailbox Content-Length");
          message.write(buffer, 0, read);
          remaining -= read;
        }
        do {
          envelope = input.line();
        } while (envelope != null && text(envelope).isEmpty());
        if (envelope != null && !isEnvelope(envelope)) throw new FramingException("mailbox Content-Length does not end at a message boundary");
        nextEnvelopeOffset = input.lastLineOffset;
      } else {
        envelope = null;
        while ((line = input.line()) != null) {
          if (isEnvelope(line)) {
            long candidateOffset = input.lastLineOffset;
            byte[] next = input.line();
            if (unreadable == null && (next == null || !startsWithHeader(next, UnicodeBom.utf8PrefixLength(next)))) {
              throw new FramingException("Ambiguous MBOX separator at byte " + candidateOffset
                  + ": next entry has no recognizable first header; mailbox inventory was not accepted");
            }
            input.pending = next;
            input.pendingOffset = input.lastLineOffset;
            envelope = line;
            nextEnvelopeOffset = candidateOffset;
            break;
          }
          ProcessingLimits.checkMessage((long)message.size() + line.length, "mailbox message");
          message.write(line);
        }
      }
      String quoting = lengthDelimited ? (format.equals("mboxcl") ? "mboxo" : "mboxcl2")
          : (format.equals("mboxo") ? "mboxo" : "mboxrd");
      byte[] raw = message.toByteArray();
      byte[] exported = unquote(message.toString(StandardCharsets.ISO_8859_1), quoting);
      long rawEnd = Math.addExact(messageOffset, raw.length);
      long end = envelope == null ? input.position : nextEnvelopeOffset;
      if (end < rawEnd) throw new FramingException("Mailbox entry byte ranges overlap");
      if ((long)(entries.size() + 1) * 512 > ProcessingLimits.metadataBytes())
        throw Common.fail("Mailbox entry inventory exceeds the metadata limit");
      var entry = new Entry(count, envelopeOffset, messageOffset, raw.length, Common.sha256Hex(raw),
          exported.length, Common.sha256Hex(exported), end - rawEnd, lengthDelimited ? "Content-Length" : "separator", quoting);
      entries.add(entry);
      consumer.accept(entry, raw, exported);
      envelopeOffset = nextEnvelopeOffset;
    }
    return new ReadResult(format, input.position, HexFormat.of().formatHex(digest.digest()), List.copyOf(entries));
  }

  static byte[] unquote(String message, String format) {
    if (format.equals("mboxcl2")) return message.getBytes(StandardCharsets.ISO_8859_1);
    StringBuilder result = new StringBuilder(message.length());
    boolean headers = true;
    int position = 0;
    while (position < message.length()) {
      int end = MboxReader.lineEnd(message, position);
      int next = MboxReader.nextLineStart(message, end);
      String line = message.substring(position, end);
      if (headers && line.isEmpty()) headers = false;
      else if (!headers && (format.equals("mboxo") ? line.startsWith(">From ") : line.matches(">+From .*"))) line = line.substring(1);
      result.append(line).append(message, end, next);
      position = next;
    }
    return result.toString().getBytes(StandardCharsets.ISO_8859_1);
  }

  static boolean isEnvelope(byte[] line) {
    return ENVELOPE.matcher(text(line)).matches();
  }

  private static int messagePrefix(byte[] bytes, String format) {
    try {
      return UnicodeBom.messagePrefixLength(bytes, format);
    } catch (Common.UserFacingException invalidEncoding) {
      throw new FramingException(invalidEncoding.getMessage());
    }
  }

  static boolean startsWithHeader(byte[] bytes, int offset) {
    int colon = offset;
    while (colon < bytes.length && bytes[colon] >= '!' && bytes[colon] <= '~' && bytes[colon] != ':') colon++;
    return colon > offset && colon < bytes.length && bytes[colon] == ':';
  }

  static String text(byte[] line) {
    return text(line, 0);
  }

  private static String text(byte[] line, int start) {
    return new String(line, start, line.length - start, StandardCharsets.ISO_8859_1).replaceFirst("[\\r\\n]+$", "");
  }

  static final class LineInput {
    final PushbackInputStream source;
    byte[] pending;
    long pendingOffset;
    long position;
    long lastLineOffset;
    final long maxBytes = ProcessingLimits.messageBytes();

    LineInput(InputStream source) {
      this.source = new PushbackInputStream(new BufferedInputStream(source), 1);
    }

    byte[] line() throws IOException {
      if (pending != null) {
        byte[] line = pending;
        pending = null;
        lastLineOffset = pendingOffset;
        return line;
      }
      lastLineOffset = position;
      ByteArrayOutputStream line = new ByteArrayOutputStream();
      int value;
      while ((value = source.read()) >= 0) {
        if ((line.size() & 8191) == 0) ProcessingLimits.checkCancelled();
        position++;
        line.write(value);
        if (line.size() > maxBytes) ProcessingLimits.checkMessage(line.size(), "mailbox line");
        if (value == '\n') break;
        if (value == '\r') {
          int next = source.read();
          if (next == '\n') { line.write(next); position++; }
          else if (next >= 0) source.unread(next);
          break;
        }
      }
      return line.size() == 0 ? null : line.toByteArray();
    }

    int readBody(byte[] buffer, int length) throws IOException {
      int count = source.read(buffer, 0, length);
      if (count > 0) position = Math.addExact(position, count);
      return count;
    }
  }
}
