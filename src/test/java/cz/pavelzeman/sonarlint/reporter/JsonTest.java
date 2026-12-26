package cz.pavelzeman.sonarlint.reporter;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.JsonParser;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.sonarsource.sonarlint.core.rpc.protocol.client.issue.RaisedFindingDto;

class JsonTest {

  @Test
  void reportIssues() {
    var expected = """
        {
          "files": [
            {
              "path": "src/a.js",
              "issues": [
                {
                  "ruleKey": "js:S1", "severity": "MINOR", "message": "Too many <long> 'name'",
                  "textRange": {"startLine": 1, "startLineOffset": 2, "endLine": 3, "endLineOffset": 4}
                },
                {"ruleKey": "js:S1", "severity": "CRITICAL", "message": "File issue"}
              ]
            }
          ],
          "rules": [{"key": "js:S1", "name": "Rule", "description": "<p>Text</p>", "type": "CODE_SMELL"}]
        }
        """;
    assertReport(expected, ReporterTestHelper.ISSUES);
  }

  @Test
  void reportIssuesWithoutIssues() {
    assertReport("{\"files\": [], \"rules\": []}", Map.of());
  }

  private void assertReport(String expected, Map<URI, Collection<RaisedFindingDto>> issues) {
    // JSON must be encoded in UTF-8 regardless of the encoding of the original stream
    var actual = ReporterTestHelper.report(ReporterType.JSON, issues, StandardCharsets.US_ASCII);
    assertEquals(JsonParser.parseString(expected), JsonParser.parseString(actual));
  }
}
