package cz.pavelzeman.sonarlint.reporter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cz.pavelzeman.sonarlint.SonarLintException;
import java.net.URI;
import java.util.Collection;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.sonarsource.sonarlint.core.rpc.protocol.client.issue.RaisedFindingDto;
import org.sonarsource.sonarlint.core.rpc.protocol.common.ImpactSeverity;
import org.sonarsource.sonarlint.core.rpc.protocol.common.IssueSeverity;

class ReporterTest {

  private static final String MESSAGE = "Message";

  private final Reporter reporter = new Reporter(ReporterTestHelper.createRulesRepository(), ReporterTestHelper.CONFIGURATION, System.out) {
    @Override
    public void reportIssues(Map<URI, Collection<RaisedFindingDto>> issues) {
      throw new UnsupportedOperationException("Only the methods of the base class are tested");
    }
  };

  @Test
  void getRelativeFilePath() {
    assertEquals(ReporterTestHelper.FILE, reporter.getRelativeFilePath(ReporterTestHelper.FILE_URI));
  }

  @Test
  void getRule() {
    assertEquals("Rule", reporter.getRule(ReporterTestHelper.RULE_KEY).getName());
  }

  @ParameterizedTest
  @EnumSource
  void getIssueSeverityStandardMode(IssueSeverity severity) {
    assertEquals(severity, reporter.getIssueSeverity(ReporterTestHelper.createStandardIssue(MESSAGE, severity, null)));
  }

  @ParameterizedTest
  @CsvSource({
      "INFO, INFO, INFO",
      "INFO, LOW, MINOR",
      "INFO, MEDIUM, MAJOR",
      "INFO, HIGH, CRITICAL",
      "INFO, BLOCKER, BLOCKER",

      // The maximum severity is used regardless of the order of the impacts
      "LOW, HIGH, CRITICAL",
      "HIGH, LOW, CRITICAL"
  })
  void getIssueSeverityMqrMode(ImpactSeverity maintainabilitySeverity, ImpactSeverity reliabilitySeverity, IssueSeverity expected) {
    assertEquals(expected, reporter.getIssueSeverity(ReporterTestHelper.createMqrIssue(MESSAGE, maintainabilitySeverity, reliabilitySeverity)));
  }

  @Test
  void getIssueSeverityNull() {
    var issue = ReporterTestHelper.createStandardIssue(MESSAGE, null, null);
    assertThrows(SonarLintException.class, () -> reporter.getIssueSeverity(issue));
  }
}
