package eapdf.findings;

import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;

/** Reads the filename recorded for a finding's collection child or its associated source file. */
public final class FindingSource {
    private FindingSource() {}

    private static final COSName DPART = COSName.getPDFName("DPart");
    private static final COSName DPM = COSName.getPDFName("DPM");
    private static final COSName MAIL_GUID = COSName.getPDFName("Mail_GUID");
    private static final COSName AF = COSName.getPDFName("AF");
    private static final COSName AF_RELATIONSHIP = COSName.getPDFName("AFRelationship");

    public static String filename(PDDocument document, String guid, String collectionKey, int page) {
        if (!collectionKey.isBlank()) return collectionKey.replaceFirst("^<[0-9]+>", "");
        if (guid.isBlank() || page < 1 || page > document.getNumberOfPages()) return "";
        COSDictionary part;
        try {
            part = document.getPage(page - 1).getCOSObject().getCOSDictionary(DPART);
        } catch (IllegalArgumentException | IllegalStateException unavailablePage) {
            return "";
        }
        for (int depth = 0; part != null && depth < 32; depth++, part = part.getCOSDictionary(COSName.PARENT)) {
            var properties = part.getCOSDictionary(DPM);
            String owner = properties == null ? "" : properties.getString(MAIL_GUID, "");
            if (!owner.isBlank()) return owner.equals(guid) ? sourceFile(part.getCOSArray(AF)) : "";
        }
        return "";
    }

    private static String sourceFile(COSArray files) {
        if (files == null || files.size() > 32_768) return "";
        String filename = "";
        for (int i = 0; i < files.size(); i++) {
            if (!(files.getObject(i) instanceof COSDictionary file)
                    || !"Source".equals(file.getNameAsString(AF_RELATIONSHIP))) continue;
            String name = file.getString(COSName.UF, file.getString(COSName.F, ""));
            if (name.isBlank()) continue;
            if (!filename.isBlank() && !filename.equals(name)) return "";
            filename = name;
        }
        return filename;
    }
}
