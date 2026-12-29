package cz.pavelzeman.sonarlint;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.google.protobuf.MessageLite;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import javax.net.ssl.SSLContext;
import org.sonarsource.sonarlint.core.serverapi.proto.sonarqube.ws.Common;
import org.sonarsource.sonarlint.core.serverapi.proto.sonarqube.ws.Hotspots;
import org.sonarsource.sonarlint.core.serverapi.proto.sonarqube.ws.Issues;
import org.sonarsource.sonarlint.core.serverapi.proto.sonarqube.ws.ProjectBranches;
import org.sonarsource.sonarlint.core.serverapi.proto.sonarqube.ws.Qualityprofiles;
import org.sonarsource.sonarlint.core.serverapi.proto.sonarqube.ws.Rules;
import org.sonarsource.sonarlint.core.serverapi.proto.sonarqube.ws.Settings;

/**
 * Local HTTP or HTTPS server simulating the part of the SonarQube API, which is necessary to synchronize and analyze a project. It provides {@link AnalyzerPlugin} as the only analyzer.
 */
class SonarQubeServer implements AutoCloseable {

  /** Name of the files excluded by the project configuration on the server. */
  static final String EXCLUDED_FILE = "excluded.xml";

  static final String SEVERITY = "MAJOR";

  /** Key of a project, which does not exist. It contains characters encoded in the URL. */
  static final String MISSING_PROJECT = "group:missing";

  /** Key of a project, which the token is not allowed to access. */
  static final String FORBIDDEN_PROJECT = "forbidden";

  private static final String QUALITY_PROFILE = "profile";

  /** Query parameter with the project key used by requests for project settings. */
  private static final String PROJECT_PARAMETER = "component=";

  private final HttpServer server;

  private final byte[] plugin;

  /** Values of the Authorization header of all authenticated requests. */
  private final Set<String> authorizations = ConcurrentHashMap.newKeySet();

  SonarQubeServer() throws IOException {
    this(HttpServer.create());
  }

  /**
   * Creates a server using HTTPS.
   *
   * @param sslContext context with the server certificate
   */
  SonarQubeServer(SSLContext sslContext) throws IOException {
    this(createHttpsServer(sslContext));
  }

  private SonarQubeServer(HttpServer server) throws IOException {
    this.server = server;
    plugin = createPlugin();
    server.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext("/", this::handle);
    server.start();
  }

  private static HttpServer createHttpsServer(SSLContext sslContext) throws IOException {
    var server = HttpsServer.create();
    server.setHttpsConfigurator(new HttpsConfigurator(sslContext));
    return server;
  }

  String getUrl() {
    return (server instanceof HttpsServer ? "https" : "http") + "://localhost:" + server.getAddress().getPort();
  }

  Set<String> getAuthorizations() {
    return authorizations;
  }

  @Override
  public void close() {
    server.stop(0);
  }

  private void handle(HttpExchange exchange) throws IOException {
    try (exchange) {
      var authorization = exchange.getRequestHeaders().getFirst("Authorization");
      if (authorization != null) {
        authorizations.add(authorization);
      }
      var response = createResponse(exchange.getRequestURI().getPath());
      var status = getStatus(exchange.getRequestURI().getQuery(), response);
      if (status == 200) {
        exchange.sendResponseHeaders(status, response.length);
        exchange.getResponseBody().write(response);
      } else {
        exchange.sendResponseHeaders(status, -1);
      }
    }
  }

  /**
   * Returns HTTP status for given request.
   *
   * @param query request query or {@code null}, if there is no query
   * @param response response body or {@code null}, if the path is not supported
   * @return HTTP status
   */
  private int getStatus(String query, byte[] response) {
    if (response == null || (PROJECT_PARAMETER + MISSING_PROJECT).equals(query)) {
      return 404;
    } else if ((PROJECT_PARAMETER + FORBIDDEN_PROJECT).equals(query)) {
      return 403;
    } else {
      return 200;
    }
  }

  /**
   * Creates response for given path.
   *
   * @param path request path
   * @return response body or {@code null}, if the path is not supported
   */
  private byte[] createResponse(String path) throws IOException {
    return switch (path) {
      case "/api/system/status" -> toBytes("{\"id\": \"test\", \"version\": \"2025.4\", \"status\": \"UP\"}");
      case "/api/authentication/validate" -> toBytes("{\"valid\": true}");
      case "/api/features/list" -> toBytes("[]");
      case "/api/plugins/installed" -> toBytes("""
          {"plugins": [{"key": "%s", "hash": "%s", "filename": "plugin.jar", "sonarLintSupported": true}]}
          """.formatted(AnalyzerPlugin.LANGUAGE, getPluginHash()));
      case "/api/plugins/download" -> plugin;
      case "/api/settings/values.protobuf" -> createSettings().toByteArray();
      case "/api/qualityprofiles/search.protobuf" -> createQualityProfiles().toByteArray();
      case "/api/rules/search.protobuf" -> createRules().toByteArray();
      case "/api/project_branches/list.protobuf" -> createBranches().toByteArray();
      case "/api/issues/pull" -> toDelimitedBytes(Issues.IssuesPullQueryTimestamp.newBuilder().setQueryTimestamp(1).build());
      case "/api/issues/pull_taint" -> toDelimitedBytes(Issues.TaintVulnerabilityPullQueryTimestamp.newBuilder().setQueryTimestamp(1).build());
      case "/api/hotspots/pull" -> toDelimitedBytes(Hotspots.HotspotPullQueryTimestamp.newBuilder().setQueryTimestamp(1).build());
      default -> null;
    };
  }

  private byte[] toBytes(String value) {
    return value.getBytes(StandardCharsets.UTF_8);
  }

  /**
   * Converts a timestamp to a response of a pull command. The timestamp is normally followed by findings, but there are no findings on the server.
   *
   * @param timestamp message with the timestamp
   * @return response body
   */
  private byte[] toDelimitedBytes(MessageLite timestamp) throws IOException {
    var output = new ByteArrayOutputStream();
    timestamp.writeDelimitedTo(output);
    return output.toByteArray();
  }

  private Settings.ValuesWsResponse createSettings() {
    return Settings.ValuesWsResponse.newBuilder()
        .addSettings(Settings.Setting.newBuilder().setKey("sonar.multi-quality-mode.enabled").setValue("false"))
        .addSettings(Settings.Setting.newBuilder().setKey("sonar.exclusions").setValues(Settings.Values.newBuilder().addValues("**/" + EXCLUDED_FILE)))
        .build();
  }

  private Qualityprofiles.SearchWsResponse createQualityProfiles() {
    return Qualityprofiles.SearchWsResponse.newBuilder()
        .addProfiles(Qualityprofiles.SearchWsResponse.QualityProfile.newBuilder()
            .setKey(QUALITY_PROFILE)
            .setName(QUALITY_PROFILE)
            .setLanguage(AnalyzerPlugin.LANGUAGE)
            .setLanguageName(AnalyzerPlugin.LANGUAGE)
            .setIsDefault(true)
            .setActiveRuleCount(1)
            .setRulesUpdatedAt("2025-01-01T00:00:00+0000")
            .setUserUpdatedAt("2025-01-01T00:00:00+0000"))
        .build();
  }

  private Rules.SearchResponse createRules() {
    var ruleKey = AnalyzerPlugin.LANGUAGE + ":" + AnalyzerPlugin.RULE;
    return Rules.SearchResponse.newBuilder()
        .setPaging(Common.Paging.newBuilder().setPageIndex(1).setPageSize(500).setTotal(1))
        .addRules(Rules.Rule.newBuilder().setKey(ruleKey).setRepo(AnalyzerPlugin.LANGUAGE).setLang(AnalyzerPlugin.LANGUAGE))
        .setActives(Rules.Actives.newBuilder().putActives(
            ruleKey,
            Rules.ActiveList.newBuilder().addActiveList(Rules.Active.newBuilder().setQProfile(QUALITY_PROFILE).setSeverity(SEVERITY)).build()
        ))
        .build();
  }

  private ProjectBranches.ListWsResponse createBranches() {
    return ProjectBranches.ListWsResponse.newBuilder()
        .addBranches(ProjectBranches.Branch.newBuilder().setName("main").setIsMain(true).setType(Common.BranchType.BRANCH))
        .build();
  }

  /**
   * Packages the classes of {@link AnalyzerPlugin} to a JAR file.
   *
   * @return content of the JAR file
   */
  private byte[] createPlugin() throws IOException {
    var manifest = new Manifest();
    var attributes = manifest.getMainAttributes();
    attributes.put(Attributes.Name.MANIFEST_VERSION, "1.0");
    attributes.putValue("Plugin-Key", AnalyzerPlugin.LANGUAGE);
    attributes.putValue("Plugin-Name", "Test analyzer");
    // The engine rejects versions of the XML analyzer older than its minimum supported version
    attributes.putValue("Plugin-Version", "99.0");
    attributes.putValue("Plugin-Class", AnalyzerPlugin.class.getName());
    attributes.putValue("Sonar-Version", "9.9");
    attributes.putValue("SonarLint-Supported", "true");

    var output = new ByteArrayOutputStream();
    try (var jar = new JarOutputStream(output, manifest)) {
      for (var pluginClass : List.of(AnalyzerPlugin.class, AnalyzerPlugin.TestRulesDefinition.class, AnalyzerPlugin.TestSensor.class)) {
        var fileName = pluginClass.getName().replace('.', '/') + ".class";
        jar.putNextEntry(new JarEntry(fileName));
        try (var input = pluginClass.getResourceAsStream("/" + fileName)) {
          assertNotNull(input);
          input.transferTo(jar);
        }
        jar.closeEntry();
      }
    }
    return output.toByteArray();
  }

  @SuppressWarnings("java:S4790") // SonarQube API identifies plugins by their MD5 hash
  private String getPluginHash() {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(plugin));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("MD5 is not available", e);
    }
  }
}
