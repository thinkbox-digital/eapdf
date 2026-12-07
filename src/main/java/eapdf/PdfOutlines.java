package eapdf;

import eapdf.PdfCollectionSupport.MessageSegment;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSNull;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode;

/** Builds the bookmarks for message PDFs, collection covers, and merged archives. */
final class PdfOutlines {
  private PdfOutlines() {}

  static void addSingle(PDDocument doc, EmailRecord record) {
    int pageCount = doc.getNumberOfPages();
    if (pageCount == 0) return;
    PDDocumentOutline outline = new PDDocumentOutline();
    doc.getDocumentCatalog().setDocumentOutline(outline);
    PDOutlineItem message = addBookmark(outline, messageTitle(record), doc.getPage(0));
    addMessageSections(doc::getPage, message, record, 1, pageCount);
    outline.openNode();
  }

  static void addArchive(PDDocument doc, List<MessageSegment> segments, int frontMatterPages) {
    int pageCount = doc.getNumberOfPages();
    if (pageCount == 0 || segments.isEmpty()) return;
    List<PDPage> pages = new ArrayList<>(pageCount);
    for (PDPage page : doc.getPages()) pages.add(page);
    PDDocumentOutline outline = new PDDocumentOutline();
    doc.getDocumentCatalog().setDocumentOutline(outline);
    if (frontMatterPages > 0) addBookmark(outline, "Archive front matter", pages.getFirst());
    for (MessageSegment segment : segments) {
      PDOutlineItem message = addBookmark(outline, messageTitle(segment.record), pages.get(segment.startPage - 1));
      addMessageSections(pages::get, message, segment.record, segment.startPage, segment.endPage);
      ConversionProgress.advance("bookmarks");
    }
    outline.openNode();
  }

  private static void addMessageSections(IntFunction<PDPage> pages, PDOutlineItem message, EmailRecord record,
      int firstPage, int lastPage) {
    int bodyPages = PdfDocumentParts.bodyPageCount(record, lastPage - firstPage + 1);
    int attachmentsPage = firstPage + bodyPages;
    if (attachmentsPage > lastPage) return;
    addBookmark(message, "Body", pages.apply(firstPage - 1));
    addBookmark(message, "Attachments", pages.apply(attachmentsPage - 1));
    message.openNode();
  }

  private static String messageTitle(EmailRecord record) {
    String subject = Common.nz(record.subject);
    return subject.isBlank() ? "Email" : subject;
  }

  private static PDOutlineItem addBookmark(PDOutlineNode parent, String title, PDPage page) {
    PDOutlineItem item = new PDOutlineItem();
    item.setTitle(title);
    setDestination(item, page);
    parent.addLast(item);
    return item;
  }

  private static void setDestination(PDOutlineItem item, PDPage page) {
    COSArray dest = new COSArray();
    dest.add(page.getCOSObject());
    dest.add(COSName.getPDFName("FitH"));
    dest.add(COSNull.NULL);
    item.getCOSObject().setItem(COSName.DEST, dest);
    item.getCOSObject().removeItem(COSName.A);
  }
}
