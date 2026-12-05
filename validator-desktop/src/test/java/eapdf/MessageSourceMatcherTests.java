package eapdf;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.fail;

import eapdf.MessageSourceMatcher.Source;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Properties;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import javax.xml.parsers.DocumentBuilderFactory;
import org.apache.pdfbox.cos.COSDictionary;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;

class MessageSourceMatcherTests {
  @Test
  void ambiguousMatchLeavesBothSourcesAvailable() throws Exception {
    Source first = source("first.eml", "First");
    Source second = source("second.eml", "Other");
    var matcher = new MessageSourceMatcher(List.of(first, second));
    Element email = email();

    assertNull(matcher.takeMatch(email, false, candidate -> fail("Distinct tied sources require more evidence")));
    email.setAttributeNS(EaPdfChecks.MAIL, "Subject", "Other");
    assertSame(second, matcher.takeMatch(email, false, candidate -> true));
    email.setAttributeNS(EaPdfChecks.MAIL, "Subject", "First");
    assertSame(first, matcher.takeMatch(email, false, candidate -> true));
  }

  @Test
  void rejectedMatchLeavesIdenticalCopiesInDocumentOrder() throws Exception {
    Source first = source("z.eml", "Same");
    Source second = source("a.eml", "Same");
    var matcher = new MessageSourceMatcher(List.of(first, second));
    Element email = email();

    assertNull(matcher.takeMatch(email, false, candidate -> false));
    assertSame(first, matcher.takeMatch(email, false, candidate -> true));
    assertSame(second, matcher.takeMatch(email, false, candidate -> true));
    assertNull(matcher.takeMatch(email, false, candidate -> true));
  }

  private static Source source(String name, String subject) throws Exception {
    byte[] wire = ("Message-ID: <source@example.org>\r\nSubject: " + subject + "\r\n\r\nBody").getBytes(StandardCharsets.US_ASCII);
    String digest = HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(wire));
    var file = new EaPdfChecks.Embedded("", new COSDictionary(), null, wire, name, "message/rfc822", digest, "Source");
    var message = new MimeMessage(Session.getInstance(new Properties()), new ByteArrayInputStream(wire));
    return new Source(file, message, null, null);
  }

  private static Element email() throws Exception {
    var document = DocumentBuilderFactory.newNSInstance().newDocumentBuilder().newDocument();
    Element email = document.createElementNS(EaPdfChecks.MAIL, "Email");
    email.setAttributeNS(EaPdfChecks.MAIL, "messageid", "<source@example.org>");
    return email;
  }
}
