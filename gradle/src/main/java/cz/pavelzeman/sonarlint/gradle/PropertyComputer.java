package cz.pavelzeman.sonarlint.gradle;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.gradle.api.GradleException;
import org.gradle.api.JavaVersion;
import org.gradle.api.Project;
import org.gradle.api.file.FileCollection;
import org.gradle.api.file.SourceDirectorySet;
import org.gradle.api.logging.Logger;
import org.gradle.api.logging.Logging;
import org.gradle.api.plugins.GroovyBasePlugin;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.compile.JavaCompile;

/**
 * Computes the analysis properties of a project and all its subprojects.
 *
 * <p>The default values are the same as in the SonarQube plugin. The tool does not support modules, so the properties of all projects are merged to a single analysis.</p>
 */
public class PropertyComputer {

  public static final String PROPERTIES_FILE = "sonar-project.properties";

  private static final String DEFAULT_HOST_URL = "https://sonarcloud.io";

  private static final String KOTLIN_MULTIPLATFORM_EXTENSION = "org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension";

  private static final Logger logger = Logging.getLogger(PropertyComputer.class);

  /**
   * Project with the plugin.
   */
  private final Project rootProject;

  /**
   * Creates an instance.
   *
   * @param rootProject project with the plugin
   */
  public PropertyComputer(Project rootProject) {
    this.rootProject = rootProject;
  }

  /**
   * Computes the properties. All projects must be already evaluated.
   *
   * @return computed properties
   */
  public ComputedProperties compute() {
    var fileProperties = readPropertiesFile();
    var modules = listAnalyzedProjects(rootProject).map(project -> createModule(project, fileProperties)).toList();
    var optionalPaths = new HashSet<String>();
    var paths = PropertyNames.PATHS.stream().collect(Collectors.toMap(name -> name, name -> mergePaths(modules, name, optionalPaths)));
    var values = mergeValues(modules);
    var token = values.remove(PropertyNames.TOKEN);
    return new ComputedProperties(
        values,
        paths,
        optionalPaths,
        token,
        mergeFiles(modules, Module::classDirectories),
        mergeFiles(modules, Module::mainLibraries),
        mergeFiles(modules, Module::testLibraries)
    );
  }

  /**
   * Lists given project and all its subprojects. A skipped project is omitted including its subprojects.
   */
  private Stream<Project> listAnalyzedProjects(Project project) {
    return project.getExtensions().getByType(SonarLintExtension.class).isSkipProject()
        ? Stream.empty()
        : Stream.concat(Stream.of(project), project.getChildProjects().values().stream().flatMap(this::listAnalyzedProjects));
  }

  /**
   * Reads the optional properties file of the project with the plugin.
   *
   * @return property values, the values with paths are converted to lists, so that a build script can add other paths to them
   */
  private Map<String, Object> readPropertiesFile() {
    var file = rootProject.getLayout().getProjectDirectory().file(PROPERTIES_FILE);
    // The provider makes the file an input of the configuration cache
    var content = rootProject.getProviders().fileContents(file).getAsBytes().getOrElse(new byte[0]);
    var properties = new Properties();
    try {
      properties.load(new ByteArrayInputStream(content));
    } catch (IOException e) {
      throw new UncheckedIOException("Error when reading " + file, e);
    }
    var result = new HashMap<String, Object>();
    for (var name : properties.stringPropertyNames()) {
      // The tool ignores empty values as well
      var value = properties.getProperty(name).strip();
      if (!value.isEmpty()) {
        result.put(name, PropertyNames.PATHS.contains(name) ? splitPaths(value) : value);
      }
    }
    return result;
  }

  private List<String> splitPaths(String value) {
    return Arrays.stream(value.split(",")).map(String::strip).filter(path -> !path.isEmpty()).toList();
  }

  /**
   * Creates properties of a single project from the default values, the properties file and the build script (from the lowest to the highest precedence).
   */
  private Module createModule(Project project, Map<String, Object> fileProperties) {
    var isRoot = project.equals(rootProject);
    var javaExtension = project.getPlugins().hasPlugin(JavaPlugin.class) ? project.getExtensions().getByType(JavaPluginExtension.class) : null;
    var main = javaExtension == null ? null : javaExtension.getSourceSets().getByName(SourceSet.MAIN_SOURCE_SET_NAME);
    var test = javaExtension == null ? null : javaExtension.getSourceSets().getByName(SourceSet.TEST_SOURCE_SET_NAME);

    var values = getDefaultValues(project, main, test);
    // Paths from the file replace the detected paths of all projects
    fileProperties.forEach((name, value) -> {
      if (isRoot) {
        values.put(name, value);
      } else if (PropertyNames.PATHS.contains(name)) {
        values.put(name, List.of());
      }
    });

    var originalValues = new HashMap<>(values);
    project.getExtensions().getByType(SonarLintExtension.class).configureProperties(new SonarLintProperties(values));
    var explicitNames = values.keySet().stream().filter(name -> !Objects.equals(values.get(name), originalValues.get(name))).collect(Collectors.toCollection(HashSet::new));
    if (isRoot) {
      explicitNames.addAll(fileProperties.keySet());
    }

    return new Module(
        project,
        values,
        explicitNames,
        main == null ? project.files() : project.files(main.getOutput().getClassesDirs(), test.getOutput().getClassesDirs()),
        // The libraries are not a part of the default values, because it would be necessary to resolve them already now
        main == null || values.containsKey(PropertyNames.JAVA_LIBRARIES) ? project.files() : main.getCompileClasspath(),
        test == null || values.containsKey(PropertyNames.JAVA_TEST_LIBRARIES) ? project.files() : test.getCompileClasspath()
    );
  }

  private Map<String, Object> getDefaultValues(Project project, SourceSet main, SourceSet test) {
    var values = new HashMap<String, Object>();
    values.put(PropertyNames.PROJECT_NAME, project.getName());
    values.put(PropertyNames.PROJECT_DESCRIPTION, project.getDescription());
    values.put(PropertyNames.PROJECT_VERSION, project.getVersion());
    values.put(PropertyNames.PROJECT_BASE_DIR, project.getProjectDir());

    var sources = new ArrayList<File>();
    var tests = new ArrayList<File>();
    values.put(PropertyNames.SOURCES, sources);
    values.put(PropertyNames.TESTS, tests);
    var kotlinExtension = project.getExtensions().findByName("kotlin");
    if (kotlinExtension != null && kotlinExtension.getClass().getName().startsWith(KOTLIN_MULTIPLATFORM_EXTENSION)) {
      sources.addAll(getKotlinSourceDirectories(kotlinExtension, SourceSet.MAIN_SOURCE_SET_NAME));
      tests.addAll(getKotlinSourceDirectories(kotlinExtension, SourceSet.TEST_SOURCE_SET_NAME));
    } else if (main != null) {
      sources.addAll(main.getAllJava().getSrcDirs());
      tests.addAll(test.getAllJava().getSrcDirs());
    }
    if (main != null) {
      addJavaValues(project, main, test, values);
    }

    if (project.equals(rootProject)) {
      values.put(PropertyNames.HOST_URL, DEFAULT_HOST_URL);
      values.put(PropertyNames.PROJECT_KEY, getProjectKey());
      sources.addAll(getBuildSources());
    }
    return values;
  }

  private String getProjectKey() {
    var buildRootProject = rootProject.getRootProject();
    var group = buildRootProject.getGroup().toString();
    var key = group.isEmpty() ? buildRootProject.getName() : group + ":" + buildRootProject.getName();
    return rootProject.equals(buildRootProject) ? key : key + rootProject.getPath();
  }

  /**
   * Returns the source files of the build itself, i.e. GitHub workflows and Kotlin build scripts.
   */
  private List<File> getBuildSources() {
    var result = new ArrayList<File>();
    result.add(rootProject.file(".github"));
    listAnalyzedProjects(rootProject).map(Project::getBuildFile).filter(file -> file.getName().endsWith(".kts")).forEach(result::add);
    result.add(rootProject.file("settings.gradle.kts"));
    return result;
  }

  private void addJavaValues(Project project, SourceSet main, SourceSet test, Map<String, Object> values) {
    values.put(PropertyNames.JAVA_BINARIES, main.getOutput().getClassesDirs().getFiles());
    values.put(PropertyNames.JAVA_TEST_BINARIES, test.getOutput().getClassesDirs().getFiles());
    if (project.getPlugins().hasPlugin(GroovyBasePlugin.class)) {
      values.put(PropertyNames.GROOVY_BINARIES, main.getOutput().getClassesDirs().getFiles());
    }

    var compileTask = project.getTasks().named(main.getCompileJavaTaskName(), JavaCompile.class).get();
    var options = compileTask.getOptions();
    var release = getRelease(compileTask);
    values.put(PropertyNames.SOURCE_ENCODING, options.getEncoding());
    values.put(PropertyNames.JAVA_SOURCE, release == null ? compileTask.getSourceCompatibility() : release);
    values.put(PropertyNames.JAVA_TARGET, release == null ? compileTask.getTargetCompatibility() : release);
    values.put(PropertyNames.JAVA_JDK_HOME, compileTask.getJavaCompiler().get().getMetadata().getInstallationPath().getAsFile());
    values.put(PropertyNames.JAVA_ENABLE_PREVIEW, options.getCompilerArgs().contains("--enable-preview"));
  }

  /**
   * Returns the value of the {@code --release} option of the compiler or {@code null}, if it is not used.
   */
  private String getRelease(JavaCompile compileTask) {
    var options = compileTask.getOptions();
    if (options.getRelease().isPresent()) {
      return options.getRelease().get().toString();
    } else {
      var arguments = options.getCompilerArgs();
      var index = arguments.indexOf("--release");
      return index < 0 ? null : arguments.get(index + 1);
    }
  }

  /**
   * Returns the source directories of a Kotlin multiplatform project. The Kotlin plugin is loaded by a different class loader, so it is accessible only by reflection.
   *
   * @param extension extension of the Kotlin plugin
   * @param sourceSetSuffix suffix of the source set names in lower case, e.g. {@code test} for {@code commonTest} and {@code jvmTest}
   * @return source directories
   */
  private List<File> getKotlinSourceDirectories(Object extension, String sourceSetSuffix) {
    try {
      var result = new ArrayList<File>();
      for (var sourceSet : (Iterable<?>) invokeGetter(extension, "getSourceSets")) {
        if (((String) invokeGetter(sourceSet, "getName")).toLowerCase(Locale.ROOT).endsWith(sourceSetSuffix)) {
          result.addAll(((SourceDirectorySet) invokeGetter(sourceSet, "getKotlin")).getSrcDirs());
        }
      }
      return result;
    } catch (ReflectiveOperationException e) {
      throw new GradleException("Error when getting source directories from the Kotlin plugin", e);
    }
  }

  private Object invokeGetter(Object object, String name) throws ReflectiveOperationException {
    return object.getClass().getMethod(name).invoke(object);
  }

  /**
   * Merges the properties, which are not a list of paths. The values are taken from the project with the plugin. Only the properties detected from the compilation can be taken
   * from another project, because the project with the plugin often has no source files.
   */
  private Map<String, String> mergeValues(List<Module> modules) {
    var result = new HashMap<String, String>();
    if (!modules.isEmpty()) {
      modules.stream()
          .filter(module -> module.values().get(PropertyNames.JAVA_SOURCE) != null)
          .max(Comparator.comparing(module -> JavaVersion.toVersion(module.values().get(PropertyNames.JAVA_SOURCE))))
          .ifPresent(module -> PropertyNames.JAVA_COMPILER.forEach(name -> putValue(result, name, module.values().get(name))));
      modules.stream()
          .map(module -> module.values().get(PropertyNames.SOURCE_ENCODING))
          .filter(Objects::nonNull)
          .findFirst()
          .ifPresent(encoding -> putValue(result, PropertyNames.SOURCE_ENCODING, encoding));

      var root = modules.get(0);
      root.values().forEach((name, value) -> {
        if (!PropertyNames.PATHS.contains(name) && (!isDetectedFromCompilation(name) || root.explicitNames().contains(name))) {
          putValue(result, name, value);
        }
      });
      modules.stream().skip(1).forEach(module -> warnAboutIgnoredValues(module, result));
    }
    return result;
  }

  private boolean isDetectedFromCompilation(String name) {
    return PropertyNames.JAVA_COMPILER.contains(name) || PropertyNames.SOURCE_ENCODING.equals(name);
  }

  private void putValue(Map<String, String> result, String name, Object value) {
    if (value != null) {
      result.put(name, convertValue(value));
    }
  }

  private String convertValue(Object value) {
    return value instanceof Iterable<?> values
        ? StreamSupport.stream(values.spliterator(), false).map(this::convertValue).collect(Collectors.joining(","))
        : value.toString();
  }

  private void warnAboutIgnoredValues(Module module, Map<String, String> mergedValues) {
    module.explicitNames().stream()
        .filter(name -> !PropertyNames.PATHS.contains(name) && !isDetectedFromCompilation(name) && !PropertyNames.PROJECT_BASE_DIR.equals(name))
        .filter(name -> module.values().get(name) != null && !convertValue(module.values().get(name)).equals(mergedValues.get(name)))
        .sorted()
        .forEach(name -> logger.warn("Property {} of {} is ignored, because all projects are analyzed together. Set it in {}.", name, module.project(), rootProject));
  }

  /**
   * Merges a property with a list of paths.
   *
   * @param modules all analyzed projects
   * @param name property name
   * @param optionalPaths set, which the paths known by Gradle are added to
   * @return absolute paths without duplicates
   */
  private List<String> mergePaths(List<Module> modules, String name, Set<String> optionalPaths) {
    var result = new ArrayList<String>();
    for (var module : modules) {
      var baseDirectory = getBaseDirectory(module);
      for (var element : toPathElements(module.values().get(name))) {
        // java.io.File supports also wildcards, which can be used in the lists of libraries
        var file = new File(element.toString());
        var path = file.isAbsolute() ? file.getPath() : new File(baseDirectory, file.getPath()).getPath();
        result.add(path);
        if (element instanceof File || element instanceof Path) {
          optionalPaths.add(path);
        }
      }
    }
    var isSource = PropertyNames.SOURCES.equals(name) || PropertyNames.TESTS.equals(name);
    var paths = isSource ? result.stream().filter(path -> !isNested(path, result)) : result.stream();
    // The configuration cache of Gradle 8 is not able to load an immutable list created by toList
    return paths.distinct().collect(Collectors.toCollection(ArrayList::new));
  }

  /**
   * Checks whether a path is inside another one. The tool would analyze the files in such a directory twice.
   */
  private boolean isNested(String path, List<String> allPaths) {
    var normalizedPath = Path.of(path).normalize();
    return allPaths.stream().map(other -> Path.of(other).normalize()).anyMatch(other -> normalizedPath.startsWith(other) && !normalizedPath.equals(other));
  }

  private List<?> toPathElements(Object value) {
    if (value == null) {
      return List.of();
    } else if (value instanceof Iterable<?> values && !(value instanceof Path)) {
      return StreamSupport.stream(values.spliterator(), false).toList();
    } else if (value instanceof File || value instanceof Path) {
      return List.of(value);
    } else {
      return splitPaths(value.toString());
    }
  }

  /**
   * Returns the directory, which the paths of a project are relative to.
   */
  private File getBaseDirectory(Module module) {
    var value = module.values().get(PropertyNames.PROJECT_BASE_DIR);
    if (module.project().equals(rootProject)) {
      var providers = rootProject.getProviders();
      value = providers.systemProperty(PropertyNames.PROJECT_BASE_DIR)
          .orElse(providers.environmentVariable(EnvironmentVariables.getName(PropertyNames.PROJECT_BASE_DIR)))
          .getOrElse(value.toString());
    }
    return module.project().file(value);
  }

  private FileCollection mergeFiles(List<Module> modules, Function<Module, FileCollection> getter) {
    return rootProject.files(modules.stream().map(getter).toList());
  }

  /**
   * Properties of a single project.
   *
   * @param project project
   * @param values property values indexed by the property names
   * @param explicitNames names of the properties set by the user
   * @param classDirectories directories with compiled classes
   * @param mainLibraries detected libraries used by the main code
   * @param testLibraries detected libraries used by the tests
   */
  private record Module(Project project, Map<String, Object> values, Set<String> explicitNames, FileCollection classDirectories, FileCollection mainLibraries,
                        FileCollection testLibraries) {
  }
}
