import { spawn } from 'node:child_process';
import { constants } from 'node:fs';
import { access, lstat, readFile, realpath } from 'node:fs/promises';
import path from 'node:path';
import { CONTENT, DESTINATION } from './contracts.ts';
import type { Dispatch, ExecutionResult } from './contracts.ts';

type Child = ReturnType<typeof spawn>;
type SpawnProcess = typeof spawn;

const FIXED_SCRIPT = String.raw`
$ErrorActionPreference = 'Stop'
$root = [System.Environment]::GetEnvironmentVariable('DAA_WORKSPACE_ROOT')
$target = [System.IO.Path]::Combine($root, '.mvp-t02-demo.txt')
$bytes = (New-Object System.Text.UTF8Encoding($false)).GetBytes('Development Automation Agent demo file.' + [char]10)
$stream = [System.IO.File]::Open($target, [System.IO.FileMode]::CreateNew, [System.IO.FileAccess]::Write, [System.IO.FileShare]::None)
try { $stream.Write($bytes, 0, $bytes.Length) } finally { $stream.Dispose() }
[Console]::Out.WriteLine($target)
`;
const ENCODED_SCRIPT = Buffer.from(FIXED_SCRIPT, 'utf16le').toString('base64');
const MAX_CAPTURE = 8192;
const TIMEOUT_MS = 5000;

export interface ExecutorOptions {
  spawnProcess?: SpawnProcess;
  timeoutMs?: number;
  platform?: NodeJS.Platform;
  systemRoot?: string;
}

export class PowerShellExecutor {
  private readonly spawnProcess: SpawnProcess;
  private readonly timeoutMs: number;
  private readonly platform: NodeJS.Platform;
  private readonly systemRoot: string;

  constructor(options: ExecutorOptions = {}) {
    this.spawnProcess = options.spawnProcess ?? spawn;
    this.timeoutMs = options.timeoutMs ?? TIMEOUT_MS;
    this.platform = options.platform ?? process.platform;
    this.systemRoot = options.systemRoot ?? process.env.SystemRoot ?? 'C:\\Windows';
  }

  async execute(dispatch: Dispatch, workspaceRoot: string, signal?: AbortSignal): Promise<ExecutionResult> {
    if (signal?.aborted) return result('CANCELLED', null, '', 'Cancelled before process start');
    const canonicalRoot = await realpath(workspaceRoot);
    const rootInfo = await lstat(canonicalRoot);
    if (!rootInfo.isDirectory() || rootInfo.isSymbolicLink()) throw new Error('Workspace root is invalid');
    if (dispatch.workspaceRoot !== canonicalRoot || dispatch.destinationRelativePath !== DESTINATION
        || dispatch.content !== CONTENT) throw new Error('Execution parameters differ from approved contract');
    const target = path.join(canonicalRoot, DESTINATION);
    if (!isWithin(canonicalRoot, target)) throw new Error('Destination escaped the workspace');
    try {
      await access(target, constants.F_OK);
      throw new DestinationExistsError();
    } catch (error) {
      if (error instanceof DestinationExistsError) throw error;
      if ((error as NodeJS.ErrnoException).code !== 'ENOENT') throw error;
    }

    const executable = path.win32.join(this.systemRoot, 'System32', 'WindowsPowerShell', 'v1.0', 'powershell.exe');
    const env = minimalEnvironment(canonicalRoot);
    return await new Promise<ExecutionResult>((resolve) => {
      let child: Child;
      let spawned = false;
      let timedOut = false;
      let cancelled = false;
      let overflow = false;
      let timer: ReturnType<typeof setTimeout> | undefined;
      let stdout = '';
      let stderr = '';
      let settled = false;
      const finish = (value: ExecutionResult) => {
        if (settled) return;
        settled = true;
        if (timer) clearTimeout(timer);
        signal?.removeEventListener('abort', cancel);
        resolve(value);
      };
      const terminate = () => {
        try { child.kill(); } catch { /* The child may already have exited. */ }
      };
      const cancel = () => { cancelled = true; terminate(); };
      try {
        child = this.spawnProcess(executable, ['-NoLogo', '-NoProfile', '-NonInteractive',
          '-ExecutionPolicy', 'Restricted', '-EncodedCommand', ENCODED_SCRIPT], {
          cwd: canonicalRoot,
          env,
          shell: false,
          windowsHide: true,
          stdio: ['ignore', 'pipe', 'pipe'],
        });
      } catch (error) {
        finish(result('REJECTED', null, '', safeError(error)));
        return;
      }
      timer = setTimeout(() => { timedOut = true; terminate(); }, this.timeoutMs);
      signal?.addEventListener('abort', cancel, { once: true });
      child.once('spawn', () => { spawned = true; });
      child.stdout?.on('data', (chunk: Buffer) => {
        stdout += chunk.toString('utf8');
        if (Buffer.byteLength(stdout) > MAX_CAPTURE) { overflow = true; terminate(); }
      });
      child.stderr?.on('data', (chunk: Buffer) => {
        stderr += chunk.toString('utf8');
        if (Buffer.byteLength(stderr) > MAX_CAPTURE) { overflow = true; terminate(); }
      });
      child.once('error', (error: Error) => {
        if (!spawned) finish(result('REJECTED', null, '', safeError(error)));
        else { overflow = true; }
      });
      child.once('close', async (code: number | null) => {
        const capturedOut = stdout.slice(0, MAX_CAPTURE);
        const capturedErr = stderr.slice(0, MAX_CAPTURE);
        if (!spawned) { finish(result('REJECTED', code, capturedOut, capturedErr || 'PowerShell did not start')); return; }
        if (overflow) { finish(result('INDETERMINATE', code, capturedOut, 'PowerShell output limit or process error')); return; }
        if (timedOut || cancelled) {
          const effect = await inspectExpectedFile(target);
          if (effect === 'ABSENT') finish(result(cancelled ? 'CANCELLED' : 'TIMED_OUT', code, capturedOut, capturedErr));
          else finish(result('INDETERMINATE', code, capturedOut,
            cancelled ? 'Cancellation followed possible file creation' : 'Timeout followed possible file creation'));
          return;
        }
        if (code === 0 && await inspectExpectedFile(target) === 'MATCH') {
          finish(result('SUCCEEDED', 0, capturedOut.trim(), ''));
        } else if (await inspectExpectedFile(target) !== 'ABSENT') {
          finish(result('INDETERMINATE', code, capturedOut, capturedErr || 'Destination content could not be confirmed'));
        } else {
          finish(result('FAILED', code, capturedOut, capturedErr || 'PowerShell exited without creating the expected file'));
        }
      });
    });
  }
}

export class DestinationExistsError extends Error { }

function result(status: ExecutionResult['status'], exitCode: number | null, stdout: string, stderr: string): ExecutionResult {
  return { status, exitCode, stdout: stdout.slice(0, MAX_CAPTURE), stderr: stderr.slice(0, MAX_CAPTURE) };
}

function minimalEnvironment(root: string): NodeJS.ProcessEnv {
  const allowed = ['SystemRoot', 'WINDIR', 'TEMP', 'TMP', 'PATH'];
  const env: NodeJS.ProcessEnv = { DAA_WORKSPACE_ROOT: root };
  for (const name of allowed) if (process.env[name]) env[name] = process.env[name];
  return env;
}

function isWithin(root: string, candidate: string): boolean {
  const relative = path.relative(root, candidate);
  return relative === DESTINATION || (!relative.startsWith(`..${path.sep}`) && relative !== '..' && !path.isAbsolute(relative));
}

async function inspectExpectedFile(target: string): Promise<'MATCH' | 'MISMATCH' | 'ABSENT'> {
  try {
    const info = await lstat(target);
    if (!info.isFile() || info.isSymbolicLink()) return 'MISMATCH';
    const contents = await readFile(target, 'utf8');
    return contents === CONTENT ? 'MATCH' : 'MISMATCH';
  } catch (error) {
    if ((error as NodeJS.ErrnoException).code === 'ENOENT') return 'ABSENT';
    return 'MISMATCH';
  }
}

function safeError(error: unknown): string {
  return error instanceof Error ? error.message.slice(0, 512) : 'PowerShell could not be started';
}
