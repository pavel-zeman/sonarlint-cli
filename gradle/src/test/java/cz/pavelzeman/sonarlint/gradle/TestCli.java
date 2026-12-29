package cz.pavelzeman.sonarlint.gradle;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Properties;

/**
 * Replacement of the tool used by the functional tests. Its report contains the received arguments, properties and environment variables.
 */
public class TestCli {

  static final String ARGUMENTS = "arguments";

  static final String ENVIRONMENT_PREFIX = "env.";

  static final String EXIT_CODE_VARIABLE = "TEST_EXIT_CODE";

  private static final String OUTPUT_OPTION = "--output=";

  public static void main(String... args) throws IOException {
    var report = new Properties();
    try (var input = Files.newInputStream(Path.of(args[args.length - 1]))) {
      report.load(input);
    }
    report.setProperty(ARGUMENTS, String.join(" ", args));
    System.getenv().forEach((name, value) -> {
      if (name.startsWith("SONAR_")) {
        report.setProperty(ENVIRONMENT_PREFIX + name, value);
      }
    });
    var outputFile = List.of(args).stream().filter(argument -> argument.startsWith(OUTPUT_OPTION)).map(argument -> argument.substring(OUTPUT_OPTION.length())).findFirst();
    if (outputFile.isPresent()) {
      // The tool also refuses to overwrite an existing file
      try (var output = Files.newOutputStream(Path.of(outputFile.get()), StandardOpenOption.CREATE_NEW)) {
        report.store(output, null);
      }
    } else {
      System.out.println("##teamcity[inspection]");
    }
    var exitCode = System.getenv(EXIT_CODE_VARIABLE);
    System.exit(exitCode == null ? 0 : Integer.parseInt(exitCode));
  }
}
