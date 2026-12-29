package cz.pavelzeman.sonarlint;

import org.sonar.api.Plugin;
import org.sonar.api.batch.sensor.Sensor;
import org.sonar.api.batch.sensor.SensorContext;
import org.sonar.api.batch.sensor.SensorDescriptor;
import org.sonar.api.rule.RuleKey;
import org.sonar.api.server.rule.RulesDefinition;

/**
 * Minimal analyzer, which {@link SonarQubeServer} provides instead of the real XML analyzer. It raises one issue on the first line of each XML file.
 * It is loaded by an isolated class loader, so it can use only the SonarQube API and its own nested classes.
 */
public class AnalyzerPlugin implements Plugin {

  static final String LANGUAGE = "xml";

  static final String RULE = "S1";

  static final String RULE_NAME = "Test rule";

  static final String RULE_DESCRIPTION = "Test description";

  static final String MESSAGE = "Test issue";

  /** Properties, whose values are appended to the message. */
  static final String FIRST_PROPERTY = "sonar.test.firstProperty";

  static final String SECOND_PROPERTY = "sonar.test.second";

  @Override
  public void define(Context context) {
    context.addExtensions(TestRulesDefinition.class, TestSensor.class);
  }

  /**
   * Defines the only rule of the analyzer.
   */
  public static class TestRulesDefinition implements RulesDefinition {

    @Override
    public void define(Context context) {
      var repository = context.createRepository(LANGUAGE, LANGUAGE);
      repository.createRule(RULE).setName(RULE_NAME).setHtmlDescription(RULE_DESCRIPTION);
      repository.done();
    }
  }

  /**
   * Raises the issues.
   */
  public static class TestSensor implements Sensor {

    @Override
    public void describe(SensorDescriptor descriptor) {
      descriptor.name("Test sensor");
    }

    @Override
    public void execute(SensorContext context) {
      var configuration = context.config();
      var message = MESSAGE + configuration.get(FIRST_PROPERTY).orElse("") + configuration.get(SECOND_PROPERTY).orElse("");
      var fileSystem = context.fileSystem();
      for (var file : fileSystem.inputFiles(fileSystem.predicates().hasLanguage(LANGUAGE))) {
        var issue = context.newIssue().forRule(RuleKey.of(LANGUAGE, RULE));
        issue.at(issue.newLocation().on(file).at(file.selectLine(1)).message(message)).save();
      }
    }
  }
}
