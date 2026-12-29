package cz.pavelzeman.sonarlint;

import cz.pavelzeman.sonarlint.reporter.ReporterType;
import java.util.Arrays;
import java.util.Map;
import org.sonarsource.sonarlint.core.rpc.protocol.common.IssueSeverity;

/**
 * Parsed command line arguments.
 *
 * @param configurationFile path to the properties file
 * @param reporterType type of the reporter used to output the issues
 * @param outputFile path to the file to write the report to or {@code null} to use the standard output
 * @param failOnSeverity minimum severity of an issue causing the tool to fail or {@code null}, if the issues do not influence the result of the tool
 * @param trustServerCertificate whether to accept a server certificate, which is not trusted
 */
public record CommandLineArguments(String configurationFile, ReporterType reporterType, String outputFile, IssueSeverity failOnSeverity, boolean trustServerCertificate) {

  public static final String REPORTER_OPTION = "--reporter=";

  public static final String OUTPUT_OPTION = "--output=";

  public static final String FAIL_ON_OPTION = "--fail-on=";

  public static final String TRUST_SERVER_CERTIFICATE_OPTION = "--trust-server-certificate";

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
    String outputFile = null;
    IssueSeverity failOnSeverity = null;
    var trustServerCertificate = false;
    for (var arg : args) {
      if (arg.startsWith(REPORTER_OPTION)) {
        reporterType = ReporterType.getByName(arg.substring(REPORTER_OPTION.length()));
      } else if (arg.startsWith(OUTPUT_OPTION)) {
        outputFile = arg.substring(OUTPUT_OPTION.length());
        if (outputFile.isEmpty()) {
          throw new IllegalArgumentException("Missing path to output file");
        }
      } else if (arg.startsWith(FAIL_ON_OPTION)) {
        failOnSeverity = getSeverityByName(arg.substring(FAIL_ON_OPTION.length()));
      } else if (arg.equals(TRUST_SERVER_CERTIFICATE_OPTION)) {
        trustServerCertificate = true;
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
    return new CommandLineArguments(configurationFile, reporterType, outputFile, failOnSeverity, trustServerCertificate);
  }

  /**
   * Returns severity with given name. Throws exception, if the name is invalid.
   *
   * @param name case-insensitive severity name
   * @return Severity.
   */
  private static IssueSeverity getSeverityByName(String name) {
    return Arrays.stream(IssueSeverity.values())
        .filter(severity -> severity.name().equalsIgnoreCase(name))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("Invalid severity: " + name));
  }
}
