# sonarlint-cli

Runs [SonarLint](https://www.sonarsource.com/products/sonarqube/ide/) analysis from the command line. The configuration comes from your SonarQube or SonarCloud server. The issues are written in JSON or in the TeamCity inspection format.

This package is a small launcher of [SonarLint CLI](https://github.com/pavel-zeman/sonarlint-cli). It is not an official SonarSource product.

## Prerequisites
- Node.js 22.12 or newer
- Java 21 or newer. The launcher uses Java from the `JAVA_HOME` environment variable or from `PATH`.

## Usage
Create the `sonar-project.properties` file as described in the [documentation](https://github.com/pavel-zeman/sonarlint-cli#configuration). Set the token in the `SONAR_TOKEN` environment variable. Then run the tool:

```sh
npx sonarlint-cli --reporter=json --output=report.json sonar-project.properties
```

You can also install the package in your project (`npm install --save-dev sonarlint-cli`) and add a script to `package.json`:

```json
{
  "scripts": {
    "sonarlint": "sonarlint-cli --fail-on=major sonar-project.properties"
  }
}
```

Set `sonar.sources` to your source directories. Otherwise, the tool processes the whole project directory. The [options](https://github.com/pavel-zeman/sonarlint-cli#usage) and the [exit codes](https://github.com/pavel-zeman/sonarlint-cli#exit-codes) are the same as for the JAR file.

## Download of the tool
The version of the package is also the version of the tool. On the first run, the package downloads the JAR file (approximately 50 MB) from the GitHub release, checks its SHA-256 checksum and stores it in `~/.sonarlint-cli/dist`. The next runs use the stored file.

| Environment variable     | Description                                                                                                                                                                                                                     |
|--------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `SONARLINT_CLI_JAR`      | Path to a JAR file, which is used instead of the downloaded one.                                                                                                                                                                |
| `SONARLINT_CLI_BASE_URL` | URL of a mirror. The file must have the path `/version/<version>/sonarlint-cli-<version>.jar`. The checksum is also checked.                                                                                                    |
| `HTTPS_PROXY`            | Proxy used to download the JAR file. The connection to the server does not use it. Node.js 24.14 or newer uses it automatically. For Node.js 22.21 to 24.13, also set `NODE_USE_ENV_PROXY=1`. Older versions do not support it. |
| `JDK_JAVA_OPTIONS`       | Options of Java, e.g. `-Djavax.net.ssl.trustStore=truststore.p12`. See the warning below.                                                                                                                                       |

**Warning:** Java prints the value of `JDK_JAVA_OPTIONS` to the standard error output, so it is visible e.g. in the log of a CI server. If the options contain a password, write them to a file and set only its path, e.g. `JDK_JAVA_OPTIONS=@java.options`. Java then prints only the path.

## License
Licensed under the [GNU LGPL v3](https://github.com/pavel-zeman/sonarlint-cli/blob/main/LICENSE.txt).
