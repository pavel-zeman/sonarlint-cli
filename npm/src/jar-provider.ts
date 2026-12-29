import { createHash, randomUUID } from "node:crypto";
import { createReadStream, createWriteStream, existsSync } from "node:fs";
import { mkdir, rename, rm } from "node:fs/promises";
import http from "node:http";
import os from "node:os";
import path from "node:path";
import { Readable } from "node:stream";
import { pipeline } from "node:stream/promises";

import PackageJson from "../package.json" with { type: "json" };
import ProgressStream from "./progress-stream.ts";

const DEFAULT_BASE_URL = "https://github.com/pavel-zeman/sonarlint-cli/releases/download";

/**
 * Provides the JAR file of the tool. The file is downloaded only once and stored in the cache, which is shared with the Gradle plugin.
 */
class JarProvider {
  /**
   * Returns the JAR file with the same version as this package. If it is not in the cache, it is downloaded.
   *
   * @returns path to the JAR file
   * @throws {Error} when the file cannot be downloaded or its checksum is not correct
   */
  async getJar(): Promise<string> {
    // An explicitly configured file is used as it is, e.g. during development or without network access
    return this.#getVariable("SONARLINT_CLI_JAR") ?? (await this.#getReleasedJar());
  }

  #getVariable(name: string): string | undefined {
    const value = process.env[name];
    // CI servers often set an empty variable, when its value is not configured
    return value === "" ? undefined : value;
  }

  async #getReleasedJar(): Promise<string> {
    const { version, sonarlint } = PackageJson;
    const fileName = `sonarlint-cli-${version}.jar`;
    const file = path.join(os.homedir(), ".sonarlint-cli", "dist", version, fileName);
    if (!(await this.#isValid(file, sonarlint.cliSha256))) {
      const baseUrl = this.#getVariable("SONARLINT_CLI_BASE_URL") ?? DEFAULT_BASE_URL;
      await this.#download(`${baseUrl}/version/${version}/${fileName}`, file, sonarlint.cliSha256);
    }
    return file;
  }

  async #isValid(file: string, sha256: string): Promise<boolean> {
    return existsSync(file) && (await this.#calculateChecksum(file)) === sha256;
  }

  async #calculateChecksum(file: string): Promise<string> {
    const hash = createHash("sha256");
    await pipeline(createReadStream(file), hash);
    return hash.digest("hex");
  }

  /**
   * Downloads the JAR file to the cache. The cache never contains an incomplete file, because the file is moved there only after a successful check.
   *
   * @param url URL of the JAR file
   * @param file path to the JAR file in the cache
   * @param sha256 expected checksum of the JAR file
   */
  async #download(url: string, file: string, sha256: string): Promise<void> {
    // The standard output can contain only the report
    console.error(`Downloading ${url}`);
    // The name is unique, so that parallel runs do not write to the same file
    const temporaryFile = `${file}.${randomUUID()}.tmp`;
    try {
      await mkdir(path.dirname(file), { recursive: true });
      await this.#downloadToFile(url, temporaryFile);
      const actualSha256 = await this.#calculateChecksum(temporaryFile);
      if (actualSha256 !== sha256) {
        throw new Error(
          `The SHA-256 checksum of the downloaded file is not correct\n  Expected: ${sha256}\n  Actual:   ${actualSha256}`,
        );
      }
      await this.#moveToCache(temporaryFile, file, sha256);
    } catch (error) {
      throw new Error(`Error when downloading ${url}`, { cause: error });
    } finally {
      await rm(temporaryFile, { force: true });
    }
  }

  async #downloadToFile(url: string, file: string): Promise<void> {
    // Older versions of Node.js do not have the function, they use the proxy only with NODE_USE_ENV_PROXY=1
    (http as { setGlobalProxyFromEnv?: () => void }).setGlobalProxyFromEnv?.();
    const response = await fetch(url);
    if (!response.ok || !response.body) {
      throw new Error(`Unexpected HTTP status ${response.status}`);
    }
    // A missing header is converted to 0, which means an unknown size
    const totalSize = Number(response.headers.get("content-length"));
    await pipeline(Readable.fromWeb(response.body), new ProgressStream(totalSize), createWriteStream(file));
  }

  async #moveToCache(temporaryFile: string, file: string, sha256: string): Promise<void> {
    // A parallel run could have stored the file during the download. On Windows, the replacement of the file would break a run, which is just starting Java with it.
    if (!(await this.#isValid(file, sha256))) {
      try {
        await rename(temporaryFile, file);
      } catch (error) {
        // Windows does not replace a file, which is already used by a parallel run
        if (!(await this.#isValid(file, sha256))) {
          throw error;
        }
      }
    }
  }
}

export default new JarProvider();
