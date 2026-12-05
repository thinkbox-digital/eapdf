package eapdf.viewer;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.List;
import java.util.Set;

/** Conversion findings reported by the Creator, read from the document XMP. */
record ConversionHistory(String status, List<Finding> findings) {
    static final String NAMESPACE = "https://thinkbox.digital/ns/eapdf/conversion/1.0/";
    static final ConversionHistory UNAVAILABLE = new ConversionHistory("", List.of());

    record Finding(String code, String guid, String label, String summary, String details, int page, String collectionKey) {
        Finding(String code, String guid, String label, String details, int page, String collectionKey) {
            this(code, guid, label, "Some details in this email need review.", details, page, collectionKey);
        }

        String technicalDescription() { return code + "\n" + details; }

        static Finding parse(String value) {
            if (value == null || value.length() > 16_384) throw new IllegalArgumentException("Unreadable conversion finding");
            JsonObject row = JsonParser.parseString(value).getAsJsonObject();
            String code = text(row, "code");
            String details = text(row, "details");
            if (!code.matches("[A-Z][A-Z0-9_]{0,63}") || details.isBlank())
                throw new IllegalArgumentException("Invalid conversion finding");
            var location = row.get("page");
            int page = location != null && location.isJsonPrimitive() && location.getAsJsonPrimitive().isNumber()
                    && location.toString().matches("[1-9][0-9]{0,8}") ? location.getAsInt() : 0;
            String summary = text(row, "summary");
            if (summary.isBlank()) summary = text(row, "effect");
            if (summary.isBlank()) summary = "Some details in this email need review.";
            return new Finding(code, text(row, "mail_guid"), text(row, "label"), summary, details,
                    page, text(row, "collection_key"));
        }

        private static String text(JsonObject row, String key) {
            var field = row.get(key);
            return field != null && field.isJsonPrimitive() && field.getAsJsonPrimitive().isString()
                    ? field.getAsString() : "";
        }
    }

    ConversionHistory {
        findings = List.copyOf(findings);
    }

    static boolean recognized(String status) {
        return Set.of("RECORDED", "LIMITATIONS", "INCOMPLETE").contains(status);
    }

    String description() {
        return switch (status) {
            case "RECORDED" -> "The Creator recorded no conversion limitations.";
            case "INCOMPLETE" -> "The Creator recorded missing input or source information.";
            case "LIMITATIONS" -> "The Creator recorded conversion limitations.";
            case "PARTIAL" -> "Part of the conversion history could not be read.";
            default -> "Conversion history unavailable.";
        };
    }
}
