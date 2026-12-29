package cz.pavelzeman.sonarlint.reporter;

import cz.pavelzeman.sonarlint.Configuration;
import java.io.PrintStream;
import java.net.URI;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.sonarsource.sonarlint.core.commons.RuleType;
import org.sonarsource.sonarlint.core.repository.rules.RulesRepository;
import org.sonarsource.sonarlint.core.rpc.protocol.client.issue.RaisedFindingDto;
import org.sonarsource.sonarlint.core.rpc.protocol.common.IssueSeverity;

/**
 * Prints human-readable statistics of the identified issues. It complements the report selected by {@link ReporterType}, so it cannot be selected on the command line.
 */
public class Statistics extends Reporter {

  public Statistics(RulesRepository rulesRepository, Configuration configuration, PrintStream output) {
    super(rulesRepository, configuration, output);
  }

  @Override
  public void reportIssues(Map<URI, Collection<RaisedFindingDto>> issues) {
    var issueList = issues.values().stream().flatMap(Collection::stream).toList();
    output.println("Statistics:");
    output.printf("  Files with issues: %d%n", issues.size());
    output.printf("  Violated rules: %d%n", issueList.stream().map(RaisedFindingDto::getRuleKey).distinct().count());
    output.printf("  Total issues: %d%n", issueList.size());
    // The enum starts with the lowest severity, but the most severe issues are printed first
    printIssueCounts("severity", List.of(IssueSeverity.values()).reversed(), issueList, this::getIssueSeverity);
    printIssueCounts("type", List.of(RuleType.values()), issueList, issue -> getRule(issue.getRuleKey()).getType());
  }

  /**
   * Counts issues with at least given severity.
   *
   * @param issues map of issues indexed by file URI
   * @param minimumSeverity minimum severity
   * @return Number of issues.
   */
  public long countIssues(Map<URI, Collection<RaisedFindingDto>> issues, IssueSeverity minimumSeverity) {
    // The enum starts with the lowest severity
    return issues.values().stream().flatMap(Collection::stream).filter(issue -> getIssueSeverity(issue).compareTo(minimumSeverity) >= 0).count();
  }

  /**
   * Prints number of issues for each category, including the categories without any issue.
   *
   * @param name name of the categorization
   * @param categories all categories in the order, in which they are printed
   * @param issues issues to count
   * @param classifier function returning category of an issue
   */
  private <T> void printIssueCounts(String name, List<T> categories, Collection<RaisedFindingDto> issues, Function<RaisedFindingDto, T> classifier) {
    var countByCategory = issues.stream().collect(Collectors.groupingBy(classifier, Collectors.counting()));
    output.printf("  Issues by %s:%n", name);
    for (var category : categories) {
      output.printf("    %s: %d%n", category, countByCategory.getOrDefault(category, 0L));
    }
  }
}
