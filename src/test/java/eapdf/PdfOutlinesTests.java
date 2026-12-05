package eapdf;

import eapdf.PdfCollectionSupport.MessageSegment;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PdfOutlinesTests {
  @Test
  void archiveBookmarksKeepMessageOrderAndSectionDestinations(@TempDir Path tempDir) throws Exception {
    EmailRecord first = new EmailRecord();
    first.subject = "Message with attachments";
    first.renderedBodyPages = 1;
    EmailRecord second = new EmailRecord();
    second.subject = " ";
    Path output = tempDir.resolve("bookmarks.pdf");

    try (PDDocument doc = new PDDocument()) {
      doc.addPage(new PDPage());
      doc.addPage(new PDPage());
      doc.addPage(new PDPage());
      doc.addPage(new PDPage());
      PdfOutlines.addArchive(doc, List.of(new MessageSegment(first, 2, 3), new MessageSegment(second, 4, 4)), 1);
      doc.save(output.toFile());
    }

    try (PDDocument doc = Loader.loadPDF(output.toFile())) {
      PDOutlineItem frontMatter = doc.getDocumentCatalog().getDocumentOutline().getFirstChild();
      assertBookmark(doc, frontMatter, "Archive front matter", 0);
      PDOutlineItem firstMessage = frontMatter.getNextSibling();
      assertBookmark(doc, firstMessage, "Message with attachments", 1);
      PDOutlineItem body = firstMessage.getFirstChild();
      assertBookmark(doc, body, "Body", 1);
      PDOutlineItem attachments = body.getNextSibling();
      assertBookmark(doc, attachments, "Attachments", 2);
      Assertions.assertNull(attachments.getNextSibling());
      PDOutlineItem secondMessage = firstMessage.getNextSibling();
      assertBookmark(doc, secondMessage, "Email", 3);
      Assertions.assertNull(secondMessage.getFirstChild());
      Assertions.assertNull(secondMessage.getNextSibling());
    }
  }

  private static void assertBookmark(PDDocument doc, PDOutlineItem item, String title, int pageIndex) throws IOException {
    Assertions.assertNotNull(item, title);
    Assertions.assertEquals(title, item.getTitle());
    PDPage page = item.findDestinationPage(doc);
    Assertions.assertNotNull(page, title);
    Assertions.assertSame(doc.getPage(pageIndex).getCOSObject(), page.getCOSObject());
  }
}
