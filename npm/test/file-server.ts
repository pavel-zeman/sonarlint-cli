import http from "node:http";
import type { AddressInfo } from "node:net";

/**
 * Local HTTP server, which returns the same content for all URLs.
 */
export default class FileServer {
  /** Content of the successful responses. */
  content: Buffer;

  /** HTTP status of all responses. */
  status = 200;

  /** URLs of all received requests. */
  readonly requestList: (string | undefined)[] = [];

  /** Action executed before a response is sent. */
  beforeResponse?: () => void;

  readonly #server: http.Server;

  /**
   * Creates a server, which is not started yet.
   *
   * @param content content of the successful responses
   */
  constructor(content: Buffer) {
    this.content = content;
    this.#server = http.createServer((request, response) => {
      this.requestList.push(request.url);
      this.beforeResponse?.();
      if (this.status === 200) {
        response.writeHead(this.status, { "content-length": this.content.length }).end(this.content);
      } else {
        response.writeHead(this.status).end();
      }
    });
  }

  /**
   * Starts the server on a free port.
   */
  async start(): Promise<void> {
    await new Promise<void>((resolve) => {
      this.#server.listen(0, "localhost", resolve);
    });
  }

  /**
   * Stops the server.
   */
  close(): void {
    this.#server.close();
  }

  /**
   * Returns the URL of the running server.
   *
   * @returns URL without a trailing slash
   */
  getUrl(): string {
    const { port } = this.#server.address() as AddressInfo;
    return `http://localhost:${port}`;
  }
}
