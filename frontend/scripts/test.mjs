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

test('account refresh must never silently switch the guardian of an in-flight request', async () => {
  const built = await build({ configFile: false, envFile: false, logLevel: 'silent',
    define: { 'import.meta.env.VITE_AUTH_ENABLED': '"true"', 'import.meta.env.DEV': 'true' },
    build: { ssr: 'src/authApi.ts', target: 'node24', write: false, minify: false } });
  const chunk = built.output.find((item) => item.type === 'chunk' && item.isEntry);
  assert.ok(chunk);
  const auth = await import(`data:text/javascript;base64,${Buffer.from(chunk.code).toString('base64')}`);
  const originalFetch = globalThis.fetch;
  const originalWindow = globalThis.window;
  const originalDocument = globalThis.document;
  const requests = [];
  let expired = 0;
  try {
    globalThis.window = { location: { hostname: '127.0.0.1', port: '5173' } };
    globalThis.document = { cookie: 'won_5173_XSRF-TOKEN=mom-csrf; won_5174_XSRF-TOKEN=dad-csrf' };
    globalThis.fetch = async (path, init) => {
      requests.push({ path, authorization: new Headers(init?.headers).get('Authorization') });
      const ok = (data) => new Response(JSON.stringify({ data }), { status: 200 });
      if (path === '/api/v1/auth/csrf') return ok({});
      if (path === '/api/v1/auth/login') {
        assert.equal(new Headers(init.headers).get('X-XSRF-TOKEN'), 'mom-csrf');
        return ok({ accessToken: 'mom-access', guardianId: 'mom' });
      }
      if (path === '/api/v1/me') return ok({ guardianId: 'mom', displayName: 'Mom', families: [] });
      if (path === '/api/v1/auth/refresh') return ok({ accessToken: 'dad-access', guardianId: 'dad' });
      return new Response('{}', { status: 401 });
    };
    auth.onSessionExpired(() => expired++);
    await auth.signIn('mom@example.test', 'test-only');
    await assert.rejects(auth.accountFetch('/api/v1/families/test'), /보호자가 변경/);
    assert.equal(expired, 1);
    assert.equal(requests.filter((request) => request.path === '/api/v1/families/test').length, 1);
    assert.equal(requests.some((request) => request.authorization === 'Bearer dad-access'), false);
    await assert.rejects(auth.accountFetch('/api/v1/families/test'), /다시 로그인/);
  } finally {
    globalThis.fetch = originalFetch;
    if (originalWindow === undefined) delete globalThis.window; else globalThis.window = originalWindow;
    if (originalDocument === undefined) delete globalThis.document; else globalThis.document = originalDocument;
  }
});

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
