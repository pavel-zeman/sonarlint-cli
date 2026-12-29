package cz.pavelzeman.sonarlint.reporter;

import cz.pavelzeman.sonarlint.Configuration;
import cz.pavelzeman.sonarlint.SonarLintException;
import java.io.PrintStream;
import java.net.URI;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Map;
import org.sonarsource.sonarlint.core.repository.rules.RulesRepository;
import org.sonarsource.sonarlint.core.rpc.protocol.client.issue.RaisedFindingDto;
import org.sonarsource.sonarlint.core.rpc.protocol.common.ImpactSeverity;
import org.sonarsource.sonarlint.core.rpc.protocol.common.IssueSeverity;
import org.sonarsource.sonarlint.core.rule.extractor.SonarLintRuleDefinition;

/**
 * Base class of all reporters, which output the identified issues in a specific format.
 */
public abstract class Reporter {

  /** Stream, which the report is written to. */
  protected final PrintStream output;

  private final RulesRepository rulesRepository;

  private final Configuration configuration;

  protected Reporter(RulesRepository rulesRepository, Configuration configuration, PrintStream output) {
    this.rulesRepository = rulesRepository;
    this.configuration = configuration;
    this.output = output;
  }

  /**
   * Outputs issues to the output stream.
   *
   * @param issues map of issues indexed by file URI
   */
  public abstract void reportIssues(Map<URI, Collection<RaisedFindingDto>> issues);

  /**
   * Returns path of given file relative to the project base directory.
   *
   * @param fileUri file URI
   * @return Relative path.
   */
  protected Path getRelativeFilePath(URI fileUri) {
    return Path.of(configuration.projectBaseDir()).relativize(Path.of(fileUri));
  }

  /**
   * Returns definition of the rule violated by an issue.
   *
   * @param ruleKey rule key (e.g. javascript:S1234)
   * @return Rule definition.
   */
  @SuppressWarnings({"java:S3655", "OptionalGetWithoutIsPresent"}) // We know that the rule is present, because the issue refers to it
  protected SonarLintRuleDefinition getRule(String ruleKey) {
    return rulesRepository.getRule(configuration.host(), ruleKey).get();
  }

  /**
   * Returns issue severity. In MQR mode, the maximum impact severity is converted to the corresponding issue severity.
   *
   * @param issue issue to get the severity of
   * @return Issue severity.
   */
  protected IssueSeverity getIssueSeverity(RaisedFindingDto issue) {
    var severityMode = issue.getSeverityMode();
    var severity = severityMode.isLeft() ? severityMode.getLeft().getSeverity() : null;
    var impacts = severityMode.isRight() ? severityMode.getRight().getImpacts() : null;
    if (impacts != null) {
      // Convert maximum impact severity to issue severity
      var maxImpactSeverity = ImpactSeverity.INFO;
      for (var impact : impacts) {
        if (impact.getImpactSeverity().ordinal() > maxImpactSeverity.ordinal()) {
          maxImpactSeverity = impact.getImpactSeverity();
        }
      }
      severity = switch (maxImpactSeverity) {
        case BLOCKER -> IssueSeverity.BLOCKER;
        case HIGH -> IssueSeverity.CRITICAL;
        case MEDIUM -> IssueSeverity.MAJOR;
        case LOW -> IssueSeverity.MINOR;
        case INFO -> IssueSeverity.INFO;
      };
    }
    if (severity == null) {
      throw new SonarLintException("Invalid issue severity (null)");
    }
    return severity;
  }
}
