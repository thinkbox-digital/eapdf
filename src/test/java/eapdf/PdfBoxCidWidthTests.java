package eapdf;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSInteger;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PdfBoxCidWidthTests {
    @Test
    void storesRangesOnceAndPrefersIndividualWidths() throws Exception {
        try (var document = new PDDocument();
             var input = Files.newInputStream(Path.of("src/main/resources/assets/DejaVuSans.ttf"))) {
            var font = PDType0Font.load(document, input, false);
            var descendant = font.getDescendantFont().getCOSObject();
            var widths = numbers(100, 30_000, 500, 110, 120, 650, 40, 30, 700);
            widths.add(COSInteger.get(115));
            widths.add(numbers(750));
            descendant.setItem(COSName.W, widths);
            descendant.setItem(COSName.DW2, numbers(880));
            descendant.setItem(COSName.W2, numbers(100));

            var parsed = new PDType0Font(font.getCOSObject()).getDescendantFont();
            assertEquals(500f, parsed.getWidth(100));
            assertEquals(500f, parsed.getWidth(110));
            assertEquals(750f, parsed.getWidth(115));
            assertEquals(500f, parsed.getWidth(30_000));
            assertTrue(parsed.hasExplicitWidth(29_000));
            assertFalse(parsed.hasExplicitWidth(35));
            assertEquals((29_901 * 500f + 11 * 650f + 750f) / 29_913,
                    parsed.getAverageFontWidth(), 0.001f);

            var explicitWidths = parsed.getClass().getSuperclass().getDeclaredField("widths");
            explicitWidths.setAccessible(true);
            assertEquals(1, ((java.util.Map<?, ?>) explicitWidths.get(parsed)).size(),
                    "The range should not populate the individual-width table");
        }
    }

    @Test
    void rangeAndIndividualWidthRenderAndExtractIdentically() throws Exception {
        try (var document = new PDDocument();
             var input = Files.newInputStream(Path.of("src/main/resources/assets/DejaVuSans.ttf"))) {
            var font = PDType0Font.load(document, input, false);
            var page = new PDPage();
            document.addPage(page);
            try (var content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(font, 18);
                content.newLineAtOffset(72, 720);
                content.showText("AA");
                content.endText();
            }
            byte[] code = font.encode("A");
            int cid = (code[0] & 0xFF) << 8 | (code[1] & 0xFF);
            var individual = numbers(cid);
            individual.add(numbers(680));
            var descendant = font.getDescendantFont().getCOSObject();
            descendant.setItem(COSName.W, individual);
            var individualPdf = new ByteArrayOutputStream();
            document.save(individualPdf);
            descendant.setItem(COSName.W, numbers(cid, cid, 680));
            var rangePdf = new ByteArrayOutputStream();
            document.save(rangePdf);

            try (var individualDocument = Loader.loadPDF(individualPdf.toByteArray());
                 var rangeDocument = Loader.loadPDF(rangePdf.toByteArray())) {
                var extractor = new PDFTextStripper();
                assertEquals("AA", extractor.getText(individualDocument).strip());
                assertEquals("AA", extractor.getText(rangeDocument).strip());
                var first = new PDFRenderer(individualDocument).renderImage(0);
                var second = new PDFRenderer(rangeDocument).renderImage(0);
                int width = first.getWidth();
                int height = first.getHeight();
                assertEquals(width, second.getWidth());
                assertEquals(height, second.getHeight());
                assertArrayEquals(first.getRGB(0, 0, width, height, null, 0, width),
                        second.getRGB(0, 0, width, height, null, 0, width));
            }
        }
    }

    private static COSArray numbers(int... values) {
        var array = new COSArray();
        for (int value : values) array.add(COSInteger.get(value));
        return array;
    }
}
