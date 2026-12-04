package com.pff;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.HashMap;

/**
 * EAPDF PATCH: Override the package-private subnode parser in java-libpst 0.9.3.
 * The upstream parser treats index entries as leaf entries and overruns ANSI blocks.
 * Related upstream implementation:
 * https://github.com/rjohnsondev/java-libpst/commit/ebb3563f8416d8f670a81480a358364f1414f527
 */
public final class EaPdfPstFile extends PSTFile implements AutoCloseable {
  private EaPdfPstFile(PSTFileContent content) throws IOException, PSTException { super(content); }

  // EAPDF PATCH: Close the file if the parser constructor fails.
  public static EaPdfPstFile open(Path path) throws IOException, PSTException {
    var content = new PSTRAFileContent(path.toFile());
    try {
      checkHeader(content.getFile());
      return new EaPdfPstFile(content);
    } catch (IOException | PSTException | RuntimeException | Error failure) {
      try { content.close(); }
      catch (IOException closeFailure) { failure.addSuppressed(closeFailure); }
      throw failure;
    }
  }

  private static void checkHeader(RandomAccessFile file) throws IOException, PSTException {
    long length = file.length();
    if (length < 12) throw new PSTException("Truncated PST header before the version field at byte 10");
    byte[] prefix = new byte[12];
    file.readFully(prefix);
    ByteBuffer fields = ByteBuffer.wrap(prefix).order(ByteOrder.LITTLE_ENDIAN);
    if (fields.getInt(0) != 0x4e444221 || fields.getShort(8) != 0x4d53) {
      throw new PSTException("Invalid PST signature at byte 0 or client signature at byte 8");
    }
    int version = Short.toUnsignedInt(fields.getShort(10));
    boolean ansi = version == PST_TYPE_ANSI || version == PST_TYPE_ANSI_2;
    if (!ansi && version != PST_TYPE_UNICODE && version != PST_TYPE_2013_UNICODE) {
      throw new PSTException("Unsupported PST version at byte 10: " + version + " (expected a little-endian PST)");
    }
    int headerBytes = ansi ? 512 : 564;
    int pageBytes = version == PST_TYPE_2013_UNICODE ? 4096 : 512;
    if (length < headerBytes) throw new PSTException("Truncated PST header (expected " + headerBytes + " bytes)");
    checkRootPage(file, length, headerBytes, pageBytes, ansi, ansi ? 188 : 224, "node");
    checkRootPage(file, length, headerBytes, pageBytes, ansi, ansi ? 196 : 240, "block");
    file.seek(0);
  }

  private static void checkRootPage(RandomAccessFile file, long length, int headerBytes, int pageBytes,
                                    boolean ansi, int field, String tree) throws IOException, PSTException {
    file.seek(field);
    long offset = ansi ? Integer.toUnsignedLong(Integer.reverseBytes(file.readInt()))
        : Long.reverseBytes(file.readLong());
    if (offset < headerBytes || offset > length - pageBytes) {
      throw new PSTException("PST " + tree + " index root at byte " + field + " is outside the file or truncated");
    }
  }

  @Override
  OffsetIndexItem getOffsetIndexNode(long bid) throws IOException, PSTException {
    OffsetIndexItem block = super.getOffsetIndexNode(bid);
    long length = getFileHandle().length();
    if (block.size < 0 || block.fileOffset < 0 || block.fileOffset > length - block.size) {
      throw new PSTException("PST block " + Long.toUnsignedString(bid) + " at offset " + block.fileOffset
          + " is outside the file or truncated");
    }
    return block;
  }

  @Override
  HashMap<Integer, PSTDescriptorItem> getPSTDescriptorItems(PSTNodeInputStream input)
      throws PSTException, IOException {
    return descriptors(input, false);
  }

  private HashMap<Integer, PSTDescriptorItem> descriptors(PSTNodeInputStream input, boolean requireLeaf)
      throws PSTException, IOException {
    // EAPDF PATCH: Validate the block layout and descend at most one level.
    input.seek(0);
    if (input.read() != 2) throw new PSTException("Invalid subnode block signature");
    int level = input.read();
    if (level < 0 || level > 1 || requireLeaf && level != 0)
      throw new PSTException("Invalid subnode block level: " + level);
    boolean ansi = getPSTFileType() == PST_TYPE_ANSI;
    int header = ansi ? 4 : 8;
    int entry = level == 0 ? (ansi ? 12 : 24) : (ansi ? 8 : 16);
    int count = (int) input.seekAndReadLong(2, 2);
    if (header + (long) count * entry > input.length()) throw new PSTException("Truncated subnode block");
    if (level == 0) return super.getPSTDescriptorItems(input);
    var result = new HashMap<Integer, PSTDescriptorItem>();
    var seen = new java.util.HashSet<Long>();
    for (int i = 0; i < count; i++) {
      long bid = input.seekAndReadLong(header + (long) i * entry + (ansi ? 4 : 8), ansi ? 4 : 8) & ~1L;
      if (bid == 0 || !seen.add(bid)) throw new PSTException("Invalid or repeated subnode leaf block");
      for (var item : descriptors(readLeaf(bid), true).entrySet()) {
        if (result.putIfAbsent(item.getKey(), item.getValue()) != null)
          throw new PSTException("Duplicate subnode identifier: " + item.getKey());
      }
    }
    return result;
  }
}
