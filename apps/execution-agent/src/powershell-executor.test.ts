import assert from 'node:assert/strict';
import { EventEmitter } from 'node:events';
import { PassThrough } from 'node:stream';
import { writeFileSync } from 'node:fs';
import { mkdtemp, readFile, readdir, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import path from 'node:path';
import type { spawn } from 'node:child_process';
import test from 'node:test';
import { CONTENT, DESTINATION } from './contracts.ts';
import type { Dispatch } from './contracts.ts';
import { PowerShellExecutor } from './powershell-executor.ts';

async function withRoot(action: (root: string) => Promise<void>): Promise<void> {
  const root = await mkdtemp(path.join(tmpdir(), 'daa-executor-test-'));
  try { await action(root); } finally { await rm(root, { recursive: true, force: true }); }
}

function operation(root: string): Dispatch {
  return {
    runId: 'run-test', approvalId: 'approval-test', correlationId: 'corr-test',
    operationId: 'workspace.create_demo_file', version: '1', workspaceId: 'workspace-test',
    workspaceRoot: root, destinationRelativePath: DESTINATION, content: CONTENT,
    writePolicy: 'CREATE_NEW_ONLY', parameterHash: 'd'.repeat(64),
  };
}

function simulatedSpawn(onKill?: () => void) {
  const calls: Array<{ executable: string; args: readonly string[]; options: unknown }> = [];
  const spawnProcess = ((executable: string, args: readonly string[], options: unknown) => {
    calls.push({ executable, args, options });
    const child = new EventEmitter() as EventEmitter & {
      stdout: PassThrough; stderr: PassThrough; kill: () => boolean;
    };
    child.stdout = new PassThrough();
    child.stderr = new PassThrough();
    child.kill = () => { onKill?.(); setTimeout(() => child.emit('close', null), 0); return true; };
    setTimeout(() => child.emit('spawn'), 0);
    return child as ReturnType<typeof spawn>;
  }) as typeof spawn;
  return { calls, spawnProcess };
}

test('only the fixed PowerShell command is spawned, with no shell and fixed arguments', async () => {
  await withRoot(async (root) => {
    const simulated = simulatedSpawn((() => {}) as () => void);
    const executor = new PowerShellExecutor({ spawnProcess: simulated.spawnProcess, platform: 'win32', systemRoot: 'C:\\Windows' });
    const controller = new AbortController();
    const result = executor.execute(operation(root), root, controller.signal);
    setTimeout(() => controller.abort(), 5);
    await result;
    assert.equal(simulated.calls.length, 1);
    assert.equal(simulated.calls[0].executable, 'C:\\Windows\\System32\\WindowsPowerShell\\v1.0\\powershell.exe');
    assert.equal((simulated.calls[0].options as { shell: boolean }).shell, false);
    assert.deepEqual(simulated.calls[0].args.slice(0, 5), [
      '-NoLogo', '-NoProfile', '-NonInteractive', '-ExecutionPolicy', 'Restricted',
    ]);
    assert.equal(simulated.calls[0].args[5], '-EncodedCommand');
    assert.equal((simulated.calls[0].options as { env: NodeJS.ProcessEnv }).env.DAA_WORKSPACE_ROOT, root);
  });
});

test('timeout stops the simulated process and reports TIMED_OUT when no effect occurred', async () => {
  await withRoot(async (root) => {
    const simulated = simulatedSpawn();
    const executor = new PowerShellExecutor({ spawnProcess: simulated.spawnProcess, timeoutMs: 5 });
    const result = await executor.execute(operation(root), root);
    assert.equal(result.status, 'TIMED_OUT');
    assert.equal(simulated.calls.length, 1);
  });
});

test('cancellation stops the simulated process and reports CANCELLED when no effect occurred', async () => {
  await withRoot(async (root) => {
    const simulated = simulatedSpawn();
    const executor = new PowerShellExecutor({ spawnProcess: simulated.spawnProcess, timeoutMs: 1000 });
    const controller = new AbortController();
    const result = executor.execute(operation(root), root, controller.signal);
    setTimeout(() => controller.abort(), 5);
    assert.equal((await result).status, 'CANCELLED');
  });
});

test('a timed-out process that left a partial file is INDETERMINATE', async () => {
  await withRoot(async (root) => {
    const simulated = simulatedSpawn(() => {
      writeFileSync(path.join(root, DESTINATION), 'partial');
    });
    const executor = new PowerShellExecutor({ spawnProcess: simulated.spawnProcess, timeoutMs: 5 });
    const result = await executor.execute(operation(root), root);
    assert.equal(result.status, 'INDETERMINATE');
  });
});

test('controlled Windows PowerShell creates exactly the fixed file in a temp workspace', {
  skip: process.env.RUN_POWERSHELL_INTEGRATION_TESTS !== '1' || process.platform !== 'win32',
}, async () => {
  await withRoot(async (root) => {
    const executor = new PowerShellExecutor();
    const result = await executor.execute(operation(root), root);
    assert.equal(result.status, 'SUCCEEDED', result.stderr);
    assert.equal(await readFile(path.join(root, DESTINATION), 'utf8'), CONTENT);
    assert.deepEqual(await readdir(root), [DESTINATION]);
  });
});
