import { createHash } from "node:crypto";
import fs from "node:fs";
import { rename } from "node:fs/promises";
import http from "node:http";
import os from "node:os";
import path from "node:path";

import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, test, vi } from "vitest";

import PackageJson from "../package.json" with { type: "json" };
import JarProvider from "../src/jar-provider.ts";
import FileServer from "./file-server.ts";

// The checksum is set, when the content of the JAR file is known
vi.mock("../package.json", () => ({ default: { version: "1.2.3", sonarlint: { cliSha256: "" } } }));
vi.mock("node:fs/promises", async (importOriginal) => {
  const original = await importOriginal<typeof import("node:fs/promises")>();
  return { ...original, rename: vi.fn(original.rename) };
});

const { version: VERSION } = PackageJson;
const JAR_NAME = `sonarlint-cli-${VERSION}.jar`;
const JAR_URL = `/version/${VERSION}/${JAR_NAME}`;
const CONTENT = Buffer.from("content of the JAR file");
const JAR_VARIABLE = "SONARLINT_CLI_JAR";
const BASE_URL_VARIABLE = "SONARLINT_CLI_BASE_URL";

/** Function missing in older versions of Node.js. */
const proxyHttp = http as { setGlobalProxyFromEnv?: () => void };
const originalSetGlobalProxyFromEnv = proxyHttp.setGlobalProxyFromEnv;

const server = new FileServer(CONTENT);

let homeDirectory: string;
let cacheDirectory: string;
let cachedFile: string;

beforeAll(async () => {
  PackageJson.sonarlint.cliSha256 = createHash("sha256").update(CONTENT).digest("hex");
  await server.start();
});

afterAll(() => {
  server.close();
});

beforeEach(() => {
  homeDirectory = fs.mkdtempSync(path.join(os.tmpdir(), "sonarlint-cli-test-"));
  cacheDirectory = path.join(homeDirectory, ".sonarlint-cli", "dist", VERSION);
  cachedFile = path.join(cacheDirectory, JAR_NAME);
  server.content = CONTENT;
  server.status = 200;
  server.requestList.length = 0;
  server.beforeResponse = undefined;
  vi.stubEnv(JAR_VARIABLE, undefined);
  vi.stubEnv(BASE_URL_VARIABLE, server.getUrl());
  vi.spyOn(os, "homedir").mockReturnValue(homeDirectory);
  vi.spyOn(console, "error").mockReturnValue();
  // The proxy configured on the computer must not be used for the local server
  proxyHttp.setGlobalProxyFromEnv = vi.fn();
});

afterEach(() => {
  vi.unstubAllEnvs();
  vi.restoreAllMocks();
  proxyHttp.setGlobalProxyFromEnv = originalSetGlobalProxyFromEnv;
  fs.rmSync(homeDirectory, { recursive: true });
});

/**
 * Checks that the cache contains only the JAR file, i.e. there are no temporary files left.
 */
async function expectCached(): Promise<void> {
  expect(fs.readdirSync(cacheDirectory)).toEqual([JAR_NAME]);
  expect(await fs.promises.readFile(cachedFile)).toEqual(CONTENT);
}

/**
 * Stores the JAR file to the cache in the same way as a parallel run.
 */
function storeByParallelRun(): void {
  fs.writeFileSync(cachedFile, CONTENT);
}

describe("getJar", () => {
  test("Return the configured file", async () => {
    vi.stubEnv(JAR_VARIABLE, "configured.jar");
    expect(await JarProvider.getJar()).toBe("configured.jar");
    expect(server.requestList).toEqual([]);
  });

  test("Download the file only once", async () => {
    // An empty variable is the same as a missing one
    vi.stubEnv(JAR_VARIABLE, "");
    expect(await JarProvider.getJar()).toBe(cachedFile);
    await expectCached();
    expect(await JarProvider.getJar()).toBe(cachedFile);
    expect(server.requestList).toEqual([JAR_URL]);
    expect(console.error).toHaveBeenCalledExactlyOnceWith(`Downloading ${server.getUrl()}${JAR_URL}`);
  });

  test("Show the progress in a terminal", async () => {
    const write = vi.fn();
    vi.spyOn(process, "stderr", "get").mockReturnValue({ isTTY: true, write } as unknown as typeof process.stderr);
    await JarProvider.getJar();
    expect(write.mock.calls).toEqual([["\r100 % (0.0 of 0.0 MB)"], ["\n"]]);
  });

  test("Replace a damaged file in the cache", async () => {
    fs.mkdirSync(cacheDirectory, { recursive: true });
    fs.writeFileSync(cachedFile, "damaged");
    expect(await JarProvider.getJar()).toBe(cachedFile);
    await expectCached();
  });

  test.each(["", undefined])("Download the file from GitHub, when the base URL is %j", async (baseUrl) => {
    vi.stubEnv(BASE_URL_VARIABLE, baseUrl);
    const fetchSpy = vi.spyOn(globalThis, "fetch").mockResolvedValue(new Response(CONTENT));
    await JarProvider.getJar();
    await expectCached();
    const url = `https://github.com/pavel-zeman/sonarlint-cli/releases/download${JAR_URL}`;
    expect(fetchSpy).toHaveBeenCalledExactlyOnceWith(url);
  });

  test("Use the proxy from the environment", async () => {
    await JarProvider.getJar();
    expect(proxyHttp.setGlobalProxyFromEnv).toHaveBeenCalledOnce();
  });

  test("Support Node.js without the proxy function", async () => {
    proxyHttp.setGlobalProxyFromEnv = undefined;
    await JarProvider.getJar();
    await expectCached();
  });

  // The status 204 is successful, but there is no content
  test.each([204, 404, 500])("Reject HTTP status %d", async (status) => {
    server.status = status;
    await expect(JarProvider.getJar()).rejects.toMatchObject({
      message: `Error when downloading ${server.getUrl()}${JAR_URL}`,
      cause: new Error(`Unexpected HTTP status ${status}`),
    });
    expect(fs.readdirSync(cacheDirectory)).toEqual([]);
  });

  test("Reject a file with an incorrect checksum", async () => {
    server.content = Buffer.from("incorrect");
    const actualChecksum = createHash("sha256").update(server.content).digest("hex");
    await expect(JarProvider.getJar()).rejects.toMatchObject({
      message: `Error when downloading ${server.getUrl()}${JAR_URL}`,
      cause: new Error(
        "The SHA-256 checksum of the downloaded file is not correct\n" +
          `  Expected: ${PackageJson.sonarlint.cliSha256}\n` +
          `  Actual:   ${actualChecksum}`,
      ),
    });
    expect(fs.readdirSync(cacheDirectory)).toEqual([]);
  });

  test("Keep the file stored by a parallel run during the download", async () => {
    server.beforeResponse = storeByParallelRun;
    expect(await JarProvider.getJar()).toBe(cachedFile);
    await expectCached();
    // The parallel run can already use the file, so its replacement would make the run fail on Windows
    expect(rename).not.toHaveBeenCalled();
  });

  test("Use the file stored by a parallel run just before the rename", async () => {
    vi.mocked(rename).mockImplementationOnce(() => {
      storeByParallelRun();
      return Promise.reject(new Error("EPERM"));
    });
    expect(await JarProvider.getJar()).toBe(cachedFile);
    await expectCached();
  });

  test("Report a failed rename", async () => {
    const error = new Error("EPERM");
    vi.mocked(rename).mockRejectedValueOnce(error);
    await expect(JarProvider.getJar()).rejects.toMatchObject({ cause: error });
    expect(fs.readdirSync(cacheDirectory)).toEqual([]);
  });
});
