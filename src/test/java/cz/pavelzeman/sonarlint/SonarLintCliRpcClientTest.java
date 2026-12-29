package cz.pavelzeman.sonarlint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.slf4j.LoggerFactory;
import org.sonarsource.sonarlint.core.commons.log.LogOutput.Level;
import org.sonarsource.sonarlint.core.rpc.protocol.client.analysis.DidChangeAnalysisReadinessParams;
import org.sonarsource.sonarlint.core.rpc.protocol.client.branch.MatchSonarProjectBranchParams;
import org.sonarsource.sonarlint.core.rpc.protocol.client.hotspot.RaiseHotspotsParams;
import org.sonarsource.sonarlint.core.rpc.protocol.client.hotspot.RaisedHotspotDto;
import org.sonarsource.sonarlint.core.rpc.protocol.client.http.CheckServerTrustedParams;
import org.sonarsource.sonarlint.core.rpc.protocol.client.http.X509CertificateDto;
import org.sonarsource.sonarlint.core.rpc.protocol.client.issue.RaiseIssuesParams;
import org.sonarsource.sonarlint.core.rpc.protocol.client.issue.RaisedIssueDto;
import org.sonarsource.sonarlint.core.rpc.protocol.client.log.LogLevel;
import org.sonarsource.sonarlint.core.rpc.protocol.client.log.LogParams;
import org.sonarsource.sonarlint.core.rpc.protocol.client.progress.ProgressEndNotification;
import org.sonarsource.sonarlint.core.rpc.protocol.client.progress.ProgressUpdateNotification;
import org.sonarsource.sonarlint.core.rpc.protocol.client.progress.ReportProgressParams;
import org.sonarsource.sonarlint.core.rpc.protocol.client.progress.StartProgressParams;
import org.sonarsource.sonarlint.core.rpc.protocol.client.sync.DidSynchronizeConfigurationScopeParams;

class SonarLintCliRpcClientTest {

  private static final String BASE_DIR = "base";

  private static final String TOKEN = "token";

  private static final Map<String, String> ANALYSIS_PROPERTIES = Map.of("sonar.java.binaries", "classes");

  private static final String SCOPE_ID = "scope";

  private static final String TASK_ID = "task";

  /** Name of a logger, which is used only by this test. */
  private static final String LOGGER_NAME = "rpcClientTest";

  private static final Duration TIMEOUT = Duration.ofSeconds(10);

  private static final URI FILE_A = URI.create("file:///a.js");

  private static final URI FILE_B = URI.create("file:///b.js");

  /** Self-signed certificate of localhost. */
  private static final String CERTIFICATE = """
      -----BEGIN CERTIFICATE-----
      MIIBfzCCAQSgAwIBAgIIOdEfwcqBD30wCgYIKoZIzj0EAwMwFDESMBAGA1UEAxMJ
      bG9jYWxob3N0MCAXDTI2MTIyOTEyNTAyNloYDzIxMjYxMjA1MTI1MDI2WjAUMRIw
      EAYDVQQDEwlsb2NhbGhvc3QwdjAQBgcqhkjOPQIBBgUrgQQAIgNiAATZwax+/rkF
      duC2cwMrXlyQOaaK+inRh0RQrom/8MXvLSXBMss1P97NFplJAZF6Qxa2mUb7UT8y
      GyfPxcMEBOyayjAIRQfE8WgajbJjQIIdfT/wK0Gbot9mga7Mty8nCaqjITAfMB0G
      A1UdDgQWBBSJcgPLA0Omw/FzCiZ8DvuGIQB7ZjAKBggqhkjOPQQDAwNpADBmAjEA
      6dsLYoyvv+VVQ7lDt6gHOxmFq8tp99b5wV4Ji1R8E+ZmImMvoYhg/ckc0nGJRNK2
      AjEArz2LgG5NlcYnwnQjRO3okVzxNMDlSQEyKObQbHfE3gRb+5lpfvESPm1yM1/8
      MUL2
      -----END CERTIFICATE-----
      """;

  private final SonarLintCliRpcClient client = createClient(false);

  private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

  private final Logger rootLogger = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);

  @BeforeEach
  void setUp() {
    appender.start();
    rootLogger.addAppender(appender);
  }

  @AfterEach
  void tearDown() {
    rootLogger.detachAppender(appender);
    //noinspection ResultOfMethodCallIgnored The interrupted status set by a failed test must not influence the following tests
    Thread.interrupted();
  }

  @ParameterizedTest
  @CsvSource({
      "message, Stack, messageStack",
      "message, , message",
      ", stack, stack",
      ", , ''"
  })
  void logParams(String message, String stackTrace, String expected) {
    client.log(createLogParams(LogLevel.WARN, message, stackTrace));
    assertLogged(ch.qos.logback.classic.Level.WARN, LOGGER_NAME, expected);
  }

  @Test
  void logParamsDisabledLevel() {
    // The root level is INFO (see logback.xml)
    client.log(createLogParams(LogLevel.DEBUG, "message", null));
    assertEquals(List.of(), appender.list);
  }

  @ParameterizedTest
  @EnumSource(mode = EnumSource.Mode.EXCLUDE, names = "OFF") // OFF is only a threshold, no message is logged with it
  void logOutput(Level level) {
    client.log("message", level, "Stack");
    assertLogged(ch.qos.logback.classic.Level.toLevel(level.name()), "sonarlint", "messageStack");
  }

  @Test
  void startProgress() {
    assertTrue(client.startProgress(new StartProgressParams(TASK_ID, SCOPE_ID, "Title", null, false, false)).isDone());
  }

  @Test
  void waitForProgress() {
    var waiting = CompletableFuture.runAsync(() -> client.waitForProgress(TASK_ID));
    // Neither an update of the task nor the end of another task finishes the waiting
    client.reportProgress(new ReportProgressParams(TASK_ID, new ProgressUpdateNotification("Message", 50)));
    client.reportProgress(new ReportProgressParams("other", new ProgressEndNotification()));
    assertThrows(TimeoutException.class, () -> waiting.get(200, TimeUnit.MILLISECONDS));
    client.reportProgress(new ReportProgressParams(TASK_ID, new ProgressEndNotification()));
    assertTimeoutPreemptively(TIMEOUT, waiting::join);
  }

  @Test
  void waitForProgressAlreadyFinished() {
    client.reportProgress(new ReportProgressParams(TASK_ID, new ProgressEndNotification()));
    assertTimeoutPreemptively(TIMEOUT, () -> client.waitForProgress(TASK_ID));
  }

  @Test
  void waitForProgressInterrupted() {
    Thread.currentThread().interrupt();
    var exception = assertThrows(SonarLintException.class, () -> client.waitForProgress(TASK_ID));
    assertInstanceOf(InterruptedException.class, exception.getCause());
    assertTrue(Thread.currentThread().isInterrupted());
  }

  @Test
  void waitForConfigurationSynchronization() {
    client.didSynchronizeConfigurationScopes(new DidSynchronizeConfigurationScopeParams(Set.of(SCOPE_ID)));
    assertTimeoutPreemptively(TIMEOUT, client::waitForConfigurationSynchronization);
  }

  @Test
  void waitForConfigurationSynchronizationInterrupted() {
    Thread.currentThread().interrupt();
    assertThrows(InterruptedException.class, client::waitForConfigurationSynchronization);
  }

  @Test
  void getCredentials() {
    var credentials = client.getCredentials(null).join().getCredentials();
    assertNotNull(credentials);
    assertEquals(TOKEN, credentials.getLeft().getToken());
  }

  @Test
  void selectProxies() {
    assertEquals(List.of(), client.selectProxies(null).join().getProxies());
  }

  @Test
  void matchSonarProjectBranch() {
    var params = new MatchSonarProjectBranchParams(SCOPE_ID, "main", Set.of("main", "develop"));
    assertEquals(params.getMainSonarBranchName(), client.matchSonarProjectBranch(params).join().getMatchedSonarProjectBranch());
  }

  @Test
  void getBaseDir() {
    assertEquals(Path.of(BASE_DIR), client.getBaseDir(null).join().getBaseDir());
  }

  @Test
  void listFiles() {
    assertEquals(List.of(), client.listFiles(null).join().getFiles());
  }

  @Test
  void didChangeAnalysisReadiness() {
    client.didChangeAnalysisReadiness(new DidChangeAnalysisReadinessParams(Set.of(SCOPE_ID), true));
    assertLogged(ch.qos.logback.classic.Level.INFO, SonarLintCliRpcClient.class.getName(), "Analysis readiness changed to true");
  }

  @Test
  void getInferredAnalysisProperties() {
    assertEquals(ANALYSIS_PROPERTIES, client.getInferredAnalysisProperties(null).join().getProperties());
  }

  @ParameterizedTest
  @CsvSource({
      "false, ERROR",
      "true, WARN"
  })
  void checkServerTrusted(boolean trustServerCertificate, String expectedLevel) {
    var params = new CheckServerTrustedParams(List.of(new X509CertificateDto(CERTIFICATE)), "UNKNOWN");
    assertEquals(trustServerCertificate, createClient(trustServerCertificate).checkServerTrusted(params).join().isTrusted());
    assertEquals(1, appender.list.size());
    assertEquals(expectedLevel, appender.list.getFirst().getLevel().toString());
    assertTrue(appender.list.getFirst().getFormattedMessage().endsWith("Subject: CN=localhost, issuer: CN=localhost"));
  }

  @Test
  void checkServerTrustedInvalidCertificate() {
    var params = new CheckServerTrustedParams(List.of(new X509CertificateDto("invalid")), "UNKNOWN");
    assertThrows(SonarLintException.class, () -> client.checkServerTrusted(params));
  }

  @Test
  void raiseIssuesAndHotspots() {
    var issue1 = createIssue("issue1");
    var issue2 = createIssue("issue2");
    var hotspot1 = createHotspot("hotspot1");
    var hotspot2 = createHotspot("hotspot2");
    // Files without issues are not included in the result
    client.raiseIssues(new RaiseIssuesParams(SCOPE_ID, Map.of(FILE_A, List.of(issue1), FILE_B, List.of()), false, null));
    client.raiseHotspots(new RaiseHotspotsParams(SCOPE_ID, Map.of(FILE_A, List.of(), FILE_B, List.of()), false, null));
    assertEquals(Map.of(FILE_A, List.of(issue1)), client.getIssues());

    // Issues and hotspots of the same file are merged
    client.raiseHotspots(new RaiseHotspotsParams(SCOPE_ID, Map.of(FILE_A, List.of(hotspot1), FILE_B, List.of(hotspot2)), false, null));
    client.raiseIssues(new RaiseIssuesParams(SCOPE_ID, Map.of(FILE_A, List.of(issue2)), false, null));
    assertEquals(Map.of(FILE_A, List.of(issue1, hotspot1, issue2), FILE_B, List.of(hotspot2)), client.getIssues());
  }

  @ParameterizedTest
  @MethodSource
  void unsupportedMethods(Consumer<SonarLintCliRpcClient> method) {
    assertThrows(UnsupportedOperationException.class, () -> method.accept(client));
  }

  static Stream<Consumer<SonarLintCliRpcClient>> unsupportedMethods() {
    return Stream.of(
        c -> c.suggestBinding(null),
        c -> c.suggestConnection(null),
        c -> c.openUrlInBrowser(null),
        c -> c.showMessage(null),
        c -> c.showSoonUnsupportedMessage(null),
        c -> c.showSmartNotification(null),
        SonarLintCliRpcClient::getClientLiveInfo,
        c -> c.showHotspot(null),
        c -> c.showIssue(null),
        c -> c.assistCreatingConnection(null),
        c -> c.assistBinding(null),
        SonarLintCliRpcClient::getTelemetryLiveAttributes,
        c -> c.getProxyPasswordAuthentication(null),
        c -> c.didReceiveServerHotspotEvent(null),
        c -> c.didChangeMatchedSonarProjectBranch(null),
        c -> c.didChangeTaintVulnerabilities(null),
        c -> c.didChangeDependencyRisks(null),
        c -> c.noBindingSuggestionFound(null),
        c -> c.getFileExclusions(null)
    );
  }

  private SonarLintCliRpcClient createClient(boolean trustServerCertificate) {
    return new SonarLintCliRpcClient(BASE_DIR, TOKEN, ANALYSIS_PROPERTIES, trustServerCertificate);
  }

  private LogParams createLogParams(LogLevel level, String message, String stackTrace) {
    return new LogParams(level, message, null, Thread.currentThread().getName(), LOGGER_NAME, stackTrace, Instant.now());
  }

  private void assertLogged(ch.qos.logback.classic.Level level, String loggerName, String message) {
    assertEquals(1, appender.list.size());
    var event = appender.list.getFirst();
    assertEquals(level, event.getLevel());
    assertEquals(loggerName, event.getLoggerName());
    assertEquals(message, event.getFormattedMessage());
  }

  private RaisedIssueDto createIssue(String message) {
    return new RaisedIssueDto(null, null, "js:S1", message, null, null, false, false, null, List.of(), List.of(), null, false, null);
  }

  private RaisedHotspotDto createHotspot(String message) {
    return new RaisedHotspotDto(null, null, "js:S2", message, null, null, false, false, null, List.of(), List.of(), null, null, null);
  }
}
