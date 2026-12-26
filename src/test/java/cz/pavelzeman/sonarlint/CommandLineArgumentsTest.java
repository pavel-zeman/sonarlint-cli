package cz.pavelzeman.sonarlint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cz.pavelzeman.sonarlint.reporter.ReporterType;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class CommandLineArgumentsTest {

  private static final String FILE = "sonar-project.properties";

  private static final Map<String, String> TEAMCITY_ENVIRONMENT = Map.of(CommandLineArguments.TEAMCITY_VERSION, "2025.11");

  @Test
  void defaultReporter() {
    assertEquals(new CommandLineArguments(FILE, ReporterType.JSON, null), CommandLineArguments.parse(Map.of(), FILE));
    assertEquals(new CommandLineArguments(FILE, ReporterType.TEAMCITY, null), CommandLineArguments.parse(TEAMCITY_ENVIRONMENT, FILE));
  }

  @ParameterizedTest
  @EnumSource
  void explicitReporter(ReporterType type) {
    var expected = new CommandLineArguments(FILE, type, null);
    for (var name : List.of(type.name(), type.name().toLowerCase(Locale.ROOT))) {
      var option = CommandLineArguments.REPORTER_OPTION + name;
      assertEquals(expected, CommandLineArguments.parse(Map.of(), option, FILE));
      assertEquals(expected, CommandLineArguments.parse(TEAMCITY_ENVIRONMENT, FILE, option));
    }
  }

  @Test
  void outputFile() {
    var outputFile = "report.json";
    var option = CommandLineArguments.OUTPUT_OPTION + outputFile;
    var expected = new CommandLineArguments(FILE, ReporterType.JSON, outputFile);
    assertEquals(expected, CommandLineArguments.parse(Map.of(), option, FILE));
    assertEquals(expected, CommandLineArguments.parse(Map.of(), FILE, option));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "--reporter=xml a", "--reporter= a", "--reporter json a", "--unknown a", "a b", "--reporter=json", "--output= a", "--output b a", "--output=b"})
  void invalidArguments(String commandLine) {
    var args = commandLine.isEmpty() ? new String[0] : commandLine.split(" ");
    var environment = Map.<String, String>of();
    assertThrows(IllegalArgumentException.class, () -> CommandLineArguments.parse(environment, args));
  }
}
