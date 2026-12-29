package cz.pavelzeman.sonarlint.gradle;

import java.util.List;

/**
 * Names of the analysis properties processed by the plugin.
 */
public class PropertyNames {

  public static final String PREFIX = "sonar.";

  public static final String HOST_URL = "sonar.host.url";
  public static final String TOKEN = "sonar.token";
  public static final String ORGANIZATION = "sonar.organization";
  public static final String PROJECT_KEY = "sonar.projectKey";
  public static final String PROJECT_NAME = "sonar.projectName";
  public static final String PROJECT_DESCRIPTION = "sonar.projectDescription";
  public static final String PROJECT_VERSION = "sonar.projectVersion";
  public static final String PROJECT_BASE_DIR = "sonar.projectBaseDir";
  public static final String SOURCES = "sonar.sources";
  public static final String TESTS = "sonar.tests";
  public static final String SOURCE_ENCODING = "sonar.sourceEncoding";
  public static final String JAVA_SOURCE = "sonar.java.source";
  public static final String JAVA_TARGET = "sonar.java.target";
  public static final String JAVA_JDK_HOME = "sonar.java.jdkHome";
  public static final String JAVA_ENABLE_PREVIEW = "sonar.java.enablePreview";
  public static final String JAVA_BINARIES = "sonar.java.binaries";
  public static final String JAVA_LIBRARIES = "sonar.java.libraries";
  public static final String JAVA_TEST_BINARIES = "sonar.java.test.binaries";
  public static final String JAVA_TEST_LIBRARIES = "sonar.java.test.libraries";
  public static final String GROOVY_BINARIES = "sonar.groovy.binaries";

  /**
   * Properties with a list of paths. The lists of all analyzed projects are merged.
   */
  public static final List<String> PATHS = List.of(SOURCES, TESTS, JAVA_BINARIES, JAVA_LIBRARIES, JAVA_TEST_BINARIES, JAVA_TEST_LIBRARIES, GROOVY_BINARIES);

  /**
   * Properties describing the Java compiler. They belong together, so they are always taken from a single project.
   */
  public static final List<String> JAVA_COMPILER = List.of(JAVA_SOURCE, JAVA_TARGET, JAVA_JDK_HOME, JAVA_ENABLE_PREVIEW);

  private PropertyNames() {
    // Private constructor to prevent class instantiation
  }
}
