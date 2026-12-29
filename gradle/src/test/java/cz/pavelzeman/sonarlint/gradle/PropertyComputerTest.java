package cz.pavelzeman.sonarlint.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.gradle.api.Action;
import org.gradle.api.JavaVersion;
import org.gradle.api.Project;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.tasks.compile.JavaCompile;
import org.gradle.testfixtures.ProjectBuilder;
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PropertyComputerTest {

  private static final String CHILD = "child";

  @TempDir
  private File directory;

  private Project project;

  @BeforeEach
  void setUp() {
    project = ProjectBuilder.builder().withProjectDir(directory).withName("root").build();
  }

  @Test
  void computeWithoutJava() {
    applyPlugin();
    var properties = compute();
    var expectedValues = Map.of(
        PropertyNames.HOST_URL, "https://sonarcloud.io",
        PropertyNames.PROJECT_KEY, "root",
        PropertyNames.PROJECT_NAME, "root",
        PropertyNames.PROJECT_VERSION, "unspecified",
        PropertyNames.PROJECT_BASE_DIR, directory.getPath()
    );
    var expectedSources = getPaths(".github", "settings.gradle.kts");
    assertEquals(expectedValues, properties.values());
    assertEquals(expectedSources, properties.paths().get(PropertyNames.SOURCES));
    assertEquals(List.of(), properties.paths().get(PropertyNames.TESTS));
    assertEquals(Set.copyOf(expectedSources), properties.optionalPaths());
    assertNull(properties.token());
  }

  @Test
  void computeWithJava() {
    project.setGroup("group");
    project.setVersion("1.0");
    project.setDescription("Description");
    applyPlugin();
    applyJava(project, JavaVersion.VERSION_17);
    getCompileTask(project).getOptions().setEncoding("UTF-8");
    var properties = compute();
    var expectedValues = new HashMap<>(Map.of(
        PropertyNames.HOST_URL, "https://sonarcloud.io",
        PropertyNames.PROJECT_KEY, "group:root",
        PropertyNames.PROJECT_NAME, "root",
        PropertyNames.PROJECT_VERSION, "1.0",
        PropertyNames.PROJECT_DESCRIPTION, "Description",
        PropertyNames.PROJECT_BASE_DIR, directory.getPath(),
        PropertyNames.SOURCE_ENCODING, "UTF-8",
        PropertyNames.JAVA_SOURCE, "17",
        PropertyNames.JAVA_TARGET, "17",
        PropertyNames.JAVA_ENABLE_PREVIEW, "false"
    ));
    expectedValues.put(PropertyNames.JAVA_JDK_HOME, getCompileTask(project).getJavaCompiler().get().getMetadata().getInstallationPath().toString());
    var expectedPaths = Map.of(
        PropertyNames.SOURCES, getPaths("src/main/java", ".github", "settings.gradle.kts"),
        PropertyNames.TESTS, getPaths("src/test/java"),
        PropertyNames.JAVA_BINARIES, getPaths("build/classes/java/main"),
        PropertyNames.JAVA_TEST_BINARIES, getPaths("build/classes/java/test"),
        PropertyNames.GROOVY_BINARIES, List.of(),
        PropertyNames.JAVA_LIBRARIES, List.of(),
        PropertyNames.JAVA_TEST_LIBRARIES, List.of()
    );
    assertEquals(expectedValues, properties.values());
    assertEquals(expectedPaths, properties.paths());
    assertEquals(Set.copyOf(toFiles("build/classes/java/main", "build/classes/java/test")), properties.classDirectories().getFiles());
    // The tests use the output of the main code
    assertEquals(Set.copyOf(toFiles("build/classes/java/main", "build/resources/main")), properties.testLibraries().getFiles());
  }

  @Test
  void computeWithCompilerArguments() {
    applyPlugin();
    applyJava(project, JavaVersion.VERSION_17);
    getCompileTask(project).getOptions().getCompilerArgs().addAll(List.of("--enable-preview", "--release", "21"));
    assertJava("21", "21", "true");
    // The option of the task has precedence over the argument
    getCompileTask(project).getOptions().getRelease().set(11);
    assertJava("11", "11", "true");
  }

  @Test
  void computeWithGroovy() {
    applyPlugin();
    project.getPlugins().apply("groovy");
    var expectedDirectories = getPaths("build/classes/java/main", "build/classes/groovy/main");
    var paths = compute().paths();
    assertEquals(expectedDirectories, paths.get(PropertyNames.JAVA_BINARIES));
    assertEquals(expectedDirectories, paths.get(PropertyNames.GROOVY_BINARIES));
  }

  @Test
  void computeWithKotlinMultiplatform() {
    applyPlugin();
    var sourceSets = Stream.of("commonMain", "jvmMain", "commonTest").map(name -> {
      var sources = project.getObjects().sourceDirectorySet(name, name);
      sources.srcDir("src/" + name + "/kotlin");
      return new KotlinMultiplatformExtension.SourceSet(name, sources);
    }).toList();
    project.getExtensions().add("kotlin", new KotlinMultiplatformExtension(sourceSets));
    var paths = compute().paths();
    assertEquals(getPaths("src/commonMain/kotlin", "src/jvmMain/kotlin", ".github", "settings.gradle.kts"), paths.get(PropertyNames.SOURCES));
    assertEquals(getPaths("src/commonTest/kotlin"), paths.get(PropertyNames.TESTS));
  }

  @Test
  void computeWithPropertiesFile() throws IOException {
    writePropertiesFile("""
        sonar.host.url = https://file.example.com
        sonar.projectName = \\u017dlu\\u0165
        sonar.organization =
        sonar.token = secret
        sonar.sources = src, demo
        """);
    applyPlugin();
    applyJava(project, JavaVersion.VERSION_17);
    // The build script has precedence over the file
    configure(project, properties -> {
      assertEquals("https://file.example.com", properties.getProperties().get(PropertyNames.HOST_URL));
      properties.property(PropertyNames.HOST_URL, "https://build.example.com");
    });
    var properties = compute();
    assertEquals("https://build.example.com", properties.values().get(PropertyNames.HOST_URL));
    assertEquals("\u017dlu\u0165", properties.values().get(PropertyNames.PROJECT_NAME));
    assertFalse(properties.values().containsKey(PropertyNames.ORGANIZATION));
    assertEquals("secret", properties.token());
    assertFalse(properties.values().containsKey(PropertyNames.TOKEN));
    assertEquals(getPaths("src", "demo"), properties.paths().get(PropertyNames.SOURCES));
    // A path from the file must exist, a detected one does not have to
    assertEquals(Set.copyOf(getPaths("src/test/java", "build/classes/java/main", "build/classes/java/test")), properties.optionalPaths());
  }

  @Test
  void computeWithBaseDirectory() throws IOException {
    writePropertiesFile("""
        sonar.projectBaseDir = base
        sonar.sources = src
        """);
    applyPlugin();
    assertEquals(getPaths("base/src"), compute().paths().get(PropertyNames.SOURCES));
  }

  @Test
  void computeWithBuildScript() {
    applyPlugin();
    applyJava(project, JavaVersion.VERSION_17);
    var library = new File(directory, "libs").getPath() + File.separator + "*.jar";
    configure(project, properties -> {
      properties.properties(Map.of("sonar.exclusions", List.of("a", "b"), PropertyNames.JAVA_SOURCE, 11));
      properties.property(PropertyNames.JAVA_LIBRARIES, library);
      properties.property(PropertyNames.TESTS, "test1,test2");
    });
    // More blocks are possible
    configure(project, properties -> properties.property("sonar.log.level", "DEBUG"));
    var properties = compute();
    assertEquals("a,b", properties.values().get("sonar.exclusions"));
    assertEquals("11", properties.values().get(PropertyNames.JAVA_SOURCE));
    assertEquals("DEBUG", properties.values().get("sonar.log.level"));
    assertEquals(getPaths("test1", "test2"), properties.paths().get(PropertyNames.TESTS));
    // The configured libraries replace the detected ones
    assertEquals(List.of(library), properties.paths().get(PropertyNames.JAVA_LIBRARIES));
    assertTrue(properties.mainLibraries().isEmpty());
  }

  @Test
  void computeWithSubprojects() {
    var child = createChild(CHILD);
    var skippedChild = createChild("skipped");
    var nestedChild = ProjectBuilder.builder().withProjectDir(new File(directory, "skipped/nested")).withName("nested").withParent(skippedChild).build();
    applyPlugin();
    applyJava(project, JavaVersion.VERSION_11);
    applyJava(child, JavaVersion.VERSION_17);
    applyJava(skippedChild, JavaVersion.VERSION_21);
    applyJava(nestedChild, JavaVersion.VERSION_21);
    getCompileTask(child).getOptions().setEncoding("UTF-8");
    getExtension(skippedChild).setSkipProject(true);
    // A relative path in a subproject is relative to its directory
    configure(child, properties -> {
      properties.property(PropertyNames.TESTS, "it");
      properties.property("sonar.exclusions", "ignored");
    });
    var properties = compute();
    assertEquals("root", properties.values().get(PropertyNames.PROJECT_KEY));
    assertEquals("root", properties.values().get(PropertyNames.PROJECT_NAME));
    assertEquals("17", properties.values().get(PropertyNames.JAVA_SOURCE));
    assertEquals("UTF-8", properties.values().get(PropertyNames.SOURCE_ENCODING));
    assertFalse(properties.values().containsKey("sonar.exclusions"));
    assertEquals(getPaths("src/main/java", ".github", "settings.gradle.kts", "child/src/main/java"), properties.paths().get(PropertyNames.SOURCES));
    assertEquals(getPaths("src/test/java", "child/it"), properties.paths().get(PropertyNames.TESTS));
    assertEquals(getPaths("build/classes/java/main", "child/build/classes/java/main"), properties.paths().get(PropertyNames.JAVA_BINARIES));
  }

  @Test
  void computeWithSubprojectsAndPropertiesFile() throws IOException {
    writePropertiesFile("sonar.sources = child/src");
    var child = createChild(CHILD);
    applyPlugin();
    applyJava(child, JavaVersion.VERSION_17);
    var paths = compute().paths();
    // The path from the file replaces the detected ones, the other properties are still detected
    assertEquals(getPaths("child/src"), paths.get(PropertyNames.SOURCES));
    assertEquals(getPaths("child/src/test/java"), paths.get(PropertyNames.TESTS));
  }

  @Test
  void computeWithNestedSources() {
    var child = createChild(CHILD);
    applyPlugin();
    applyJava(child, JavaVersion.VERSION_17);
    configure(project, properties -> properties.property(PropertyNames.SOURCES, "."));
    // Each file must be analyzed only once
    assertEquals(List.of(new File(directory, ".").getPath()), compute().paths().get(PropertyNames.SOURCES));
  }

  @Test
  void computeWithSkippedRoot() {
    applyPlugin();
    applyJava(project, JavaVersion.VERSION_17);
    getExtension(project).setSkipProject(true);
    var properties = compute();
    assertEquals(Map.of(), properties.values());
    assertTrue(properties.paths().values().stream().allMatch(List::isEmpty));
  }

  @Test
  void computeInSubprojectWithPlugin() {
    var child = createChild(CHILD);
    child.getPlugins().apply(SonarLintPlugin.class);
    assertEquals("root:child", new PropertyComputer(child).compute().values().get(PropertyNames.PROJECT_KEY));
  }

  private void applyPlugin() {
    project.getPlugins().apply(SonarLintPlugin.class);
  }

  private void applyJava(Project javaProject, JavaVersion version) {
    javaProject.getPlugins().apply("java");
    var extension = javaProject.getExtensions().getByType(JavaPluginExtension.class);
    extension.setSourceCompatibility(version);
    extension.setTargetCompatibility(version);
  }

  private Project createChild(String name) {
    return ProjectBuilder.builder().withProjectDir(new File(directory, name)).withName(name).withParent(project).build();
  }

  private JavaCompile getCompileTask(Project javaProject) {
    return (JavaCompile) javaProject.getTasks().getByName("compileJava");
  }

  private SonarLintExtension getExtension(Project analyzedProject) {
    return analyzedProject.getExtensions().getByType(SonarLintExtension.class);
  }

  private void configure(Project analyzedProject, Action<SonarLintProperties> action) {
    getExtension(analyzedProject).properties(action);
  }

  private ComputedProperties compute() {
    return new PropertyComputer(project).compute();
  }

  private void assertJava(String source, String target, String enablePreview) {
    var values = compute().values();
    assertEquals(List.of(source, target, enablePreview),
        Stream.of(PropertyNames.JAVA_SOURCE, PropertyNames.JAVA_TARGET, PropertyNames.JAVA_ENABLE_PREVIEW).map(values::get).toList());
  }

  private void writePropertiesFile(String content) throws IOException {
    Files.writeString(directory.toPath().resolve(PropertyComputer.PROPERTIES_FILE), content);
  }

  private List<File> toFiles(String... paths) {
    return Stream.of(paths).map(path -> directory.toPath().resolve(Path.of(path)).toFile()).toList();
  }

  private List<String> getPaths(String... paths) {
    return toFiles(paths).stream().map(File::getPath).toList();
  }
}
