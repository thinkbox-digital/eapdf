package eapdf;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.parser.Parser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class EmailStylesRenderingTests {
  @TempDir Path directory;

  @Test
  void lessThanSignInGeneratedContentSurvivesXhtmlParsing() throws Exception {
    assertRendering("p::before{content:\"<\"}", true, false, "<Message body");
  }

  @Test
  void markupLikeAttributeSelectorSurvivesXhtmlParsing() throws Exception {
    assertRendering("a[title=\"<b>x\"]{color:red}", true, false, "Message body");
  }

  @Test
  void literalStyleEndTagLeavesFollowingHtmlInEmailBody() throws Exception {
    assertRendering("p::before{content:\"</style><div class='hdr'>FAKE</div>\"}", false, true, "FAKE");
  }

  @Test
  void cssEscapesAndMarkupLikeContentStayInStylesheet() throws Exception {
    assertRendering("p::before{content:\"\\3c /style\\3e <div>FAKE</div>\"}", true, false,
        "</style><div>FAKE</div>Message body");
  }

  @Test
  void entityLikeContentSurvivesXhtmlParsingAsLiteralText() throws Exception {
    assertRendering("p::before{content:\"<&amp;>\"}", true, false, "<&amp;>Message body");
  }

  private void assertRendering(String css, boolean hasScopedCss, boolean hasFakeBodyElement, String expectedText)
      throws Exception {
    byte[] raw = ("From: author@example.org\r\nTo: recipient@example.org\r\nSubject: Stylesheet test\r\n"
        + "Date: Fri, 23 Oct 2026 12:00:00 +0000\r\nMessage-ID: <styles@example.org>\r\nMIME-Version: 1.0\r\n"
        + "Content-Type: text/html; charset=UTF-8\r\n\r\n<style>" + css + "</style>"
        + "<p>Message body</p><a title='&lt;b>x' href='https://example.org'>Link</a>")
        .getBytes(StandardCharsets.UTF_8);
    var record = EmlReader.readRfc822Bytes(raw, "styles.eml", "styles.eml", "", List.of(), false);
    var canonical = parse(PdfMailWriter.canonicalizeEmailHtml(record.htmlBody, record, false));
    String scopedCss = canonical.select("style").stream().map(Element::wholeText).reduce("", String::concat);
    String html = PdfMailWriter.buildRenderHtml(record, false, directory, "s");
    List<Document> attempts = new ArrayList<>();
    byte[] pdf = PdfMailWriter.renderHtmlPdf(html, PdfMailWriter.ROOT_URI(), TestSupport.fontPath(), record, false,
        (xhtml, base, font) -> {
          attempts.add(parse(xhtml));
          return PdfMailWriter.renderXhtmlPdf(xhtml, base, font);
        });
    String text;
    try (var document = Loader.loadPDF(pdf)) {
      text = new PDFTextStripper().getText(document);
    }

    var rendered = attempts.getLast();
    assertAll(
        () -> assertEquals(hasScopedCss, !scopedCss.isBlank()),
        () -> assertTrue(rendered.selectFirst("head > style").wholeText().contains(scopedCss), scopedCss),
        () -> assertEquals(1, attempts.size(), "HTML should render on the first attempt"),
        () -> assertTrue(record.conversionWarnings.stream().noneMatch(warning -> warning.startsWith("Reduced rendering"))),
        () -> assertTrue(text.contains("Stylesheet test")),
        () -> assertTrue(text.contains("Message body")),
        () -> assertTrue(text.contains(expectedText), text),
        () -> assertEquals(hasFakeBodyElement, rendered.select("#email-root div.hdr").stream()
            .anyMatch(element -> element.text().equals("FAKE"))),
        () -> assertGeneratedMarkup(rendered, record.headerTagMarker));
  }

  private static Document parse(String xhtml) {
    return Jsoup.parse(xhtml, "", Parser.xmlParser());
  }

  private static void assertGeneratedMarkup(Document rendered, String marker) {
    assertEquals(List.of("html"), rendered.children().stream().map(Element::normalName).toList());
    assertEquals(List.of("head", "body"), rendered.selectFirst("html").children().stream()
        .map(Element::normalName).toList());
    var head = rendered.selectFirst("head");
    assertEquals(List.of("meta", "style"), head.getAllElements().stream().skip(1).map(Element::normalName).toList());
    var body = rendered.selectFirst("body");
    var headers = body.children().stream().filter(child -> child.hasClass("hdr")).toList();
    assertEquals(1, headers.size());
    var header = headers.getFirst();
    var messages = body.children().stream().filter(child -> child.hasClass("message-body")).toList();
    assertEquals(1, messages.size());
    var message = messages.getFirst();
    assertEquals(1, message.childrenSize());
    assertEquals("email-root", message.child(0).id());
    for (var child : body.children()) {
      assertTrue(child == header || child == message || child.hasClass("conversion-warning")
          || child.hasClass("attachments"), child.outerHtml());
    }
    var markedTables = rendered.select("table").stream().filter(table -> table.select("[title]").stream()
        .anyMatch(element -> element.attr("title").startsWith(marker))).toList();
    assertEquals(List.of(header.selectFirst("table.hdr-table")), markedTables);
  }
}
