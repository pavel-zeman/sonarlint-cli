package cz.pavelzeman.sonarlint.reporter;

import cz.pavelzeman.sonarlint.Configuration;
import java.io.PrintStream;
import java.util.Arrays;
import org.sonarsource.sonarlint.core.repository.rules.RulesRepository;

/**
 * Type of the reporter, which can be selected on the command line.
 */
public enum ReporterType {
  JSON,
  TEAMCITY;

  /**
   * Returns reporter type with given name. Throws exception, if the name is invalid.
   *
   * @param name case-insensitive reporter name as used on the command line
   * @return Reporter type.
   */
  public static ReporterType getByName(String name) {
    return Arrays.stream(values())
        .filter(type -> type.name().equalsIgnoreCase(name))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("Invalid reporter: " + name));
  }

  /**
   * Creates reporter of this type.
   *
   * @param rulesRepository repository used to get details of the violated rules
   * @param configuration configuration
   * @param output stream to write the report to
   * @return New reporter.
   */
  public Reporter createReporter(RulesRepository rulesRepository, Configuration configuration, PrintStream output) {
    return switch (this) {
      case JSON -> new Json(rulesRepository, configuration, output);
      case TEAMCITY -> new TeamCity(rulesRepository, configuration, output);
    };
  }
}
