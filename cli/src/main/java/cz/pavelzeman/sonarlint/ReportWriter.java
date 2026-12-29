package cz.pavelzeman.sonarlint;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.function.Consumer;

/**
 * Writes the report to the output file or to the standard output, if there is no output file. An existing file is never overwritten.
 */
public class ReportWriter {

  /**
   * Path to the output file or {@code null}, if the report is written to the standard output.
   */
  private final Path outputFile;

  private final PrintStream standardOutput;

  /**
   * Creates a writer. The output file is checked already here, so that the tool fails before running the analysis, which can take a long time.
   *
   * @param outputFile path to the output file or {@code null} to use the standard output
   * @param standardOutput stream used, if there is no output file
   * @throws SonarLintException when the output file already exists
   */
  public ReportWriter(String outputFile, PrintStream standardOutput) {
    this.outputFile = outputFile == null ? null : Path.of(outputFile);
    this.standardOutput = standardOutput;
    if (this.outputFile != null && Files.exists(this.outputFile)) {
      throw new SonarLintException("Output file already exists: " + outputFile);
    }
  }

  /**
   * Writes the report. The output file is created only now, so that a failed analysis does not leave an empty file, which would make the next run fail.
   *
   * @param report function writing the report to the given stream
   * @throws SonarLintException when the output file cannot be created or written
   */
  public void write(Consumer<PrintStream> report) {
    if (outputFile == null) {
      report.accept(standardOutput);
    } else {
      writeToFile(report);
    }
  }

  private void writeToFile(Consumer<PrintStream> report) {
    // CREATE_NEW fails, if the file was created by someone else during the analysis
    try (var output = new PrintStream(Files.newOutputStream(outputFile, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE), false, StandardCharsets.UTF_8)) {
      report.accept(output);
      // PrintStream does not throw exceptions, so a failure (e.g. full disk) must be checked explicitly
      if (output.checkError()) {
        throw new SonarLintException("Error when writing output file: " + outputFile);
      }
    } catch (IOException e) {
      throw new SonarLintException("Error when creating output file: " + outputFile, e);
    }
  }
}
