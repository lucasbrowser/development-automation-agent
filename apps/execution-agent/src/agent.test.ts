import assert from 'node:assert/strict';
import { mkdtemp, readFile, realpath, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import path from 'node:path';
import test from 'node:test';
import { ExecutionAgent } from './agent.ts';
import type { AgentOptions } from './agent.ts';
import { CONTENT, DESTINATION } from './contracts.ts';
import type { Dispatch } from './contracts.ts';

const token = 'a'.repeat(43);

async function temporaryRoot(action: (root: string) => Promise<void>): Promise<void> {
  const root = await mkdtemp(path.join(tmpdir(), 'daa-agent-test-'));
  try { await action(await realpath(root)); }
  finally { await rm(root, { recursive: true, force: true }); }
}

function dispatch(workspaceRoot: string, overrides: Partial<Dispatch> = {}): Dispatch {
  return {
    runId: '8e371a17-34af-4877-a1f7-ae46341a443f',
    approvalId: '84b4c5d1-808d-4773-b269-5b4bde5ae9d1',
    correlationId: 'corr-test-1',
    operationId: 'workspace.create_demo_file',
    version: '1',
    workspaceId: 'workspace-test',
    workspaceRoot,
    destinationRelativePath: DESTINATION,
    content: CONTENT,
    writePolicy: 'CREATE_NEW_ONLY',
    parameterHash: 'b'.repeat(64),
    ...overrides,
  };
}

function fakeBackend(onPermit?: (body: Record<string, unknown>) => Response) {
  const requests: Array<{ url: string; body: Record<string, unknown> }> = [];
  const fetcher: typeof fetch = async (input, init) => {
    const url = String(input);
    const body = JSON.parse(String(init?.body)) as Record<string, unknown>;
    requests.push({ url, body });
    if (url.endsWith('/execution-permits')) {
      return onPermit ? onPermit(body) : Response.json({
        runId: body.runId,
        nonce: body.nonce,
        parameterHash: body.parameterHash,
        expiresAt: new Date(Date.now() + 20_000).toISOString(),
      });
    }
    return Response.json({ status: 'ok' });
  };
  return { requests, fetcher };
}

function options(workspaceRoot: string, fetcher: typeof fetch, executor: AgentOptions['executor']): AgentOptions {
  return {
    backendUrl: 'http://127.0.0.1:8765',
    backendToken: token,
    executionToken: 'z'.repeat(43),
    workspaceId: 'workspace-test',
    workspaceRoot,
    fetcher,
    executor,
  };
}

test('authorized typed operation requests one permit and returns correlated result', async () => {
  await temporaryRoot(async (root) => {
    const backend = fakeBackend();
    let executions = 0;
    const agent = new ExecutionAgent(options(root, backend.fetcher, {
      execute: async () => { executions++; return { status: 'SUCCEEDED', exitCode: 0, stdout: 'created', stderr: '' }; },
    }));
    const controller = new AbortController();
    const response = await agent.execute(dispatch(root), controller.signal);
    assert.equal(response.runId, '8e371a17-34af-4877-a1f7-ae46341a443f');
    assert.equal(executions, 1);
    assert.equal(backend.requests.length, 3);
    assert.match(String(backend.requests[0].body.nonce), /^[A-Za-z0-9_-]{43}$/);
    assert.ok(backend.requests[1].url.endsWith('/started'));
    assert.ok(backend.requests[2].url.endsWith('/result'));
    assert.equal(backend.requests[2].body.parameterHash, 'b'.repeat(64));
  });
});

test('Backend denial never reaches the process executor', async () => {
  await temporaryRoot(async (root) => {
    const backend = fakeBackend(() => new Response('', { status: 403 }));
    let executions = 0;
    const agent = new ExecutionAgent(options(root, backend.fetcher, {
      execute: async () => { executions++; return { status: 'SUCCEEDED', exitCode: 0, stdout: '', stderr: '' }; },
    }));
    await assert.rejects(agent.execute(dispatch(root), new AbortController().signal));
    assert.equal(executions, 0);
    assert.equal(backend.requests.length, 1);
  });
});

test('permit with divergent parameters is rejected before execution', async () => {
  await temporaryRoot(async (root) => {
    const backend = fakeBackend((body) => Response.json({
      runId: body.runId, nonce: body.nonce, parameterHash: 'c'.repeat(64),
      expiresAt: new Date(Date.now() + 10_000).toISOString(),
    }));
    let executions = 0;
    const agent = new ExecutionAgent(options(root, backend.fetcher, {
      execute: async () => { executions++; return { status: 'SUCCEEDED', exitCode: 0, stdout: '', stderr: '' }; },
    }));
    await assert.rejects(agent.execute(dispatch(root), new AbortController().signal));
    assert.equal(executions, 0);
    assert.equal(backend.requests.length, 1);
  });
});

test('expired permit is rejected before execution', async () => {
  await temporaryRoot(async (root) => {
    const backend = fakeBackend((body) => Response.json({
      runId: body.runId, nonce: body.nonce, parameterHash: body.parameterHash,
      expiresAt: new Date(Date.now() - 1).toISOString(),
    }));
    let executions = 0;
    const agent = new ExecutionAgent(options(root, backend.fetcher, { execute: async () => {
      executions++;
      return { status: 'SUCCEEDED', exitCode: 0, stdout: '', stderr: '' };
    } }));
    await assert.rejects(agent.execute(dispatch(root), new AbortController().signal));
    assert.equal(executions, 0);
    assert.equal(backend.requests.length, 1);
  });
});

test('unknown operations and unexpected fields are rejected', async () => {
  await temporaryRoot(async (root) => {
    const backend = fakeBackend();
    const agent = new ExecutionAgent(options(root, backend.fetcher, { execute: async () => {
      throw new Error('must not execute');
    } }));
    await assert.rejects(agent.execute(dispatch(root, { operationId: 'shell.run' }), new AbortController().signal));
    await assert.rejects(agent.execute(dispatch(root, { destinationRelativePath: '../outside.txt' }), new AbortController().signal));
    await assert.rejects(agent.execute({ ...dispatch(root), command: 'whoami' }, new AbortController().signal));
    assert.equal(backend.requests.length, 0);
  });
});

test('an indeterminate executor outcome is reported once and is never retried automatically', async () => {
  await temporaryRoot(async (root) => {
    const backend = fakeBackend();
    let executions = 0;
    const agent = new ExecutionAgent(options(root, backend.fetcher, { execute: async () => {
      executions++;
      throw new Error('Process ended without a confirmed result');
    } }));
    await agent.execute(dispatch(root), new AbortController().signal);
    assert.equal(executions, 1);
    assert.equal(backend.requests.length, 3);
    assert.ok(backend.requests[2].url.endsWith('/result'));
    assert.equal(backend.requests[2].body.status, 'INDETERMINATE');
  });
});

test('workspace mismatch rejects and never requests a permit', async () => {
  await temporaryRoot(async (root) => {
    const other = await mkdtemp(path.join(tmpdir(), 'daa-other-'));
    try {
      const backend = fakeBackend();
      const agent = new ExecutionAgent(options(root, backend.fetcher, { execute: async () => {
        throw new Error('must not execute');
      } }));
      await assert.rejects(agent.execute(dispatch(other), new AbortController().signal));
      assert.equal(backend.requests.length, 1);
      assert.ok(backend.requests[0].url.endsWith('/rejected'));
      assert.equal(backend.requests[0].body.reason, 'WORKSPACE_MISMATCH');
    } finally { await rm(other, { recursive: true, force: true }); }
  });
});

test('existing destination is never overwritten', async () => {
  await temporaryRoot(async (root) => {
    await writeFile(path.join(root, DESTINATION), 'original');
    const backend = fakeBackend();
    let executions = 0;
    const agent = new ExecutionAgent(options(root, backend.fetcher, { execute: async () => {
      executions++;
      return { status: 'SUCCEEDED', exitCode: 0, stdout: '', stderr: '' };
    } }));
    await assert.rejects(agent.execute(dispatch(root), new AbortController().signal));
    assert.equal(executions, 0);
    assert.equal(backend.requests[0].body.reason, 'DESTINATION_EXISTS');
  });
});

test('authentication uses only the Backend-to-Agent credential', () => {
  const backend = fakeBackend();
  const agent = new ExecutionAgent(options(tmpdir(), backend.fetcher, { execute: async () => {
    return { status: 'SUCCEEDED', exitCode: 0, stdout: '', stderr: '' };
  } }));
  assert.equal(agent.authenticates(`Bearer ${'z'.repeat(43)}`), true);
  assert.equal(agent.authenticates(`Bearer ${'a'.repeat(43)}`), false);
  assert.equal(agent.authenticates(undefined), false);
});

test('the Agent server does not create child processes', async () => {
  const source = await readFile(new URL('./main.ts', import.meta.url), 'utf8');
  assert.equal(source.includes('node:child_process'), false);
});
