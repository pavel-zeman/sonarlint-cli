package cz.pavelzeman.sonarlint.gradle;

import java.util.Locale;

/**
 * Converts names of the analysis properties to names of environment variables.
 */
public class EnvironmentVariables {

  private EnvironmentVariables() {
    // Private constructor to prevent class instantiation
  }

  /**
   * Returns the name of the environment variable, which the tool uses for the given property.
   *
   * @param property property name, e.g. {@code sonar.host.url}
   * @return name of the variable, e.g. {@code SONAR_HOST_URL}
   */
  public static String getName(String property) {
    return property.toUpperCase(Locale.ROOT).replace('.', '_');
  }
}
