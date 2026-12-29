import { execFile, execFileSync, execSync } from "node:child_process";
import { createHash } from "node:crypto";
import { existsSync, mkdirSync, mkdtempSync, readdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import os from "node:os";
import path from "node:path";

import { afterAll, beforeAll, beforeEach, expect, test } from "vitest";

import FileServer from "./file-server.ts";

const VERSION = "1.2.3";
const JAR_URL = `/version/${VERSION}/sonarlint-cli-${VERSION}.jar`;
const PACKAGE_DIRECTORY = path.join(import.meta.dirname, "..");
const TIMEOUT = 60_000;

/** Result of the finished launcher. */
interface Result {
  exitCode: number | string | null | undefined;
  output: string;
  error: string;
}

const directory = mkdtempSync(path.join(os.tmpdir(), "sonarlint-cli-test-"));
const homeDirectory = path.join(directory, "home");
const installedDirectory = path.join(directory, "installed", "node_modules");

let server: FileServer;

/**
 * Builds a JAR file, which is used instead of the tool.
 *
 * @returns path to the JAR file
 */
function buildJar(): string {
  const jar = path.join(directory, "test.jar");
  const classDirectory = path.join(directory, "classes");
  const getTool = (name: string) => (process.env.JAVA_HOME ? path.join(process.env.JAVA_HOME, "bin", name) : name);
  execFileSync(getTool("javac"), ["-d", classDirectory, path.join(import.meta.dirname, "fixture", "TestCli.java")]);
  execFileSync(getTool("jar"), ["--create", "--file", jar, "--main-class", "TestCli", "-C", classDirectory, "."]);
  return jar;
}

/**
 * Installs the package in the same form as it is published.
 *
 * @param cliSha256 checksum of the JAR file
 */
function installPackage(cliSha256: string): void {
  const releaseDirectory = path.join(directory, "release");
  mkdirSync(releaseDirectory);
  const packageJson = JSON.parse(readFileSync(path.join(PACKAGE_DIRECTORY, "package.json"), "utf8")) as object;
  const releasedPackageJson = { ...packageJson, version: VERSION, sonarlint: { cliSha256 } };
  writeFileSync(path.join(releaseDirectory, "package.json"), JSON.stringify(releasedPackageJson));
  const compiler = path.join(PACKAGE_DIRECTORY, "node_modules", "typescript", "bin", "tsc");
  const compilerArgs = [compiler, "-p", "tsconfig.build.json", "--outDir", path.join(releaseDirectory, "dist")];
  execFileSync(process.execPath, compilerArgs, { cwd: PACKAGE_DIRECTORY });
  // The files are already compiled
  execSync("npm pack --ignore-scripts", { cwd: releaseDirectory, stdio: "pipe" });
  const install = `npm install --no-audit --no-fund --prefix installed ./release/sonarlint-cli-${VERSION}.tgz`;
  execSync(install, { cwd: directory, stdio: "pipe" });
}

/**
 * Runs the installed package.
 *
 * @param args command line arguments
 * @returns result of the launcher
 */
function run(...args: string[]): Promise<Result> {
  const env = {
    ...process.env,
    HOME: homeDirectory,
    USERPROFILE: homeDirectory,
    SONARLINT_CLI_JAR: undefined,
    SONARLINT_CLI_BASE_URL: server.getUrl(),
  };
  return new Promise((resolve) => {
    const cli = path.join(installedDirectory, "sonarlint-cli", "dist", "cli.js");
    execFile(process.execPath, [cli, ...args], { env }, (error, output, errorOutput) => {
      resolve({ exitCode: error ? error.code : 0, output, error: errorOutput });
    });
  });
}

beforeAll(async () => {
  const content = readFileSync(buildJar());
  installPackage(createHash("sha256").update(content).digest("hex"));
  server = new FileServer(content);
  await server.start();
}, TIMEOUT);

beforeEach(() => {
  server.requestList.length = 0;
  rmSync(homeDirectory, { recursive: true, force: true });
});

afterAll(() => {
  server.close();
  rmSync(directory, { recursive: true, force: true });
});

test("Run the installed package", { timeout: TIMEOUT }, async () => {
  expect(existsSync(path.join(installedDirectory, ".bin", "sonarlint-cli"))).toBe(true);

  // The standard output contains only the output of the tool
  const first = await run("path with space", "2");
  expect({ ...first, error: first.error.split(/\r?\n/) }).toEqual({
    exitCode: 2,
    output: "path with space|2",
    error: [`Downloading ${server.getUrl()}${JAR_URL}`, "Log of the tool", ""],
  });

  const second = await run("0");
  expect({ ...second, error: second.error.trim() }).toEqual({ exitCode: 0, output: "0", error: "Log of the tool" });
  expect(server.requestList).toEqual([JAR_URL]);
});

test("Support parallel first runs", { timeout: TIMEOUT }, async () => {
  const resultList = await Promise.all(Array.from({ length: 4 }, () => run("0")));
  for (const { exitCode, output, error } of resultList) {
    expect({ exitCode, output }, error).toEqual({ exitCode: 0, output: "0" });
  }
  expect(readdirSync(path.join(homeDirectory, ".sonarlint-cli", "dist", VERSION))).toEqual([path.basename(JAR_URL)]);
});
