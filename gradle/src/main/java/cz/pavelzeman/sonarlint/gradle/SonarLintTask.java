package cz.pavelzeman.sonarlint.gradle;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.inject.Inject;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileCollection;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;
import org.gradle.jvm.toolchain.JavaLauncher;
import org.gradle.process.ExecOperations;

/**
 * Runs the tool in a separate process.
 *
 * <p>Environment variables and system properties are processed only when the task runs, so they are not stored in the configuration cache.</p>
 */
@UntrackedTask(because = "The result depends on the configuration on the server")
public abstract class SonarLintTask extends DefaultTask {

  /**
   * Exit code of the tool, when the analysis was successful, but there are issues with the severity configured by {@link #getFailOn()} or a higher one.
   */
  private static final int EXIT_CODE_ISSUES = 2;

  /**
   * URLs of SonarCloud, which requires an organization.
   */
  private static final List<String> SONAR_CLOUD_URLS = List.of("https://sonarcloud.io", "https://sonarqube.us");

  /**
   * Creates an instance, which is skipped, when there is nothing to analyze.
   */
  @SuppressWarnings({"this-escape", "java:S5993"}) // The condition is evaluated only after the whole task graph is configured, the constructor is required to be public
  public SonarLintTask() {
    onlyIf("there are source files", task -> ((SonarLintTask) task).hasSources());
  }

  /**
   * Returns the values of the analysis properties, which are not a list of paths.
   *
   * @return property values indexed by the property names
   */
  @Input
  public abstract MapProperty<String, String> getPropertyValues();

  /**
   * Returns the analysis properties with a list of paths.
   *
   * @return absolute paths indexed by the property names
   */
  @Input
  public abstract MapProperty<String, List<String>> getPaths();

  /**
   * Returns the paths, which are ignored, if they do not exist.
   *
   * @return absolute paths
   */
  @Input
  public abstract SetProperty<String> getOptionalPaths();

  /**
   * Returns the authentication token configured in the build. It is secret, so it is not a task input.
   *
   * @return token
   */
  @Internal
  public abstract Property<String> getToken();

  @Classpath
  public abstract ConfigurableFileCollection getClassDirectories();

  @Classpath
  public abstract ConfigurableFileCollection getMainLibraries();

  @Classpath
  public abstract ConfigurableFileCollection getTestLibraries();

  @Input
  public abstract Property<String> getReporter();

  @OutputFile
  @Optional
  public abstract RegularFileProperty getOutputFile();

  @Input
  @Optional
  public abstract Property<String> getFailOn();

  @Input
  public abstract Property<Boolean> getTrustServerCertificate();

  @Nested
  public abstract Property<JavaLauncher> getJavaLauncher();

  @Internal
  public abstract DirectoryProperty getProjectDirectory();

  @Internal
  public abstract Property<Boolean> getOffline();

  @Inject
  protected abstract ExecOperations getExecOperations();

  /**
   * Runs the analysis.
   *
   * @throws IOException when a file cannot be created or deleted
   */
  @TaskAction
  public void analyze() throws IOException {
    var systemProperties = getSonarSystemProperties();
    var environment = createEnvironment(systemProperties);
    var properties = createProperties(systemProperties);
    checkRequiredProperties(properties, environment);
    var jar = getJar();
    prepareOutputFile();
    var propertiesFile = getTemporaryDir().toPath().resolve(PropertyComputer.PROPERTIES_FILE);
    try {
      writeProperties(properties, propertiesFile);
      checkExitCode(run(createArguments(jar, propertiesFile), environment));
    } finally {
      Files.deleteIfExists(propertiesFile);
    }
  }

  private Map<String, String> getSonarSystemProperties() {
    var properties = System.getProperties();
    return properties.stringPropertyNames().stream().filter(name -> name.startsWith(PropertyNames.PREFIX)).collect(Collectors.toMap(name -> name, properties::getProperty));
  }

  /**
   * Creates environment variables of the tool. The tool prefers an environment variable to the properties file, so the variables overridden by system properties are removed.
   */
  private Map<String, String> createEnvironment(Map<String, String> systemProperties) {
    var environment = new HashMap<>(System.getenv());
    systemProperties.keySet().forEach(name -> environment.remove(EnvironmentVariables.getName(name)));
    // The token is not written to the properties file
    var token = systemProperties.getOrDefault(PropertyNames.TOKEN, getToken().getOrNull());
    if (token != null) {
      environment.putIfAbsent(EnvironmentVariables.getName(PropertyNames.TOKEN), token);
    }
    return environment;
  }

  private Map<String, String> createProperties(Map<String, String> systemProperties) throws IOException {
    var properties = new HashMap<>(getPropertyValues().get());
    for (var name : PropertyNames.PATHS) {
      putPaths(properties, name, listExistingPaths(name));
    }
    if (!properties.containsKey(PropertyNames.SOURCES)) {
      // Without this property, the tool would analyze the whole project directory
      properties.put(PropertyNames.SOURCES, Files.createDirectories(getTemporaryDir().toPath().resolve("empty")).toString());
    }
    properties.putAll(systemProperties);
    properties.remove(PropertyNames.TOKEN);
    return properties;
  }

  private void putPaths(Map<String, String> properties, String name, List<String> paths) {
    if (!paths.isEmpty()) {
      properties.put(name, String.join(",", paths));
    }
  }

  private List<String> listExistingPaths(String name) {
    var optionalPaths = getOptionalPaths().get();
    var paths = getPaths().get().get(name).stream().filter(path -> !optionalPaths.contains(path) || new File(path).exists());
    return Stream.concat(paths, listLibraries(name)).distinct().toList();
  }

  private Stream<String> listLibraries(String name) {
    return switch (name) {
      case PropertyNames.JAVA_LIBRARIES -> listFiles(getMainLibraries());
      case PropertyNames.JAVA_TEST_LIBRARIES -> listFiles(getTestLibraries());
      default -> Stream.empty();
    };
  }

  private Stream<String> listFiles(FileCollection files) {
    return files.getFiles().stream().filter(File::exists).map(File::getPath);
  }

  private boolean hasSources() {
    var systemProperties = getSonarSystemProperties();
    // There are no properties, if all projects are skipped
    return !getPropertyValues().get().isEmpty() && Stream.of(PropertyNames.SOURCES, PropertyNames.TESTS).anyMatch(name ->
        systemProperties.containsKey(name) || System.getenv(EnvironmentVariables.getName(name)) != null || !listExistingPaths(name).isEmpty()
    );
  }

  /**
   * Checks the properties without a default value. This prevents sending the token to SonarCloud, which is the default server, if the user forgets to configure another server.
   */
  private void checkRequiredProperties(Map<String, String> properties, Map<String, String> environment) {
    var missingNames = new ArrayList<String>();
    if (isMissing(environment.get(EnvironmentVariables.getName(PropertyNames.TOKEN)))) {
      missingNames.add(PropertyNames.TOKEN);
    }
    var hostUrl = getValue(PropertyNames.HOST_URL, properties, environment);
    if (SONAR_CLOUD_URLS.stream().anyMatch(hostUrl::startsWith) && isMissing(getValue(PropertyNames.ORGANIZATION, properties, environment))) {
      missingNames.add(PropertyNames.ORGANIZATION);
    }
    if (!missingNames.isEmpty()) {
      var variables = missingNames.stream().map(EnvironmentVariables::getName).collect(Collectors.joining(", "));
      throw new GradleException(
          "Missing properties for the server " + hostUrl + ": " + String.join(", ", missingNames) + ". Set them in " + PropertyComputer.PROPERTIES_FILE
              + ", in the sonarlint block of the build script, by environment variables (" + variables + ") or by system properties. To use another server, set "
              + PropertyNames.HOST_URL + "."
      );
    }
  }

  private boolean isMissing(String value) {
    return value == null || value.isBlank();
  }

  private String getValue(String name, Map<String, String> properties, Map<String, String> environment) {
    return environment.getOrDefault(EnvironmentVariables.getName(name), properties.get(name));
  }

  private Path getJar() {
    var environment = System.getenv();
    var jar = environment.get(JarProvider.JAR_VARIABLE);
    var baseUrl = environment.getOrDefault(JarProvider.BASE_URL_VARIABLE, JarProvider.DEFAULT_BASE_URL);
    // An explicitly configured file is used as it is, e.g. during development or without network access
    return jar == null ? new JarProvider(Release.load(), Path.of(System.getProperty("user.home")), baseUrl, getOffline().get()).getJar() : Path.of(jar);
  }

  /**
   * Deletes the report from the previous run and creates the parent directory. The tool does neither of it.
   */
  private void prepareOutputFile() throws IOException {
    if (getOutputFile().isPresent()) {
      var file = getOutputFile().get().getAsFile().toPath();
      Files.deleteIfExists(file);
      Files.createDirectories(file.getParent());
    }
  }

  private void writeProperties(Map<String, String> values, Path file) throws IOException {
    var properties = new Properties();
    properties.putAll(values);
    // The stream escapes characters, which are not in ISO-8859-1. The tool expects this format.
    try (var output = Files.newOutputStream(file)) {
      properties.store(output, null);
    }
  }

  private List<String> createArguments(Path jar, Path propertiesFile) {
    var arguments = new ArrayList<>(List.of("-jar", jar.toString(), "--reporter=" + getReporter().get()));
    if (getOutputFile().isPresent()) {
      arguments.add("--output=" + getOutputFile().get());
    }
    if (getFailOn().isPresent()) {
      arguments.add("--fail-on=" + getFailOn().get());
    }
    if (Boolean.TRUE.equals(getTrustServerCertificate().get())) {
      arguments.add("--trust-server-certificate");
    }
    arguments.add(propertiesFile.toString());
    return arguments;
  }

  private int run(List<String> arguments, Map<String, String> environment) {
    return getExecOperations().exec(spec -> {
      spec.executable(getJavaLauncher().get().getExecutablePath());
      spec.args(arguments);
      spec.setEnvironment(environment);
      spec.setWorkingDir(getProjectDirectory());
      spec.setIgnoreExitValue(true);
    }).getExitValue();
  }

  private void checkExitCode(int exitCode) {
    if (exitCode == EXIT_CODE_ISSUES) {
      var report = getOutputFile().isPresent() ? " See the report at " + getOutputFile().get() + "." : "";
      throw new GradleException("SonarLint found issues with severity " + getFailOn().get() + " or higher." + report);
    } else if (exitCode != 0) {
      throw new GradleException("SonarLint failed with exit code " + exitCode + ". See the log above.");
    }
  }
}
