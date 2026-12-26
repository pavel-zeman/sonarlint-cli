package cz.pavelzeman.sonarlint;

import cz.pavelzeman.sonarlint.reporter.ReporterType;
import java.util.Map;

/**
 * Parsed command line arguments.
 *
 * @param configurationFile path to the properties file
 * @param reporterType type of the reporter used to output the issues
 */
public record CommandLineArguments(String configurationFile, ReporterType reporterType) {

  public static final String REPORTER_OPTION = "--reporter=";

  /** Environment variable, which TeamCity sets for each build. */
  public static final String TEAMCITY_VERSION = "TEAMCITY_VERSION";

  /**
   * Parses command line arguments. Throws {@link IllegalArgumentException}, if the arguments are invalid.
   *
   * @param environment environment variables used to detect the default reporter
   * @param args command line arguments
   * @return Parsed arguments.
   */
  public static CommandLineArguments parse(Map<String, String> environment, String... args) {
    String configurationFile = null;
    var reporterType = environment.containsKey(TEAMCITY_VERSION) ? ReporterType.TEAMCITY : ReporterType.JSON;
    for (var arg : args) {
      if (arg.startsWith(REPORTER_OPTION)) {
        reporterType = ReporterType.getByName(arg.substring(REPORTER_OPTION.length()));
      } else if (arg.startsWith("--")) {
        throw new IllegalArgumentException("Invalid option: " + arg);
      } else if (configurationFile == null) {
        configurationFile = arg;
      } else {
        throw new IllegalArgumentException("Unexpected argument: " + arg);
      }
    }
    if (configurationFile == null) {
      throw new IllegalArgumentException("Missing path to properties file");
    }
    return new CommandLineArguments(configurationFile, reporterType);
  }
}
