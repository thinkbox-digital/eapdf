package eapdf;

import com.pff.EaPdfPstProperties;
import com.pff.LZFu;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.*;
import java.nio.file.*;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.simplejavamail.outlookmessageparser.OutlookMessageParser;
import static org.junit.jupiter.api.Assertions.*;

class RtfExpansionLimitTests {
    private static final String BODY_LIMIT = "eapdf.maxBodyChars";
    private static final String RTF_STREAM = "__substg1.0_10090102";
    @TempDir Path temporary;
    private static byte[] header(int size, int magic) {
        return ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN).putInt(12).putInt(size).putInt(magic).putInt(0).array();
    }
    @Test void compressedRtfSizeIsCheckedBeforeLibraryAllocation() throws Exception {
        byte[] data = header(Integer.MAX_VALUE, 0x75465a4c);
        assertThrows(java.io.IOException.class, () -> com.pff.EaPdfPstProperties.checkRtfHeader(data, 16, 2048));
        assertThrows(java.io.IOException.class, () -> com.pff.EaPdfPstProperties.checkRtfHeader(header(-1, 0x75465a4c), 16, 2048));
        assertThrows(java.io.IOException.class, () -> com.pff.EaPdfPstProperties.checkRtfHeader(header(1, 0x414c454d), 8192, 2048));
        com.pff.EaPdfPstProperties.checkRtfHeader(header(1024, 0x75465a4c), 16, 2048);
    }

    @Test void msgRejectsInvalidRtfBeforeParsing() throws Exception {
        String previous = System.setProperty(BODY_LIMIT, "32");
        try {
            assertRejectedByRtfGuard(header(33, 0x75465a4c), "RTF expansion");
            assertRejectedByRtfGuard(new byte[15], "Truncated compressed RTF header");
            byte[] mela = ByteBuffer.allocate(16 + 33).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(12 + 33).putInt(32).putInt(0x414c454d).putInt(0).array();
            assertRejectedByRtfGuard(mela, "RTF expansion");
        } finally {
            restoreBodyLimit(previous);
        }
    }

    private void assertRejectedByRtfGuard(byte[] data, String diagnostic) throws Exception {
        Path file = temporary.resolve("guard.msg");
        try (var storage = new POIFSFileSystem(); var output = Files.newOutputStream(file)) {
            storage.getRoot().createDocument(RTF_STREAM, new ByteArrayInputStream(data));
            storage.writeFilesystem(output);
        }
        var pstGuard = assertThrows(IOException.class,
            () -> EaPdfPstProperties.checkRtfHeader(data, data.length, ProcessingLimits.bodyCharacters()));
        var msgGuard = assertThrows(IOException.class, () -> MsgReader.checkCompressedRtf(file));
        assertTrue(pstGuard.getMessage().contains(diagnostic));
        assertTrue(msgGuard.getMessage().contains(diagnostic));
    }

    @Test void outlookCompressedRtfFitsItsDeclaredSize() throws Exception {
        Path source = Path.of("in", "RtfSampleEmail.msg");
        byte[] data;
        try (var storage = new POIFSFileSystem(source.toFile(), true);
             var input = storage.getRoot().createDocumentInputStream(RTF_STREAM)) {
            data = input.readAllBytes();
        }
        var fields = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int declared = fields.getInt(4);
        assertEquals(0x75465a4c, fields.getInt(8));
        String previous = System.setProperty(BODY_LIMIT, Integer.toString(declared));
        try {
            MsgReader.checkCompressedRtf(source);
            assertTrue(LZFu.decode(data).length() <= declared);
            var message = new OutlookMessageParser().parseMsg(source.toFile());
            assertEquals(declared, message.getBodyRTF().length());
        } finally {
            restoreBodyLimit(previous);
        }
    }

    private static void restoreBodyLimit(String previous) {
        if (previous == null) System.clearProperty(BODY_LIMIT);
        else System.setProperty(BODY_LIMIT, previous);
    }

    @Test void msgPreflightIncludesNestedEmbeddedMessageStorages() throws Exception {
        Path file = temporary.resolve("rtf-bomb.msg");
        try (var storage = new POIFSFileSystem(); var output = Files.newOutputStream(file)) {
            storage.getRoot().createDirectory("__attach_version1.0_#00000000")
                .createDirectory("__substg1.0_3701000D")
                .createDocument("__substg1.0_10090102", new java.io.ByteArrayInputStream(header(Integer.MAX_VALUE, 0x75465a4c)));
            storage.writeFilesystem(output);
        }
        var error = assertThrows(java.io.IOException.class, () -> MsgReader.checkCompressedRtf(file));
        assertTrue(error.getMessage().contains("RTF expansion"));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {
        "TxtSampleEmail.msg", "HtmlSampleEmail.msg", "RtfSampleEmail.msg",
        "EmailWithReactions.msg", "EmailWithSpecialCharsInSubject.msg", "EmailWithSpecialCharsInSubject_2.msg"
    })
    void realNamedPropertyMappingsAreNotCompressedRtf(String name) throws Exception {
        Path source = Path.of("in", name);
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isRegularFile(source));
        assertDoesNotThrow(() -> MsgReader.checkCompressedRtf(source));
    }
    @Test void mappingCollisionDoesNotBypassRealBodyChecks() throws Exception {
        Path file = temporary.resolve("named-properties.msg");
        try (var storage = new POIFSFileSystem(); var output = Files.newOutputStream(file)) {
            storage.getRoot().createDirectory("__nameid_version1.0")
                .createDocument("__substg1.0_10090102", new java.io.ByteArrayInputStream(new byte[8]));
            storage.getRoot().createDocument("__substg1.0_10090102",
                new java.io.ByteArrayInputStream(header(Integer.MAX_VALUE, 0x75465a4c)));
            storage.writeFilesystem(output);
        }
        var error = assertThrows(java.io.IOException.class, () -> MsgReader.checkCompressedRtf(file));
        assertTrue(error.getMessage().contains("RTF expansion"));
    }
}
