package cz.pavelzeman.sonarlint.gradle;

import org.gradle.api.services.BuildService;
import org.gradle.api.services.BuildServiceParameters;

/**
 * Limits the number of parallel runs of the tool. All runs use the same local storage in the home directory.
 */
public abstract class SonarLintBuildService implements BuildService<BuildServiceParameters.None> {
}
