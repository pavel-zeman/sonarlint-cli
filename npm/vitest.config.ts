import { defineConfig } from "vitest/config";

export default defineConfig({
  test: {
    reporters: [["default", { summary: true }]],
    environment: "node",
    include: ["test/**/*.test.ts"],
    pool: "threads",
    coverage: {
      provider: "v8",
      reportsDirectory: "target/coverage",
      include: ["src/**/*.ts"],
      reporter: ["text", "text-summary", "lcov", "html"],
    },
  },
});
