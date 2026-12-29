package cz.pavelzeman.sonarlint.reporter;

import cz.pavelzeman.sonarlint.Configuration;
import java.io.PrintStream;
import java.net.URI;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.sonarsource.sonarlint.core.repository.rules.RulesRepository;
import org.sonarsource.sonarlint.core.rpc.protocol.client.issue.RaisedFindingDto;
import org.sonarsource.sonarlint.core.rpc.protocol.common.IssueSeverity;
import org.springframework.util.StringUtils;

/**
 * Reporter for TeamCity CI server.
 */
public class TeamCity extends Reporter {

  /** Set of all violated rules indexed by rule key (e.g. javascript:S1234). */
  private final Set<String> ruleSet;

  public TeamCity(RulesRepository rulesRepository, Configuration configuration, PrintStream output) {
    super(rulesRepository, configuration, output);
    ruleSet = new HashSet<>();
  }

  /**
   * Escapes string for TeamCity output using '|' character.
   *
   * @param input string to escape
   * @return Escaped string.
   */
  private String escapeString(String input) {
    if (input == null) {
      input = "";
    }
    return input
        .replace("|", "||")
        .replace("\n", "|n")
        .replace("\r", "|r")
        .replace("'", "|'")
        .replace("[", "|[")
        .replace("]", "|]");
  }

  /**
   * Converts issue severity to TeamCity severity.
   *
   * @param severity issue severity
   * @return TeamCity severity.
   */
  private String convertSeverity(IssueSeverity severity) {
    return switch (severity) {
      case BLOCKER, CRITICAL -> "ERROR";
      case MAJOR -> "WARNING";
      case MINOR, INFO -> "WEAK WARNING";
    };
  }

  @Override
  public void reportIssues(Map<URI, Collection<RaisedFindingDto>> issues) {
    for (var issueEntry : issues.entrySet()) {
      var relativeFilePath = getRelativeFilePath(issueEntry.getKey());
      for (var issue : issueEntry.getValue()) {
        reportIssue(issue, relativeFilePath);
      }
    }
  }

  @SuppressWarnings("java:S2259") // issue.getTextRange() cannot be null, because we check for null just before using it
  private void reportIssue(RaisedFindingDto issue, Path relativeFilePath) {
    var ruleKey = issue.getRuleKey();
    if (!ruleSet.contains(ruleKey)) {
      // Each rule must be output exactly once
      ruleSet.add(ruleKey);
      var rule = getRule(ruleKey);
      output.printf("##teamcity[inspectionType id='%s' name='%s' description='%s' category='%s']%n",
          ruleKey,
          escapeString(ruleKey + " - " + rule.getName()),
          // Description is mandatory, so use name as description, if name is not available
          escapeString(StringUtils.hasText(rule.getHtmlDescription()) ? rule.getHtmlDescription() : rule.getName()),
          rule.getType().name()
      );
    }
    // Output the issue itself
    output.printf("##teamcity[inspection typeId='%s' message='%s' file='%s' line='%d' severity='%s']%n",
        ruleKey,
        escapeString(issue.getPrimaryMessage()),
        escapeString(relativeFilePath.toString()),
        issue.getTextRange() == null ? 0 : issue.getTextRange().getStartLine(),
        convertSeverity(getIssueSeverity(issue))
    );
  }
}
