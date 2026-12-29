package cz.pavelzeman.sonarlint.gradle;

import javax.inject.Inject;
import org.gradle.api.JavaVersion;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.plugins.JavaBasePlugin;
import org.gradle.jvm.toolchain.JavaLanguageVersion;
import org.gradle.jvm.toolchain.JavaToolchainService;

/**
 * Adds the {@code sonarlint} task, which analyzes the project and all its subprojects, and the {@code sonarlint} extension, which configures it.
 */
public class SonarLintPlugin implements Plugin<Project> {

  /**
   * Name of the task and of the extension.
   */
  public static final String NAME = "sonarlint";

  private static final String JSON_REPORTER = "json";

  /**
   * Minimum version of Java, which is able to run the tool.
   */
  private static final int MIN_JAVA_VERSION = 21;

  private final JavaToolchainService toolchainService;

  /**
   * Creates an instance.
   *
   * @param toolchainService service used to find Java for the tool
   */
  @Inject
  public SonarLintPlugin(JavaToolchainService toolchainService) {
    this.toolchainService = toolchainService;
  }

  @Override
  public void apply(Project project) {
    // The extension already exists, if the plugin is applied also to a parent project, which analyzes this project
    if (project.getExtensions().findByName(NAME) == null) {
      project.getAllprojects().forEach(analyzedProject -> analyzedProject.getExtensions().create(NAME, SonarLintExtension.class));
      var extension = project.getExtensions().getByType(SonarLintExtension.class);
      setDefaultOptions(project, extension);
      registerTask(project, extension);
    }
  }

  private void setDefaultOptions(Project project, SonarLintExtension extension) {
    extension.getReporter().convention(project.getProviders().environmentVariable("TEAMCITY_VERSION").map(version -> "teamcity").orElse(JSON_REPORTER));
    var defaultOutputFile = project.getLayout().getBuildDirectory().file("reports/sonarlint/report.json");
    // TeamCity reads the messages from the build log, so its reporter has no default output file
    extension.getOutputFile().convention(extension.getReporter().flatMap(reporter -> JSON_REPORTER.equalsIgnoreCase(reporter) ? defaultOutputFile : null));
    extension.getTrustServerCertificate().convention(false);
  }

  private void registerTask(Project project, SonarLintExtension extension) {
    var buildService = project.getGradle().getSharedServices().registerIfAbsent(NAME, SonarLintBuildService.class, spec -> spec.getMaxParallelUsages().set(1));
    var computedProperties = project.getObjects().property(ComputedProperties.class);
    computedProperties.set(project.provider(() -> new PropertyComputer(project).compute()));
    // The properties are computed only once, although they are used by several properties of the task
    computedProperties.finalizeValueOnRead();
    project.getTasks().register(NAME, SonarLintTask.class, task -> {
      task.setGroup(JavaBasePlugin.VERIFICATION_GROUP);
      task.setDescription("Analyzes " + project + " and its subprojects with SonarLint.");
      task.usesService(buildService);
      task.getPropertyValues().set(computedProperties.map(ComputedProperties::values));
      task.getPaths().set(computedProperties.map(ComputedProperties::paths));
      task.getOptionalPaths().set(computedProperties.map(ComputedProperties::optionalPaths));
      task.getToken().set(computedProperties.map(ComputedProperties::token));
      task.getClassDirectories().from(computedProperties.map(ComputedProperties::classDirectories));
      task.getMainLibraries().from(computedProperties.map(ComputedProperties::mainLibraries));
      task.getTestLibraries().from(computedProperties.map(ComputedProperties::testLibraries));
      task.getReporter().set(extension.getReporter());
      task.getOutputFile().set(extension.getOutputFile());
      task.getFailOn().set(extension.getFailOn());
      task.getTrustServerCertificate().set(extension.getTrustServerCertificate());
      task.getProjectDirectory().set(project.getLayout().getProjectDirectory());
      task.getOffline().set(project.getGradle().getStartParameter().isOffline());
      // If Java running Gradle is new enough, it is used also for the tool
      var javaVersion = Math.max(MIN_JAVA_VERSION, Integer.parseInt(JavaVersion.current().getMajorVersion()));
      task.getJavaLauncher().convention(toolchainService.launcherFor(spec -> spec.getLanguageVersion().set(JavaLanguageVersion.of(javaVersion))));
    });
  }
}
