import { build } from "vite";
import { mkdtemp, writeFile, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { pathToFileURL } from "node:url";

// Reuse the project's TS module pipeline; no browser or additional test dependency is needed.
const result = await build({
  configFile: false,
  logLevel: "silent",
  ssr: { noExternal: ["react", "react-dom"] },
  build: {
    ssr: "tests/regressions.test.ts",
    target: "node24",
    write: false,
    minify: false,
  },
});
const entry = result.output.find((item) => item.type === "chunk" && item.isEntry);
if (!entry) throw new Error("Regression test entry was not built.");
const directory = await mkdtemp(join(tmpdir(), "woori-frontend-test-"));
try {
  const file = join(directory, "regressions.mjs");
  await writeFile(file, entry.code);
  await import(pathToFileURL(file).href);
} finally {
  await rm(directory, { recursive: true, force: true });
}
