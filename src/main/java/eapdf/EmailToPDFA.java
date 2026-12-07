package eapdf;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;

public class EmailToPDFA {
  enum InputKind { EML, MSG, PST, MBOX, UNSUPPORTED }

  private static final String USAGE = """
      Convert EML, MSG, PST, MBOX, or a folder of supported files to EA-PDF.

      Usage: java -jar emailtopdfa-<version>.jar [options] <input>

        --out <folder>                   Output folder (default: out).
        --omit-source                    Create one isolated PDF per message (1si).
        --archive-profile <m|mi|c|ci>    Combine 2+ messages (m/mi) or create a collection (c/ci).
                                         mi and ci omit source emails and attachment contents.
        --embed-source-mailbox            Embed original PST and MBOX inputs in m or c output only.
                                         The resulting PDF may be extremely large.
        --archive-output <file.pdf>      Explicit archive path. May replace an existing PDF.
        -j, --jobs <number>              Worker limit for separate PDFs (default: 1).
        -g, --global-id <id>             Set the archive's global identifier.
        -e, --email <address>            Add an archive email address. Repeat for more addresses.
        --debug                          Write conversion diagnostics.
        --debug-dir <folder>             Diagnostic folder when using --debug (default: <out>/_debug).
        -h, --help                       Show this help.

      By default the Creator writes one PDF per message with source emails and attachments (1s).
      Isolated PDFs can still contain names, addresses, message text, metadata, and inline images.
      Use the printed Published PDF paths to locate the finished files.
      """;
  static final byte[] OLE2_SIGNATURE = new byte[] {
      (byte)0xD0, (byte)0xCF, 0x11, (byte)0xE0, (byte)0xA1, (byte)0xB1, 0x1A, (byte)0xE1
  };

  public static void main(String[] args) throws Exception {
    if (args.length == 1 && ("--help".equals(args[0]) || "-h".equals(args[0]))) {
      System.out.print(USAGE);
      return;
    }
    if (args.length == 0) {
      Common.exitWithError("missing input path. Run with --help for usage.");
      return;
    }
    if (ConversionSupervisor.run(EmailToPDFA.class, args)) return;
    try (Common.JobReport job = Common.beginJob()) {
      Map<String,Object> opt = parseArgs(args);
      EapdfConfig.get().requireCreator();
      PdfSigning.preflight();
      String in = (String)opt.get("in");
      if (in == null) throw Common.fail("missing input path");
      String outDir = (String)opt.getOrDefault("out", "out");
      String fontPath = Common.bundledFontPath();
      String iccPath = Common.bundledIccPath();
      String globalId = (String)opt.get("global-id");
      List<String> archiveEmails = castStringList(opt.get("email"));
      boolean debug = Boolean.TRUE.equals(opt.get("debug"));
      boolean omitSource = Boolean.TRUE.equals(opt.get("omit-source"));
      String archiveProfile = (String)opt.get("archive-profile");
      String archiveOutput = (String)opt.get("archive-output");
      String debugDir = (String)opt.getOrDefault("debug-dir", Paths.get(outDir, "_debug").toString());
      int jobs = ((Number)opt.getOrDefault("jobs", Integer.valueOf(1))).intValue();
      job.workerLimit = jobs;

      Files.createDirectories(Paths.get(outDir));
      if (debug) debugDir = ConversionProgress.startDebugDirectory(Paths.get(debugDir)).toString();

      List<String> inputs = collectInputs(in);
      ConversionProgress.inputsSelected(inputs.size());
      if (archiveProfile != null) {
        runArchive(inputs, outDir, archiveOutput, fontPath, iccPath, globalId, archiveEmails, debug, debugDir, archiveProfile,
            Files.isDirectory(Paths.get(in)) ? Paths.get(in) : null, Boolean.TRUE.equals(opt.get("embed-source-mailbox")));
        return;
      }
      boolean multiInput = inputs.size() > 1;
      if (jobs <= 1 || inputs.size() <= 1) {
        runSequential(inputs, outDir, fontPath, iccPath, globalId, archiveEmails, debug, debugDir, multiInput, omitSource);
        return;
      }
      runParallel(inputs, outDir, fontPath, iccPath, globalId, archiveEmails, debug, debugDir, jobs, true, omitSource);
    } catch (Common.UserFacingException e) {
      Common.exitWithError(e.getMessage());
    }
  }

  static Map<String,Object> parseArgs(String[] args) {
    Common.validateCliArguments(args, Set.of("--out", "--global-id", "-g", "--email", "-e", "--jobs", "-j", "--archive-profile", "--archive-output", "--debug-dir"),
        Set.of("--omit-source", "--debug", "--embed-source-mailbox"), true);
    Map<String,Object> m = new LinkedHashMap<>();
    List<String> rest = new ArrayList<>();
    List<String> emails = new ArrayList<>();
    for (int i=0;i<args.length;i++) {
      String a = args[i];
      if (a.equals("--out") && i+1<args.length) { m.put("out", args[++i]); continue; }
      if ((a.equals("--global-id") || a.equals("-g")) && i+1<args.length) { m.put("global-id", args[++i]); continue; }
      if ((a.equals("--email") || a.equals("-e")) && i+1<args.length) { emails.add(args[++i]); continue; }
      if ((a.equals("--jobs") || a.equals("-j")) && i+1<args.length) { m.put("jobs", Common.numericOption(a, args[++i], 1)); continue; }
      if (a.equals("--embed-source-mailbox")) { m.put("embed-source-mailbox", true); continue; }
      if (a.equals("--omit-source")) { m.put("omit-source", true); continue; }
      if (a.equals("--archive-profile") && i+1<args.length) { m.put("archive-profile", args[++i]); continue; }
      if (a.equals("--archive-output") && i+1<args.length) { m.put("archive-output", args[++i]); continue; }
      if (a.equals("--debug")) { m.put("debug", true); continue; }
      if (a.equals("--debug-dir") && i+1<args.length) { m.put("debug-dir", args[++i]); continue; }
      rest.add(a);
    }
    if (!rest.isEmpty()) m.put("in", rest.get(0));
    m.put("email", emails);
    Common.validateArchiveOptions(m);
    if (m.containsKey("embed-source-mailbox") && !supportsSourceMailbox((String)m.get("archive-profile")))
      throw Common.fail("--embed-source-mailbox requires --archive-profile m or c");
    return m;
  }

  static List<String> castStringList(Object o) {
    if (o == null) return new ArrayList<>();
    if (o instanceof List<?> l) {
      List<String> out = new ArrayList<>();
      for (Object x : l) out.add(x == null ? "" : x.toString());
      return out;
    }
    return new ArrayList<>();
  }

  static List<String> collectInputs(String path) throws Exception {
    Path p = Paths.get(path);
    if (!Files.isDirectory(p)) {
      Common.inputState(path, "accepted");
      return List.of(path);
    }
    List<String> files;
    try (var walk = Files.walk(p)) {
      files = walk.filter(Files::isRegularFile).sorted().map(Path::toString)
          .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
      ProcessingLimits.checkCount(files.size());
      int accepted = 0;
      for (int index = 0; index < files.size(); index++) {
        String candidate = files.get(index);
        if (inputKind(Path.of(candidate)) == InputKind.UNSUPPORTED) {
          Common.inputState(candidate, "skipped");
          System.out.println("skipped input: " + candidate + " (unrecognized email format)");
          continue;
        }
        if (!shouldCollectInput(Path.of(candidate))) {
          Common.skippedArchiveInput(candidate, "The file is not a readable Outlook MSG or RFC 822 email.");
          System.out.println("skipped input: " + candidate + " (not an Outlook MSG or RFC 822 email)");
          continue;
        }
        Common.inputState(candidate, "accepted");
        files.set(accepted++, candidate);
      }
      files.subList(accepted, files.size()).clear();
    }
    if (files.isEmpty()) throw Common.fail("no supported messages found under: " + path);
    System.out.println("inputs accepted: " + files.size());
    return files;
  }

  static boolean supportsSourceMailbox(String profile) {
    return "m".equals(profile) || "c".equals(profile);
  }

  static boolean isMailbox(Path path) {
    InputKind kind = inputKind(path);
    return kind == InputKind.MBOX || kind == InputKind.PST;
  }

  static InputKind inputKind(Path path) {
    String name = path.toString().toLowerCase(Locale.ROOT);
    if (name.endsWith(".eml")) return InputKind.EML;
    if (name.endsWith(".msg")) return InputKind.MSG;
    if (name.endsWith(".pst")) return InputKind.PST;
    if (name.endsWith(".mbox")) return InputKind.MBOX;
    if (!Files.isRegularFile(path)) return InputKind.UNSUPPORTED;
    try {
      // Only inspect the first separator. The mailbox reader verifies the remaining framing.
      byte[] head = readHead(path, 4096);
      int start = UnicodeBom.utf8PrefixLength(head);
      int end = start;
      while (end < head.length && head[end] != '\r' && head[end] != '\n') end++;
      if (end < head.length && MboxParser.ENVELOPE.matcher(new String(head, start, end - start,
          StandardCharsets.ISO_8859_1)).matches()) return InputKind.MBOX;
    } catch (IOException ignored) {
      // No supported filename or readable mailbox separator identified this file.
    }
    return InputKind.UNSUPPORTED;
  }

  static String inputStem(String input) {
    String name = Path.of(input).getFileName().toString();
    return Common.safeFileStem(name.replaceFirst("(?i)\\.(eml|msg|pst|mbox)$", ""));
  }

  static boolean shouldCollectInput(Path path) {
    String p = path.toString().toLowerCase(Locale.ROOT);
    if (!p.endsWith(".msg")) return true;
    try {
      // Let conversion report an oversized source in its original position in the batch.
      if (Files.size(path) > ProcessingLimits.messageBytes()) return true;
      String kind = sniffMsgInputKind(path);
      return "application/vnd.ms-outlook".equals(kind) || "message/rfc822".equals(kind);
    } catch (IOException ignored) {
      return true;
    }
  }

  static void runSequential(List<String> inputs, String outDir, String fontPath, String iccPath, String globalId,
                            List<String> archiveEmails, boolean debug, String debugDir, boolean multiInput,
                            boolean omitSource) throws Exception {
    AtomicInteger seq = new AtomicInteger();
    for (String input : inputs) {
      processInput(input, outDir, fontPath, iccPath, globalId, archiveEmails, debug, debugDir, seq, multiInput, omitSource);
    }
    System.out.println("done. inputs: " + inputs.size() + " converted: " + seq.get());
  }

  static void runArchive(List<String> inputs, String outDir, String archiveOutput, String fontPath, String iccPath,
                         String globalId, List<String> archiveEmails, boolean debug, String debugDir,
                         String archiveProfile) throws Exception {
    runArchive(inputs, outDir, archiveOutput, fontPath, iccPath, globalId, archiveEmails, debug, debugDir, archiveProfile, null, false);
  }

  static void runArchive(List<String> inputs, String outDir, String archiveOutput, String fontPath, String iccPath,
                         String globalId, List<String> archiveEmails, boolean debug, String debugDir,
                         String archiveProfile, Path inputRoot, boolean embedMailbox) throws Exception {
    if (!"m".equals(archiveProfile) && !"mi".equals(archiveProfile)
        && !"c".equals(archiveProfile) && !"ci".equals(archiveProfile)) {
      throw Common.fail("unsupported --archive-profile (expected m, mi, c, or ci): " + archiveProfile);
    }
    if (embedMailbox && (!supportsSourceMailbox(archiveProfile) || inputs.stream().map(Path::of).noneMatch(EmailToPDFA::isMailbox))) {
      throw Common.fail("--embed-source-mailbox requires a PST or MBOX input and profile m or c");
    }
    try (var mailbox = new MailboxArchive(inputs, !archiveProfile.endsWith("i"), embedMailbox)) {
      runArchive(inputs, outDir, archiveOutput, fontPath, iccPath, globalId, archiveEmails, debug, debugDir,
          archiveProfile, inputRoot, mailbox);
    }
  }

  private static void runArchive(List<String> inputs, String outDir, String archiveOutput, String fontPath, String iccPath,
                                  String globalId, List<String> archiveEmails, boolean debug, String debugDir,
                                  String archiveProfile, Path inputRoot, MailboxArchive mailbox) throws Exception {
    Path requestedOutput = archiveOutput == null || archiveOutput.isBlank() ? null : Path.of(archiveOutput);
    if (requestedOutput != null) {
      OutputTransaction.protectArchiveInputs(requestedOutput, inputs, fontPath, iccPath);
      OutputTransaction.allowReplacement(requestedOutput);
    }
    List<EmailRecord> all = new ArrayList<>();
    for (List<EmailRecord> recs : readManyForArchive(inputs, globalId, archiveEmails, debug, mailbox)) {
      all.addAll(recs);
    }
    if (all.isEmpty() && !mailbox.hasProblems()) throw Common.fail("no messages found for archive output");
    if (all.size() == 1 && mailbox.hasProblems() && archiveProfile.startsWith("m")) {
      archiveProfile = "c" + archiveProfile.substring(1);
    }
    if (inputRoot != null) {
      Path base = inputRoot.toAbsolutePath().normalize();
      for (EmailRecord record : all) {
        if (!Common.nz(record.folderPath).isBlank() || !record.folderMemberships.isEmpty()) continue;
        if (!"eml".equals(record.sourceType) && !"msg".equals(record.sourceType)) continue;
        Path parent = Paths.get(record.sourcePath).toAbsolutePath().normalize().getParent();
        if (parent == null || !parent.startsWith(base)) continue;
        String folder = base.relativize(parent).toString().replace(java.io.File.separatorChar, '/');
        if (!folder.isBlank()) {
          record.folderPath = folder;
          record.folderMemberships.add(folder);
        }
      }
    }
    boolean embedSource = "m".equals(archiveProfile);
    for (EmailRecord r : all) r.embedSourceMessage = embedSource;

    Path out = archivePath(requestedOutput, outDir, inputs, archiveProfile, mailbox.hasProblems());
    Path debugBase = Paths.get(debugDir, "archive_1" + archiveProfile);
    if (debug) Files.createDirectories(debugBase);
    var skipped = PdfConversionFindings.skippedInputs();
    if (all.isEmpty()) {
      PdfMailWriter.writeSourceOnly(out, fontPath, iccPath, debug, mailbox);
    } else if ("c".equals(archiveProfile) || "ci".equals(archiveProfile)) {
      PdfMailWriter.writeEaPdfCollection(out, all, fontPath, iccPath, debug, debugBase, archiveProfile, skipped, mailbox);
    } else {
      try {
        PdfMailWriter.writeEaPdfArchive(out, all, fontPath, iccPath, debug, debugBase, archiveProfile, skipped, mailbox);
      } catch (PdfCreationValidator.CheckFailure failure) {
        OutputTransaction.discardFailedWrite(out);
        String collectionProfile = "c" + archiveProfile.substring(1);
        mailbox.archiveProfileFallback(failure);
        out = archivePath(requestedOutput, outDir, inputs, collectionProfile, true);
        ConversionProgress.retryRendering();
        PdfMailWriter.writeEaPdfCollection(out, all, fontPath, iccPath, debug, debugBase, collectionProfile, skipped, mailbox);
      }
    }
    System.out.println("wrote archive: " + out);
    for (String input : inputs) if (!skipped.containsKey(input)) Common.inputState(input, "completed");
  }

  private static Path archivePath(Path requested, String outDir, List<String> inputs, String profile,
      boolean incomplete) {
    if (requested != null) {
      if (!incomplete || Files.notExists(requested, LinkOption.NOFOLLOW_LINKS)) return requested;
      String filename = requested.getFileName().toString();
      Path pdf = filename.toLowerCase(Locale.ROOT).endsWith(".pdf") ? requested : requested.resolveSibling(filename + ".pdf");
      return Common.availableArchivePath(pdf);
    }
    String stem = inputStem(inputs.get(0)) + (inputs.size() > 1 ? "_archive" : "");
    return Common.availableArchivePath(Path.of(outDir, stem + "_1" + profile + ".pdf"));
  }

  static List<List<EmailRecord>> readManyForArchive(List<String> inputs, String globalId, List<String> archiveEmails,
                                                    boolean debug) throws Exception {
    return readManyForArchive(inputs, globalId, archiveEmails, debug, null);
  }

  private static List<List<EmailRecord>> readManyForArchive(List<String> inputs, String globalId, List<String> archiveEmails,
                                                            boolean debug, MailboxArchive mailbox) throws Exception {
    if (inputs.size() <= 1) {
      List<List<EmailRecord>> out = new ArrayList<>();
      for (String input : inputs) out.add(readArchiveInput(input, globalId, archiveEmails, debug, mailbox));
      return out;
    }

    int workers = localMessageWorkers(inputs, Integer.MAX_VALUE);
    ExecutorService pool = Common.newWorkers(workers);
    try {
      Deque<Future<List<EmailRecord>>> futures = new ArrayDeque<>();
      List<List<EmailRecord>> out = new ArrayList<>();
      for (String input : inputs) {
        if (futures.size() >= workers) out.add(awaitRecords(futures.removeFirst()));
        futures.addLast(pool.submit(() -> readArchiveInput(input, globalId, archiveEmails, debug, mailbox)));
      }
      while (!futures.isEmpty()) out.add(awaitRecords(futures.removeFirst()));
      return out;
    } finally {
      Common.stopWorkers(pool);
    }
  }

  private static List<EmailRecord> readArchiveInput(String input, String globalId, List<String> archiveEmails,
                                                    boolean debug, MailboxArchive mailbox) throws Exception {
    List<EmailRecord> records;
    InputKind kind = mailbox == null ? InputKind.UNSUPPORTED : mailbox.kind(input);
    if (kind == InputKind.MBOX || kind == InputKind.PST) {
      Common.inputState(input, "started");
      records = kind == InputKind.MBOX
          ? MboxReader.readMbox(input, globalId, archiveEmails, debug, mailbox)
          : PstReader.readPst(input, globalId, archiveEmails, debug, mailbox);
      ConversionProgress.inputRead();
    } else {
      records = readAny(input, globalId, archiveEmails, debug);
    }
    if (records.isEmpty() && (mailbox == null || !mailbox.hasProblems(input))) {
      String reason = "No messages could be extracted from the input.";
      if (kind == InputKind.MBOX || kind == InputKind.PST) mailbox.unreadable(input, "", reason);
      else Common.skippedArchiveInput(input, reason);
    }
    return records;
  }

  static List<EmailRecord> awaitRecords(Future<List<EmailRecord>> records) throws Exception {
    try {
      return Common.awaitWorker(records);
    } catch (ExecutionException exception) {
      rethrowTaskFailure(exception);
      throw new AssertionError(exception);
    }
  }

  static int localMessageWorkers(List<String> inputs, int jobs) {
    int slots = PdfMailWriter.renderSlots(Math.min(inputs.size(), jobs));
    if (slots <= 1) return 1;
    long largestSourceBytes = 0;
    long messageLimit = ProcessingLimits.messageBytes();
    for (String input : inputs) {
      ProcessingLimits.checkCancelled();
      if (!input.toLowerCase(Locale.ROOT).endsWith(".eml"))
        return PdfMailWriter.renderParallelism(slots);
      try {
        var attributes = Files.readAttributes(Path.of(input), BasicFileAttributes.class);
        if (!attributes.isRegularFile() || attributes.size() > messageLimit)
          return PdfMailWriter.renderParallelism(slots);
        largestSourceBytes = Math.max(largestSourceBytes, attributes.size());
      } catch (IOException unavailable) {
        // The reader will report any input failure in its original position.
        return PdfMailWriter.renderParallelism(slots);
      }
    }
    return PdfMailWriter.sizedMessageWorkers(slots, largestSourceBytes);
  }

  static void runParallel(List<String> inputs, String outDir, String fontPath, String iccPath, String globalId,
                          List<String> archiveEmails, boolean debug, String debugDir, int jobs, boolean multiInput,
                          boolean omitSource) throws Exception {
    int workers = localMessageWorkers(inputs, jobs);
    System.out.println("Local conversion workers: " + workers + " (requested " + jobs + ").");
    ExecutorService pool = Common.newWorkers(workers);
    AtomicInteger seq = new AtomicInteger();
    Deque<Future<?>> futures = new ArrayDeque<>();
    try {
      for (String input : inputs) {
        if (futures.size() >= workers) awaitConversion(futures.removeFirst());
        if (input.toLowerCase(Locale.ROOT).endsWith(".pst")) {
          while (!futures.isEmpty()) awaitConversion(futures.removeFirst());
          processInput(input, outDir, fontPath, iccPath, globalId, archiveEmails, debug, debugDir, seq, multiInput, omitSource);
          continue;
        }
        Common.inputState(input, "started");
        List<EmailRecord> records = readAny(input, globalId, archiveEmails, debug);
        AtomicInteger inputSequence = new AtomicInteger(seq.getAndAdd(records.size()));
        futures.addLast(pool.submit(() -> {
          try {
            processRecords(input, records, outDir, fontPath, iccPath, debug, debugDir, inputSequence, multiInput, omitSource);
            Common.inputState(input, "completed");
          } catch (Exception error) {
            throw new CompletionException(error);
          }
        }));
      }
      while (!futures.isEmpty()) awaitConversion(futures.removeFirst());
      System.out.println("done. inputs: " + inputs.size() + " converted: " + seq.get());
    } finally {
      Common.stopWorkers(pool);
    }
  }

  static void awaitConversion(Future<?> conversion) throws Exception {
    try {
      Common.awaitWorker(conversion);
    } catch (ExecutionException error) {
      rethrowTaskFailure(error);
    }
  }

  static void processInput(String input, String outDir, String fontPath, String iccPath, String globalId,
                           List<String> archiveEmails, boolean debug, String debugDir, AtomicInteger seq,
                           boolean multiInput, boolean omitSource) throws Exception {
    Common.inputState(input, "started");
    if (input.toLowerCase(Locale.ROOT).endsWith(".pst")) {
      processPst(input, outDir, fontPath, iccPath, globalId, archiveEmails, debug, debugDir, seq, multiInput, omitSource);
      Common.inputState(input, "completed");
      return;
    }
    List<EmailRecord> recs = readAny(input, globalId, archiveEmails, debug);
    processRecords(input, recs, outDir, fontPath, iccPath, debug, debugDir, seq, multiInput, omitSource);
    Common.inputState(input, "completed");
  }

  static void processPst(String input, String outDir, String fontPath, String iccPath, String globalId,
                         List<String> archiveEmails, boolean debug, String debugDir, AtomicInteger seq,
                         boolean multiInput, boolean omitSource) throws Exception {
    if (PstProcesses.convert(input, outDir, fontPath, iccPath, globalId, archiveEmails, debug, debugDir, seq, multiInput, omitSource)) return;
    int workers = PdfMailWriter.renderParallelism(Integer.MAX_VALUE);
    ExecutorService pool = Common.newWorkers(workers);
    Deque<Future<?>> pending = new ArrayDeque<>();
    int[] count = {0};
    Common.JobReport job = Common.ACTIVE_JOB.get();
    try {
      PstReader.forEach(input, globalId, archiveEmails, debug, record -> {
        if (pending.size() >= workers) awaitConversion(pending.removeFirst());
        int localIndex = ++count[0], globalIndex = seq.incrementAndGet();
        pending.addLast(pool.submit(() -> {
          try {
            withRecordRelease(
                () -> processRecord(input, record, outDir, fontPath, iccPath, debug, debugDir, localIndex, globalIndex, multiInput, omitSource),
                () -> { if (job != null) job.release(record); });
          } catch (Exception error) { throw new CompletionException(error); }
        }));
      });
      ConversionProgress.inputRead();
      while (!pending.isEmpty()) awaitConversion(pending.removeFirst());
      if (count[0] == 0) throw Common.fail("no messages found in input: " + input);
      System.out.println("input: " + input + " messages: " + count[0]);
    } finally { Common.stopWorkers(pool); }
  }

  @FunctionalInterface
  interface RecordConversion { void run() throws Exception; }

  /** Release staged data without masking a conversion failure, including Errors. */
  static void withRecordRelease(RecordConversion conversion, AutoCloseable release) throws Exception {
    try (release) {
      conversion.run();
    }
  }

  static void processRecords(String input, List<EmailRecord> recs, String outDir, String fontPath, String iccPath,
                             boolean debug, String debugDir, AtomicInteger seq, boolean multiInput, boolean omitSource) throws Exception {
    if (recs.isEmpty()) throw Common.fail("no messages found in input: " + input);
    System.out.println("input: " + input + " messages: " + recs.size());
    Common.JobReport job = Common.ACTIVE_JOB.get();
    if (!multiInput && "mbox".equals(recs.get(0).sourceType)
        && MboxProcesses.convert(input, recs, outDir, fontPath, iccPath, debug, debugDir, omitSource)) {
      if (job != null) {
        for (EmailRecord record : recs) job.release(record);
      }
      seq.addAndGet(recs.size());
      return;
    }
    int localIndex = 0;
    for (EmailRecord record : recs) {
      int index = ++localIndex;
      int globalIndex = seq.incrementAndGet();
      withRecordRelease(
          () -> processRecord(input, record, outDir, fontPath, iccPath, debug, debugDir, index, globalIndex, multiInput, omitSource),
          () -> { if (job != null) job.release(record); });
    }
  }

  static void processRecord(String input, EmailRecord r, String outDir, String fontPath, String iccPath,
                            boolean debug, String debugDir, int localIndex, int globalIndex, boolean multiInput, boolean omitSource) throws Exception {
    String inputStem = inputStem(input);
    r.embedSourceMessage = !omitSource;
    String subjectStem = Common.safeFileStem((r.subject != null && !r.subject.isBlank()) ? r.subject : "message");
    String fn = uniqueFileName(outDir, inputStem, subjectStem, localIndex, globalIndex, multiInput);
    Path out = Paths.get(outDir).resolve(fn);
    Path debugBase = Paths.get(debugDir, inputStem + "_" + String.format("%06d", globalIndex));
    if (debug) Files.createDirectories(debugBase);
    PdfMailWriter.writeEaPdfA3(out, r, fontPath, iccPath, debug, debugBase, localIndex);
    System.out.println("wrote: " + out);
  }

  static synchronized String uniqueFileName(String outDir, String inputStem, String subjectStem, int localIndex,
                                            int globalIndex, boolean multiInput) {
    String base = inputStem + "__" + subjectStem + "_"
        + String.format("%06d", multiInput ? globalIndex : localIndex);
    String filename = base + ".pdf";
    int copy = 2;
    while (Files.exists(Paths.get(outDir, filename), LinkOption.NOFOLLOW_LINKS)
        || Files.exists(OutputTransaction.readable(Paths.get(outDir, filename)), LinkOption.NOFOLLOW_LINKS)) {
      String suffix = "_" + copy++;
      String stem = base;
      // Two international stems can already fill almost an entire filename.
      while (stem.getBytes(java.nio.charset.StandardCharsets.UTF_8).length + suffix.length() + 4 > 255) {
        stem = stem.substring(0, stem.offsetByCodePoints(stem.length(), -1));
      }
      filename = stem + suffix + ".pdf";
    }
    return filename;
  }

  static List<EmailRecord> readAny(String path, String globalId, List<String> archiveEmails, boolean debug) throws Exception {
    List<EmailRecord> records = readAnyInput(path, globalId, archiveEmails, debug);
    ConversionProgress.inputRead();
    return records;
  }

  private static List<EmailRecord> readAnyInput(String path, String globalId, List<String> archiveEmails, boolean debug) throws Exception {
    Common.inputState(path, "started");
    InputKind inputKind = inputKind(Path.of(path));
    if (inputKind == InputKind.PST) return PstReader.readPst(path, globalId, archiveEmails, debug);
    if (inputKind == InputKind.MSG) {
      String kind = detectMsgInputKind(Paths.get(path));
      if ("application/vnd.ms-outlook".equals(kind)) return List.of(Common.stageRecord(MsgReader.readMsg(path, globalId, archiveEmails, debug)));
      if ("message/rfc822".equals(kind)) return List.of(Common.stageRecord(EmlReader.readEml(path, globalId, archiveEmails, debug)));
      throw Common.fail("input has .msg extension but is not a valid Outlook MSG file"
          + (kind.isBlank() ? "" : " (detected " + kind + ")") + ": " + path);
    }
    if (inputKind == InputKind.EML) return List.of(Common.stageRecord(EmlReader.readEml(path, globalId, archiveEmails, debug)));
    if (inputKind == InputKind.MBOX) return MboxReader.readMbox(path, globalId, archiveEmails, debug);
    throw Common.fail("unsupported input (expected PST, MSG, EML or MBOX): " + path);
  }

  static void rethrowTaskFailure(ExecutionException e) throws Exception {
    Throwable cause = e;
    while ((cause instanceof ExecutionException || cause instanceof CompletionException) && cause.getCause() != null) {
      cause = cause.getCause();
    }
    if (cause instanceof Common.UserFacingException u) throw u;
    if (cause instanceof Exception ex) throw ex;
    if (cause instanceof Error err) throw err;
    throw new RuntimeException(cause);
  }

  static String detectMsgInputKind(Path path) throws IOException {
    ProcessingLimits.checkMessage(Files.size(path), path.toString());
    return sniffMsgInputKind(path);
  }

  private static String sniffMsgInputKind(Path path) throws IOException {
    byte[] head = readHead(path, 512);
    if (looksLikeOle2(head)) {
      MsgReader.checkCompoundHeader(head, Files.size(path));
      try (POIFSFileSystem storage = new POIFSFileSystem(path.toFile(), true)) {
        if (Common.isNonEmailOutlookItem(MsgReader.messageClass(storage.getRoot()))) return "application/x-outlook-item";
      }
      return "application/vnd.ms-outlook";
    }
    String sniffed = Common.sniffMime(head);
    return Common.nz(sniffed);
  }

  static byte[] readHead(Path path, int maxBytes) throws IOException {
    byte[] head = new byte[Math.max(0, maxBytes)];
    try (InputStream in = Files.newInputStream(path)) {
      int off = 0;
      while (off < head.length) {
        int read = in.read(head, off, head.length - off);
        if (read < 0) break;
        off += read;
      }
      return off == head.length ? head : Arrays.copyOf(head, off);
    }
  }

  static boolean looksLikeOle2(byte[] bytes) {
    if (bytes == null || bytes.length < OLE2_SIGNATURE.length) return false;
    for (int i = 0; i < OLE2_SIGNATURE.length; i++) {
      if (bytes[i] != OLE2_SIGNATURE[i]) return false;
    }
    return true;
  }
}
