package cz.pavelzeman.sonarlint.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.stream.Stream;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.Parameter;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Runs real Gradle builds. {@link TestCli} is used instead of the tool.
 */
@ParameterizedClass
@MethodSource("listGradleVersions")
class SonarLintPluginFunctionalTest {

  private static final String TASK = ":" + SonarLintPlugin.NAME;

  private static final String TOKEN = "secretToken";

  private static final String TOKEN_VARIABLE = "SONAR_TOKEN";

  private static final String HOST_URL_VARIABLE = "SONAR_HOST_URL";

  private static final String HOST_URL = "https://sonar.example.com";

  private static final String JAVA_BUILD = """
      plugins {
        id 'java'
        id 'io.github.pavel-zeman.sonarlint'
      }
      """;

  @TempDir
  private static Path jarDirectory;

  /** Version of Gradle or its installation directory. */
  @Parameter
  private String gradleVersion;

  @TempDir
  private Path directory;

  private final Map<String, String> environment = new HashMap<>(System.getenv());

  static Stream<String> listGradleVersions() {
    return Stream.of(System.getProperty("testGradleVersions").split(","));
  }

  @BeforeAll
  static void createJar() throws IOException {
    var manifest = new Manifest();
    manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
    manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, TestCli.class.getName());
    var entryName = TestCli.class.getName().replace('.', '/') + ".class";
    try (var output = new JarOutputStream(Files.newOutputStream(jarDirectory.resolve("test.jar")), manifest); var input = TestCli.class.getResourceAsStream("/" + entryName)) {
      output.putNextEntry(new JarEntry(entryName));
      input.transferTo(output);
    }
  }

  @BeforeEach
  void setUp() throws IOException {
    // Variables of the environment running the tests must not influence the result
    environment.keySet().removeIf(name -> name.startsWith("SONAR_") || name.equals("TEAMCITY_VERSION"));
    environment.put(JarProvider.JAR_VARIABLE, jarDirectory.resolve("test.jar").toString());
    write("settings.gradle", "rootProject.name = 'root'");
  }

  @Test
  void runWithoutConfiguration() throws IOException {
    write("build.gradle", JAVA_BUILD + """
        dependencies {
          implementation files('libs/main.jar', 'libs/missing.jar')
          testImplementation files('libs/test.jar')
        }
        """);
    Files.createDirectory(directory.resolve("libs"));
    for (var library : List.of("libs/main.jar", "libs/test.jar")) {
      // The compiler accepts only a valid file
      Files.copy(jarDirectory.resolve("test.jar"), directory.resolve(library));
    }
    write("src/main/java/Main.java", "class Main {}");
    write("src/test/java/MainTest.java", "class MainTest {}");
    environment.put(TOKEN_VARIABLE, TOKEN);
    environment.put(HOST_URL_VARIABLE, HOST_URL);

    var firstResult = run();
    // The analysis needs compiled classes
    assertEquals(TaskOutcome.SUCCESS, firstResult.task(":compileJava").getOutcome());
    assertEquals(TaskOutcome.SUCCESS, firstResult.task(":compileTestJava").getOutcome());
    assertFalse(firstResult.getOutput().contains(TOKEN), firstResult.getOutput());

    var report = readReport();
    var arguments = report.getProperty(TestCli.ARGUMENTS);
    assertTrue(arguments.startsWith("--reporter=json --output=" + getReportFile() + " "), arguments);
    assertFalse(arguments.contains(TOKEN), arguments);
    assertEquals(TOKEN, report.getProperty(TestCli.ENVIRONMENT_PREFIX + TOKEN_VARIABLE));
    assertEquals(HOST_URL, report.getProperty(TestCli.ENVIRONMENT_PREFIX + HOST_URL_VARIABLE));
    assertFalse(report.containsKey(PropertyNames.TOKEN));
    assertEquals("root", report.getProperty(PropertyNames.PROJECT_KEY));
    assertPaths(report, PropertyNames.SOURCES, "src/main/java");
    assertPaths(report, PropertyNames.TESTS, "src/test/java");
    assertPaths(report, PropertyNames.JAVA_BINARIES, "build/classes/java/main");
    assertPaths(report, PropertyNames.JAVA_TEST_BINARIES, "build/classes/java/test");
    assertPaths(report, PropertyNames.JAVA_LIBRARIES, "libs/main.jar");
    assertPaths(report, PropertyNames.JAVA_TEST_LIBRARIES, "build/classes/java/main", "libs/test.jar", "libs/main.jar");
    // The file with the properties is deleted after the analysis
    assertFalse(Files.exists(directory.resolve("build/tmp/sonarlint/sonar-project.properties")));

    // The report from the previous run is replaced and the task is never up to date
    var secondResult = run();
    assertEquals(TaskOutcome.SUCCESS, secondResult.task(TASK).getOutcome());
    assertTrue(secondResult.getOutput().contains("Reusing configuration cache"), secondResult.getOutput());
  }

  @Test
  void runWithBuildScript() throws IOException {
    write("settings.gradle", "include 'a', 'b', 'skipped'");
    write("build.gradle", JAVA_BUILD + """
        allprojects {
          apply plugin: 'java'
        }
        sourceSets {
          integTest
        }
        subprojects {
          sonarlint {
            properties {
              property 'sonar.sources', 'src'
            }
          }
        }
        project(':skipped') {
          sonarlint {
            skipProject = true
          }
        }
        project(':b') {
          sonarlint {
            properties {
              property 'sonar.exclusions', '**/*.xml'
            }
          }
        }
        sonarlint {
          properties {
            property 'sonar.host.url', 'https://sonar.example.com'
            property 'sonar.token', 'secretToken'
            properties(['sonar.projectKey': 'key', 'sonar.projectName': "$lateName"])
            properties['sonar.tests'] += sourceSets.integTest.allSource.srcDirs
          }
          reporter = 'teamcity'
          outputFile = layout.projectDirectory.file('reports/report.txt')
          failOn = 'major'
          trustServerCertificate = true
        }
        // The block is evaluated later
        ext.lateName = 'name'
        """);
    for (var path : List.of("src/test/java", "src/integTest/java", "a/src", "b/src", "skipped/src")) {
      Files.createDirectories(directory.resolve(path));
    }
    var result = run();
    assertTrue(result.getOutput().contains("Property sonar.exclusions of project ':b' is ignored"), result.getOutput());
    assertFalse(result.getOutput().contains(TOKEN), result.getOutput());

    var reportFile = directory.resolve("reports/report.txt");
    var report = readReport(reportFile);
    var arguments = report.getProperty(TestCli.ARGUMENTS);
    assertTrue(arguments.startsWith("--reporter=teamcity --output=" + reportFile.toRealPath() + " --fail-on=major --trust-server-certificate "), arguments);
    assertEquals(HOST_URL, report.getProperty(PropertyNames.HOST_URL));
    assertEquals("key", report.getProperty(PropertyNames.PROJECT_KEY));
    assertEquals("name", report.getProperty(PropertyNames.PROJECT_NAME));
    assertFalse(report.containsKey(PropertyNames.TOKEN));
    assertEquals(TOKEN, report.getProperty(TestCli.ENVIRONMENT_PREFIX + TOKEN_VARIABLE));
    assertPaths(report, PropertyNames.SOURCES, "a/src", "b/src");
    assertPaths(report, PropertyNames.TESTS, "src/test/java", "src/integTest/java");
  }

  @Test
  void runWithPrecedence() throws IOException {
    write("build.gradle", JAVA_BUILD + """
        sonarlint {
          properties {
            property 'sonar.build', 'build'
            property 'sonar.environment', 'build'
            property 'sonar.system', 'build'
          }
        }
        """);
    write("sonar-project.properties", """
        sonar.host.url=https://sonar.example.com
        sonar.token=fileToken
        sonar.sources=src
        sonar.file=file
        sonar.build=file
        sonar.environment=file
        sonar.system=file
        """);
    write("src/a.js", "");
    environment.putAll(Map.of("SONAR_ENVIRONMENT", "environment", "SONAR_SYSTEM", "environment"));
    run("-Dsonar.system=system");
    var report = readReport();
    assertEquals("file", report.getProperty("sonar.file"));
    assertEquals("build", report.getProperty("sonar.build"));
    // The tool prefers the environment variable
    assertEquals("environment", report.getProperty(TestCli.ENVIRONMENT_PREFIX + "SONAR_ENVIRONMENT"));
    assertEquals("system", report.getProperty("sonar.system"));
    assertNull(report.getProperty(TestCli.ENVIRONMENT_PREFIX + "SONAR_SYSTEM"));
    assertPaths(report, PropertyNames.SOURCES, "src");
    assertEquals("fileToken", report.getProperty(TestCli.ENVIRONMENT_PREFIX + TOKEN_VARIABLE));

    environment.put(TOKEN_VARIABLE, "environmentToken");
    run();
    assertEquals("environmentToken", readReport().getProperty(TestCli.ENVIRONMENT_PREFIX + TOKEN_VARIABLE));

    run("-Dsonar.token=systemToken");
    report = readReport();
    assertEquals("systemToken", report.getProperty(TestCli.ENVIRONMENT_PREFIX + TOKEN_VARIABLE));
    assertFalse(report.containsKey(PropertyNames.TOKEN));
  }

  @Test
  void runWithMissingProperties() throws IOException {
    write("build.gradle", JAVA_BUILD);
    write("src/main/java/Main.java", "class Main {}");
    var withoutToken = runAndFail();
    assertTrue(withoutToken.contains("Missing properties for the server https://sonarcloud.io: sonar.token, sonar.organization."), withoutToken);
    assertTrue(withoutToken.contains("(SONAR_TOKEN, SONAR_ORGANIZATION)"), withoutToken);

    // CI servers often set an empty variable, when a secret is missing
    environment.put(TOKEN_VARIABLE, "");
    var withEmptyToken = runAndFail();
    assertTrue(withEmptyToken.contains("Missing properties for the server https://sonarcloud.io: sonar.token, sonar.organization."), withEmptyToken);

    // The token of another server must not be sent to SonarCloud
    environment.put(TOKEN_VARIABLE, TOKEN);
    var withoutOrganization = runAndFail();
    assertTrue(withoutOrganization.contains("Missing properties for the server https://sonarcloud.io: sonar.organization."), withoutOrganization);
    assertFalse(Files.exists(getReportFile()));

    environment.put("SONAR_ORGANIZATION", "organization");
    run();
    assertEquals("https://sonarcloud.io", readReport().getProperty(PropertyNames.HOST_URL));
  }

  @Test
  void runWithFailure() throws IOException {
    write("build.gradle", JAVA_BUILD + "sonarlint.failOn = 'major'");
    write("src/main/java/Main.java", "class Main {}");
    environment.putAll(Map.of(TOKEN_VARIABLE, TOKEN, HOST_URL_VARIABLE, HOST_URL, TestCli.EXIT_CODE_VARIABLE, "2"));
    var issues = runAndFail();
    assertTrue(issues.contains("SonarLint found issues with severity major or higher. See the report at " + getReportFile()), issues);

    environment.put(TestCli.EXIT_CODE_VARIABLE, "1");
    var error = runAndFail();
    assertTrue(error.contains("SonarLint failed with exit code 1"), error);
  }

  @Test
  void runInTeamCity() throws IOException {
    write("build.gradle", JAVA_BUILD);
    write("src/main/java/Main.java", "class Main {}");
    environment.putAll(Map.of(TOKEN_VARIABLE, TOKEN, HOST_URL_VARIABLE, HOST_URL, "TEAMCITY_VERSION", "2026.1"));
    var output = run().getOutput();
    assertTrue(output.contains("##teamcity[inspection]"), output);
    assertFalse(Files.exists(getReportFile()));
  }

  @Test
  void runWithoutMainSources() throws IOException {
    write("build.gradle", JAVA_BUILD);
    environment.putAll(Map.of(TOKEN_VARIABLE, TOKEN, HOST_URL_VARIABLE, HOST_URL));
    // The tool would analyze the whole project directory
    assertEquals(TaskOutcome.SKIPPED, run().task(TASK).getOutcome());

    write("src/test/java/MainTest.java", "class MainTest {}");
    assertEquals(TaskOutcome.SUCCESS, run().task(TASK).getOutcome());
    var report = readReport();
    assertPaths(report, PropertyNames.SOURCES, "build/tmp/sonarlint/empty");
    assertPaths(report, PropertyNames.TESTS, "src/test/java");
  }

  @Test
  void runWithSkippedRoot() throws IOException {
    write("build.gradle", JAVA_BUILD + "sonarlint.skipProject = true");
    write("src/main/java/Main.java", "class Main {}");
    assertEquals(TaskOutcome.SKIPPED, run("-Dsonar.sources=src").task(TASK).getOutcome());
  }

  @Test
  void runWithKotlinDsl() throws IOException {
    Files.delete(directory.resolve("settings.gradle"));
    write("settings.gradle.kts", "rootProject.name = \"root\"");
    write("build.gradle.kts", """
        plugins {
          id("io.github.pavel-zeman.sonarlint")
        }
        sonarlint {
          properties {
            property("sonar.host.url", "https://sonar.example.com")
          }
          isSkipProject = false
          failOn = "blocker"
        }
        """);
    write(".github/workflows/build.yml", "");
    environment.put(TOKEN_VARIABLE, TOKEN);
    run();
    var report = readReport();
    assertEquals(HOST_URL, report.getProperty(PropertyNames.HOST_URL));
    assertTrue(report.getProperty(TestCli.ARGUMENTS).contains(" --fail-on=blocker "));
    assertPaths(report, PropertyNames.SOURCES, ".github", "build.gradle.kts", "settings.gradle.kts");
  }

  @Test
  @EnabledIfSystemProperty(named = "cliJar", matches = ".+")
  void runRealTool() throws IOException {
    write("build.gradle", JAVA_BUILD + """
        sonarlint {
          failOn = 'major'
          trustServerCertificate = true
        }
        """);
    write("src/main/java/Main.java", "class Main {}");
    // There is no server, but the tool must accept the arguments and the properties before it tries to connect
    var hostUrl = "http://localhost:1";
    environment.putAll(Map.of(TOKEN_VARIABLE, TOKEN, HOST_URL_VARIABLE, hostUrl));
    var cliJar = System.getProperty("cliJar");
    if (cliJar.equals("released")) {
      // The plugin downloads the released file
      environment.remove(JarProvider.JAR_VARIABLE);
    } else {
      environment.put(JarProvider.JAR_VARIABLE, cliJar);
    }
    var output = runAndFail();
    assertTrue(output.contains("Error when connecting to " + hostUrl), output);
  }

  private void write(String path, String content) throws IOException {
    var file = directory.resolve(path);
    Files.createDirectories(file.getParent());
    Files.writeString(file, content);
  }

  private GradleRunner createRunner(String... arguments) {
    var allArguments = new ArrayList<>(List.of(SonarLintPlugin.NAME, "--configuration-cache", "--warning-mode=fail", "--stacktrace"));
    allArguments.addAll(List.of(arguments));
    var runner = GradleRunner.create().withProjectDir(directory.toFile()).withPluginClasspath().withEnvironment(environment).withArguments(allArguments);
    return Files.isDirectory(Path.of(gradleVersion)) ? runner.withGradleInstallation(new File(gradleVersion)) : runner.withGradleVersion(gradleVersion);
  }

  private BuildResult run(String... arguments) {
    return createRunner(arguments).build();
  }

  private String runAndFail() {
    return createRunner().buildAndFail().getOutput();
  }

  private Path getReportFile() throws IOException {
    // Gradle uses the real path, which can be different, e.g. on macOS
    return directory.toRealPath().resolve("build/reports/sonarlint/report.json");
  }

  private Properties readReport() throws IOException {
    return readReport(getReportFile());
  }

  private Properties readReport(Path file) throws IOException {
    var report = new Properties();
    try (var input = Files.newInputStream(file)) {
      report.load(input);
    }
    return report;
  }

  private void assertPaths(Properties report, String name, String... expectedPaths) throws IOException {
    var root = directory.toRealPath();
    // The order of the libraries depends on Gradle
    assertEquals(Stream.of(expectedPaths).map(path -> root.resolve(path).toString()).sorted().toList(), Stream.of(report.getProperty(name).split(",")).sorted().toList());
  }
}
