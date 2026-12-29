import { spawnSync } from "node:child_process";
import path from "node:path";

import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";

import JavaLocator from "../src/java-locator.ts";

vi.mock("node:child_process");

const JAVA_HOME = path.join("directory", "jdk");
const JAVA_HOME_EXECUTABLE = path.join(JAVA_HOME, "bin", "java");
const PATH_EXECUTABLE = "java";

/**
 * Sets the installed versions of Java.
 *
 * @param versionByExecutable versions indexed by the paths to the executables, other executables do not exist
 */
function mockJava(versionByExecutable: Record<string, string>): void {
  vi.mocked(spawnSync).mockImplementation((executable) => {
    const version = versionByExecutable[executable];
    const result = version
      ? { stderr: `Picked up JAVA_TOOL_OPTIONS: -Xmx1g\nopenjdk version "${version}" 2024-10-15 LTS\n` }
      : { error: new Error(`spawnSync ${executable} ENOENT`), stderr: null };
    return result as unknown as ReturnType<typeof spawnSync>;
  });
}

beforeEach(() => {
  vi.stubEnv("JAVA_HOME", JAVA_HOME);
});

afterEach(() => {
  vi.unstubAllEnvs();
});

describe("find", () => {
  test.each(["21", "21.0.5", "25-ea", "100.0.1"])("Accept version %s", (version) => {
    mockJava({ [JAVA_HOME_EXECUTABLE]: version });
    expect(JavaLocator.find()).toBe(JAVA_HOME_EXECUTABLE);
    expect(spawnSync).toHaveBeenCalledWith(JAVA_HOME_EXECUTABLE, ["-version"], { encoding: "utf8" });
  });

  test.each(["1.8.0_202", "17.0.9", "20", "unknown"])("Reject version %s", (version) => {
    mockJava({ [JAVA_HOME_EXECUTABLE]: version, [PATH_EXECUTABLE]: version });
    expect(() => JavaLocator.find()).toThrow(
      "Java 21 or newer is required, but none of the following can be used:\n" +
        `  ${JAVA_HOME_EXECUTABLE}: ${version}\n` +
        `  ${PATH_EXECUTABLE}: ${version}\n` +
        "Install a newer Java and add it to PATH or set the JAVA_HOME environment variable.",
    );
  });

  test("Show the message of Java, which cannot be started", () => {
    const stderr = "NOTE: Picked up JDK_JAVA_OPTIONS: -Xmx1wrong\r\nInvalid maximum heap size: -Xmx1wrong\r\n";
    vi.mocked(spawnSync).mockReturnValue({ stderr } as ReturnType<typeof spawnSync>);
    expect(() => JavaLocator.find()).toThrow(
      `  ${PATH_EXECUTABLE}: failed with the following message:\n` +
        "    NOTE: Picked up JDK_JAVA_OPTIONS: -Xmx1wrong\n" +
        "    Invalid maximum heap size: -Xmx1wrong\n" +
        "Install a newer Java",
    );
  });

  test("Prefer JAVA_HOME to PATH", () => {
    mockJava({ [JAVA_HOME_EXECUTABLE]: "21.0.5", [PATH_EXECUTABLE]: "25" });
    expect(JavaLocator.find()).toBe(JAVA_HOME_EXECUTABLE);
  });

  test("Use PATH, when Java in JAVA_HOME is old", () => {
    mockJava({ [JAVA_HOME_EXECUTABLE]: "17.0.9", [PATH_EXECUTABLE]: "21.0.5" });
    expect(JavaLocator.find()).toBe(PATH_EXECUTABLE);
  });

  test.each(["", undefined])("Use only PATH, when JAVA_HOME is %j", (javaHome) => {
    vi.stubEnv("JAVA_HOME", javaHome);
    mockJava({});
    expect(() => JavaLocator.find()).toThrow(`can be used:\n  ${PATH_EXECUTABLE}: not found\nInstall`);
  });
});
