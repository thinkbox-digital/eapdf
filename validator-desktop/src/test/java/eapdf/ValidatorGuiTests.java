package eapdf;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import eapdf.findings.FindingsReport;
import eapdf.findings.FindingsReport.Location;
import eapdf.findings.FindingsReport.Row;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Report contract tests shared by the desktop and Java validation worker. */
class ValidatorGuiTests {
  @org.junit.jupiter.api.io.TempDir Path temporary;

  private static JsonObject childFinding(String level) {
    return JsonParser.parseString("""
        {"level":"%s","code":"COLLECTION_CHILD_VALIDATION","message":"Contained email result: %s",
         "details":{"file":"email_1s.pdf","sha256":"child-hash","result":{
          "summary":{"file":"/temporary/child.pdf","status":"%s","verification_spec":"1s","pdfa_status":"PASS","fail":1,"warn":1},
          "items":[{"level":"PASS","code":"OPEN","message":"Unrelated successful check"},
                   {"level":"N/A","code":"COLLECTION_REQUIRED","message":"Unrelated inapplicable check"},
                   {"level":"WARN","code":"VALIDATION_INCOMPLETE","message":"Comparison unavailable"},
                   {"level":"FAIL","code":"ISO32005_UPSTREAM","message":"Selected structure checks",
                    "details":{"findings":[{"clause":"Table 5. Link-P","error":"Link contains P","context":"structure/path"}]}}]}}}
        """.formatted(level, level, "WARN".equals(level) ? "INCOMPLETE" : level)).getAsJsonObject();
  }

  @Test void collectionDetailsShowTheChildFailureAndKeepFullSavedReports() throws Exception {
    var root = JsonParser.parseString(REPORT).getAsJsonObject();
    root.getAsJsonObject("summary").addProperty("status", "FAIL");
    root.getAsJsonArray("items").add(childFinding("FAIL"));
    String json = root.toString();
    Path original = Files.writeString(temporary.resolve("original.json"), json);
    for (var result : List.of(ValidatorGui.Result.parse(json), ValidatorGui.Result.parse(original))) {
      try {
        var group = ValidatorGui.groupFindings(result.findings()).stream()
            .filter(g -> "COLLECTION_CHILD_VALIDATION".equals(g.code())).findFirst().orElseThrow();
        String text = group.detailText();
        for (String expected : List.of("email_1s.pdf", "child-hash", "ISO32005_UPSTREAM", "Table 5. Link-P", "Link contains P", "structure/path"))
          assertTrue(text.contains(expected), expected);
        for (String unrelated : List.of("Unrelated successful check", "Unrelated inapplicable check", "Comparison unavailable", "/temporary/child.pdf"))
          assertFalse(text.contains(unrelated), unrelated);
        Path saved = temporary.resolve("saved.json");
        result.save(saved); assertEquals(json, Files.readString(saved));
      } finally { result.close(); }
    }
  }

  @Test void nestedCollectionDetailsKeepLeafFailuresAndIncompleteReasons() {
    JsonObject child = childFinding("WARN"), parent = childFinding("WARN");
    parent.getAsJsonObject("details").getAsJsonObject("result").getAsJsonArray("items").add(child);
    String before = parent.toString();
    String text = ValidatorGui.Result.finding(parent).details();
    assertEquals(before, parent.toString(), "Display formatting must not mutate report evidence");
    assertTrue(text.contains("Comparison unavailable"));
    assertTrue(text.contains("Link contains P"));
    assertFalse(text.contains("Unrelated successful check"));
    assertFalse(text.contains("Unrelated inapplicable check"));
    assertEquals(2, text.split("Link contains P", -1).length - 1);
    JsonObject pass = childFinding("PASS");
    pass.getAsJsonObject("details").getAsJsonObject("result").add("items", new com.google.gson.JsonArray());
    assertTrue(ValidatorGui.Result.finding(pass).details().contains("\"status\": \"PASS\""));
    var diagnostic = JsonParser.parseString("""
        {"level":"FAIL","code":"COLLECTION_CHILD_VALIDATION","message":"Recursive child","details":{"file":"cycle.pdf"}}
        """).getAsJsonObject();
    assertTrue(ValidatorGui.Result.finding(diagnostic).details().contains("cycle.pdf"));
  }

  @Test void groupsRepeatedFileResultsWithoutHidingFailuresOrFileDetails() {
    List<ValidatorGui.Finding> findings = new ArrayList<>();
    for (int i = 0; i < 500; i++) findings.add(new ValidatorGui.Finding("PASS", "EMBEDDED_STREAM", "Embedded stream.", "file-" + i));
    findings.add(new ValidatorGui.Finding("FAIL", "EMBEDDED_STREAM", "Embedded stream.", "missing-file"));
    findings.add(new ValidatorGui.Finding("PASS", "EMBEDDED_STREAM", "Another assertion.", "other-file"));
    findings.add(new ValidatorGui.Finding("PASS", "OPEN", "Embedded stream.", "separate-rule"));
    var groups = ValidatorGui.groupFindings(findings);
    assertEquals(4, groups.size());
    assertEquals(503, groups.stream().mapToInt(ValidatorGui.FindingGroup::count).sum());
    var repeated = groups.stream().filter(g -> g.count() == 500).findFirst().orElseThrow();
    assertTrue(repeated.detailText().contains("Occurrences: 500"));
    assertTrue(repeated.detailText().contains("file-0"));
    assertTrue(repeated.detailText().contains("file-499"));
    assertTrue(groups.stream().anyMatch(g -> "FAIL".equals(g.level()) && g.detailText().contains("missing-file")));
    assertThrows(UnsupportedOperationException.class, () -> repeated.occurrences().clear());
  }

  @Test void spooledConversionFindingsKeepTheirRecordedOrder() throws Exception {
    var root = JsonParser.parseString(REPORT).getAsJsonObject();
    var items = root.getAsJsonArray("items");
    for (String code : List.of("CONVERSION_REMOTE_ASSET_BLOCKED", "CONVERSION_SOURCE_INCOMPLETE",
        "CONVERSION_REMOTE_ASSET_BLOCKED")) {
      var row = new JsonObject();
      row.addProperty("level", "WARN");
      row.addProperty("code", code);
      row.addProperty("message", code.equals("CONVERSION_SOURCE_INCOMPLETE") ? "Missing part" : "Blocked assets");
      var details = new JsonObject();
      details.addProperty("page", 7);
      row.add("details", details);
      items.add(row);
    }
    var result = ValidatorGui.Result.parse(Files.writeString(temporary.resolve("ordered.json"), root.toString()));
    try {
      var stored = assertInstanceOf(ReportFindings.class, result.findings());
      assertEquals(List.of("Blocked assets", "Missing part", "Blocked assets"),
          stored.conversionFindings().stream().map(ValidatorGui.Finding::message).toList());
      for (var finding : stored.conversionFindings())
        assertEquals(7, JsonParser.parseString(finding.details()).getAsJsonObject().get("page").getAsInt());
    } finally {
      result.close();
    }
  }

  @Test void oneReportEntryPerMessageKeepsEveryDiagnostic() {
    var first = new Location("archive.pdf", "one", "", 2, "first.eml", "Same subject");
    var next = new Location("archive.pdf", "two", "", 3, "second.eml", "Same subject");
    var other = new Location("other.pdf", "one", "", 2, "first.eml", "Same subject");
    var firstWarning = new Row(first, "REMOTE_ASSET_BLOCKED", "Some images are missing.", "Images blocked.");
    var nextWarning = new Row(next, "SOURCE_INCOMPLETE", "An attachment is missing.", "Could not decode MIME part.");
    var anotherWarning = new Row(first, "TEXT_RECOVERED", "Some text was recovered.", "Charset fallback.");
    var otherWarning = new Row(other, "TEXT_RECOVERED", "Some text was recovered.", "Charset fallback.");
    var messages = FindingsReport.messages(List.of(firstWarning, nextWarning, anotherWarning, otherWarning));
    assertEquals(List.of(first, next, other), messages.stream().map(FindingsReport.Message::location).toList());
    assertEquals(List.of(firstWarning, anotherWarning), messages.getFirst().findings());
    assertEquals("PDF page 2", messages.getFirst().location().pageLabel());
  }

  @Test void deduplicatesIdenticalDetailBlocksAndSortsGroupsInSpecificationOrder() {
    var same = new ValidatorGui.Finding("PASS", "EMBEDDED_STREAM", "Stream.", "same details");
    var groups = ValidatorGui.groupFindings(List.of(
        new ValidatorGui.Finding("PASS", "OPEN", "Open.", ""), same, same,
        new ValidatorGui.Finding("PASS", "PDFA_FIRST_PASS", "PDF/A.", ""),
        new ValidatorGui.Finding("PASS", "ISO32005_UPSTREAM", "ISO.", "")));
    assertEquals("PDFA_FIRST_PASS", groups.get(0).code());
    assertEquals("ISO32005_UPSTREAM", groups.get(1).code());
    assertEquals("EMBEDDED_STREAM", groups.get(2).code());
    assertEquals(2, groups.get(2).count());
    assertTrue(groups.get(2).detailText().contains("Found\nsame details"));
    assertEquals(groups.get(2).detailText().indexOf("same details"), groups.get(2).detailText().lastIndexOf("same details"));
  }
  @Test void showsAbsentEmptyAndMalformedCreatorValuesUnderFound() {
    String message = "dc:creator must contain an ordered rdf:Seq of creator names as text, with a nonblank first item.";
    var root = JsonParser.parseString(REPORT).getAsJsonObject();
    for (String observed : List.of("{\"state\":\"absent\"}", "\"\"", "{\"rdf:Bag\":[\"Recorded Name\"]}")) {
      var item = new JsonObject();
      item.addProperty("level", "FAIL");
      item.addProperty("code", "XMP_CREATOR");
      item.addProperty("message", message);
      item.add("details", JsonParser.parseString("{\"dc:creator\":" + observed + "}"));
      root.getAsJsonArray("items").add(item);
    }
    var group = ValidatorGui.groupFindings(root.getAsJsonArray("items").asList().stream()
        .map(value -> ValidatorGui.Result.finding(value.getAsJsonObject())).toList()).stream()
        .filter(g -> "XMP_CREATOR".equals(g.code())).findFirst().orElseThrow();
    String detail = group.detailText();
    assertTrue(detail.contains("Expected\n" + message + "\n\nFound"));
    assertTrue(detail.contains("dc:creator: absent"));
    assertTrue(detail.contains("dc:creator: \"\""));
    assertTrue(detail.contains("rdf:Bag"));
    assertTrue(detail.contains("Recorded Name"));
    assertEquals(3, group.count());
  }

  @Test void deeplyNestedXmpEvidenceRemainsReadableInSavedReports() throws Exception {
    var document = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
    var creator = document.createElement("dc:creator");
    document.appendChild(creator);
    var item = creator;
    for (int i = 0; i < 120; i++) {
      var child = document.createElement("rdf:Seq");
      item.appendChild(child);
      item = child;
    }
    item.setTextContent("Recorded Name");
    var root = JsonParser.parseString(REPORT).getAsJsonObject();
    root.getAsJsonObject("summary").addProperty("status", "FAIL");
    var finding = new JsonObject();
    finding.addProperty("code", "XMP_CREATOR");
    finding.addProperty("level", "FAIL");
    finding.addProperty("message", "dc:creator requires an ordered sequence of text values.");
    finding.add("details", JavaValidation.JSON.toJsonTree(java.util.Map.of("dc:creator", EaPdfChecks.xmpObservation(creator))));
    root.getAsJsonArray("items").add(finding);
    var report = Files.writeString(temporary.resolve("nested.json"), root.toString());
    var result = ValidatorGui.Result.parse(report);
    try {
      var text = result.findings().getLast().details();
      assertTrue(text.contains("nested element count"));
      assertTrue(text.contains("Recorded Name"));
    } finally {
      result.close();
    }
  }

  @Test void ruleFilterUsesLiteralCaseInsensitiveKeywordsAndCanonicalNumbers() {
    assertTrue(ValidatorGui.matchesRule("ATTACHMENT_XMP_CHECKSUM_FORM", "attachment CheckSum"));
    assertTrue(ValidatorGui.matchesRule("OPEN", ""));
    assertFalse(ValidatorGui.matchesRule("ATTACHMENT_XMP_CHECKSUM_FORM", "attachment size"));
    assertFalse(ValidatorGui.matchesRule("OPEN", "["));
    assertEquals(JavaValidation.ruleNumber("ATTACHMENT_ANNOTATIONS_PRESENT"),
        new ValidatorGui.Finding("PASS", "ATTACHMENT_ANNOTATIONS_PRESENT", "", "").ruleNumber());
    assertNull(new ValidatorGui.Finding("PASS", "PDFA_FIRST_PASS", "", "").ruleNumber());
  }

  private static final String REPORT = """
      {"summary":{"status":"PASS","verification_spec":"1s",
       "validation_scope":"Automated checks, not independent EA-PDF certification"},
       "pdfa":{"status":"PASS","ran":true,"compliant":true,"profile_allowed":true},
       "items":[{"level":"PASS","code":"OPEN","message":"Opened PDF","details":{"pages":1}}]}
      """;

  @Test void preservesReportAndUntrustedTextAsPlainData() throws Exception {
    var root = JsonParser.parseString(REPORT).getAsJsonObject();
    root.getAsJsonArray("items").get(0).getAsJsonObject().addProperty("message", "<html><img src='https://example.invalid/'>");
    var result = ValidatorGui.Result.parse(root.toString());
    assertEquals("PASS", result.status());
    assertEquals("1s", result.profile());
    assertEquals(root.toString(), result.json());
    assertTrue(result.findings().getFirst().message().startsWith("<html>"));
    assertTrue(result.findings().getFirst().details().contains("Pages: 1"));
  }

  @Test void displaysValidatorAssessmentAsANoteAndPreservesSavedJson() throws Exception {
    var root = JsonParser.parseString(REPORT).getAsJsonObject();
    root.getAsJsonArray("items").add(JsonParser.parseString("""
        {"level":"WARN","code":"XMP_CREATOR_SEMANTICS","message":"Creator attribution could not be independently verified.",
         "details":{"assessment":"unavailable"}}
        """));
    String json = root.toString();
    Path original = Files.writeString(temporary.resolve("original.json"), json);
    var result = ValidatorGui.Result.parse(original);
    try {
      String shown = ValidatorGui.groupFindings(result.findings()).stream()
          .filter(group -> "XMP_CREATOR_SEMANTICS".equals(group.code())).findFirst().orElseThrow().detailText();
      assertTrue(shown.contains("Found\nCreator attribution could not be independently verified."));
      assertTrue(shown.contains("Validator assessment: Could not assess."));
      assertFalse(shown.contains("{"));
      Path saved = temporary.resolve("saved.json");
      result.save(saved);
      assertEquals(json, Files.readString(saved));
    } finally { result.close(); }
    var mixed = ValidatorGui.Result.finding(JsonParser.parseString("""
        {"level":"WARN","code":"XMP_CREATOR_SEMANTICS","message":"Assessment example.",
         "details":{"assessment":"unavailable","strength":"SHOULD","observed":"example"}}
        """).getAsJsonObject());
    assertTrue(mixed.details().contains("Specification: Recommendation (SHOULD)."));
    assertTrue(mixed.details().contains("Observed: \"example\""));
    assertFalse(mixed.details().contains("\"assessment\""));
  }

  @Test void rejectsPassWithMissingOrUnsuccessfulPdfa() {
    for (String replacement : new String[]{"\"status\":\"SKIP\"", "\"ran\":false", "\"compliant\":false", "\"profile_allowed\":false"}) {
      var root = JsonParser.parseString(REPORT).getAsJsonObject();
      var field = JsonParser.parseString("{" + replacement + "}").getAsJsonObject();
      field.entrySet().forEach(entry -> root.getAsJsonObject("pdfa").add(entry.getKey(), entry.getValue()));
      assertThrows(IOException.class, () -> ValidatorGui.Result.parse(root.toString()));
    }
    assertThrows(IOException.class, () -> ValidatorGui.Result.parse(REPORT.replace("\"ran\":true,", "")));
  }

  @Test void rejectsPassContradictingFindings() {
    assertThrows(IOException.class, () -> ValidatorGui.Result.parse(REPORT.replace("\"level\":\"PASS\"", "\"level\":\"FAIL\"")));
    assertThrows(IOException.class, () -> ValidatorGui.Result.parse(REPORT.replace("\"level\":\"PASS\"", "\"level\":\"WARN\"")
        .replace("\"code\":\"OPEN\"", "\"code\":\"VALIDATION_INCOMPLETE\"")));
  }

  @Test void retainsIncompleteAndFailureWithoutReinterpretingThem() throws Exception {
    for (String state : new String[]{"FAIL", "INCOMPLETE"}) {
      var root = JsonParser.parseString(REPORT).getAsJsonObject();
      root.getAsJsonObject("summary").addProperty("status", state);
      assertEquals(state, ValidatorGui.Result.parse(root.toString()).status());
    }
  }

  @Test void refusesTruncatedOrUnrecognizedReports() {
    for (String json : new String[]{"", "{}", "[]", REPORT.substring(0, REPORT.length() / 2),
        REPORT.replace("\"status\":\"PASS\"", "\"status\":\"SUCCESS\""),
        REPORT.replace("\"level\":\"PASS\"", "\"level\":\"UNKNOWN\"")}) {
      assertThrows(IOException.class, () -> ValidatorGui.Result.parse(json));
    }
  }
}
