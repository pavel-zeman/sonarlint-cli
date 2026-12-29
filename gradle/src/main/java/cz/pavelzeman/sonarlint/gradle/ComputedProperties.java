package cz.pavelzeman.sonarlint.gradle;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.gradle.api.file.FileCollection;

/**
 * Analysis properties computed from the model of the build. They do not include environment variables and system properties, which are processed when the task runs.
 *
 * @param values values of the properties, which are not a list of paths and which are not secret
 * @param paths absolute paths indexed by the names from {@link PropertyNames#PATHS}
 * @param optionalPaths paths, which are known by Gradle, so they do not have to exist, e.g. {@code src/test/java} in a project without tests
 * @param token authentication token or {@code null}, if it is not configured in the build
 * @param classDirectories directories with compiled classes, which must be built before the analysis
 * @param mainLibraries libraries used by the main code, which are resolved when the task runs
 * @param testLibraries libraries used by the tests, which are resolved when the task runs
 */
public record ComputedProperties(Map<String, String> values, Map<String, List<String>> paths, Set<String> optionalPaths, String token, FileCollection classDirectories,
                                 FileCollection mainLibraries, FileCollection testLibraries) {
}
