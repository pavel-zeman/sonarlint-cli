import { Transform, type TransformCallback } from "node:stream";

const BYTES_IN_MEGABYTE = 1_000_000;

/**
 * Passes data through without any change and shows the progress in a terminal. It uses the standard error output, because the standard output can contain only the report.
 */
export default class ProgressStream extends Transform {
  readonly #totalSize: number;

  #size = 0;

  /** Last displayed progress, it is empty, when there is none. */
  #text = "";

  /**
   * Creates a stream.
   *
   * @param totalSize size of all data in bytes or 0, when it is not known
   */
  constructor(totalSize: number) {
    super();
    this.#totalSize = totalSize;
  }

  override _transform(chunk: Buffer, _encoding: BufferEncoding, callback: TransformCallback): void {
    this.#size += chunk.length;
    // Other outputs, such as a log of a CI server, are not able to replace the displayed progress
    if (process.stderr.isTTY) {
      this.#show();
    }
    callback(null, chunk);
  }

  override _destroy(error: Error | null, callback: (error?: Error | null) => void): void {
    // The next message, including an error, starts on a new line
    if (this.#text) {
      process.stderr.write("\n");
    }
    callback(error);
  }

  #show(): void {
    const size = this.#formatSize(this.#size);
    const text = this.#totalSize
      ? `${Math.floor((this.#size / this.#totalSize) * 100)} % (${size} of ${this.#formatSize(this.#totalSize)} MB)`
      : `${size} MB`;
    // There are thousands of small chunks, but most of them do not change the text
    if (text !== this.#text) {
      this.#text = text;
      process.stderr.write(`\r${text}`);
    }
  }

  #formatSize(size: number): string {
    return (size / BYTES_IN_MEGABYTE).toFixed(1);
  }
}
