import { Readable } from "node:stream";
import { buffer } from "node:stream/consumers";
import { pipeline } from "node:stream/promises";

import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";

import ProgressStream from "../src/progress-stream.ts";

const MEGABYTE = 1_000_000;

const write = vi.fn();

/**
 * Replaces the standard error output.
 *
 * @param isTTY whether the output is a terminal
 */
function mockStderr(isTTY: boolean): void {
  vi.spyOn(process, "stderr", "get").mockReturnValue({ isTTY, write } as unknown as typeof process.stderr);
}

/**
 * Sends data through the stream.
 *
 * @param totalSize size passed to the stream
 * @param chunkSizeList sizes of the chunks
 * @returns all displayed texts
 */
async function getOutput(totalSize: number, chunkSizeList: number[]): Promise<string[]> {
  const chunkList = chunkSizeList.map((size, index) => Buffer.alloc(size, index));
  const stream = new ProgressStream(totalSize);
  const [content] = await Promise.all([buffer(stream), pipeline(Readable.from(chunkList), stream)]);
  expect(content.equals(Buffer.concat(chunkList))).toBe(true);
  return write.mock.calls.map(([text]) => text as string);
}

beforeEach(() => {
  mockStderr(true);
});

afterEach(() => {
  vi.restoreAllMocks();
  write.mockReset();
});

describe("Show progress", () => {
  test("Show the percentage and the size", async () => {
    // The percentage is rounded down, so that 100 % is displayed only at the end
    expect(await getOutput(3 * MEGABYTE, [MEGABYTE, 1_999_999, 1])).toEqual([
      "\r33 % (1.0 of 3.0 MB)",
      "\r99 % (3.0 of 3.0 MB)",
      "\r100 % (3.0 of 3.0 MB)",
      "\n",
    ]);
  });

  test("Show only the size, when the total size is not known", async () => {
    expect(await getOutput(0, [MEGABYTE, MEGABYTE / 2])).toEqual(["\r1.0 MB", "\r1.5 MB", "\n"]);
  });

  test("Do not repeat the same progress", async () => {
    expect(await getOutput(100 * MEGABYTE, [MEGABYTE, 1, 1, 1])).toEqual(["\r1 % (1.0 of 100.0 MB)", "\n"]);
  });

  test("Show nothing without any data", async () => {
    expect(await getOutput(0, [])).toEqual([]);
  });

  test("Show nothing, when the output is not a terminal", async () => {
    mockStderr(false);
    expect(await getOutput(MEGABYTE, [MEGABYTE])).toEqual([]);
  });

  test("End the line after an error", () => {
    const stream = new ProgressStream(2 * MEGABYTE);
    const error = new Error("Connection lost");
    const onError = vi.fn();
    stream.on("error", onError);
    stream.write(Buffer.alloc(MEGABYTE));
    stream.destroy(error);
    expect(write.mock.calls).toEqual([["\r50 % (1.0 of 2.0 MB)"], ["\n"]]);
    return vi.waitFor(() => {
      expect(onError).toHaveBeenCalledExactlyOnceWith(error);
    });
  });
});
