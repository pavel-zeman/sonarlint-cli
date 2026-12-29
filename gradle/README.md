# SonarLint CLI plugin for Gradle

Runs [SonarLint](https://www.sonarsource.com/products/sonarqube/ide/) analysis of a Gradle project. The rules come from your SonarQube or SonarCloud server. The issues are written in JSON or in the TeamCity inspection format.

The plugin runs [SonarLint CLI](https://github.com/pavel-zeman/sonarlint-cli). It is not an official SonarSource product.

## Prerequisites
- Gradle 8.5 or newer, running on Java 17 or newer
- Java 21 or newer for the analysis. If Gradle runs on an older version, the plugin looks for Java 21 by using [toolchains](https://docs.gradle.org/current/userguide/toolchains.html).

## Usage
Apply the plugin to the root project:

```groovy
plugins {
  id 'io.github.pavel-zeman.sonarlint' version '1.3.0'
}
```

Set the server and the token, and run the `sonarlint` task:

```sh
export SONAR_HOST_URL=https://sonar.example.com
export SONAR_TOKEN=...
./gradlew sonarlint
```

The task compiles the project, analyzes it together with all its subprojects and writes the report to `build/reports/sonarlint/report.json`. The task is not a part of `check`, because it needs the server. If you want this, add `tasks.named('check') { dependsOn 'sonarlint' }` to the build script.

You can also use a floating version, e.g. `version '1.+'`. It also updates the tool, so the result of a build can change without any change in the project.

## Configuration
The complete configuration is optional. The `properties` block is the same as for the [SonarQube plugin](https://docs.sonarsource.com/sonarqube-server/analyzing-source-code/scanners/sonarscanner-for-gradle), so you can copy it from the `sonar` block:

```groovy
sonarlint {
  properties {
    property 'sonar.host.url', 'https://sonarcloud.io'
    property 'sonar.organization', 'my-organization'
    property 'sonar.projectKey', 'my-project'
    properties['sonar.tests'] += sourceSets.integTest.allSource.srcDirs
  }
  failOn = 'major'
}

project(':generated') {
  sonarlint {
    skipProject = true
  }
}
```

| Option                   | Description                                                                                           | Default value                                                          |
|--------------------------|-------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------|
| `reporter`               | Format of the report (`json` or `teamcity`)                                                           | `teamcity` under TeamCity, otherwise `json`                            |
| `outputFile`             | File with the report                                                                                  | `build/reports/sonarlint/report.json`, or the build log for `teamcity` |
| `failOn`                 | Minimum severity of an issue that fails the build (`info`, `minor`, `major`, `critical` or `blocker`) | Not set, the issues do not fail the build                              |
| `trustServerCertificate` | Accept any [server certificate](https://github.com/pavel-zeman/sonarlint-cli#server-certificate)      | `false`                                                                |
| `skipProject`            | Exclude the project and its subprojects from the analysis                                             | `false`                                                                |

All options except `skipProject` are used only in the project with the plugin.

### Properties
The values come from these sources, from the lowest to the highest precedence:
1. Default values from the table below
2. The `sonar-project.properties` file in the directory of the project with the plugin, if it exists
3. The `sonarlint` block
4. Environment variables, e.g. `SONAR_HOST_URL`
5. System properties, e.g. `-Dsonar.host.url=...` on the command line or `systemProp.sonar.host.url=...` in `gradle.properties`

| Property                                                                                 | Default value                                                                                                                                                                          |
|------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `sonar.host.url`                                                                         | `https://sonarcloud.io`                                                                                                                                                                |
| `sonar.projectKey`                                                                       | `[group:]name` of the root project. If the plugin is applied to a subproject, the path of the subproject follows, e.g. `group:name:path`.                                              |
| `sonar.projectName`, `sonar.projectDescription`, `sonar.projectVersion`                  | Name, description and version of the project                                                                                                                                           |
| `sonar.projectBaseDir`                                                                   | Project directory                                                                                                                                                                      |
| `sonar.sources`, `sonar.tests`                                                           | Java, Groovy and Kotlin source directories of the `main` and `test` source sets. In the project with the plugin, `sonar.sources` also contains `.github` and the Kotlin build scripts. |
| `sonar.java.binaries`, `sonar.java.test.binaries`, `sonar.groovy.binaries`               | Directories with the compiled classes                                                                                                                                                  |
| `sonar.java.libraries`, `sonar.java.test.libraries`                                      | Compile classpath                                                                                                                                                                      |
| `sonar.java.source`, `sonar.java.target`, `sonar.java.jdkHome`, `sonar.java.enablePreview` | Configuration of the `compileJava` task                                                                                                                                              |
| `sonar.sourceEncoding`                                                                   | Encoding used by the `compileJava` task                                                                                                                                                |

The default value of `sonar.projectKey` is the same as in the SonarQube plugin, so it matches only projects analyzed by that plugin with the default key. If your project has a different key on the server, set it explicitly, e.g. `property 'sonar.projectKey', project.name`. If the server does not have a project with the key, the task fails.

`sonar.token` has no default value. For SonarCloud, `sonar.organization` is also required. If a required value is missing, the task fails before it connects to the server.

If `sonar-project.properties` contains a list of paths, e.g. `sonar.sources`, it replaces the default values of all subprojects.

### Differences from the SonarQube plugin
- All subprojects are analyzed together. Lists of paths from all subprojects are merged. Other properties are used only from the project with the plugin. The version of Java is the highest one of all subprojects.
- The `sonarlint` task depends on the compilation of the main and test classes.
- Test and coverage reports are not used, because they have no influence on the issues.
- Android projects are not supported.

## Download of the tool
The version of the plugin is also the version of the tool. On the first run, the plugin downloads the JAR file (approximately 50 MB) from the GitHub release, checks its SHA-256 checksum and stores it in `~/.sonarlint-cli/dist`. The next runs use the stored file. The npm package uses the same directory.

The download uses the [proxy settings of Gradle](https://docs.gradle.org/current/userguide/networking.html). You can also use these environment variables:

| Environment variable     | Description                                                                                                                  |
|--------------------------|------------------------------------------------------------------------------------------------------------------------------|
| `SONARLINT_CLI_JAR`      | Path to a JAR file, which is used instead of the downloaded one.                                                             |
| `SONARLINT_CLI_BASE_URL` | URL of a mirror. The file must have the path `/version/<version>/sonarlint-cli-<version>.jar`. The checksum is also checked. |
| `JDK_JAVA_OPTIONS`       | Options of Java for the analysis, e.g. `-Djavax.net.ssl.trustStore=truststore.p12`. See the warning below.                   |

**Warning:** Java prints the value of `JDK_JAVA_OPTIONS` to the build log. If the options contain a password, write them to a file and set only its path, e.g. `JDK_JAVA_OPTIONS=@java.options`. Java then prints only the path.

## Development
Run `./gradlew build`. The functional tests use the Gradle version of the wrapper. To test other versions, set a list of versions or installation directories, e.g. `-PtestGradleVersions=8.5,9.9.4`.

## License
Licensed under the [GNU LGPL v3](https://github.com/pavel-zeman/sonarlint-cli/blob/main/LICENSE.txt).
