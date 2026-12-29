package cz.pavelzeman.sonarlint.gradle;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Properties;

/**
 * Release of the tool used by this version of the plugin.
 *
 * @param version version of the tool, which is always the same as the version of the plugin
 * @param sha256 checksum of the JAR file
 */
public record Release(String version, String sha256) {

  /**
   * Loads the release from the resource created by the build of the plugin.
   *
   * @return current release
   */
  public static Release load() {
    try (var input = Release.class.getResourceAsStream("release.properties")) {
      var properties = new Properties();
      properties.load(input);
      return new Release(properties.getProperty("version"), properties.getProperty("sha256"));
    } catch (IOException e) {
      throw new UncheckedIOException("Error when reading release.properties", e);
    }
  }
}
