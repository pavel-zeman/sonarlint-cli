package org.jetbrains.kotlin.gradle.dsl;

import java.util.List;
import org.gradle.api.file.SourceDirectorySet;

/**
 * Part of the extension of the Kotlin multiplatform plugin, which is accessed by reflection.
 */
public record KotlinMultiplatformExtension(List<SourceSet> getSourceSets) {

  public record SourceSet(String getName, SourceDirectorySet getKotlin) {
  }
}
