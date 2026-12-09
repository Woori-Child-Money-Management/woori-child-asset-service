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

test('login reads the proxy CSRF cookie on localhost and LAN, and the standard cookie in production', async () => {
  const originalFetch = globalThis.fetch;
  const originalWindow = globalThis.window;
  const originalDocument = globalThis.document;
  try {
    for (const development of [true, false]) {
      const built = await build({ configFile: false, envFile: false, logLevel: 'silent',
        define: { 'import.meta.env.VITE_AUTH_ENABLED': '"true"', 'import.meta.env.DEV': String(development) },
        build: { ssr: 'src/authApi.ts', target: 'node24', write: false, minify: false } });
      const chunk = built.output.find((item) => item.type === 'chunk' && item.isEntry);
      assert.ok(chunk);
      const auth = await import(`data:text/javascript;base64,${Buffer.from(chunk.code).toString('base64')}`);
      for (const hostname of development ? ['localhost', '127.0.0.1', '192.168.45.51'] : ['service.example.test']) {
        globalThis.window = { location: { hostname, port: development ? '5173' : '' } };
        globalThis.document = { cookie: 'won_5173_XSRF-TOKEN=port-csrf; won_5174_XSRF-TOKEN=other-port; XSRF-TOKEN=production-csrf' };
        let posted = false;
        globalThis.fetch = async (path, init) => {
          const ok = (data) => new Response(JSON.stringify({ data }), { status: 200 });
          if (path === '/api/v1/auth/csrf') return ok({});
          if (path === '/api/v1/auth/login') {
            assert.equal(new Headers(init.headers).get('X-XSRF-TOKEN'), development ? 'port-csrf' : 'production-csrf', hostname);
            assert.equal(init.credentials, 'same-origin');
            posted = true;
            return ok({ accessToken: 'test-access', guardianId: 'test-guardian' });
          }
          assert.equal(path, '/api/v1/me');
          return ok({ guardianId: 'test-guardian', displayName: 'Test', families: [] });
        };
        await auth.signIn('test@example.test', 'test-only');
        assert.equal(posted, true);
      }
    }
  } finally {
    globalThis.fetch = originalFetch;
    if (originalWindow === undefined) delete globalThis.window; else globalThis.window = originalWindow;
    if (originalDocument === undefined) delete globalThis.document; else globalThis.document = originalDocument;
  }
});

test('chat releases its deadline on success/error and does not retry a timed-out calculation', async () => {
  const built = await build({ configFile: false, envFile: false, logLevel: 'silent',
    define: { 'import.meta.env.VITE_AUTH_ENABLED': '"false"', 'import.meta.env.DEV': 'false' },
    build: { ssr: 'src/be4ReviewApi.ts', target: 'node24', write: false, minify: false } });
  const chunk = built.output.find((item) => item.type === 'chunk' && item.isEntry);
  assert.ok(chunk);
  const { reviewApi } = await import(`data:text/javascript;base64,${Buffer.from(chunk.code).toString('base64')}`);
  const originalFetch = globalThis.fetch, originalSetTimeout = globalThis.setTimeout, originalClearTimeout = globalThis.clearTimeout;
  try {
    for (const mode of ['success', 'timeout', 'failure']) {
      let calls = 0, cleared = 0;
      const handle = {};
      globalThis.setTimeout = (callback, delay) => {
        assert.equal(delay, 240_000);
        if (mode === 'timeout') queueMicrotask(callback);
        return handle;
      };
      globalThis.clearTimeout = (timer) => { assert.equal(timer, handle); cleared++; };
      globalThis.fetch = async (path, init) => {
        calls++;
        assert.equal(path, '/api/v1/review-events/event/chat');
        assert.equal(init.method, 'POST');
        assert.deepEqual(JSON.parse(init.body).history, [{ role: 'user', text: 'keep the fund' }]);
        assert.ok(init.signal instanceof AbortSignal);
        if (mode === 'timeout') return new Promise((resolve, reject) => {
          init.signal.addEventListener('abort', () => reject(new DOMException('aborted', 'AbortError')), { once: true });
        });
        return mode === 'failure' ? new Response(JSON.stringify({ message: 'AI unavailable' }), { status: 503 })
          : new Response(JSON.stringify({ action: 'QUESTION', reply: 'answer' }), { status: 200 });
      };
      const reply = reviewApi({ guardianId: 'guardian', familyId: 'family' }).chat('event', 'child', 'question', [{ role: 'user', text: 'keep the fund' }]);
      if (mode === 'timeout') await assert.rejects(reply, /계산이 진행 중일 수/);
      else if (mode === 'failure') await assert.rejects(reply, /AI unavailable/);
      else assert.equal((await reply).reply, 'answer');
      assert.equal(calls, 1);
      assert.equal(cleared, 1);
    }
  } finally {
    globalThis.fetch = originalFetch;
    globalThis.setTimeout = originalSetTimeout;
    globalThis.clearTimeout = originalClearTimeout;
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
