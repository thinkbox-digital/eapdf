package eapdf;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import javax.swing.SwingUtilities;
import javax.swing.text.BadLocationException;
import javax.swing.text.StyleConstants;
import org.junit.jupiter.api.Test;

class FindingPaneTests {
  @Test void evidenceRemainsSelectablePlainTextWithDistinctSectionHeadings() throws Exception {
    SwingUtilities.invokeAndWait(() -> {
      var pane = new FindingPane();
      String message = "Expected creator name\nFound\nas literal text.";
      String evidence = "Recorded value\nExpected\nFound\n<b>plain text</b>";
      var occurrence = new ValidatorGui.Finding("FAIL", "XMP_CREATOR", message, evidence);
      var group = ValidatorGui.groupFindings(List.of(occurrence)).getFirst();
      pane.showFinding(group);

      String text = pane.getText();
      assertEquals(group.detailText(), text);
      assertFalse(pane.isEditable());
      pane.selectAll();
      assertEquals(text, pane.getSelectedText());

      int expected = text.indexOf("\nExpected\n") + 1;
      int found = text.indexOf("\n\nFound\n") + 2;
      assertTrue(expected > 0 && found > expected);
      assertTrue(isBold(pane, expected));
      assertTrue(isBold(pane, found));
      assertFalse(isBold(pane, text.indexOf(message)));
      assertFalse(isBold(pane, text.indexOf(message) + message.indexOf("\nFound\n") + 1));
      assertFalse(isBold(pane, text.indexOf(evidence) + evidence.indexOf("\nExpected\n") + 1));
      assertFalse(isBold(pane, text.indexOf(evidence) + evidence.indexOf("\nFound\n") + 1));
      assertFalse(isBold(pane, text.indexOf("<b>plain text</b>")));
    });
  }

  @Test void unbrokenObservedValueWrapsWithinANarrowFindingPane() throws Exception {
    SwingUtilities.invokeAndWait(() -> {
      var pane = new FindingPane();
      pane.setFont(pane.getFont().deriveFont(ValidatorGui.GUI_FONT_SIZE));
      String evidence = "X".repeat(600);
      var occurrence = new ValidatorGui.Finding("FAIL", "XMP_CREATOR", "An ordered creator sequence is required.", evidence);
      pane.showFinding(ValidatorGui.groupFindings(List.of(occurrence)).getFirst());
      pane.setSize(220, 2000);

      int offset = pane.getText().indexOf(evidence);
      assertTrue(offset >= 0);
      try {
        var first = pane.modelToView2D(offset);
        var last = pane.modelToView2D(offset + evidence.length() - 1);
        assertTrue(last.getY() > first.getY(), "The value wraps to additional lines");
        assertTrue(last.getX() < pane.getWidth() - pane.getInsets().right, "The final character stays within the pane");
      } catch (BadLocationException error) {
        throw new AssertionError(error);
      }
    });
  }

  private static boolean isBold(FindingPane pane, int offset) {
    assertTrue(offset >= 0);
    return StyleConstants.isBold(pane.getStyledDocument().getCharacterElement(offset).getAttributes());
  }
}
