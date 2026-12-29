# SonarLint CLI [![Build](https://github.com/pavel-zeman/sonarlint-cli/actions/workflows/maven.yml/badge.svg?branch=main)](https://github.com/pavel-zeman/sonarlint-cli/actions/workflows/maven.yml)

A command-line utility to run [SonarLint](https://www.sonarsource.com/products/sonarqube/ide/) analysis using configuration from SonarQube or SonarCloud server, with output in JSON or [TeamCity](https://www.jetbrains.com/teamcity/) inspection format. The functionality is similar to [sonarlint-cli](https://github.com/SonarSource/sonarlint-cli), which is now deprecated as explained by a SonarQube representative in [this discussion](https://groups.google.com/g/sonarqube/c/WlALjVzp-OE/m/Ev3QpnaOBAAJ).


## Motivation
SonarLint is a popular static code analysis tool integrated into several IDEs. It automatically inspects code based on configurations defined typically by SonarQube/SonarCloud server.
However, there is currently no way, how to run SonarLint analysis from command line, which is useful especially in CI/CD pipelines.
This project fills that gap by providing a CLI tool that fetches configuration from SonarQube/SonarCloud server, runs SonarLint analysis and outputs results in JSON or in a format compatible with TeamCity CI/CD tool.

## Features
- Fetches analysis configuration from SonarQube/SonarCloud server
- Supports authentication via token
- Outputs issues in JSON or in TeamCity-compatible format for CI integration
- Prints statistics of the identified issues
- Reads configuration from a `.properties` file (compatible with SonarQube/SonarCloud)
- Runs as a JAR file, an [npm package](npm/README.md) or a [Gradle plugin](gradle/README.md)

## Prerequisites
- Java Runtime Environment (JRE) 21 or newer

## Installation
The tool is available in three forms:

| Form                              | Use                                                                                                                                          |
|-----------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------|
| JAR file                          | Download it from the [releases](https://github.com/pavel-zeman/sonarlint-cli/releases) and run it with `java -jar`.                          |
| [npm package](npm/README.md)      | Run `npx sonarlint-cli` with the same options as the JAR file.                                                                               |
| [Gradle plugin](gradle/README.md) | Apply the `io.github.pavel-zeman.sonarlint` plugin and run the `sonarlint` task. The plugin gets most of the configuration from the project. |

The npm package and the Gradle plugin are available from version 1.3.0. They download the JAR file on the first run and use the [local cache](#local-cache) in the next runs.

All three forms always have the same version, e.g. version 1.3.0 of the npm package runs version 1.3.0 of the JAR file. If you use a floating version of the npm package (e.g. `^1.3.0`) or of the Gradle plugin (e.g. `1.+`), you also get new versions of the tool. The result of the analysis can then change without any change in your project.

## Configuration
Create a properties file (e.g. `sonar-project.properties`) with the following properties:

| Property               | Description                                                                                          | Required            | Default value             |
|------------------------|------------------------------------------------------------------------------------------------------|---------------------|---------------------------|
| `sonar.host.url`       | SonarQube/SonarCloud server URL                                                                      | Yes                 | -                         |
| `sonar.token`          | Authentication token                                                                                 | Yes                 | -                         |
| `sonar.projectKey`     | Project key                                                                                          | Yes                 | -                         |
| `sonar.organization`   | Organization key                                                                                     | For SonarCloud only | -                         |
| `sonar.projectBaseDir` | Path to project base directory                                                                       | No                  | Current working directory |
| `sonar.sources`        | Comma-separated list of source directories and files, absolute or relative to `sonar.projectBaseDir` | No                  | `sonar.projectBaseDir`    |
| `sonar.tests`          | Comma-separated list of test directories and files, absolute or relative to `sonar.projectBaseDir`   | No                  | Empty (no test sources)   |
| `sonar.log.level`      | Log level (one of `TRACE`, `DEBUG`, `INFO`, `WARN`, `ERROR`, `OFF`)                                  | No                  | INFO                      |

Any other property with the `sonar.` prefix is passed to the analyzers and has precedence over the value from the server. Examples:

| Property                                                 | Description                                                                      |
|----------------------------------------------------------|----------------------------------------------------------------------------------|
| `sonar.java.binaries`, `sonar.java.test.binaries`        | Comma-separated list of directories with compiled classes (main and test)        |
| `sonar.java.libraries`, `sonar.java.test.libraries`      | Comma-separated list of JAR files used by the code (main and test)               |
| `sonar.exclusions`, `sonar.inclusions`                   | Comma-separated list of file patterns relative to each source directory          |

For Java projects, set the `sonar.java.*` properties above. Without them, the analyzer does not know all types, so it can miss issues or report incorrect ones.

The file patterns can only limit the set of analyzed files. Files excluded by the server configuration are always excluded.

The deprecated credentials `sonar.login` and `sonar.password` are ignored.

All lines starting with `#` are treated as comments and ignored.

Sample properties file is as follows:

```properties
# SonarCloud URL
sonar.host.url=https://sonarcloud.io
sonar.token=8371623874687468723321947328746
sonar.projectKey=my-test-project
# Organization is required, as we use SonarCloud
sonar.organization=my-organization
sonar.sources=src,demo
sonar.tests=test
```

Alternatively, all properties can be also set in one of the following ways:
- Java system properties - use the property names from the table above when starting Java, e.g. `-Dsonar.host.url=...`
- Environment variables - in this case, the property names must be in upper case with dots replaced by underscores, e.g. `SONAR_HOST_URL=...`. If a property name contains upper case letters and the property is not listed in the first table above, the environment variable works only if the property is also set in the properties file or as a Java system property, because the variable name does not preserve the case.

If there is a conflict, i.e. a property value is set in multiple ways, the precedence is as follows (from highest to lowest):
1. Java system properties
2. Environment variables
3. Properties file


### Server certificate
If the server uses HTTPS, its certificate must be trusted. Otherwise, the tool fails and does not send the token to the server. The tool trusts the following certificates:
- Certificates trusted by Java. If your server uses a private certificate authority, add its certificate to a trust store and use the standard Java system properties, e.g. `java -Djavax.net.ssl.trustStore=truststore.p12 -Djavax.net.ssl.trustStorePassword=... -jar ...`.
- Certificates trusted by the operating system. On Linux and macOS, they are used automatically. On Windows, use `-Djavax.net.ssl.trustStoreType=Windows-ROOT`, which replaces the certificates trusted by Java.
- Certificates, which you have accepted in an IDE with the SonarQube for IDE (SonarLint) plugin. They are stored in the `.sonarlint/ssl/truststore.p12` file in the user's home directory.

If you cannot use any of these options, use the `--trust-server-certificate` option. The tool then accepts any server certificate, including a self-signed or an expired one or one issued for a different host name. If the certificate is not trusted according to the list above, the tool logs a warning with its subject and issuer. The certificate is accepted only for the current run and it is not added to the `truststore.p12` file mentioned above.

**Warning:** With this option, the tool does not verify the identity of the server. An attacker who controls the network can read the token and change the downloaded analyzers, which the tool runs. Use the option only in a network that you trust.

Version 1.1.0 and older versions trust all certificates and add them to the `truststore.p12` file mentioned above. If you have used such a version, check the file and remove the certificates, which you do not trust.

## Usage
Run the JAR file as follows. The npm package has the same options, use `npx sonarlint-cli` instead of `java -jar sonarlint-cli-<version>.jar`.
```sh
java -jar sonarlint-cli-<version>.jar [--reporter=<json|teamcity>] [--output=<path to output file>] [--fail-on=<severity>] [--trust-server-certificate] <path to properties file>
```

Example:
```sh
java -jar sonarlint-cli-1.2.0.jar --reporter=json --output=report.json sonar-project.properties
```

Identified issues are written in the format selected by the `--reporter` option:

| Reporter   | Description                                                            |
|------------|------------------------------------------------------------------------|
| `json`     | Single JSON document encoded in UTF-8.                                 |
| `teamcity` | TeamCity inspection format, suitable for integration with TeamCity CI. |

If the `--output` option is used, the issues are written to the given file encoded in UTF-8. If the file already exists, the tool fails with an error and does not change the file. If the option is not used, the issues are printed to standard output.

Logs and [statistics](#statistics) are always printed to standard error output.

If the `--reporter` option is not used, the default reporter is `teamcity`, when the tool runs under TeamCity (i.e. the `TEAMCITY_VERSION` environment variable is set), and `json` otherwise.

If the `--fail-on` option is used, the tool fails, when there is at least one issue with the given or higher severity. The severity is one of `info`, `minor`, `major`, `critical`, `blocker` (from lowest to highest). The report and statistics are always complete. If the option is not used, the issues do not influence the [exit code](#exit-codes).

### JSON format
```json
{
  "files": [
    {
      "path": "src/demo.js",
      "issues": [
        {
          "ruleKey": "javascript:S1481",
          "severity": "MINOR",
          "message": "Remove the declaration of the unused 'a' variable.",
          "textRange": {
            "startLine": 1,
            "startLineOffset": 6,
            "endLine": 1,
            "endLineOffset": 7
          }
        }
      ]
    }
  ],
  "rules": [
    {
      "key": "javascript:S1481",
      "name": "Unused local variables and functions should be removed",
      "description": "<p>...</p>",
      "type": "CODE_SMELL"
    }
  ]
}
```

- `files` contains only files with at least one issue.
- `path` is relative to `sonar.projectBaseDir` and always uses `/` as a separator.
- `severity` is one of `BLOCKER`, `CRITICAL`, `MAJOR`, `MINOR`, `INFO`. If the server uses the Multi-Quality Rule mode, it is derived from the highest impact severity.
- `textRange` is missing, if the issue is related to the whole file.
- `rules` contains each violated rule exactly once. `description` is missing, if it is not available.

### Statistics
At the end of a successful run, the tool prints statistics of the identified issues to standard error output, regardless of the selected reporter:

```
Statistics:
  Files with issues: 2
  Violated rules: 2
  Total issues: 4
  Issues by severity:
    BLOCKER: 1
    CRITICAL: 1
    MAJOR: 0
    MINOR: 2
    INFO: 0
  Issues by type:
    CODE_SMELL: 3
    BUG: 0
    VULNERABILITY: 0
    SECURITY_HOTSPOT: 1
```

Severities are the same as in the JSON format.

### Exit codes

| Exit code | Description                                                                                                          |
|-----------|----------------------------------------------------------------------------------------------------------------------|
| 0         | The analysis was successful.                                                                                         |
| 1         | The tool failed, e.g. because of invalid arguments or an unavailable server.                                         |
| 2         | The analysis was successful, but there are issues (including security hotspots) selected by the `--fail-on` option.  |

The severity used by `--fail-on` is the same as in the [JSON format](#json-format).

## Local cache
When starting up, the tool creates a local cache directory `.sonarlint-cli` in the user's home directory. It contains the following subdirectories:

| Directory | Content                                                                                                                                         |
|-----------|-------------------------------------------------------------------------------------------------------------------------------------------------|
| `storage` | Configuration and analyzer binaries downloaded from the SonarQube/SonarCloud server                                                             |
| `work`    | Temporary files created during analysis                                                                                                         |
| `dist`    | JAR files downloaded by the npm package and by the Gradle plugin. Each version needs approximately 50 MB and it is never deleted automatically. |

If you delete the cache directory, it will be automatically recreated on the next run. In a CI/CD pipeline, keep the directory between the runs to make them faster.

The npm package and the Gradle plugin check the SHA-256 checksum of the JAR file in each run. The following environment variables change the source of the file:
- `SONARLINT_CLI_JAR` - path to a JAR file, which is used instead of the downloaded one, e.g. without access to the internet
- `SONARLINT_CLI_BASE_URL` - URL of a mirror used instead of `https://github.com/pavel-zeman/sonarlint-cli/releases/download`

## Limitations
- Only JSON and TeamCity output formats are supported (contact me, if you need other formats)
- Only server-based configuration is supported (no local rule configuration)
- VB.NET analysis is currently not supported, because the SonarLint library fails during startup, when VB.NET is enabled
- When started for the first time (or after deleting the local cache), the tool needs to download analyzer binaries from the server, which may take some time depending especially on network connectivity.
If it does not finish within reasonable time (currently 2 minutes), the tool fails with a timeout error. In such case, you can simply re-run the tool, which will continue downloading the remaining binaries.
- Properties not listed in the first table in [Configuration](#configuration) are only passed to the analyzers. Properties processed by the official scanner or by the server (e.g. `sonar.qualitygate.wait`) have no effect.

## License
Licensed under the [GNU LGPL v3](LICENSE.txt).

