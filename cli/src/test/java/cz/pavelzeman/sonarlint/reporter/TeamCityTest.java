package cz.pavelzeman.sonarlint.reporter;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.sonarsource.sonarlint.core.rpc.protocol.client.issue.RaisedFindingDto;
import org.sonarsource.sonarlint.core.rpc.protocol.common.IssueSeverity;

class TeamCityTest {

  private static final String MESSAGE = "Message";

  @Test
  void reportIssues() {
    var expected = """
        ##teamcity[inspectionType id='js:S1' name='js:S1 - Rule' description='<p>Text</p>' category='CODE_SMELL']
        ##teamcity[inspection typeId='js:S1' message='Too many <long> |'name|'' file='%1$s' line='1' severity='WEAK WARNING']
        ##teamcity[inspection typeId='js:S1' message='File issue' file='%1$s' line='0' severity='ERROR']
        """.formatted(ReporterTestHelper.FILE);
    assertEquals(expected, report(ReporterTestHelper.ISSUES));
  }

  @Test
  void reportIssuesWithoutIssues() {
    assertEquals("", report(Map.of()));
  }

  @Test
  void reportIssuesRuleWithoutDescription() {
    var issue = ReporterTestHelper.createStandardIssue(ReporterTestHelper.RULE_KEY_WITHOUT_DESCRIPTION, MESSAGE, IssueSeverity.MAJOR, null);
    // The rule name is used as the description
    var expected = """
        ##teamcity[inspectionType id='js:S2' name='js:S2 - Rule |[2|]' description='Rule |[2|]' category='SECURITY_HOTSPOT']
        ##teamcity[inspection typeId='js:S2' message='Message' file='%s' line='0' severity='WARNING']
        """.formatted(ReporterTestHelper.FILE);
    assertEquals(expected, report(createIssues(issue)));
  }

  @Test
  void reportIssuesEscapedMessage() {
    assertInspection("a||b|nc|rd|'e|[f|]", "WARNING", "a|b\nc\rd'e[f]", IssueSeverity.MAJOR);
  }

  @Test
  void reportIssuesNullMessage() {
    assertInspection("", "WARNING", null, IssueSeverity.MAJOR);
  }

  @Test
  void reportIssuesEscapedFilePath() {
    // Character | is not tested, because it is not allowed in file names on Windows
    var fileUri = ReporterTestHelper.BASE_DIR.resolve("[id]'s.js").toUri();
    var issue = ReporterTestHelper.createStandardIssue(MESSAGE, IssueSeverity.MAJOR, null);
    var expected = """
        ##teamcity[inspectionType id='js:S1' name='js:S1 - Rule' description='<p>Text</p>' category='CODE_SMELL']
        ##teamcity[inspection typeId='js:S1' message='Message' file='|[id|]|'s.js' line='0' severity='WARNING']
        """;
    assertEquals(expected, report(Map.of(fileUri, List.of(issue))));
  }

  @ParameterizedTest
  @CsvSource({
      "BLOCKER, ERROR",
      "CRITICAL, ERROR",
      "MAJOR, WARNING",
      "MINOR, WEAK WARNING",
      "INFO, WEAK WARNING"
  })
  void reportIssuesSeverity(IssueSeverity severity, String expectedSeverity) {
    assertInspection(MESSAGE, expectedSeverity, MESSAGE, severity);
  }

  private void assertInspection(String expectedMessage, String expectedSeverity, String message, IssueSeverity severity) {
    var expected = """
        ##teamcity[inspectionType id='js:S1' name='js:S1 - Rule' description='<p>Text</p>' category='CODE_SMELL']
        ##teamcity[inspection typeId='js:S1' message='%s' file='%s' line='0' severity='%s']
        """.formatted(expectedMessage, ReporterTestHelper.FILE, expectedSeverity);
    assertEquals(expected, report(createIssues(ReporterTestHelper.createStandardIssue(message, severity, null))));
  }

  private Map<URI, Collection<RaisedFindingDto>> createIssues(RaisedFindingDto issue) {
    return Map.of(ReporterTestHelper.FILE_URI, List.of(issue));
  }

  private String report(Map<URI, Collection<RaisedFindingDto>> issues) {
    return ReporterTestHelper.report(ReporterType.TEAMCITY, issues, StandardCharsets.UTF_8).replace(System.lineSeparator(), "\n");
  }
}
