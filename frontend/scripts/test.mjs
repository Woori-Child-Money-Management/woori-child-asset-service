import assert from "node:assert/strict";
import test from "node:test";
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

// Exercise Vite's actual production substitution as well as the pure flag truth table.
for (const [label, configured, expected] of [
  ["unset", undefined, false], ["false", "false", false], ["true", "true", true], ["invalid TRUE", "TRUE", false],
]) {
  test(`production demo flag build: ${label}`, async () => {
    const built = await build({
      configFile: false,
      envFile: false,
      mode: "production",
      logLevel: "silent",
      define: { "import.meta.env.VITE_DEMO_ENABLED": configured === undefined ? "undefined" : JSON.stringify(configured) },
      build: { ssr: "src/demo-mode.ts", target: "node24", write: false, minify: false },
    });
    const chunk = built.output.find((item) => item.type === "chunk" && item.isEntry);
    assert.ok(chunk, "demo mode entry must be built");
    const module = await import(`data:text/javascript;base64,${Buffer.from(chunk.code).toString("base64")}`);
    assert.equal(module.demoEnabled, expected);
  });
}
