import { spawnSync } from "node:child_process";
import path from "node:path";

const MIN_JAVA_VERSION = 21;

/**
 * Finds Java used to run the tool.
 */
class JavaLocator {
  /**
   * Returns the first Java, which is new enough. It checks the `JAVA_HOME` environment variable first and `PATH` afterward.
   *
   * @returns path to the Java executable
   * @throws {Error} when there is no such Java
   */
  find(): string {
    const candidateList = process.env.JAVA_HOME ? [path.join(process.env.JAVA_HOME, "bin", "java"), "java"] : ["java"];
    const rejectedList: string[] = [];
    for (const candidate of candidateList) {
      const version = this.#getVersion(candidate);
      // Java 8 and older versions use the format 1.8.0, so they are also considered as old. A description of a problem is not a number, so it is rejected as well.
      if (Number.parseInt(version) >= MIN_JAVA_VERSION) {
        return candidate;
      }
      rejectedList.push(`  ${candidate}: ${version}`);
    }
    throw new Error(
      `Java ${MIN_JAVA_VERSION} or newer is required, but none of the following can be used:\n${rejectedList.join("\n")}\n` +
        "Install a newer Java and add it to PATH or set the JAVA_HOME environment variable.",
    );
  }

  /**
   * Returns the version of Java or a description of the problem, when the version is not available.
   *
   * @param java path to the Java executable
   * @returns version or description of the problem
   */
  #getVersion(java: string): string {
    // The version is printed to the standard error output, e.g. openjdk version "21.0.5" 2024-10-15 LTS
    const { error, stderr } = spawnSync(java, ["-version"], { encoding: "utf8" });
    if (error) {
      return "not found";
    } else {
      // Java prints only an error, when it cannot be started, e.g. because of an invalid option in the JDK_JAVA_OPTIONS environment variable
      const message = stderr.trim().split(/\r?\n/).join("\n    ");
      return / version "([^"]+)"/.exec(stderr)?.[1] ?? `failed with the following message:\n    ${message}`;
    }
  }
}

export default new JavaLocator();
