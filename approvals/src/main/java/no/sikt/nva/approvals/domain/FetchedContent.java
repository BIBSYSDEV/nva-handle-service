package no.sikt.nva.approvals.domain;

import static java.nio.charset.StandardCharsets.UTF_8;
import static nva.commons.core.attempt.Try.attempt;

import java.security.MessageDigest;
import java.util.HexFormat;

public record FetchedContent(String type, String body, String hash) implements Content {

  private static final String HASH_ALGORITHM = "SHA-256";

  public static FetchedContent create(String type, String body) {
    return new FetchedContent(type, body, hash(body));
  }

  private static String hash(String body) {
    var digest = attempt(() -> MessageDigest.getInstance(HASH_ALGORITHM)).orElseThrow();
    return HexFormat.of().formatHex(digest.digest(body.getBytes(UTF_8)));
  }
}
