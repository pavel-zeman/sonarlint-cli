# SonarLint CLI
A command-line tool, which runs SonarLint analysis with the configuration from a SonarQube or SonarCloud server. The repository contains three independent modules:

| Directory | Content                                                    | Platform                                          |
|-----------|------------------------------------------------------------|---------------------------------------------------|
| `cli`     | The tool itself, released as a JAR file                    | Java 21, Maven                                    |
| `npm`     | npm package, which downloads the JAR file and runs it      | Node.js 22.12 or newer, TypeScript                |
| `gradle`  | Gradle plugin, which downloads the JAR file and runs it    | Java 17 or newer, Gradle 8.5 or newer             |

`npm` and `gradle` are called wrappers. They start the JAR file in a separate process and do not share any code with `cli`.

## Commands
Run the commands in the directory of the module. Before you finish a change, run the complete check of each changed module.

| Module   | Complete check                                                                              | Single test                                                     |
|----------|---------------------------------------------------------------------------------------------|-----------------------------------------------------------------|
| `cli`    | `./mvnw -B package`                                                                         | `./mvnw -B test -Dtest=ConfigurationTest`                       |
| `npm`    | `npm install`, then `npm run tsc`, `npm run eslint -- --max-warnings 0` and `npm test`      | `npx vitest run -c vitest.config.ts test/java-locator.test.ts`  |
| `gradle` | `./gradlew build`                                                                           | `./gradlew test --tests '*ReleaseTest'`                         |

- `MainTest` in `cli` takes almost 2 minutes. During development, use `./mvnw -B test -Dtest='!MainTest'`, which takes a few seconds.
- To run a wrapper with a JAR file built from `cli`, set the `SONARLINT_CLI_JAR` environment variable to its path. To run the functional test of the Gradle plugin with it, use `./gradlew build -PcliJar=<path>`.
- To test other versions of Gradle, use e.g. `-PtestGradleVersions=8.5,9.9.4`. These are the versions used by the CI workflow.

## Rules
- Standard output of the tool and of the npm package can contain only the report. Write everything else to standard error output.
- Never log the token or write it to a file. Files matching `sonar-project*.properties` contain tokens, so do not read or commit them.
- `cli` uses internal classes of SonarLint Core, which can change in any version. Do not update `sonarlint.core.version` without a request. The comment in `cli/pom.xml` explains the current version.
- The wrappers have no runtime dependencies. Do not add any without a request.
- `gradle` is compiled for Java 17 and must work with Gradle 8.5, so do not use newer APIs. It must also support the configuration cache.
- Node.js runs the source files in `npm` directly, so use only erasable TypeScript syntax (e.g. no enums or parameter properties) and the `.ts` extension in imports.
- The code must work on Windows and Linux.

Some parts of the modules must stay consistent, because they do not share any code:
- **Download of the JAR file:** `npm/src/jar-provider.ts` and `JarProvider.java` in `gradle` use the same URL, cache directory, checksum and environment variables.
- **Command line options:** A change in `CommandLineArguments.java` also needs a change of the usage message in `Main.java` and of the extension and the task in `gradle`. The npm package passes all arguments without any change.
- **Exit codes:** `ExitCode` in `Main.java` and `EXIT_CODE_ISSUES` in `SonarLintTask.java`.
- **Names of environment variables:** `Configuration.java` in `cli` and `EnvironmentVariables.java` in `gradle`.

## Conventions
- Follow the style of the surrounding code. Java uses an indentation of 2 spaces and `var` for local variables. TypeScript is formatted by Prettier, use `npm run eslint:fix`.
- Write comments in the third person. They explain the reason for the code, not what it does.
- If you suppress a warning, explain the reason in a comment.
- Cover each change by tests. The tests must not need a real server: `cli` uses `SonarQubeServer`, `npm` uses `file-server.ts` and both wrappers use a `TestCli` class instead of the tool.
- If the behavior changes for users, update `README.md`, `npm/README.md` and `gradle/README.md` as necessary. They are only for users. Information for developers belongs to this file.
- Commit messages use the format `<type>: <description>` with the type `feat`, `fix`, `docs`, `test` or `chore`, e.g. `feat: Add npm package`.
- The names of feature branches start with `feature/`. The target of pull requests is `develop`, not `main`.

## Release
- The CLI, the npm package and the Gradle plugin are always released with the same version. During development, the version in `cli/pom.xml` is higher than the version in `npm` and `gradle`. This is correct.
- Do not change the version or the checksum in `npm` and `gradle` manually. The release workflow sets them.
- Before you work on a release, read `RELEASING.md`.
