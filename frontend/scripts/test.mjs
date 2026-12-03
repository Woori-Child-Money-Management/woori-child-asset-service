import { build } from "vite";

// Reuse the project's TS module pipeline; no browser or additional test dependency is needed.
const result = await build({
  configFile: false,
  logLevel: "silent",
  build: {
    ssr: "tests/regressions.test.ts",
    target: "node24",
    write: false,
    minify: false,
  },
});
const entry = result.output.find((item) => item.type === "chunk" && item.isEntry);
if (!entry) throw new Error("Regression test entry was not built.");
await import(`data:text/javascript;base64,${Buffer.from(entry.code).toString("base64")}`);
