package no.sikt.nva.approvals.domain;

import static java.util.Objects.requireNonNull;

import java.net.URI;
import java.util.Optional;
import java.util.regex.Pattern;

public record SourceConfig(URI baseUri, SourceAuthentication authentication, String mapping) {

  private static final String BASE_URI_MESSAGE = "baseUri is mandatory";
  private static final String AUTHENTICATION_MESSAGE = "authentication is mandatory";
  private static final Pattern UNENCODED_PATH = Pattern.compile("[A-Za-z0-9\\-._~/!$&'()*+,;=:@]*");

  public SourceConfig {
    requireNonNull(baseUri, BASE_URI_MESSAGE);
    requireNonNull(authentication, AUTHENTICATION_MESSAGE);
  }

  public SourceConfig(URI baseUri, SourceAuthentication authentication) {
    this(baseUri, authentication, null);
  }

  public boolean matches(URI source) {
    return source.isAbsolute()
        && !baseUri.relativize(source).isAbsolute()
        && hasUnencodedPath(source);
  }

  public Optional<String> mappingName() {
    return Optional.ofNullable(mapping);
  }

  private static boolean hasUnencodedPath(URI source) {
    return UNENCODED_PATH.matcher(source.getRawPath()).matches();
  }
}
