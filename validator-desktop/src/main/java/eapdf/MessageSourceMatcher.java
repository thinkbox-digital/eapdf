package eapdf;

import static eapdf.EaPdfChecks.field;
import static eapdf.EaPdfChecks.integerEquals;
import static eapdf.EaPdfChecks.nonnegative;
import static eapdf.EaPdfChecks.normal;
import static eapdf.SourceHeaders.header;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import jakarta.mail.internet.MimeMessage;
import org.w3c.dom.Element;

/** Matches XMP email records to preserved sources in document order. */
final class MessageSourceMatcher {
  record Source(EaPdfChecks.Embedded file, MimeMessage message, OutlookSource.Evidence outlook,
                OutlookSource.Core nativeCore) {}

  private final LinkedHashSet<Source> active;
  private final Map<String, List<Source>> byId = new HashMap<>();
  private final Map<String, List<Source>> bySize = new HashMap<>();
  private final Map<Source, Integer> order = new IdentityHashMap<>();

  MessageSourceMatcher(List<Source> sources) {
    active = new LinkedHashSet<>(sources);
    for (int i = 0; i < sources.size(); i++) {
      Source source = sources.get(i);
      String id = normal(source.nativeCore() == null ? header(source.message(), "Message-ID")
          : source.nativeCore().text().getOrDefault("messageid", ""));
      byId.computeIfAbsent(id, ignored -> new ArrayList<>()).add(source);
      bySize.computeIfAbsent(Long.toString(source.file().size()), ignored -> new ArrayList<>()).add(source);
      order.put(source, i);
    }
  }

  Source takeMatch(Element email, boolean legacy, Predicate<Source> accepts) {
    List<Source> candidates = candidates(email, legacy);
    if (candidates.isEmpty()) return null;
    Source first = candidates.getFirst();
    // Identical preserved copies are consumed in document order.
    if (candidates.size() > 1 && candidates.stream().anyMatch(source -> !Objects.equals(first.file().md5(), source.file().md5())))
      return null;
    if (!accepts.test(first)) return null;
    active.remove(first);
    return first;
  }

  private List<Source> candidates(Element email, boolean legacy) {
    if (legacy) return active.isEmpty() ? List.of() : List.of(active.getFirst());
    Set<Source> eligible = new HashSet<>();
    String messageId = field(email, "messageid");
    String size = field(email, "SizeInBytes");
    if (!messageId.isEmpty()) eligible.addAll(byId.getOrDefault(normal(messageId), List.of()));
    if (nonnegative(size)) eligible.addAll(bySize.getOrDefault(new BigInteger(size.strip()).toString(), List.of()));
    int best = 39;
    List<Source> matches = new ArrayList<>();
    for (Source source : eligible) {
      if (!active.contains(source)) continue;
      int score = sourceScore(email, source);
      if (score > best) {
        best = score;
        matches.clear();
      }
      if (score == best) matches.add(source);
    }
    matches.sort(Comparator.comparingInt(order::get));
    return matches;
  }

  private static int sourceScore(Element email, Source source) {
    int score = 0;
    if (source.nativeCore() != null) {
      String id = field(email, "messageid");
      if (!id.isEmpty() && normal(id).equals(normal(source.nativeCore().text().getOrDefault("messageid", "")))) score += 100;
      if (integerEquals(field(email, "SizeInBytes"), source.file().size())) score += 50;
      return score;
    }
    String id = normal(field(email, "messageid"));
    if (!id.isEmpty() && id.equals(normal(header(source.message(), "Message-ID")))) score += 100;
    if (integerEquals(field(email, "SizeInBytes"), source.file().size())) score += 50;
    try {
      if (!field(email, "Subject").isEmpty() && normal(SourceHeaders.decoded(field(email, "Subject"))).equals(
          normal(SourceHeaders.decoded(SourceHeaders.originalText(header(source.message(), "Subject")))))) score += 10;
      if (source.message().getSentDate() != null && java.time.OffsetDateTime.parse(field(email, "Sent")).toInstant().equals(source.message().getSentDate().toInstant())) score += 10;
    } catch (Exception ignored) { /* Unknown normalization supplies no match evidence. */ }
    if (!field(email, "Raw-From").isEmpty() && normal(field(email, "Raw-From")).equals(normal(header(source.message(), "From")))) score += 5;
    return score;
  }
}
