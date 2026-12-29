package cz.pavelzeman.sonarlint.gradle;

import java.util.Map;

/**
 * Analysis properties of a project, which are configured by the {@code properties} block. The methods are the same as in the SonarQube plugin.
 */
public class SonarLintProperties {

  private final Map<String, Object> properties;

  /**
   * Creates an instance, which modifies the given map.
   *
   * @param properties default values of the properties indexed by the property names
   */
  public SonarLintProperties(Map<String, Object> properties) {
    this.properties = properties;
  }

  /**
   * Sets a single property.
   *
   * @param key property name
   * @param value property value, a collection is converted to a comma-separated list
   */
  public void property(String key, Object value) {
    properties.put(key, value);
  }

  /**
   * Sets several properties.
   *
   * @param properties property values indexed by the property names
   */
  public void properties(Map<String, ?> properties) {
    this.properties.putAll(properties);
  }

  /**
   * Returns all properties including the default values. The map can be modified, e.g. to add a directory to {@code sonar.sources}.
   *
   * @return property values indexed by the property names
   */
  public Map<String, Object> getProperties() {
    return properties;
  }
}
