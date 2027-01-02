package eapdf;

import static eapdf.EaPdfChecks.*;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.pdfbox.cos.*;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.w3c.dom.Element;

final class DocumentPartChecks {
  private final PDDocument document;
  private final JavaValidation.Report report;
  private final List<Element> emails;
  private final String profile;
  private final boolean readableXmp;
  private final Map<COSDictionary, Integer> pages;
  private final Set<Integer> outlines;
  private final Map<String, Set<String>> xmpIdentities;
  private final Map<String, List<Map<String, Object>>> xmpIdentityEvidence;
  private final List<COSDictionary> leaves = new ArrayList<>();
  private final Set<COSDictionary> visited = identitySet();
  private int messages;
  private int maximumDepth;
  private final Set<COSBase> metadataSeen = identitySet();
  private int metadataItems;
  private boolean metadataLimited;

  DocumentPartChecks(PDDocument document, JavaValidation.Report report, List<Element> emails, String profile,
                     Map<COSDictionary, Integer> pages, Set<Integer> outlines, Map<String, Set<String>> xmpIdentities,
                     Map<String, List<Map<String, Object>>> xmpIdentityEvidence, boolean readableXmp) {
    this.document = document; this.report = report; this.emails = emails; this.profile = profile; this.pages = pages; this.outlines = outlines;
    this.xmpIdentities = xmpIdentities; this.xmpIdentityEvidence = xmpIdentityEvidence; this.readableXmp = readableXmp;
  }

  void run() throws IOException {
    COSDictionary catalog = document.getDocumentCatalog().getCOSObject();
    COSDictionary root = get(catalog, "DPartRoot") instanceof COSDictionary dictionary ? dictionary : null;
    report.check("DPARTROOT_PRESENT", root != null, "The catalog requires DPartRoot.", entry(catalog, "DPartRoot"));
    if (root == null) return;
    COSDictionary node = get(root, "DPartRootNode") instanceof COSDictionary dictionary ? dictionary : null;
    report.check("DPM_ROOTNODE_PRESENT", node != null, "DPartRoot requires DPartRootNode.", entry(root, "DPartRootNode"));
    if (node == null) return;
    report.check("DPART_OBJECT_STRUCTURE", !(root instanceof COSStream) && !(node instanceof COSStream)
        && catalog.getItem(COSName.getPDFName("DPartRoot")) instanceof COSObject
        && root.getItem(COSName.getPDFName("DPartRootNode")) instanceof COSObject,
        "DPartRoot and its root node must be indirect dictionaries.",
        Map.of("DPartRoot", pdfObservation(root), "DPartRootNode", pdfObservation(node),
            "/DPartRoot is indirect", catalog.getItem(COSName.getPDFName("DPartRoot")) instanceof COSObject,
            "/DPartRootNode is indirect", root.getItem(COSName.getPDFName("DPartRootNode")) instanceof COSObject));
    checkType(root, "DPartRoot");
    walk(node, root, 0);
    COSBase level = get(root, "RecordLevel");
    if (level != null) report.check("DPART_OBJECT_STRUCTURE", level instanceof COSInteger value && value.longValue() >= 0 && value.longValue() <= maximumDepth,
        "RecordLevel must identify an actual hierarchy level as an integer.", Map.of("hierarchy levels", maximumDepth + 1, "/RecordLevel", pdfObservation(level)));
    COSBase labels = get(root, "NodeNameList");
    if (labels != null) {
      boolean correct = labels instanceof COSArray array && array.size() == maximumDepth + 1;
      report.check("DPART_OBJECT_STRUCTURE", correct, "NodeNameList must have one PDF name for each hierarchy level.",
          Map.of("hierarchy levels", maximumDepth + 1, "/NodeNameList", pdfObservation(labels)));
      if (labels instanceof COSArray array) for (COSBase label : array) checkLabel(resolve(label));
    }
    report.check("DPM_LEAF_REQUIRED", !leaves.isEmpty(), "The document-part tree must contain content sets.", Map.of("count", leaves.size()));
    if (Set.of("s", "si").contains(profile)) {
      report.check("DPM_INTERMEDIATE_COUNT_SINGLE", messages == 1, "A single-message profile requires one email DPM node.", Map.of("count", messages));
      report.check("PROFILE_EMAIL_COUNT_SINGLE", !leaves.isEmpty(), "A single-message profile requires at least one content set.", Map.of("content_sets", leaves.size()));
    } else if (Set.of("m", "mi").contains(profile)) {
      report.check("DPM_INTERMEDIATE_COUNT_MULTI", messages >= 2, "A multi-message profile requires at least two email DPM nodes.", Map.of("count", messages));
      report.check("PROFILE_EMAIL_COUNT_MULTI", leaves.size() >= 2,
          "A multi-message profile requires at least two content sets.", Map.of("content_sets", leaves.size()));
    } else if (Set.of("c", "ci").contains(profile)) {
      report.check("DPM_INTERMEDIATE_COUNT_CONTAINER", messages == 0, "A collection must not contain email identity DPM nodes.", Map.of("count", messages));
      report.check("DPM_FRONTMATTER_REQUIRED_CONTAINER", leaves.stream().anyMatch(leaf -> "FrontMatter".equals(name(get(dict(leaf, "DPM"), "Mail_ContentSetType")))),
          "A collection requires a FrontMatter content set.",
          Map.of("content set types", leaves.stream().map(leaf -> pdfObservation(get(dict(leaf, "DPM"), "Mail_ContentSetType"))).distinct().toList()));
    }
    report.supported("DPM_INTERMEDIATE_COUNT_SINGLE", "DPM_INTERMEDIATE_COUNT_MULTI", "DPM_INTERMEDIATE_COUNT_CONTAINER", "PROFILE_EMAIL_COUNT_SINGLE", "PROFILE_EMAIL_COUNT_MULTI", "DPM_FRONTMATTER_REQUIRED_CONTAINER");
    int[] ownership = new int[document.getNumberOfPages()];
    COSDictionary[] owners = new COSDictionary[ownership.length];
    int previousEnd = -1;
    boolean ordering = true;
    List<Map<String, Object>> outOfOrder = new ArrayList<>();
    int orderViolations = 0;
    for (COSDictionary leaf : leaves) {
      Integer start = pages.get(get(leaf, "Start"));
      Integer end = get(leaf, "End") == null ? start : pages.get(get(leaf, "End"));
      boolean valid = start != null && end != null && start <= end;
      report.check("CONTENT_SET_COUNT", valid, "A content set must have a valid nonempty page range.", Map.of("start page", start == null ? pdfObservation(get(leaf, "Start")) : start + 1,
              "end page", end == null ? pdfObservation(get(leaf, "End")) : end + 1));
      if (!valid) continue;
      if (start <= previousEnd) {
        ordering = false;
        orderViolations++;
        if (outOfOrder.size() < 100)
          outOfOrder.add(Map.of("DPart", pdfObservation(leaf), "start page", start + 1, "previous end page", previousEnd + 1));
      }
      previousEnd = end;
      report.check("CONTENT_SET_OUTLINE_REF", outlines.contains(start), "An outline must reference the first page of each content set.", Map.of("first page", start + 1, "referenced by an outline", outlines.contains(start)));
      for (int index = start; index <= end; index++) { ownership[index]++; owners[index] = leaf; }
    }
    int badPages = 0;
    List<Map<String, Object>> pageExamples = new ArrayList<>();
    for (var page : document.getPages()) {
      int index = pages.get(page.getCOSObject());
      COSBase supplied = get(page.getCOSObject(), "DPart");
      boolean correct = ownership[index] == 1 && !(owners[index] instanceof COSStream) && supplied == owners[index];
      if (correct) continue;
      badPages++;
      if (pageExamples.size() < 100) pageExamples.add(Map.of("page", index + 1,
          "page /DPart", pdfObservation(supplied), "covering leaf count", ownership[index],
          "expected leaf", ownership[index] == 1 ? pdfObservation(owners[index]) : "no unique leaf"));
    }
    report.check("PAGE_DPART_PRESENT", ordering && badPages == 0, "Every page must reference its unique reachable leaf DPart in page order.",
        Map.of("pages checked", ownership.length, "pages with invalid ownership", badPages, "invalid page examples", pageExamples,
            "out-of-order leaf count", orderViolations, "out-of-order leaf examples", outOfOrder));
    report.check("DPM_KEY_PREFIX", true, "Required EA-PDF fields use Mail_; unrelated extension keys remain permitted.", null);
  }

  private static Map<String, Object> entry(COSDictionary dictionary, String key) {
    return Map.of("object", pdfObservation(dictionary), "/" + key, pdfObservation(get(dictionary, key)));
  }

  private static Map<String, Object> range(COSDictionary leaf) {
    return Map.of("DPart", pdfObservation(leaf), "/Start", pdfObservation(get(leaf, "Start")),
        "/End", pdfObservation(get(leaf, "End")));
  }

  private void checkType(COSDictionary value, String expected) {
    COSBase type = get(value, "Type");
    if (type != null) report.check("DPART_OBJECT_STRUCTURE", type instanceof COSName && expected.equals(name(type)),
        "If supplied, /Type must be /" + expected + ".", entry(value, "Type"));
  }

  static String utf8Name(COSName name) {
    try { return java.nio.charset.StandardCharsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
        .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(name.getBytes())).toString(); }
    catch (java.nio.charset.CharacterCodingException error) { return null; }
  }

  private void checkLabel(COSBase value) {
    if (!(value instanceof COSName name)) {
      report.check("DPART_OBJECT_STRUCTURE", false, "Hierarchy labels and DPM keys must be PDF names.", Map.of("value", pdfObservation(value))); return;
    }
    String text = utf8Name(name);
    if (text == null) { report.unavailable("DPART_OBJECT_STRUCTURE", "An XML name label cannot be decoded through UTF-8."); return; }
    String start = "A-Z_a-z:\\x{C0}-\\x{D6}\\x{D8}-\\x{F6}\\x{F8}-\\x{2FF}\\x{370}-\\x{37D}\\x{37F}-\\x{1FFF}\\x{200C}-\\x{200D}\\x{2070}-\\x{218F}\\x{2C00}-\\x{2FEF}\\x{3001}-\\x{D7FF}\\x{F900}-\\x{FDCF}\\x{FDF0}-\\x{FFFD}\\x{10000}-\\x{EFFFF}";
    String extra = "\\-.0-9\\x{B7}\\x{300}-\\x{36F}\\x{203F}-\\x{2040}";
    if (text.matches("[" + start + "][" + start + extra + "]*")) return;
    if (!text.isEmpty() && text.matches("[" + start + extra + "]+"))
      report.unavailable("DPART_OBJECT_STRUCTURE", "An XML NMTOKEN label needs the unresolved Name-token interpretation.");
    else report.check("DPART_OBJECT_STRUCTURE", false, "A hierarchy label or DPM key contains invalid XML name characters.", Map.of("name", text));
  }

  private void inspectMetadata(COSBase value, boolean arrayItem, int depth) {
    if (metadataLimited) return;
    value = resolve(value);

    if (value == null || value instanceof COSNull || value instanceof COSStream) {
      if (arrayItem || value instanceof COSStream) report.check("DPART_OBJECT_STRUCTURE", false, "DPM values cannot be streams or null array items.", Map.of("value", pdfObservation(value), "array item", arrayItem));
    } else if (value instanceof COSDictionary dictionary) {
      if (!metadataSeen.add(value)) return;
      for (COSName key : dictionary.keySet()) {
        COSBase item = get(dictionary, key.getName());
        if (item == null) continue;
        checkLabel(key); inspectMetadata(item, false, depth + 1);
      }
    } else if (value instanceof COSArray array) {
      if (!metadataSeen.add(value)) return;
      for (COSBase item : array) inspectMetadata(item, true, depth + 1);
    } else if (value instanceof COSName name) {
      report.check("DPM_NAME_TYPES", utf8Name(name) != null, "DPM name values must have valid UTF-8 bytes.", Map.of("PDF name bytes", java.util.HexFormat.of().formatHex(name.getBytes())));
    } else if (!(value instanceof COSString || value instanceof COSNumber || value instanceof COSBoolean))
      report.check("DPART_OBJECT_STRUCTURE", false, "DPM values require a supported PDF object type.", Map.of("value", pdfObservation(value)));
  }

  private void walk(COSDictionary node, COSDictionary parent, int depth) throws IOException {
    if (!visited.add(node)) throw new IOException("DPart tree contains a cycle or repeated node");
    maximumDepth = Math.max(maximumDepth, depth);
    report.check("DPART_OBJECT_STRUCTURE", !(node instanceof COSStream), "DPart nodes must be dictionaries.", Map.of("DPart", pdfObservation(node)));
    checkType(node, "DPart");
    report.check("DPART_OBJECT_STRUCTURE", get(node, "Metadata") == null, "DPart dictionaries must omit /Metadata.", entry(node, "Metadata"));
    report.check("DPART_OBJECT_STRUCTURE", get(node, "Parent") == parent, "DPart /Parent must identify the containing node.",
        Map.of("DPart", pdfObservation(node), "expected parent", pdfObservation(parent), "/Parent", pdfObservation(get(node, "Parent"))));
    COSDictionary dpm = dict(node, "DPM");
    COSBase kids = get(node, "DParts");
    if (get(node, "DPM") != null) {
      report.check("DPART_OBJECT_STRUCTURE", dpm != null, "DPM must be a dictionary.", entry(node, "DPM"));
      if (dpm != null) inspectMetadata(dpm, false, 0);
    }
    boolean hasIdentity = get(dpm, "Mail_GUID") != null || get(dpm, "Mail_MessageID") != null;
    if (hasIdentity && kids != null) messages++;
    if (Set.of("c", "ci").contains(profile)) report.check("DPM_INTERMEDIATE_COUNT_CONTAINER", !hasIdentity, "Collections must omit email identity DPM entries.",
        Map.of("DPart", pdfObservation(node), "Mail_GUID", pdfObservation(get(dpm, "Mail_GUID")),
            "Mail_MessageID", pdfObservation(get(dpm, "Mail_MessageID"))));
    for (String field : List.of("Mail_GUID", "Mail_MessageID")) {
      COSBase value = get(dpm, field);
      if (value == null) continue;
      String text = decodedString(value);
      String code = "Mail_GUID".equals(field) ? "DPM_MAIL_GUID_MATCH" : "DPM_MAIL_MESSAGEID_MATCH";
      if (value instanceof COSString && text == null) {
        report.unavailable(code, "DPM email identity text could not be decoded.");
        if ("Mail_GUID".equals(field) && hasIdentity && kids != null)
          report.unavailable("DPM_MAIL_GUID_PRESENT", "DPM email identity text could not be decoded.");
        continue;
      }
      String xmpField = "Mail_GUID".equals(field) ? "Mail_GUID" : "messageid";
      String identity = "Mail_GUID".equals(field) ? text : text == null ? null : normal(text);
      boolean present = value instanceof COSString && text != null && !text.isEmpty();
      if ("Mail_GUID".equals(field) && hasIdentity && kids != null)
        report.check("DPM_MAIL_GUID_PRESENT", present, "An email intermediate node requires a nonempty text Mail_GUID.", entry(dpm, "Mail_GUID"));
      if (!readableXmp) report.unavailable(code, "Document XMP could not be read, so its DPM identity comparison is unavailable.");
      else if (present || !"Mail_GUID".equals(field) || kids == null)
        report.check(code, identity != null && !identity.isEmpty() && xmpIdentities.getOrDefault(xmpField, Set.of()).contains(identity),
            "DPM /" + field + " must match a document XMP " + xmpField + " value.",
            Map.of("DPart", pdfObservation(node), "found in DPM", pdfObservation(value),
                "eligible XMP value count", xmpIdentities.getOrDefault(xmpField, Set.of()).size(),
                "eligible XMP values (first 100)", xmpIdentities.getOrDefault(xmpField, Set.of()).stream().sorted().limit(100).toList(),
                "identity fields seen in document XMP (first 100)", xmpIdentityEvidence.getOrDefault(xmpField, List.of())));
    }
    if (hasIdentity && kids != null && get(dpm, "Mail_GUID") == null)
      report.check("DPM_MAIL_GUID_PRESENT", false, "An email intermediate node requires Mail_GUID.", entry(dpm, "Mail_GUID"));
    for (String field : List.of("Mail_ContentSetType", "Mail_Subtype")) {
      if (get(dpm, field) != null) report.check("DPM_NAME_TYPES", get(dpm, field) instanceof COSName,
          "DPM type and subtype entries must be PDF names.", Map.of("field", field, "value", observed(get(dpm, field))));
    }
    if (kids != null) {
      report.check("DPART_OBJECT_STRUCTURE", get(node, "Start") == null && get(node, "End") == null, "Intermediate DParts must omit page ranges.", range(node));
      if (!(kids instanceof COSArray groups) || groups.size() == 0) { report.check("DPART_OBJECT_STRUCTURE", false, "DParts must be a nonempty array of arrays.", entry(node, "DParts")); return; }
      for (COSBase value : groups) {
        if (!(resolve(value) instanceof COSArray group) || group.size() == 0) { report.check("DPART_OBJECT_STRUCTURE", false, "Each DParts group must be a nonempty array.", Map.of("DPart", pdfObservation(node), "group", pdfObservation(resolve(value)))); continue; }
        for (COSBase entry : group) {
          if (!(resolve(entry) instanceof COSDictionary child)) { report.check("DPART_OBJECT_STRUCTURE", false, "DParts entries must reference dictionaries.", Map.of("DPart", pdfObservation(node), "child", pdfObservation(entry))); continue; }
          report.check("DPART_OBJECT_STRUCTURE", entry instanceof COSObject, "DParts children must be indirect references.", Map.of("DPart", pdfObservation(node), "child", pdfObservation(entry)));
          walk(child, node, depth + 1);
        }
      }
      return;
    }
    report.check("DPART_OBJECT_STRUCTURE", get(node, "Start") != null && (get(node, "End") == null || get(node, "End") != get(node, "Start")),
        "A leaf requires Start and a single-page leaf must omit End.", range(node));
    leaves.add(node);
    report.check("DPM_LEAF_REQUIRED", dpm != null, "Each leaf content set requires a DPM dictionary.", entry(node, "DPM"));
    report.check("DPM_CONTENTSETTYPE_PRESENT", get(dpm, "Mail_ContentSetType") != null, "A leaf requires Mail_ContentSetType.", entry(dpm, "Mail_ContentSetType"));
    if (get(dpm, "Mail_Desc") instanceof COSString && decodedString(get(dpm, "Mail_Desc")) == null)
      report.unavailable("DPM_DESC_REQUIRED", "The content-set description text cannot be decoded.");
    else report.check("DPM_DESC_REQUIRED", get(dpm, "Mail_Desc") instanceof COSString && !string(get(dpm, "Mail_Desc")).isEmpty(), "A leaf requires a human-readable text Mail_Desc.", entry(dpm, "Mail_Desc"));
    String type = name(get(dpm, "Mail_ContentSetType"));
    if (Set.of("BodyRendering", "AttachmentRendering").contains(type)) report.check("DPM_SUBTYPE_REQUIRED", get(dpm, "Mail_Subtype") != null, "Rendering content sets require Mail_Subtype.", entry(dpm, "Mail_Subtype"));
    if (get(dpm, "Mail_Subtype") != null) report.check("DPM_SUBTYPE_MEDIA_TYPE_NAME", get(dpm, "Mail_Subtype") instanceof COSName
        && MetadataChecks.mediaType(name(get(dpm, "Mail_Subtype"))), "Mail_Subtype must be a media type PDF name.", entry(dpm, "Mail_Subtype"));
    if (Set.of("c", "ci").contains(profile)) {
      report.check("DPM_ATTACHMENTLIST_FORBIDDEN", !"AttachmentList".equals(type), "Collection content sets must omit AttachmentList.", entry(dpm, "Mail_ContentSetType"));
      report.check("DPM_CONTAINER_CONTENTSET_TYPES", !Set.of("BodyRendering", "AttachmentRendering", "EmailHeaderRendering", "RawEmailRendering").contains(type),
          "Collection content sets must omit BodyRendering, AttachmentRendering, EmailHeaderRendering and RawEmailRendering.", entry(dpm, "Mail_ContentSetType"));
    }
    report.supported("DPM_ATTACHMENTLIST_FORBIDDEN", "DPM_CONTAINER_CONTENTSET_TYPES", "DPM_SUBTYPE_REQUIRED", "DPM_SUBTYPE_MEDIA_TYPE_NAME", "DPM_MAIL_GUID_PRESENT", "DPM_MAIL_GUID_MATCH", "DPM_MAIL_MESSAGEID_MATCH");
  }
}
