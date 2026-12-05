package eapdf;

import eapdf.findings.ConversionWarningText;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ConversionWarningTextTests {
  @Test void translatesExactOlderWarningsWithoutShowingTheTechnicalText() {
    String date = ConversionWarningText.summary("REVIEW_REQUIRED",
        "Invalid source sent date retained as Raw-Sent;  normalized Sent=2015-06-06T00:05:04");
    assertEquals("The original sent date was written in an unusual format. This copy shows the date the Creator could read from it.", date);
    String text = ConversionWarningText.summary("TEXT_RECOVERED",
        "MIME charset 'ISO-8859-1' contains C1 control bytes; displayed text recovered using windows-1252. Original source bytes are retained");
    assertEquals("Some punctuation would not display using the email’s original text settings. The Creator used a different setting to make it readable.", text);
  }

  @Test void theCatalogueCoversEveryStructuredDiagnosticCode() {
    for (var code : ConversionDiagnostic.Code.values()) {
      assertTrue(ConversionWarningText.catalogue().stream().anyMatch(warning -> warning.code().equals(code.name())), code.name());
    }
    for (var warning : ConversionWarningText.catalogue()) {
      if (!warning.match().isEmpty())
        assertEquals(warning.plain(), ConversionWarningText.summary(warning.code(), warning.technical()), warning.technical());
    }
  }
}
