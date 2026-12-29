#!/usr/bin/env node
import { spawn } from "node:child_process";
import os from "node:os";

import JarProvider from "./jar-provider.ts";
import JavaLocator from "./java-locator.ts";

/**
 * Runs the tool and waits for its end.
 *
 * @param java path to the Java executable
 * @param jar path to the JAR file of the tool
 * @returns exit code of the tool
 */
function run(java: string, jar: string): Promise<number | null> {
  return new Promise((resolve, reject) => {
    const child = spawn(java, ["-jar", jar, ...process.argv.slice(2)], { stdio: "inherit" });
    // Without the handlers, this process would end immediately and the tool would keep running
    for (const signal of ["SIGINT", "SIGTERM"] as const) {
      process.on(signal, () => child.kill(signal));
    }
    child.on("error", reject);
    child.on("exit", (code, signal) => {
      // If the process was terminated by a signal, there is no code and the result is the same as in a shell
      resolve(signal ? 128 + os.constants.signals[signal] : code);
    });
  });
}

try {
  // Java is checked first, because the JAR file is not needed without it
  const java = JavaLocator.find();
  process.exitCode = await run(java, await JarProvider.getJar());
} catch (error) {
  const { message, cause } = error as Error;
  console.error(message);
  if (cause) {
    console.error("Caused by:", cause);
  }
  process.exitCode = 1;
}
