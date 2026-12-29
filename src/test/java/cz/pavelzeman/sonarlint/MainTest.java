package cz.pavelzeman.sonarlint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import cz.pavelzeman.sonarlint.reporter.ReporterType;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sonarsource.sonarlint.core.rpc.protocol.common.IssueSeverity;

/**
 * Runs the application in a separate process, because it terminates the JVM. {@link SonarQubeServer} is used instead of a real server.
 */
class MainTest {

  private static final String SOURCES = "sonar.sources";

  private static final String TOKEN = "fileToken";

  /** Longer than the timeout of the configuration synchronization, so that its error is visible in the output. */
  private static final int TIMEOUT_MINUTES = 3;

  @TempDir
  private Path directory;

  private Path projectDirectory;

  private Path propertiesFile;

  private final Properties properties = new Properties();

  private SonarQubeServer server;

  @BeforeEach
  void setUp() throws IOException {
    server = new SonarQubeServer();
    projectDirectory = directory.resolve("project");
    propertiesFile = directory.resolve("sonar-project.properties");
    createFile("src/a.xml");
    createFile("src/nested/" + SonarQubeServer.EXCLUDED_FILE);
    createFile("test/b.xml");
    properties.setProperty("sonar.host.url", server.getUrl());
    properties.setProperty("sonar.token", TOKEN);
    properties.setProperty("sonar.projectKey", "project");
    properties.setProperty("sonar.projectBaseDir", projectDirectory.toString());
    properties.setProperty(SOURCES, "src");
  }

  @AfterEach
  void tearDown() {
    server.close();
  }

  @Test
  void runWithJsonReporter() throws Exception {
    createFile("src/nested/c.xml");
    downloadAnalyzer(Map.of());
    var result = run(Map.of(), propertiesFile.toString());
    assertEquals(0, result.exitCode(), result.error());
    // The standard output contains only the report
    var report = JsonParser.parseString(result.output()).getAsJsonObject();
    var paths = report.getAsJsonArray("files").asList().stream().map(file -> file.getAsJsonObject().get("path").getAsString()).sorted().toList();
    assertEquals(List.of("src/a.xml", "src/nested/c.xml"), paths);
    var expectedRules = """
        [{"key": "%s:%s", "name": "%s", "description": "%s", "type": "CODE_SMELL"}]
        """.formatted(AnalyzerPlugin.LANGUAGE, AnalyzerPlugin.RULE, AnalyzerPlugin.RULE_NAME, AnalyzerPlugin.RULE_DESCRIPTION);
    assertEquals(JsonParser.parseString(expectedRules), report.get("rules"));
    assertTrue(result.error().contains("Total issues: 2"), result.error());
    assertEquals(Set.of("Bearer " + TOKEN), server.getAuthorizations());
  }

  @Test
  void runWithTeamCityReporterAndOutputFile() throws Exception {
    properties.setProperty("sonar.tests", "test");
    var outputFile = directory.resolve("report.txt");
    var environmentToken = "environmentToken";
    var environment = Map.of("SONAR_TOKEN", environmentToken);
    downloadAnalyzer(environment);
    var result = run(
        environment,
        CommandLineArguments.REPORTER_OPTION + ReporterType.TEAMCITY,
        CommandLineArguments.OUTPUT_OPTION + outputFile,
        propertiesFile.toString()
    );
    assertEquals(0, result.exitCode(), result.error());
    assertEquals("", result.output());
    var expectedInspection = "##teamcity[inspection typeId='%s:%s' message='%s' file='%s' line='1' severity='WARNING']"
        .formatted(AnalyzerPlugin.LANGUAGE, AnalyzerPlugin.RULE, AnalyzerPlugin.MESSAGE, Path.of("src", "a.xml"));
    var report = Files.readAllLines(outputFile);
    assertTrue(report.contains(expectedInspection), () -> String.join("\n", report));
    // One issue in the source file and one in the test file
    assertTrue(result.error().contains("Total issues: 2"), result.error());
    // The environment variable has precedence over the properties file
    assertEquals(Set.of("Bearer " + environmentToken), server.getAuthorizations());
  }

  @Test
  void runWithOtherProperties() throws Exception {
    createFile("src/nested/c.xml");
    // The local exclusions are used in addition to the exclusions from the server
    properties.setProperty("sonar.exclusions", "**/c.xml");
    properties.setProperty(AnalyzerPlugin.FIRST_PROPERTY, "file");
    // The first variable overrides the property with a case-sensitive name from the file, the second one is set only in the environment
    var environment = Map.of("SONAR_TEST_FIRSTPROPERTY", "First", "SONAR_TEST_SECOND", "Second");
    downloadAnalyzer(environment);
    var result = run(environment, propertiesFile.toString());
    assertEquals(0, result.exitCode(), result.error());
    var files = JsonParser.parseString(result.output()).getAsJsonObject().getAsJsonArray("files").asList().stream().map(JsonElement::getAsJsonObject).toList();
    assertEquals(List.of("src/a.xml"), files.stream().map(file -> file.get("path").getAsString()).toList());
    var messages = files.stream().flatMap(file -> file.getAsJsonArray("issues").asList().stream()).map(issue -> issue.getAsJsonObject().get("message").getAsString()).toList();
    assertEquals(List.of(AnalyzerPlugin.MESSAGE + "FirstSecond"), messages);
  }

  @Test
  void runWithFailOnSeverity() throws Exception {
    downloadAnalyzer(Map.of());
    var failure = run(Map.of(), CommandLineArguments.FAIL_ON_OPTION + SonarQubeServer.SEVERITY, propertiesFile.toString());
    assertEquals(2, failure.exitCode(), failure.error());
    // The report and the statistics are complete even if the tool fails
    assertEquals(1, JsonParser.parseString(failure.output()).getAsJsonObject().getAsJsonArray("files").size());
    assertTrue(failure.error().contains("Total issues: 1"), failure.error());
    assertTrue(failure.error().contains("number of issues with severity " + SonarQubeServer.SEVERITY + " or higher: 1"), failure.error());

    var success = run(Map.of(), CommandLineArguments.FAIL_ON_OPTION + IssueSeverity.CRITICAL, propertiesFile.toString());
    assertEquals(0, success.exitCode(), success.error());
    assertTrue(success.error().contains("Total issues: 1"), success.error());
  }

  @Test
  void runWithMissingSourceDirectory() throws Exception {
    properties.setProperty(SOURCES, "missing");
    assertFailure("Error when getting list of files to analyze", propertiesFile.toString());
  }

  @Test
  void runWithInvalidArguments() throws Exception {
    assertFailure("[--reporter=<json|teamcity>] [--output=<path to output file>] [--fail-on=<info|minor|major|critical|blocker>] <path to sonar-project.properties>");
  }

  @Test
  void runWithMissingPropertiesFile() throws Exception {
    assertFailure("Error when reading configuration file", directory.resolve("missing.properties").toString());
  }

  @Test
  void runWithInvalidSonarCloudUrl() throws Exception {
    // The organization is used only by SonarCloud, but the URL refers to the local server
    properties.setProperty("sonar.organization", "organization");
    assertFailure("Invalid SonarCloud host URL: " + server.getUrl(), propertiesFile.toString());
  }

  private void createFile(String path) throws IOException {
    var file = projectDirectory.resolve(path);
    Files.createDirectories(file.getParent());
    Files.writeString(file, "<root/>\n");
  }

  private void assertFailure(String expectedError, String... args) throws Exception {
    var result = run(Map.of(), args);
    assertEquals(1, result.exitCode(), result.error());
    assertEquals("", result.output());
    assertTrue(result.error().contains(expectedError), result.error());
  }

  /**
   * Runs the application to store the analyzer to the local storage. If the download of the analyzer finishes before the engine loads the analyzers for the first time, the engine
   * does not use the analyzer until the next run. The test analyzer is very small, so its download is fast enough to cause this.
   *
   * @param environment additional environment variables
   */
  private void downloadAnalyzer(Map<String, String> environment) throws IOException, InterruptedException {
    var result = run(environment, propertiesFile.toString());
    assertEquals(0, result.exitCode(), result.error());
  }

  /**
   * Runs the application and waits for its end.
   *
   * @param environment additional environment variables
   * @param args command line arguments
   * @return result of the run
   */
  private Result run(Map<String, String> environment, String... args) throws IOException, InterruptedException {
    try (var writer = Files.newBufferedWriter(propertiesFile)) {
      properties.store(writer, null);
    }
    // The output is redirected to files, because the process would be blocked by a full pipe
    var output = directory.resolve("output.log");
    var error = directory.resolve("error.log");
    var processBuilder = new ProcessBuilder(createCommand(args)).redirectOutput(output.toFile()).redirectError(error.toFile());
    // Variables of the environment running the tests (e.g. TeamCity) must not influence the result
    processBuilder.environment().keySet().removeIf(name -> name.startsWith("SONAR_") || name.equals(CommandLineArguments.TEAMCITY_VERSION));
    processBuilder.environment().putAll(environment);
    var process = processBuilder.start();
    try {
      assertTrue(process.waitFor(TIMEOUT_MINUTES, TimeUnit.MINUTES), "The application has not finished");
    } finally {
      process.destroyForcibly();
    }
    return new Result(process.exitValue(), Files.readString(output), Files.readString(error));
  }

  private List<String> createCommand(String... args) {
    var command = new ArrayList<String>();
    command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
    // The JaCoCo agent is passed to the process, so that the coverage report includes it
    ManagementFactory.getRuntimeMXBean().getInputArguments().stream().filter(argument -> argument.startsWith("-javaagent:") && argument.contains("jacoco")).forEach(command::add);
    // The process is short, so the time spent by the optimizing compiler would not pay off
    command.add("-XX:TieredStopAtLevel=1");
    command.add("-Dstdout.encoding=" + StandardCharsets.UTF_8);
    command.add("-Dstderr.encoding=" + StandardCharsets.UTF_8);
    // The local storage is created in the home directory
    command.add("-Duser.home=" + directory);
    // The engine downloads analyzers missing on the server (e.g. C/C++) from the internet. The local server rejects these requests.
    command.add("-Dsonarlint.ondemand.url=" + server.getUrl());
    command.add("-cp");
    command.add(System.getProperty("java.class.path"));
    command.add(Main.class.getName());
    command.addAll(List.of(args));
    return command;
  }

  /**
   * Result of the application run.
   */
  private record Result(int exitCode, String output, String error) {
  }
}
