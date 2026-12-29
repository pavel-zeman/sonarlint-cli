package cz.pavelzeman.sonarlint.reporter;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import cz.pavelzeman.sonarlint.Configuration;
import java.io.PrintStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.sonarsource.sonarlint.core.repository.rules.RulesRepository;
import org.sonarsource.sonarlint.core.rpc.protocol.client.issue.RaisedFindingDto;
import org.sonarsource.sonarlint.core.rpc.protocol.common.IssueSeverity;
import org.sonarsource.sonarlint.core.rpc.protocol.common.TextRangeDto;

/**
 * Reporter generating a single JSON document encoded in UTF-8. Properties without a value are omitted.
 */
public class Json extends Reporter {

  // HTML escaping is disabled to keep the messages and rule descriptions readable
  private static final Gson gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

  public Json(RulesRepository rulesRepository, Configuration configuration, PrintStream output) {
    // JSON must be encoded in UTF-8, but the encoding of the standard output depends on the platform
    super(rulesRepository, configuration, new PrintStream(output, true, StandardCharsets.UTF_8));
  }

  @Override
  public void reportIssues(Map<URI, Collection<RaisedFindingDto>> issues) {
    var fileList = issues.entrySet().stream().map(issueEntry -> createFileIssues(issueEntry.getKey(), issueEntry.getValue())).toList();
    output.println(gson.toJson(new Report(fileList, createRules(fileList))));
  }

  private FileIssues createFileIssues(URI fileUri, Collection<RaisedFindingDto> issues) {
    // Use the same separator on all platforms
    var path = getRelativeFilePath(fileUri).toString().replace('\\', '/');
    var issueList = issues.stream().map(issue -> new Issue(issue.getRuleKey(), getIssueSeverity(issue), issue.getPrimaryMessage(), issue.getTextRange())).toList();
    return new FileIssues(path, issueList);
  }

  /**
   * Creates list of rules violated in given files. Each rule is included exactly once.
   *
   * @param fileList list of files with their issues
   * @return List of rules.
   */
  private List<Rule> createRules(List<FileIssues> fileList) {
    return fileList.stream().flatMap(file -> file.issues().stream()).map(Issue::ruleKey).distinct().map(ruleKey -> {
      var rule = getRule(ruleKey);
      return new Rule(ruleKey, rule.getName(), rule.getHtmlDescription(), rule.getType().name());
    }).toList();
  }

  /**
   * Root object of the report.
   */
  private record Report(List<FileIssues> files, List<Rule> rules) {
  }

  /**
   * File with at least one issue. The path is relative to the project base directory.
   */
  private record FileIssues(String path, List<Issue> issues) {
  }

  /**
   * Single issue. The text range is null, if the issue is related to the whole file.
   */
  private record Issue(String ruleKey, IssueSeverity severity, String message, TextRangeDto textRange) {
  }

  /**
   * Rule violated by at least one issue.
   */
  private record Rule(String key, String name, String description, String type) {
  }
}
