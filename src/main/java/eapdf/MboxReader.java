package eapdf;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

class MboxReader {
  static List<EmailRecord> readMbox(String path, String globalId, List<String> archiveEmails, boolean debug) throws Exception {
    return readMbox(path, globalId, archiveEmails, debug, null);
  }

  static List<EmailRecord> readMbox(String path, String globalId, List<String> archiveEmails, boolean debug,
                                    MailboxArchive mailbox) throws Exception {
    List<EmailRecord> out = new ArrayList<>();
    String stem = EmailToPDFA.inputStem(path);
    String format = System.getProperty("eapdf.mboxFormat", System.getenv().getOrDefault("EAPDF_MBOX_FORMAT", "auto"));
    MboxParser.UnreadableEntryConsumer unreadable = mailbox == null ? null : (ordinal, raw, reason) ->
        mailbox.unreadableEntry(path, "Message " + ordinal, reason, messageBase(stem, ordinal) + ".bin", raw);
    try (var input = Files.newInputStream(Paths.get(path))) {
      try {
        MboxParser.ReadResult inventory = MboxParser.readEntries(input, format, (entry, raw, messageBytes) -> {
          int seq = entry.ordinal();
          String base = messageBase(stem, seq);
          EmailRecord record;
          try {
            int prefix = UnicodeBom.utf8PrefixLength(messageBytes);
            if (mailbox != null && !MboxParser.startsWithHeader(messageBytes, prefix)) {
              throw new jakarta.mail.MessagingException("No recognizable first message header");
            }
            record = EmlReader.readRfc822Bytes(messageBytes, path + "#" + seq, base + ".eml", globalId, archiveEmails, debug);
          } catch (jakarta.mail.MessagingException invalidMessage) {
            if (unreadable == null) throw invalidMessage;
            unreadable.accept(seq, raw, invalidMessage.getMessage());
            return;
          }
          record.sourceType = "mbox";
          for (AssociatedFile file : record.associatedFiles) {
            if ("Source".equals(file.afRelationship)) file.description = Common.sourceDescription(record);
          }
          if (Common.nz(record.folderPath).isBlank()) {
            boolean utf8 = Boolean.parseBoolean(EmlReader.mimeSession(messageBytes).getProperty("mail.mime.allowutf8"));
            int prefix = UnicodeBom.utf8PrefixLength(messageBytes);
            String message = new String(messageBytes, prefix, EmlReader.headerEnd(messageBytes) - prefix,
                utf8 ? StandardCharsets.UTF_8 : StandardCharsets.ISO_8859_1);
            record.folderPath = Common.decodeMimeWord(headerValue(message, 0, message.length(), "X-Gmail-Labels"));
          }
          if (Common.nz(record.folderPath).isBlank()) record.folderPath = stem;
          out.add(Common.stageRecord(record));
        }, unreadable);
        if (inventory.entries().size() == out.size() && (mailbox == null || !mailbox.hasProblems(path))) {
          MboxReadInventory.attach(inventory, out);
        }
      } catch (MboxParser.FramingException malformed) {
        if (mailbox == null) throw malformed;
        mailbox.unreadable(path, "", malformed.getMessage());
      }
    }
    return out;
  }

  private static String messageBase(String stem, int ordinal) {
    return stem + "_" + String.format("%06d", ordinal);
  }

  static int lineEnd(String text, int start) {
    int n = text.length();
    int i = start;
    while (i < n) {
      char ch = text.charAt(i);
      if (ch == '\n' || ch == '\r') break;
      i++;
    }
    return i;
  }

  static int nextLineStart(String text, int lineEnd) {
    int n = text.length();
    if (lineEnd >= n) return n;
    if (text.charAt(lineEnd) == '\r') lineEnd++;
    if (lineEnd < n && text.charAt(lineEnd) == '\n') lineEnd++;
    return lineEnd;
  }

  static byte[] normalizeMessageBytes(String message) {
    return MboxParser.unquote(Common.nz(message), "mboxo");
  }

  static String headerValue(String text, int start, int end, String headerName) {
    String target = headerName.toLowerCase(Locale.ROOT);
    int pos = start;
    String currentName = "";
    StringBuilder currentValue = new StringBuilder();
    while (pos < end) {
      int lineEnd = lineEnd(text, pos);
      String line = text.substring(pos, lineEnd);
      pos = nextLineStart(text, lineEnd);
      if (line.isEmpty()) break;
      if ((line.startsWith(" ") || line.startsWith("\t")) && !currentName.isBlank()) {
        currentValue.append(' ').append(line.trim());
        continue;
      }
      if (!currentName.isBlank() && currentName.equals(target)) return currentValue.toString().trim();
      int colon = line.indexOf(':');
      if (colon <= 0) {
        currentName = "";
        currentValue.setLength(0);
        continue;
      }
      currentName = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
      currentValue.setLength(0);
      currentValue.append(line.substring(colon + 1).trim());
    }
    if (!currentName.isBlank() && currentName.equals(target)) return currentValue.toString().trim();
    return "";
  }

}
