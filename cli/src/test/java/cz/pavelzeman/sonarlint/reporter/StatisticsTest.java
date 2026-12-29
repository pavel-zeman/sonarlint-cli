package cz.pavelzeman.sonarlint.reporter;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.sonarsource.sonarlint.core.rpc.protocol.client.issue.RaisedFindingDto;
import org.sonarsource.sonarlint.core.rpc.protocol.common.ImpactSeverity;
import org.sonarsource.sonarlint.core.rpc.protocol.common.IssueSeverity;

class StatisticsTest {

  private static final String MESSAGE = "Message";

  @Test
  void reportIssues() {
    var secondFileUri = ReporterTestHelper.BASE_DIR.resolve("b.js").toUri();
    Map<URI, Collection<RaisedFindingDto>> issues = Map.of(
        ReporterTestHelper.FILE_URI, List.of(
            ReporterTestHelper.createStandardIssue(MESSAGE, IssueSeverity.MINOR, null),
            ReporterTestHelper.createMqrIssue(MESSAGE, ImpactSeverity.LOW, ImpactSeverity.HIGH)
        ),
        secondFileUri, List.of(
            ReporterTestHelper.createStandardIssue(MESSAGE, IssueSeverity.MINOR, null),
            ReporterTestHelper.createStandardIssue(ReporterTestHelper.RULE_KEY_WITHOUT_DESCRIPTION, MESSAGE, IssueSeverity.BLOCKER, null)
        )
    );
    var expected = """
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
        """;
    assertEquals(expected, report(issues));
  }

  @Test
  void reportIssuesWithoutIssues() {
    var expected = """
        Statistics:
          Files with issues: 0
          Violated rules: 0
          Total issues: 0
          Issues by severity:
            BLOCKER: 0
            CRITICAL: 0
            MAJOR: 0
            MINOR: 0
            INFO: 0
          Issues by type:
            CODE_SMELL: 0
            BUG: 0
            VULNERABILITY: 0
            SECURITY_HOTSPOT: 0
        """;
    assertEquals(expected, report(Map.of()));
  }

  @ParameterizedTest
  @CsvSource({
      "INFO, 4",
      "MINOR, 3",
      "MAJOR, 2",
      "CRITICAL, 2",
      "BLOCKER, 1"
  })
  void countIssues(IssueSeverity minimumSeverity, long expected) {
    Map<URI, Collection<RaisedFindingDto>> issues = Map.of(
        ReporterTestHelper.FILE_URI, List.of(
            ReporterTestHelper.createStandardIssue(MESSAGE, IssueSeverity.INFO, null),
            // The maximum impact severity corresponds to CRITICAL
            ReporterTestHelper.createMqrIssue(MESSAGE, ImpactSeverity.LOW, ImpactSeverity.HIGH)
        ),
        ReporterTestHelper.BASE_DIR.resolve("b.js").toUri(), List.of(
            ReporterTestHelper.createStandardIssue(MESSAGE, IssueSeverity.MINOR, null),
            ReporterTestHelper.createStandardIssue(MESSAGE, IssueSeverity.BLOCKER, null)
        )
    );
    var statistics = new Statistics(ReporterTestHelper.createRulesRepository(), ReporterTestHelper.CONFIGURATION, System.out);
    assertEquals(expected, statistics.countIssues(issues, minimumSeverity));
    assertEquals(0, statistics.countIssues(Map.of(), minimumSeverity));
  }

  private String report(Map<URI, Collection<RaisedFindingDto>> issues) {
    var output = new ByteArrayOutputStream();
    var statistics = new Statistics(ReporterTestHelper.createRulesRepository(), ReporterTestHelper.CONFIGURATION, new PrintStream(output, true, StandardCharsets.UTF_8));
    statistics.reportIssues(issues);
    return output.toString(StandardCharsets.UTF_8).replace(System.lineSeparator(), "\n");
  }
}
