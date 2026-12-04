package eapdf.viewer;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** PDF version, Portfolio, and PDF/UA signatures from PRONOM DROID Signature File V125. */
final class PdfVersionSignatures {
    private static final int MAX_HEADER_OFFSET = 4096;
    private static final int MAX_TRAILER_OFFSET = 1024;
    private static final String HEADER_PREFIX = "%PDF-";
    private static final int HEADER_LENGTH = HEADER_PREFIX.length() + 3;
    private static final String EOF = "%%EOF";
    private static final List<String> STANDARD_TRAILERS = List.of(EOF);
    private static final List<String> PDF_17_TRAILERS = List.of(EOF, EOF + "\n", EOF + "\r", EOF + "\r\n", EOF + "\r\0");
    private static final List<Signature> SIGNATURES = List.of(
            new Signature("1.0", 14, 0, STANDARD_TRAILERS),
            new Signature("1.1", 15, 0, STANDARD_TRAILERS),
            new Signature("1.2", 16, 0, STANDARD_TRAILERS),
            new Signature("1.3", 17, 0, STANDARD_TRAILERS),
            new Signature("1.4", 18, 0, STANDARD_TRAILERS),
            new Signature("1.5", 19, 0, STANDARD_TRAILERS),
            new Signature("1.6", 20, 0, STANDARD_TRAILERS),
            new Signature("1.7", 276, 1, PDF_17_TRAILERS),
            new Signature("2.0", 1129, MAX_HEADER_OFFSET, STANDARD_TRAILERS));
    private static final List<BodySignature> BODY_SIGNATURES = List.of(
            new BodySignature("%PDF-1.7", "/Collection ", PDF_17_TRAILERS, new Format("PDF Portfolio 1.7", 1451)),
            new BodySignature("%PDF-1.7", "<pdfuaid:part>1</pdfuaid:part>", List.of(), new Format("PDF/UA-1", 2050)),
            new BodySignature("%PDF-2.0", "pdfuaid:part=\"2\"", List.of(), new Format("PDF/UA-2", 2052)));
    private static final Map<String, Integer> PDFA_PUIDS = Map.ofEntries(
            Map.entry("PDF/A-1a", 95), Map.entry("PDF/A-1b", 354),
            Map.entry("PDF/A-2a", 476), Map.entry("PDF/A-2b", 477), Map.entry("PDF/A-2u", 478),
            Map.entry("PDF/A-3a", 479), Map.entry("PDF/A-3b", 480), Map.entry("PDF/A-3u", 481),
            Map.entry("PDF/A-4", 1910), Map.entry("PDF/A-4e", 1911), Map.entry("PDF/A-4f", 1912));

    record Format(String name, int puid) {
        String tooltip() { return name + " · PRONOM PUID fmt/" + puid; }
    }

    record Identification(Format base, List<Format> variants) {}

    private PdfVersionSignatures() {}

    static Identification identify(Path path) {
        Format base = null;
        try (var file = new RandomAccessFile(path.toFile(), "r")) {
            long length = file.length();
            String header = read(file, (int) Math.min(length, MAX_HEADER_OFFSET + HEADER_LENGTH));
            int trailerLength = (int) Math.min(length, MAX_TRAILER_OFFSET + EOF.length() + 2);
            file.seek(length - trailerLength);
            String trailer = read(file, trailerLength);
            // A header at the beginning takes precedence over a later embedded PDF 2.0 header.
            for (var signature : SIGNATURES) {
                if (signature.matches(header, trailer)) {
                    base = new Format("PDF " + signature.version(), signature.puid());
                    break;
                }
            }
            var candidates = BODY_SIGNATURES.stream()
                    .filter(signature -> header.startsWith(signature.header()))
                    .filter(signature -> signature.trailers().isEmpty() || matchesTrailer(trailer, signature.trailers()))
                    .toList();
            return new Identification(base, identifyVariants(file, length, candidates));
        } catch (IOException unavailable) {
            return new Identification(base, List.of());
        }
    }

    static Format archivalProfile(String name) {
        Integer puid = PDFA_PUIDS.get(name);
        return puid == null ? null : new Format(name, puid);
    }

    private static List<Format> identifyVariants(RandomAccessFile file, long length, List<BodySignature> candidates)
            throws IOException {
        if (candidates.isEmpty()) return List.of();
        int overlap = candidates.stream().mapToInt(signature -> signature.marker().length()).max().orElseThrow() - 1;
        var pending = new ArrayList<>(candidates);
        var matches = new ArrayList<Format>();
        var bytes = new byte[256 * 1024];
        String previous = "";
        file.seek(HEADER_LENGTH);
        for (long remaining = length - HEADER_LENGTH;
             remaining > 0 && !pending.isEmpty() && !Thread.currentThread().isInterrupted();) {
            int count = (int) Math.min(bytes.length, remaining);
            file.readFully(bytes, 0, count);
            String text = previous + new String(bytes, 0, count, StandardCharsets.ISO_8859_1);
            for (var iterator = pending.iterator(); iterator.hasNext();) {
                var signature = iterator.next();
                if (text.contains(signature.marker())) {
                    matches.add(signature.format());
                    iterator.remove();
                }
            }
            previous = text.substring(Math.max(0, text.length() - overlap));
            remaining -= count;
        }
        return List.copyOf(matches);
    }

    private static boolean matchesTrailer(String trailer, List<String> markers) {
        for (String marker : markers) {
            int offset = trailer.lastIndexOf(marker);
            if (offset >= 0 && trailer.length() - offset - marker.length() <= MAX_TRAILER_OFFSET) return true;
        }
        return false;
    }

    private static String read(RandomAccessFile file, int length) throws IOException {
        var bytes = new byte[length];
        file.readFully(bytes);
        return new String(bytes, StandardCharsets.ISO_8859_1);
    }

    private record Signature(String version, int puid, int maxHeaderOffset, List<String> trailers) {
        boolean matches(String header, String trailer) {
            int headerOffset = header.indexOf(HEADER_PREFIX + version);
            return headerOffset >= 0 && headerOffset <= maxHeaderOffset && matchesTrailer(trailer, trailers);
        }
    }

    private record BodySignature(String header, String marker, List<String> trailers, Format format) {}
}
