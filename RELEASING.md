# Release process
The JAR file is released first. The npm package and the Gradle plugin follow with the same version, because they contain the checksum of the released JAR file.

1. Set the version in `cli/pom.xml`, commit it and push the tag `version/<version>`. The workflow creates a GitHub release with the JAR file. Then it creates a pull request, which sets the new version and checksum in `npm` and `gradle`.
2. In the pull request, select **Approve workflows to run**, wait for the checks and merge it.
3. Push the tag `wrappers/<version>` with the same version. The workflow publishes the npm package and the Gradle plugin.

A fix of the npm package or of the Gradle plugin also needs all these steps, because the versions are always the same.
