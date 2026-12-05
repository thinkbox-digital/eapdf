package eapdf.viewer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile;
import org.apache.pdfbox.util.DateConverter;

final class ViewerSession implements AutoCloseable {
    final Path path;
    final Path renderingPath;
    final PdfFileStamp sourceStamp;
    final EmbeddedTextSearch.Cache searchIndex = new EmbeddedTextSearch.Cache();
    final String name;
    final PdfVersionSignatures.Identification pdfIdentification;
    final ViewerSession parent;
    final PdfNavigation.Asset parentAsset;
    final PdfNavigation pdf;
    final MailNavigation mail;
    final List<PdfNavigation.Asset> assets;
    final List<MailNavigation.Message> messagesByDate;
    final List<PdfNavigation.Asset> collectionPdfsByDate;
    private final Map<PdfNavigation.Asset, MailNavigation.MessageHeaders> collectionHeaders = new IdentityHashMap<>();
    final List<PdfNavigation.Bookmark> bookmarks;
    int page;
    ContinuousReader.Position position;

    private ViewerSession(Path path, Path renderingPath, PdfFileStamp sourceStamp, String name,
                          PdfVersionSignatures.Identification pdfIdentification,
                          ViewerSession parent, PdfNavigation.Asset parentAsset,
                          PdfNavigation pdf, MailNavigation mail, List<PdfNavigation.Asset> assets,
                          List<PdfNavigation.Bookmark> bookmarks) {
        this.path = path;
        this.renderingPath = renderingPath;
        this.sourceStamp = sourceStamp;
        this.name = name;
        this.pdfIdentification = pdfIdentification;
        this.parent = parent;
        this.parentAsset = parentAsset;
        this.pdf = pdf;
        this.mail = mail;
        this.assets = assets;
        this.messagesByDate = ViewerTools.chronological(mail.messages(), MailNavigation.Message::sent);
        if (mail.collection()) {
            for (var member : pdf.collectionMembers()) {
                if (member.asset().isCollectionPdf()) {
                    collectionHeaders.computeIfAbsent(member.asset(), unused -> readCollectionHeaders(member));
                }
            }
        }
        this.collectionPdfsByDate = ViewerTools.chronological(
                assets.stream().filter(PdfNavigation.Asset::isCollectionPdf).toList(), asset -> collectionHeaders(asset).sent());
        this.bookmarks = bookmarks;
    }

    MailNavigation.MessageHeaders collectionHeaders(PdfNavigation.Asset asset) {
        return collectionHeaders.getOrDefault(asset, MailNavigation.MessageHeaders.EMPTY);
    }

    private MailNavigation.MessageHeaders readCollectionHeaders(PdfNavigation.CollectionMember member) {
        String from = member.itemText(COSName.getPDFName("From"));
        String sent = member.itemText(COSName.getPDFName("Sent"));
        if (sent.startsWith("D:")) {
            var date = DateConverter.toCalendar(sent);
            sent = date == null ? "" : date.toInstant().atZone(date.getTimeZone().toZoneId()).toOffsetDateTime().toString();
        }
        if (from.isBlank() || sent.isBlank()) {
            // The catalog can record a local sent time even when the collection item has no PDF date.
            var catalog = mail.collectionHeaders(member.itemText(COSName.getPDFName("Message-ID")));
            if (catalog != null) {
                if (from.isBlank()) from = catalog.from();
                if (sent.isBlank()) sent = catalog.sent();
            }
        }
        return new MailNavigation.MessageHeaders(from, sent);
    }

    static ViewerSession open(Path path, String name, ViewerSession parent, PdfNavigation.Asset asset)
            throws IOException {
        return open(path, name, parent, asset, "");
    }

    static ViewerSession open(Path path, String name, ViewerSession parent, PdfNavigation.Asset asset,
                              String password) throws IOException {
        var sourceStamp = PdfFileStamp.read(path);
        PdfNavigation pdf = null;
        Path renderingPath = path;
        try {
            pdf = PdfNavigation.open(path, password);
            var mail = MailNavigation.read(pdf.document());
            if (pdf.document().isEncrypted() && !password.isEmpty()) {
                renderingPath = Files.createTempFile("eapdf-viewer-render-", ".pdf");
                renderingPath.toFile().deleteOnExit();
                // PDFViewFX's file adapter has no password parameter. Give it a private working copy.
                try (var render = Loader.loadPDF(path.toFile(), password, IOUtils.createTempFileOnlyStreamCache())) {
                    render.setAllSecurityToBeRemoved(true);
                    render.save(renderingPath.toFile());
                }
            }
            var pdfIdentification = PdfVersionSignatures.identify(path);
            return new ViewerSession(path, renderingPath, sourceStamp, name, pdfIdentification, parent, asset,
                    pdf, mail, pdf.assets(mail), pdf.bookmarks());
        } catch (IOException | RuntimeException | OutOfMemoryError error) {
            release(pdf, path, false);
            if (!renderingPath.equals(path)) deleteTemporaryFile(renderingPath);
            throw error;
        }
    }

    static ViewerSession rootOf(ViewerSession session) {
        if (session == null) return null;
        while (session.parent != null) session = session.parent;
        return session;
    }

    String breadcrumb() {
        return parent == null ? name : parent.breadcrumb() + " / " + name;
    }

    int depth() {
        return parent == null ? 0 : parent.depth() + 1;
    }

    byte[] preview(PdfNavigation.Asset asset, PdfNavigation.AssetStream stream) throws IOException {
        return readAsset(asset, stream, PdfNavigation::preview);
    }

    Path extract(PdfNavigation.Asset asset, PdfNavigation.AssetStream stream) throws IOException {
        return readAsset(asset, stream, PdfNavigation::extract);
    }

    @FunctionalInterface
    private interface AssetRead<T> {
        T read(PdfNavigation document, PdfNavigation.AssetStream stream) throws IOException;
    }

    private <T> T readAsset(PdfNavigation.Asset asset, PdfNavigation.AssetStream stream, AssetRead<T> operation)
            throws IOException {
        try (var document = PdfNavigation.open(renderingPath)) {
            var key = stream.file().getCOSObject().getKey();
            if (key != null && path.equals(renderingPath)
                    && document.document().getDocument().getObjectFromPool(key).getObject() instanceof COSStream found) {
                return operation.read(document, new PdfNavigation.AssetStream(stream.name(), stream.mimeType(),
                        stream.mediaTypeParameters(), stream.declaredSize(), stream.declaredMd5(), stream.keys(),
                        new PDEmbeddedFile(found)));
            }
            // PDFBox can renumber objects when it writes the decrypted rendering copy.
            int assetIndex = assets.indexOf(asset);
            int streamIndex = asset.variants().indexOf(stream);
            var reopened = document.assets();
            if (assetIndex >= 0 && assetIndex < reopened.size() && streamIndex >= 0) {
                var candidate = reopened.get(assetIndex);
                if (candidate.name().equals(asset.name()) && candidate.nameTreeKeys().equals(asset.nameTreeKeys())
                        && streamIndex < candidate.variants().size()) {
                    var variant = candidate.variants().get(streamIndex);
                    if (variant.keys().equals(stream.keys()) && variant.mimeType().equals(stream.mimeType())
                            && Objects.equals(variant.declaredSize(), stream.declaredSize())
                            && Objects.equals(variant.declaredMd5(), stream.declaredMd5())) {
                        return operation.read(document, variant);
                    }
                }
            }
            throw new IOException("The selected embedded file is no longer available.");
        }
    }

    @Override
    public void close() {
        searchIndex.close();
        release(pdf, path, parent != null);
        if (!renderingPath.equals(path)) deleteTemporaryFile(renderingPath);
    }

    private static void release(PdfNavigation pdf, Path path, boolean temporary) {
        try {
            if (pdf != null) pdf.close();
        } catch (IOException error) {
            System.getLogger(ViewerSession.class.getName()).log(System.Logger.Level.DEBUG, "Closing PDF", error);
        } finally {
            if (temporary) deleteTemporaryFile(path);
        }
    }

    static void deleteTemporaryFile(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException error) {
            path.toFile().deleteOnExit();
        }
    }
}
