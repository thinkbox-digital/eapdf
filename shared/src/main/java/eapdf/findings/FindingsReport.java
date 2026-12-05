package eapdf.findings;

import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/** A conversion report in the order its messages were recorded. */
public final class FindingsReport {
    private FindingsReport() {}

    public record Location(String document, String guid, String collectionKey, int page,
                           String filename, String subject) {
        public String pageLabel() { return page > 0 ? "PDF page " + page : ""; }
        public String subjectLabel() { return filename.equals(subject) ? "" : subject; }
    }

    public record Row(Location location, String code, String summary, String details) {
        public String technicalDescription() { return code + "\n" + details; }
    }

    public record Message(Location location, List<Row> findings) {}

    public static List<Message> messages(List<Row> rows) {
        record Key(String document, String guid, String collectionKey, int page) {}
        var ordered = new ArrayList<List<Row>>();
        var byMessage = new HashMap<Key, List<Row>>();
        for (Row row : rows) {
            Location location = row.location();
            if (location.guid().isBlank() && location.collectionKey().isBlank()) {
                ordered.add(List.of(row));
                continue;
            }
            var key = new Key(location.document(), location.guid(), location.collectionKey(), location.page());
            byMessage.computeIfAbsent(key, ignored -> {
                var findings = new ArrayList<Row>();
                ordered.add(findings);
                return findings;
            }).add(row);
        }
        return ordered.stream().map(findings -> new Message(findings.getFirst().location(), List.copyOf(findings))).toList();
    }

    public static String countLabel(int count) {
        return "%,d %s".formatted(count, count == 1 ? "finding" : "findings");
    }

    public static void writeRow(Writer writer, Row row) throws IOException {
        Location location = row.location();
        writer.write(row.summary() + "\n");
        if (!location.filename().isBlank()) writer.write(location.filename() + "\n");
        if (!location.subjectLabel().isBlank()) writer.write(location.subjectLabel() + "\n");
        if (!location.document().isBlank()) writer.write(location.document() + "\n");
        if (!location.pageLabel().isBlank()) writer.write(location.pageLabel() + "\n");
        writer.write("Technical description\n" + row.technicalDescription() + "\n\n");
    }
}
