// Manages the versions stored in the npm package and in the Gradle plugin
// Usage: node wrappers.mjs update <version> <SHA-256 checksum of the JAR>
//          Sets the version of the released CLI and the checksum of its JAR in both wrappers
//        node wrappers.mjs check <version>
//          Checks that both wrappers have the given version
import { readFileSync, writeFileSync } from "node:fs";
import path from "node:path";

const ROOT = path.join(import.meta.dirname, "..", "..");
const PACKAGE = path.join(ROOT, "npm", "package.json");
const GRADLE_PROPERTIES = path.join(ROOT, "gradle", "gradle.properties");

function readJson(file) {
  return JSON.parse(readFileSync(file, "utf8"));
}

function writeJson(file, content) {
  writeFileSync(file, `${JSON.stringify(content, null, 2)}\n`);
}

function update(version, cliSha256) {
  if (!/^\d+\.\d+\.\d+$/.test(version)) {
    throw new Error(`Invalid version: ${version}`);
  }
  if (!/^[0-9a-f]{64}$/.test(cliSha256)) {
    throw new Error(`Invalid checksum: ${cliSha256}`);
  }
  writeJson(PACKAGE, { ...readJson(PACKAGE), version, sonarlint: { cliSha256 } });

  let properties = readFileSync(GRADLE_PROPERTIES, "utf8");
  for (const [name, value] of Object.entries({ version, cliSha256 })) {
    properties = properties.replace(new RegExp(`^${name}=.*$`, "m"), `${name}=${value}`);
  }
  writeFileSync(GRADLE_PROPERTIES, properties);
}

function check(expectedVersion) {
  const versions = {
    [PACKAGE]: readJson(PACKAGE).version,
    [GRADLE_PROPERTIES]: readFileSync(GRADLE_PROPERTIES, "utf8").match(/^version=(.*)$/m)[1],
  };
  for (const [file, version] of Object.entries(versions)) {
    if (version !== expectedVersion) {
      throw new Error(`${path.relative(ROOT, file)} contains version ${version}, but the expected version is ${expectedVersion}`);
    }
  }
}

const [command, ...args] = process.argv.slice(2);
switch (command) {
  case "update":
    update(...args);
    break;
  case "check":
    check(...args);
    break;
  default:
    throw new Error(`Invalid command: ${command}`);
}
