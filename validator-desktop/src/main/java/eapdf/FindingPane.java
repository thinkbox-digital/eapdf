package eapdf;

import java.awt.Color;
import java.awt.Graphics;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.Shape;
import javax.swing.SizeRequirements;
import javax.swing.JTextPane;
import javax.swing.text.AbstractDocument;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultStyledDocument;
import javax.swing.text.Element;
import javax.swing.text.ParagraphView;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import javax.swing.text.StyledEditorKit;
import javax.swing.text.ViewFactory;

/** Selectable finding text with separate visual sections for the requirement and evidence. */
final class FindingPane extends JTextPane {
  private record SectionColors(Color background, Color accent, Color foreground) { }

  private static final SectionColors EXPECTED = new SectionColors(
      new Color(232, 241, 249), new Color(46, 105, 153), new Color(24, 59, 89));
  private static final SectionColors FOUND = new SectionColors(
      new Color(231, 243, 239), new Color(31, 113, 86), new Color(24, 76, 58));

  FindingPane() {
    setEditorKit(new FindingEditorKit());
    setEditable(false);
    setMargin(new Insets(12, 14, 12, 14));
  }

  @Override public boolean getScrollableTracksViewportWidth() { return true; }

  void showMessage(String text) { setDocument(plainDocument(text)); }

  void showFinding(ValidatorGui.FindingGroup group) {
    var detail = group.detail();
    var document = plainDocument(detail.text());

    var bold = new SimpleAttributeSet();
    StyleConstants.setBold(bold, true);
    document.setCharacterAttributes(0, detail.expectedHeading() - 2, bold, false);

    var body = new SimpleAttributeSet();
    StyleConstants.setLeftIndent(body, 14);
    StyleConstants.setRightIndent(body, 12);
    document.setParagraphAttributes(detail.expectedHeading(), detail.footer() - detail.expectedHeading(), body, false);
    styleSection(document, detail.expectedHeading(), "Expected".length(), EXPECTED);
    styleSection(document, detail.foundHeading(), "Found".length(), FOUND);

    var gap = new SimpleAttributeSet();
    StyleConstants.setFontSize(gap, 8);
    document.setCharacterAttributes(detail.expectedHeading() - 1, 1, gap, false);
    document.setCharacterAttributes(detail.foundHeading() - 1, 1, gap, false);
    document.setCharacterAttributes(detail.footer() - 1, 1, gap, false);

    for (int heading : detail.observationHeadings()) {
      document.setCharacterAttributes(heading, detail.text().indexOf('\n', heading) - heading, bold, false);
      document.setCharacterAttributes(heading - 1, 1, gap, false);
    }
    document.setCharacterAttributes(detail.footer(), "Occurrences:".length(), bold, false);
    setDocument(document);
    setCaretPosition(0);
  }

  private static DefaultStyledDocument plainDocument(String text) {
    var document = new DefaultStyledDocument();
    try {
      document.insertString(0, text, null);
    } catch (BadLocationException error) {
      throw new IllegalStateException(error);
    }
    return document;
  }

  private static void styleSection(StyledDocument document, int start, int length, SectionColors colors) {
    var heading = new SimpleAttributeSet();
    StyleConstants.setBold(heading, true);
    StyleConstants.setForeground(heading, colors.foreground());
    document.setCharacterAttributes(start, length, heading, false);

    var paragraph = new SimpleAttributeSet();
    StyleConstants.setSpaceAbove(paragraph, 4);
    StyleConstants.setSpaceBelow(paragraph, 4);
    paragraph.addAttribute(SectionColors.class, colors);
    document.setParagraphAttributes(start, length, paragraph, false);
  }

  private static final class FindingEditorKit extends StyledEditorKit {
    @Override public ViewFactory getViewFactory() {
      ViewFactory base = super.getViewFactory();
      return element -> AbstractDocument.ParagraphElementName.equals(element.getName())
          ? new FindingParagraph(element) : base.create(element);
    }
  }

  private static final class FindingParagraph extends ParagraphView {
    FindingParagraph(Element element) { super(element); }

    @Override protected SizeRequirements calculateMinorAxisRequirements(int axis, SizeRequirements requirements) {
      SizeRequirements result = super.calculateMinorAxisRequirements(axis, requirements);
      if (axis == X_AXIS) result.minimum = 0;
      return result;
    }

    @Override public void paint(Graphics graphics, Shape allocation) {
      if (getAttributes().getAttribute(SectionColors.class) instanceof SectionColors colors) {
        Rectangle bounds = allocation.getBounds();
        Graphics band = graphics.create();
        try {
          band.setColor(colors.background());
          band.fillRect(bounds.x, bounds.y, bounds.width, bounds.height);
          band.setColor(colors.accent());
          band.fillRect(bounds.x, bounds.y, Math.min(4, bounds.width), bounds.height);
        } finally {
          band.dispose();
        }
      }
      super.paint(graphics, allocation);
    }
  }
}
