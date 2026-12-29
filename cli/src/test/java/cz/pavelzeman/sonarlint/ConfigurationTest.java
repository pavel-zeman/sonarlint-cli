package cz.pavelzeman.sonarlint;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.sonarsource.sonarlint.core.commons.log.LogOutput.Level;

/**
 * Tests the configuration read from properties. The precedence of environment variables is tested by {@link MainTest}, because they cannot be changed in a running process.
 */
class ConfigurationTest {

  private static final String HOST = "sonar.host.url";
  private static final String TOKEN = "sonar.token";
  private static final String PROJECT_KEY = "sonar.projectKey";
  private static final String ORGANIZATION = "sonar.organization";
  private static final String SOURCES = "sonar.sources";
  private static final String TESTS = "sonar.tests";
  private static final String PROJECT_BASE_DIR = "sonar.projectBaseDir";
  private static final String LOG_LEVEL = "sonar.log.level";

  private static final String JAVA_BINARIES = "sonar.java.binaries";

  private final Properties properties = new Properties();

  /** Contains the required properties only. */
  @BeforeEach
  void setUp() {
    properties.setProperty(HOST, "http://localhost");
    properties.setProperty(TOKEN, "token");
    properties.setProperty(PROJECT_KEY, "project");
  }

  @AfterEach
  void tearDown() {
    System.clearProperty(HOST);
    System.clearProperty(JAVA_BINARIES);
  }

  @Test
  void createWithDefaults() {
    var configuration = Configuration.create(properties);
    assertEquals(properties.getProperty(HOST), configuration.host());
    assertEquals(properties.getProperty(TOKEN), configuration.token());
    assertEquals(properties.getProperty(PROJECT_KEY), configuration.projectKey());
    assertNull(configuration.organization());
    assertArrayEquals(new String[] {"."}, configuration.sources());
    assertNull(configuration.tests());
    assertEquals(Path.of("").toAbsolutePath().toString(), configuration.projectBaseDir());
    assertEquals(Level.INFO, configuration.logLevel());
  }

  @Test
  void createWithAllProperties() {
    properties.setProperty(ORGANIZATION, "organization");
    properties.setProperty(SOURCES, "src, demo");
    properties.setProperty(TESTS, "test ,it");
    properties.setProperty(PROJECT_BASE_DIR, "base");
    var configuration = Configuration.create(properties);
    assertEquals(properties.getProperty(ORGANIZATION), configuration.organization());
    assertArrayEquals(new String[] {"src", "demo"}, configuration.sources());
    assertArrayEquals(new String[] {"test", "it"}, configuration.tests());
    assertEquals(Path.of(properties.getProperty(PROJECT_BASE_DIR)).toAbsolutePath().toString(), configuration.projectBaseDir());
  }

  @ParameterizedTest
  @EnumSource
  void createWithLogLevel(Level level) {
    properties.setProperty(LOG_LEVEL, level.name());
    assertEquals(level, Configuration.create(properties).logLevel());
    properties.setProperty(LOG_LEVEL, level.name().toLowerCase(Locale.ROOT));
    assertEquals(level, Configuration.create(properties).logLevel());
  }

  @Test
  void createWithInvalidLogLevel() {
    properties.setProperty(LOG_LEVEL, "verbose");
    var exception = assertThrows(IllegalArgumentException.class, () -> Configuration.create(properties));
    assertTrue(exception.getMessage().contains(properties.getProperty(LOG_LEVEL)));
    assertEquals(IllegalArgumentException.class, exception.getCause().getClass());
  }

  @ParameterizedTest
  @ValueSource(strings = {HOST, TOKEN, PROJECT_KEY})
  void createWithoutRequiredProperty(String key) {
    // A blank value is handled in the same way as a missing one
    properties.setProperty(key, " ");
    assertMissingProperty(key);
    properties.remove(key);
    assertMissingProperty(key);
  }

  @Test
  void createWithSystemProperty() {
    var host = "http://system";
    System.setProperty(HOST, host);
    assertEquals(host, Configuration.create(properties).host());
  }

  @Test
  void createWithOtherProperties() {
    properties.setProperty(JAVA_BINARIES, "file");
    properties.setProperty("sonar.customProperty", "custom");
    // Blank values, credentials and properties without the prefix are ignored
    properties.setProperty("sonar.java.libraries", " ");
    properties.setProperty("sonar.password", "password");
    properties.setProperty("other", "other");
    System.setProperty(JAVA_BINARIES, "system");
    assertEquals(Map.of(JAVA_BINARIES, "system", "sonar.customProperty", "custom"), Configuration.create(properties).otherProperties());
  }

  private void assertMissingProperty(String key) {
    var exception = assertThrows(IllegalArgumentException.class, () -> Configuration.create(properties));
    assertTrue(exception.getMessage().contains(key));
  }
}
