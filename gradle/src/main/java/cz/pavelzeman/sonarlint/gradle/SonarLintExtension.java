package cz.pavelzeman.sonarlint.gradle;

import java.util.ArrayList;
import java.util.List;
import org.gradle.api.Action;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;

/**
 * Configuration of the analysis in a build script.
 *
 * <p>The extension is added to the project with the plugin and to all its subprojects. {@link #properties(Action)} and {@link #setSkipProject(boolean)} are used in all of
 * them, the other options are used only in the project with the plugin, because there is only one analysis.</p>
 */
public abstract class SonarLintExtension {

  private final List<Action<? super SonarLintProperties>> propertiesActions = new ArrayList<>();

  private boolean skipProject;

  /**
   * Returns the type of the report ({@code json} or {@code teamcity}).
   *
   * @return type of the report
   */
  public abstract Property<String> getReporter();

  /**
   * Returns the file, which the report is written to. If it is not set, the report is written to the standard output.
   *
   * @return output file
   */
  public abstract RegularFileProperty getOutputFile();

  /**
   * Returns the minimum severity of an issue, which fails the build. If it is not set, the issues do not influence the build.
   *
   * @return one of {@code info}, {@code minor}, {@code major}, {@code critical}, {@code blocker}
   */
  public abstract Property<String> getFailOn();

  /**
   * Returns whether to accept a server certificate, which is not trusted.
   *
   * @return whether to accept any server certificate
   */
  public abstract Property<Boolean> getTrustServerCertificate();

  /**
   * Adds an action configuring the analysis properties. It is executed just before the analysis, so it can use values set later in the build script.
   *
   * @param action action configuring the properties
   */
  public void properties(Action<? super SonarLintProperties> action) {
    propertiesActions.add(action);
  }

  /**
   * Executes all actions configuring the analysis properties.
   *
   * @param properties properties to configure
   */
  public void configureProperties(SonarLintProperties properties) {
    propertiesActions.forEach(action -> action.execute(properties));
  }

  public boolean isSkipProject() {
    return skipProject;
  }

  /**
   * Sets whether to exclude the project and all its subprojects from the analysis.
   *
   * @param skipProject whether to exclude the project
   */
  public void setSkipProject(boolean skipProject) {
    this.skipProject = skipProject;
  }
}
