package cz.pavelzeman.sonarlint;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.sonarsource.sonarlint.core.commons.log.LogOutput.Level;
import org.springframework.util.StringUtils;

/**
 * Configuration properties. For more information about each property, see
 * <a href="https://docs.sonarsource.com/sonarqube/latest/analyzing-source-code/analysis-parameters/">SonarQube documentation</a>.
 *
 * @param host SonarQube server URL
 * @param token authentication token
 * @param organization organization key (for SonarCloud only)
 * @param projectKey project key
 * @param sources directories with source files
 * @param tests directories with test files
 * @param projectBaseDir project base directory
 * @param logLevel log level
 * @param otherProperties all other properties indexed by their full names, which are passed to the analyzers
 */
@SuppressWarnings("java:S6218") // No need to override equals and hashCode, because this is just a "POJO" and is not used in any hash-like structures
public record Configuration(String host, String token, String organization, String projectKey, String[] sources, String[] tests, String projectBaseDir, Level logLevel,
                            Map<String, String> otherProperties) {

  private static final String PROPERTY_PREFIX = "sonar.";

  private static final String ENVIRONMENT_VARIABLE_PREFIX = "SONAR_";

  /**
   * Creates configuration object from given properties.
   *
   * @param properties properties to create configuration from
   */
  public static Configuration create(Properties properties) {
    // Use current working directory as default base
    var projectBaseDir = getAbsolutePath(getProperty(properties, PropertyNames.PROJECT_BASE_DIR, false));
    if (projectBaseDir == null) {
      projectBaseDir = Paths.get("").toAbsolutePath().toString();
    }

    // Use base directory as default source directory
    var sourceDirs = parseSources(getProperty(properties, PropertyNames.SOURCES, false));
    if (sourceDirs == null) {
      sourceDirs = new String[]{"."};
    }

    var logLevelString = getProperty(properties, PropertyNames.LOG_LEVEL, false);
    // Use INFO as default log level
    var logLevel = logLevelString == null ? Level.INFO : stringToLevel(logLevelString);

    return new Configuration(
        getProperty(properties, PropertyNames.HOST, true),
        getProperty(properties, PropertyNames.TOKEN, true),
        getProperty(properties, PropertyNames.ORGANIZATION, false),
        getProperty(properties, PropertyNames.PROJECT_KEY, true),
        sourceDirs,
        parseSources(getProperty(properties, PropertyNames.TESTS, false)),
        projectBaseDir,
        logLevel,
        getOtherProperties(properties)
    );
  }

  /**
   * Converts string representation of log level to {@link Level}. Throws exception, if the log level is invalid.
   * @param logLevelString string to convert
   * @return Converted log level.
   */
  private static Level stringToLevel(String logLevelString) {
    try {
      return Level.valueOf(logLevelString.toUpperCase());
    } catch (IllegalArgumentException e) {
      throw new IllegalArgumentException("Invalid log level: " + logLevelString, e);
    }
  }

  /**
   * Converts property key as used in properties file to environment variable name.
   *
   * @param property property key
   * @return Corresponding environment variable name.
   */
  private static String propertyKeyToEnvironmentVariable(String property) {
    return property.toUpperCase(Locale.ROOT).replace('.', '_');
  }


  /**
   * Gets property value from system properties, environment variables, or given properties (in this order).
   *
   * @param properties properties file
   * @param property property name (without "sonar." prefix)
   * @param required true, if required (exception is thrown if property is missing)
   * @return Property value.
   */
  private static String getProperty(Properties properties, String property, boolean required) {
    var key = PROPERTY_PREFIX + property;
    var value = System.getProperty(key);
    if (value == null) {
      value = System.getenv(propertyKeyToEnvironmentVariable(key));
      if (value == null) {
        value = properties.getProperty(key);
        if (!StringUtils.hasText(value)) {
          value = null;
        }
      }
    }
    if (required && value == null) {
      throw new IllegalArgumentException("Missing value of " + key + " property");
    }
    return value;
  }

  /**
   * Gets all properties, which are not processed by this tool, from system properties, environment variables and given properties. The precedence is the same as in {@link #getProperty}.
   *
   * @param properties properties file
   * @return Property values indexed by full property names.
   */
  private static Map<String, String> getOtherProperties(Properties properties) {
    var names = Stream.of(properties, System.getProperties())
        .flatMap(source -> source.stringPropertyNames().stream())
        .filter(key -> key.startsWith(PROPERTY_PREFIX))
        .map(key -> key.substring(PROPERTY_PREFIX.length()))
        .collect(Collectors.toCollection(HashSet::new));
    names.addAll(PropertyNames.NOT_PASSED_TO_ANALYZERS);
    // An environment variable does not preserve the case of the property name, so the name is derived from it only if the property is not known from another source
    var knownVariables = names.stream().map(name -> propertyKeyToEnvironmentVariable(PROPERTY_PREFIX + name)).collect(Collectors.toSet());
    System.getenv().keySet().stream()
        .filter(variable -> variable.startsWith(ENVIRONMENT_VARIABLE_PREFIX) && !knownVariables.contains(variable))
        .map(variable -> variable.substring(ENVIRONMENT_VARIABLE_PREFIX.length()).toLowerCase(Locale.ROOT).replace('_', '.'))
        .forEach(names::add);
    names.removeAll(PropertyNames.NOT_PASSED_TO_ANALYZERS);

    var result = new HashMap<String, String>();
    for (var name : names) {
      var value = getProperty(properties, name, false);
      if (value != null) {
        result.put(PROPERTY_PREFIX + name, value);
      }
    }
    return Map.copyOf(result);
  }

  private static String getAbsolutePath(String path) {
    return path == null ? null : Path.of(path).toAbsolutePath().toString();
  }

  private static String[] parseSources(String sources) {
    return sources == null ? null : Arrays.stream(sources.split(",")).map(String::trim).toArray(String[]::new);
  }

  /**
   * Names of configuration properties corresponding to configuration properties in the {@link Configuration} class.
   */
  private static class PropertyNames {

    public static final String HOST = "host.url";
    public static final String TOKEN = "token";
    public static final String PROJECT_KEY = "projectKey";
    public static final String SOURCES = "sources";
    public static final String TESTS = "tests";
    public static final String PROJECT_BASE_DIR = "projectBaseDir";
    public static final String LOG_LEVEL = "log.level";
    public static final String ORGANIZATION = "organization";

    /** Properties processed by this tool and credentials (including the deprecated ones), which the analyzers do not need and which could be logged. */
    public static final Set<String> NOT_PASSED_TO_ANALYZERS = Set.of(HOST, TOKEN, PROJECT_KEY, SOURCES, TESTS, PROJECT_BASE_DIR, LOG_LEVEL, ORGANIZATION, "login", "password");
  }
}
