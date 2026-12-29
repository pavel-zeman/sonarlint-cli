package cz.pavelzeman.sonarlint.reporter;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import cz.pavelzeman.sonarlint.Configuration;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.sonar.api.server.rule.RulesDefinition.Context;
import org.sonarsource.sonarlint.core.commons.log.LogOutput.Level;
import org.sonarsource.sonarlint.core.repository.rules.RulesRepository;
import org.sonarsource.sonarlint.core.rpc.protocol.backend.rules.ImpactDto;
import org.sonarsource.sonarlint.core.rpc.protocol.client.issue.RaisedFindingDto;
import org.sonarsource.sonarlint.core.rpc.protocol.client.issue.RaisedIssueDto;
import org.sonarsource.sonarlint.core.rpc.protocol.common.CleanCodeAttribute;
import org.sonarsource.sonarlint.core.rpc.protocol.common.Either;
import org.sonarsource.sonarlint.core.rpc.protocol.common.ImpactSeverity;
import org.sonarsource.sonarlint.core.rpc.protocol.common.IssueSeverity;
import org.sonarsource.sonarlint.core.rpc.protocol.common.MQRModeDetails;
import org.sonarsource.sonarlint.core.rpc.protocol.common.RuleType;
import org.sonarsource.sonarlint.core.rpc.protocol.common.SoftwareQuality;
import org.sonarsource.sonarlint.core.rpc.protocol.common.StandardModeDetails;
import org.sonarsource.sonarlint.core.rpc.protocol.common.TextRangeDto;
import org.sonarsource.sonarlint.core.rule.extractor.SonarLintRuleDefinition;

/**
 * Provides test data and helper methods shared by the tests of the reporters.
 */
class ReporterTestHelper {

  static final String RULE_KEY = "js:S1";

  /**
   * Key of a security hotspot rule. {@link SonarLintRuleDefinition} does not provide the HTML description of such rules, only the description sections.
   */
  static final String RULE_KEY_WITHOUT_DESCRIPTION = "js:S2";

  static final Path FILE = Path.of("src", "a.js");

  static final Path BASE_DIR = Path.of("base").toAbsolutePath();

  static final URI FILE_URI = BASE_DIR.resolve(FILE).toUri();

  static final Configuration CONFIGURATION =
      new Configuration("http://localhost", "token", null, "project", new String[] {"."}, null, BASE_DIR.toString(), Level.INFO, Map.of());

  /**
   * Contains one file with an issue in the standard mode and an issue in the MQR mode, which is related to the whole file.
   */
  static final Map<URI, Collection<RaisedFindingDto>> ISSUES = Map.of(FILE_URI, List.of(
      createStandardIssue("Too many <long> 'name'", IssueSeverity.MINOR, new TextRangeDto(1, 2, 3, 4)),
      createMqrIssue("File issue", ImpactSeverity.LOW, ImpactSeverity.HIGH)
  ));

  private ReporterTestHelper() {
    // Private constructor to prevent class instantiation
  }

  /**
   * Reports given issues using a new reporter of given type.
   *
   * @param type reporter type
   * @param issues issues to report
   * @param charset encoding of the stream passed to the reporter
   * @return report decoded as UTF-8
   */
  static String report(ReporterType type, Map<URI, Collection<RaisedFindingDto>> issues, Charset charset) {
    var output = new ByteArrayOutputStream();
    type.createReporter(createRulesRepository(), CONFIGURATION, new PrintStream(output, true, charset)).reportIssues(issues);
    return output.toString(StandardCharsets.UTF_8);
  }

  static RulesRepository createRulesRepository() {
    var context = new Context();
    var newRepository = context.createRepository("js", "js");
    newRepository.createRule("S1").setName("Rule").setHtmlDescription("<p>Text</p>");
    // The type is fully qualified, because its name is the same as the name of the imported RPC type
    newRepository.createRule("S2").setName("Rule [2]").setHtmlDescription("<p>Hotspot</p>").setType(org.sonar.api.rules.RuleType.SECURITY_HOTSPOT);
    newRepository.done();

    var repository = context.repository("js");
    assertNotNull(repository);
    var rule1 = repository.rule("S1");
    assertNotNull(rule1);
    var rule2 = repository.rule("S2");
    assertNotNull(rule2);
    var rules = Map.of(
        RULE_KEY, new SonarLintRuleDefinition(rule1),
        RULE_KEY_WITHOUT_DESCRIPTION, new SonarLintRuleDefinition(rule2)
    );
    return new RulesRepository(null, null) {
      @Override
      public synchronized Optional<SonarLintRuleDefinition> getRule(String connectionId, String ruleKey) {
        return CONFIGURATION.host().equals(connectionId) ? Optional.ofNullable(rules.get(ruleKey)) : Optional.empty();
      }
    };
  }

  static RaisedFindingDto createStandardIssue(String message, IssueSeverity severity, TextRangeDto textRange) {
    return createStandardIssue(RULE_KEY, message, severity, textRange);
  }

  static RaisedFindingDto createStandardIssue(String ruleKey, String message, IssueSeverity severity, TextRangeDto textRange) {
    return createIssue(ruleKey, message, Either.forLeft(new StandardModeDetails(severity, RuleType.CODE_SMELL)), textRange);
  }

  /**
   * Creates issue in the MQR mode, which is related to the whole file.
   *
   * @param message issue message
   * @param maintainabilitySeverity severity of the impact on maintainability
   * @param reliabilitySeverity severity of the impact on reliability
   * @return new issue
   */
  static RaisedFindingDto createMqrIssue(String message, ImpactSeverity maintainabilitySeverity, ImpactSeverity reliabilitySeverity) {
    return createIssue(RULE_KEY, message, Either.forRight(new MQRModeDetails(CleanCodeAttribute.CLEAR, List.of(
        new ImpactDto(SoftwareQuality.MAINTAINABILITY, maintainabilitySeverity),
        new ImpactDto(SoftwareQuality.RELIABILITY, reliabilitySeverity)
    ))), null);
  }

  private static RaisedFindingDto createIssue(String ruleKey, String message, Either<StandardModeDetails, MQRModeDetails> severityMode, TextRangeDto textRange) {
    return new RaisedIssueDto(null, null, ruleKey, message, severityMode, null, false, false, textRange, List.of(), List.of(), null, false, null);
  }
}
