package eapdf;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.common.PDMetadata;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;

class MetadataLimitTests {
    @TempDir Path directory;
    @Test void deepMetadataIsInspectedAndSourceRemainsUnchanged() throws Exception {
        Path original = Path.of("../examples/eml/eml_Agenda_and_timeline_slides_1s.pdf");
        byte[] before = Files.readAllBytes(original);
        Path file = directory.resolve("deep.pdf");
        try (var pdf = Loader.loadPDF(before)) {
            pdf.getDocumentCatalog().setMetadata(new PDMetadata(pdf,
                new java.io.ByteArrayInputStream(("<x>".repeat(65)+"</x>".repeat(65)).getBytes(StandardCharsets.UTF_8))));
            pdf.save(file.toFile());
        }
        var result = JavaValidation.validate(file);
        var items = result.getAsJsonArray("items");
        assertFalse(items.asList().stream().map(v->v.getAsJsonObject())
            .anyMatch(v->"EAPDF_XMP_UNCHECKED".equals(v.get("code").getAsString()) && "WARN".equals(v.get("level").getAsString())));
        assertFalse(items.asList().stream().map(v->v.getAsJsonObject())
            .anyMatch(v->"EAPDF_XMP_UNCHECKED".equals(v.get("code").getAsString()) && "FAIL".equals(v.get("level").getAsString())));
        assertArrayEquals(before, Files.readAllBytes(original));
    }
    @Test void xmpDepthBeyondInspectionLimitIsReportedAsUnavailable() throws Exception {
        Path original = Path.of("../examples/eml/eml_Agenda_and_timeline_slides_1s.pdf");
        Path file = directory.resolve("metadata-limit.pdf");
        int depth = EaPdfChecks.MAX_XMP_DEPTH + 1;
        try (var pdf = Loader.loadPDF(original.toFile())) {
            byte[] packet = ("<x>".repeat(depth) + "</x>".repeat(depth)).getBytes(StandardCharsets.UTF_8);
            pdf.getDocumentCatalog().setMetadata(new PDMetadata(pdf, new java.io.ByteArrayInputStream(packet)));
            pdf.save(file.toFile());
        }
        var items = JavaValidation.validate(file).getAsJsonArray("items").asList();
        assertTrue(items.stream().map(item -> item.getAsJsonObject()).anyMatch(item ->
            "EAPDF_XMP_UNCHECKED".equals(item.get("code").getAsString()) && "WARN".equals(item.get("level").getAsString())));
        assertFalse(items.stream().map(item -> item.getAsJsonObject()).anyMatch(item ->
            "EAPDF_XMP_UNCHECKED".equals(item.get("code").getAsString()) && "FAIL".equals(item.get("level").getAsString())));
    }
    @Test void unreadableXmpDoesNotInventIdentityOrDeclarationMismatches() throws Exception {
        String old = System.getProperty("VALIDATOR_MAX_METADATA_BYTES");
        try {
            System.setProperty("VALIDATOR_MAX_METADATA_BYTES", "1");
            var result = JavaValidation.validate(Path.of("../examples/pst/pst_quality-attached-message_1m.pdf"));
            var dependent = java.util.Set.of("DPM_MAIL_GUID_MATCH", "DPM_MAIL_MESSAGEID_MATCH", "LOGICAL_TS32005_DECLARATION");
            assertFalse(result.getAsJsonArray("items").asList().stream().map(v -> v.getAsJsonObject())
                .anyMatch(v -> "FAIL".equals(v.get("level").getAsString()) && dependent.contains(v.get("code").getAsString())));
            assertTrue(result.getAsJsonArray("items").asList().stream().map(v -> v.getAsJsonObject())
                .anyMatch(v -> "VALIDATION_INCOMPLETE".equals(v.get("code").getAsString())));
        } finally {
            if (old == null) System.clearProperty("VALIDATOR_MAX_METADATA_BYTES");
            else System.setProperty("VALIDATOR_MAX_METADATA_BYTES", old);
        }
    }
    @Test void catalogXmpLimitStopsBeforePdfaAndCleansDecodedScratch() throws Exception {
        String property = "VALIDATOR_MAX_METADATA_BYTES";
        String previousLimit = System.getProperty(property);
        String previousTemp = System.getProperty("java.io.tmpdir");
        Path sample = Path.of("../examples/eml/eml_Agenda_and_timeline_slides_1s.pdf");
        try {
            System.setProperty("java.io.tmpdir", directory.toString());
            System.setProperty(property, "4096");
            var report = JavaValidation.validate(sample);
            assertEquals("INCOMPLETE", report.getAsJsonObject("summary").get("status").getAsString());
            var items = report.getAsJsonArray("items").asList().stream().map(item -> item.getAsJsonObject()).toList();
            assertTrue(items.stream().anyMatch(item -> item.get("message").getAsString()
                .contains("Decoded XMP exceeds the limit of 4096 bytes")));
            assertFalse(report.getAsJsonObject("pdfa").get("ran").getAsBoolean());
            try (var paths = Files.list(directory)) {
                assertFalse(paths.anyMatch(path -> path.getFileName().toString().startsWith("eapdf-xmp-")));
            }
        } finally {
            if (previousLimit == null) System.clearProperty(property);
            else System.setProperty(property, previousLimit);
            System.setProperty("java.io.tmpdir", previousTemp);
        }
    }
    @Test void containedDepthLimitStopsBeforeOpeningAnotherMember() throws Exception {
        var children = new JavaValidation.Children();
        int maximum = ContainedPdfDepth.MAX_CONTAINED_DEPTH;
        Path leaf = Path.of("../examples/eml/eml_Agenda_and_timeline_slides_1s.pdf");
        var accepted = JavaValidation.validateChild(leaf, children, maximum, XmpStreams.limit());
        assertEquals("PASS", accepted.report().getAsJsonObject("summary").get("status").getAsString());

        Path collection = Path.of("../examples/eml/eml_Agenda_and_timeline_slides_archive_1c.pdf");
        var rejected = JavaValidation.validate(collection, children, maximum);
        assertEquals("FAIL", rejected.getAsJsonObject("summary").get("status").getAsString());
        assertTrue(rejected.getAsJsonArray("items").asList().stream()
            .anyMatch(item -> ContainedPdfDepth.EXCEEDS_DEPTH.equals(item.getAsJsonObject().get("message").getAsString())));
        assertEquals(0, children.count);

        var tooDeep = JavaValidation.validateChild(leaf, children, 2000, XmpStreams.limit());
        assertEquals("FAIL", tooDeep.report().getAsJsonObject("summary").get("status").getAsString());
        assertFalse(tooDeep.report().getAsJsonObject("pdfa").get("ran").getAsBoolean());
    }
    @Test void upstreamFailureReportsItsUnderlyingCause() {
        var failure = new RuntimeException("upstream", new java.io.IOException("File too large"));
        assertTrue(JavaValidation.failureReason(failure).contains("File too large"));
    }
    @Test void monitoringToleratesConcurrentCreationAndRemoval() throws Exception {
        var finished = new java.util.concurrent.atomic.AtomicBoolean();
        var writer = new Thread(() -> {
            try {
                for (int i=0;i<2000;i++) {
                    Path child = Files.createTempDirectory(directory, "stage-");
                    Files.write(child.resolve("data"), new byte[32]);
                    Files.delete(child.resolve("data")); Files.delete(child);
                }
            } catch (Exception error) { throw new RuntimeException(error); }
            finally { finished.set(true); }
        });
        writer.start();
        try { while (!finished.get()) assertFalse(ValidationRuntime.scratchExceeded(directory, directory.resolve("report"))); }
        finally { writer.join(); }
    }
    @Test void scratchBudgetIncludesFastCompletedFiles() throws Exception {
        String old = System.getProperty("VALIDATOR_MAX_SCRATCH_BYTES");
        try {
            System.setProperty("VALIDATOR_MAX_SCRATCH_BYTES", "128");
            Files.write(directory.resolve("one"), new byte[80]);
            Files.write(directory.resolve("two"), new byte[80]);
            assertTrue(ValidationRuntime.scratchExceeded(directory, directory.resolve("report")));
        } finally {
            if(old==null) System.clearProperty("VALIDATOR_MAX_SCRATCH_BYTES");
            else System.setProperty("VALIDATOR_MAX_SCRATCH_BYTES",old);
        }
    }
}
