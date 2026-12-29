import { spawn } from "node:child_process";
import { EventEmitter } from "node:events";

import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";

const getJar = vi.fn<() => Promise<string>>();
const find = vi.fn<() => string>();

vi.mock("node:child_process");
vi.mock("../src/jar-provider.ts", () => ({ default: { getJar } }));
vi.mock("../src/java-locator.ts", () => ({ default: { find } }));

const JAVA = "path/to/java";
const JAR = "path/to/cli.jar";
const SIGNAL_LIST = ["SIGINT", "SIGTERM"] as const;
const originalArgv = process.argv;

/** Process of the tool. */
class ChildProcess extends EventEmitter {
  readonly kill = vi.fn();
}

let child: ChildProcess;

beforeEach(() => {
  child = new ChildProcess();
  process.argv = ["node", "cli.js", "--reporter=json", "sonar-project.properties"];
  // The module runs the tool, when it is imported, so each test needs a new instance of it
  vi.resetModules();
  find.mockReturnValue(JAVA);
  getJar.mockResolvedValue(JAR);
  vi.mocked(spawn).mockReturnValue(child as unknown as ReturnType<typeof spawn>);
  vi.spyOn(console, "error").mockReturnValue();
});

afterEach(() => {
  process.argv = originalArgv;
  process.exitCode = undefined;
  for (const signal of SIGNAL_LIST) {
    process.removeAllListeners(signal);
  }
  vi.resetAllMocks();
});

/**
 * Runs the launcher.
 *
 * @param action action executed after the start of the tool, it must finish the tool
 */
async function run(action: () => void): Promise<void> {
  const promise = import("../src/cli.ts");
  await vi.waitFor(() => {
    expect(child.listenerCount("exit")).toBe(1);
  });
  action();
  await promise;
}

describe("Run the tool", () => {
  test.each([0, 1, 2])("Return exit code %d", async (code) => {
    await run(() => child.emit("exit", code, null));
    expect(process.exitCode).toBe(code);
    const args = ["-jar", JAR, "--reporter=json", "sonar-project.properties"];
    expect(spawn).toHaveBeenCalledExactlyOnceWith(JAVA, args, { stdio: "inherit" });
    expect(console.error).not.toHaveBeenCalled();
  });

  test.each([
    ["SIGINT", 130],
    ["SIGKILL", 137],
    ["SIGTERM", 143],
  ])("Convert signal %s to exit code %d", async (signal, exitCode) => {
    await run(() => child.emit("exit", null, signal));
    expect(process.exitCode).toBe(exitCode);
  });

  test.each(SIGNAL_LIST)("Forward signal %s", async (signal) => {
    await run(() => {
      process.emit(signal);
      child.emit("exit", 0, null);
    });
    expect(child.kill).toHaveBeenCalledExactlyOnceWith(signal);
  });
});

describe("Report an error", () => {
  test("Report a failed start of Java", async () => {
    await run(() => child.emit("error", new Error("spawn EACCES")));
    expect(process.exitCode).toBe(1);
    expect(console.error).toHaveBeenCalledExactlyOnceWith("spawn EACCES");
  });

  test("Report missing Java before getting the JAR file", async () => {
    find.mockImplementation(() => {
      throw new Error("Java is missing");
    });
    await import("../src/cli.ts");
    expect(process.exitCode).toBe(1);
    expect(console.error).toHaveBeenCalledExactlyOnceWith("Java is missing");
    expect(getJar).not.toHaveBeenCalled();
  });

  test("Report the cause of a failed download", async () => {
    const cause = new Error("HTTP status 404");
    getJar.mockRejectedValue(new Error("Download failed", { cause }));
    await import("../src/cli.ts");
    expect(process.exitCode).toBe(1);
    expect(vi.mocked(console.error).mock.calls).toEqual([["Download failed"], ["Caused by:", cause]]);
    expect(spawn).not.toHaveBeenCalled();
  });
});
