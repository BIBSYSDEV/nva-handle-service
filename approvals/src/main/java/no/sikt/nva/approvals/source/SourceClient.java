package no.sikt.nva.approvals.source;

import static java.net.HttpURLConnection.HTTP_FORBIDDEN;
import static java.net.HttpURLConnection.HTTP_NOT_FOUND;
import static java.net.HttpURLConnection.HTTP_OK;
import static java.net.HttpURLConnection.HTTP_UNAUTHORIZED;
import static nva.commons.core.attempt.Try.attempt;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.Builder;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import no.sikt.nva.approvals.domain.BearerToken;
import no.sikt.nva.approvals.domain.IdentifierPolicyService;
import no.sikt.nva.approvals.domain.IdentifierPolicyServiceImpl;
import no.sikt.nva.approvals.domain.NoAuthentication;
import no.sikt.nva.approvals.domain.OAuth2ClientCredentials;
import no.sikt.nva.approvals.domain.SourceAuthentication;
import no.sikt.nva.approvals.domain.SourceConfig;
import no.unit.nva.identifiers.CustomerIdentifier;
import nva.commons.core.Environment;
import nva.commons.core.JacocoGenerated;
import nva.commons.core.StringUtils;
import nva.commons.core.attempt.Failure;
import nva.commons.secrets.SecretsReader;

/** Fetches a source using the matching source config of the customer. */
public class SourceClient {

  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(15);
  private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(5);
  private static final String APPROVAL_CREDENTIALS_ENV = "APPROVAL_CREDENTIALS";
  private static final String ACCEPT_HEADER = "Accept";
  private static final String ACCEPTED_MEDIA_TYPES = "application/ld+json, application/json;q=0.9";
  private static final String AUTHORIZATION_HEADER = "Authorization";
  private static final String BEARER_PREFIX = "Bearer ";
  private static final String CONTENT_TYPE_HEADER = "Content-Type";
  private static final String DEFAULT_CONTENT_TYPE = "application/octet-stream";
  private static final String REJECTED_CREDENTIALS_MESSAGE =
      "Source %s rejected the credentials with status %s";
  private static final String UNEXPECTED_STATUS_MESSAGE = "Source %s responded with status %s";

  private static final String INVALID_BEARER_TOKEN_MESSAGE =
      "No valid bearer token stored under key %s";

  private final IdentifierPolicyService identifierPolicyService;
  private final Supplier<SourceCredentials> sourceCredentialsSupplier;
  private final OAuth2TokenService tokenService;
  private final HttpClient httpClient;
  private final AtomicReference<SourceCredentials> sourceCredentials = new AtomicReference<>();

  public SourceClient(
      IdentifierPolicyService identifierPolicyService,
      Supplier<SourceCredentials> sourceCredentialsSupplier,
      HttpClient httpClient) {
    this.identifierPolicyService = identifierPolicyService;
    this.sourceCredentialsSupplier = sourceCredentialsSupplier;
    this.tokenService = new OAuth2TokenService(this::fetchSourceCredentials, httpClient);
    this.httpClient = httpClient;
  }

  @JacocoGenerated
  public static SourceClient defaultInstance(Environment environment) {
    return new SourceClient(
        IdentifierPolicyServiceImpl.defaultInstance(environment),
        SourceClient::readSourceCredentials,
        HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
  }

  @JacocoGenerated
  private static SourceCredentials readSourceCredentials() {
    return new SecretsReader()
        .fetchClassSecret(
            new Environment().readEnv(APPROVAL_CREDENTIALS_ENV), SourceCredentials.class);
  }

  public Optional<SourceResponse> fetchSource(URI source, CustomerIdentifier customerIdentifier)
      throws SourceClientException {
    var sourceConfig = fetchSourceConfig(source, customerIdentifier);
    var request = createRequest(source, sourceConfig.authentication());
    var response = fetchSource(request);
    discardRejectedCredentials(response, sourceConfig.authentication());
    return toSourceResponse(source, response);
  }

  private void discardRejectedCredentials(
      HttpResponse<String> response, SourceAuthentication authentication) {
    if (isRejected(response) && usesSourceSecret(authentication)) {
      discardSourceCredentials();
      if (authentication instanceof OAuth2ClientCredentials(String key)) {
        tokenService.discardAccessToken(key);
      }
    }
  }

  private static boolean usesSourceSecret(SourceAuthentication authentication) {
    return switch (authentication) {
      case NoAuthentication _ -> false;
      case OAuth2ClientCredentials _, BearerToken _ -> true;
    };
  }

  private static boolean isRejected(HttpResponse<String> response) {
    return response.statusCode() == HTTP_UNAUTHORIZED || response.statusCode() == HTTP_FORBIDDEN;
  }

  private SourceConfig fetchSourceConfig(URI source, CustomerIdentifier customerIdentifier)
      throws UnregisteredSourceException {
    return identifierPolicyService
        .getIdentifierPolicy(customerIdentifier)
        .findSourceConfig(source)
        .orElseThrow(() -> new UnregisteredSourceException(source, customerIdentifier));
  }

  private HttpResponse<String> fetchSource(HttpRequest request) throws SourceClientException {
    return attempt(() -> httpClient.send(request, BodyHandlers.ofString()))
        .orElseThrow(failure -> throwSourceClientException(request, failure));
  }

  private static SourceClientException throwSourceClientException(
      HttpRequest request, Failure<HttpResponse<String>> failure) {
    return new SourceClientException(
        "Failed to fetch source %s".formatted(request.uri()), failure.getException());
  }

  private HttpRequest createRequest(URI source, SourceAuthentication authentication)
      throws SourceClientException {
    var request = createGetRequest(source);
    findAuthorization(authentication)
        .ifPresent(authorization -> request.header(AUTHORIZATION_HEADER, authorization));
    return request.build();
  }

  private static Builder createGetRequest(URI source) {
    return HttpRequest.newBuilder(source)
        .timeout(REQUEST_TIMEOUT)
        .header(ACCEPT_HEADER, ACCEPTED_MEDIA_TYPES)
        .GET();
  }

  private Optional<String> findAuthorization(SourceAuthentication authentication)
      throws SourceClientException {
    try {
      return createAuthorization(authentication);
    } catch (SourceClientException exception) {
      discardSourceCredentials();
      throw exception;
    }
  }

  private Optional<String> createAuthorization(SourceAuthentication authentication)
      throws SourceClientException {
    return switch (authentication) {
      case NoAuthentication _ -> Optional.empty();
      case OAuth2ClientCredentials credentials ->
          Optional.of(BEARER_PREFIX + tokenService.getAccessToken(credentials.key()));
      case BearerToken bearerToken -> Optional.of(BEARER_PREFIX + findBearerToken(bearerToken));
    };
  }

  private String findBearerToken(BearerToken bearerToken) throws SourceClientException {
    return fetchSourceCredentials()
        .findCredentials(bearerToken.key(), BearerTokenCredentials.class)
        .map(BearerTokenCredentials::token)
        .map(String::strip)
        .filter(StringUtils::isNotBlank)
        .filter(SourceClient::hasNoControlCharacters)
        .orElseThrow(
            () ->
                new SourceClientException(
                    INVALID_BEARER_TOKEN_MESSAGE.formatted(bearerToken.key())));
  }

  private static boolean hasNoControlCharacters(String token) {
    return token.chars().noneMatch(Character::isISOControl);
  }

  private SourceCredentials fetchSourceCredentials() {
    return sourceCredentials.updateAndGet(
        current -> Objects.nonNull(current) ? current : sourceCredentialsSupplier.get());
  }

  private void discardSourceCredentials() {
    sourceCredentials.set(null);
  }

  private static Optional<SourceResponse> toSourceResponse(
      URI source, HttpResponse<String> response) throws SourceClientException {
    return switch (response.statusCode()) {
      case HTTP_OK -> Optional.of(new SourceResponse(contentType(response), response.body()));
      case HTTP_NOT_FOUND -> Optional.empty();
      case HTTP_UNAUTHORIZED, HTTP_FORBIDDEN ->
          throw new SourceAuthenticationException(
              REJECTED_CREDENTIALS_MESSAGE.formatted(source, response.statusCode()));
      default ->
          throw new SourceClientException(
              UNEXPECTED_STATUS_MESSAGE.formatted(source, response.statusCode()));
    };
  }

  private static String contentType(HttpResponse<String> response) {
    return response.headers().firstValue(CONTENT_TYPE_HEADER).orElse(DEFAULT_CONTENT_TYPE);
  }
}
