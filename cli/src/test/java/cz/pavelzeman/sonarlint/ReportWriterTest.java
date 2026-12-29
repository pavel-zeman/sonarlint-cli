package cz.pavelzeman.sonarlint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReportWriterTest {

  // Non-ASCII characters show that the file is encoded in UTF-8
  private static final String REPORT = "Příliš žluťoučký kůň";

  private static final String EXISTING_CONTENT = "existing";

  private final ByteArrayOutputStream standardOutput = new ByteArrayOutputStream();

  private final PrintStream standardOutputStream = new PrintStream(standardOutput, true, StandardCharsets.UTF_8);

  @TempDir
  private Path directory;

  private Path file;

  @BeforeEach
  void setUp() {
    file = directory.resolve("report.json");
  }

  @Test
  void writeToStandardOutput() {
    new ReportWriter(null, standardOutputStream).write(this::printReport);
    assertEquals(REPORT, standardOutput.toString(StandardCharsets.UTF_8));
  }

  @Test
  void writeToFile() throws IOException {
    var writer = new ReportWriter(file.toString(), standardOutputStream);
    assertFalse(Files.exists(file));
    writer.write(this::printReport);
    assertEquals(REPORT, Files.readString(file));
    assertEquals(0, standardOutput.size());
  }

  @Test
  void existingFile() throws IOException {
    Files.writeString(file, EXISTING_CONTENT);
    var path = file.toString();
    assertThrows(SonarLintException.class, () -> new ReportWriter(path, standardOutputStream));
    assertEquals(EXISTING_CONTENT, Files.readString(file));
  }

  @Test
  void writeToFileCreatedDuringAnalysis() throws IOException {
    var writer = new ReportWriter(file.toString(), standardOutputStream);
    Files.writeString(file, EXISTING_CONTENT);
    assertThrows(SonarLintException.class, () -> writer.write(this::printReport));
    assertEquals(EXISTING_CONTENT, Files.readString(file));
  }

  @Test
  void writeToFileWithError() {
    var writer = new ReportWriter(file.toString(), standardOutputStream);
    // Writing to a closed stream simulates a failure (e.g. full disk), which PrintStream reports only by its error flag
    assertThrows(SonarLintException.class, () -> writer.write(output -> {
      output.close();
      printReport(output);
    }));
  }

  private void printReport(PrintStream output) {
    output.print(REPORT);
  }
}
