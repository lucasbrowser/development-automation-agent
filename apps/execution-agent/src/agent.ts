import { randomBytes, timingSafeEqual } from 'node:crypto';
import { access, lstat, realpath } from 'node:fs/promises';
import path from 'node:path';
import { CONTENT, DESTINATION, validateDispatch } from './contracts.ts';
import type { Dispatch, ExecutionResult, PermitRequest, PermitResponse } from './contracts.ts';
import { DestinationExistsError, PowerShellExecutor } from './powershell-executor.ts';

export interface AgentOptions {
  backendUrl: string;
  backendToken: string;
  executionToken: string;
  workspaceId: string;
  workspaceRoot: string;
  executor?: Pick<PowerShellExecutor, 'execute'>;
  fetcher?: typeof fetch;
  now?: () => number;
}

export class ExecutionAgent {
  private readonly options: AgentOptions;
  private readonly executor: Pick<PowerShellExecutor, 'execute'>;
  private readonly fetcher: typeof fetch;
  private readonly now: () => number;
  private readonly backend: URL;

  constructor(options: AgentOptions) {
    this.options = options;
    this.backend = new URL(options.backendUrl);
    if (this.backend.protocol !== 'http:' || this.backend.hostname !== '127.0.0.1') {
      throw new Error('Backend URL must be IPv4 loopback HTTP');
    }
    if (options.backendToken.length < 43 || options.executionToken.length < 43) {
      throw new Error('Execution channel credentials must contain at least 256 bits');
    }
    this.executor = options.executor ?? new PowerShellExecutor();
    this.fetcher = options.fetcher ?? fetch;
    this.now = options.now ?? Date.now;
  }

  authenticates(authorization: string | undefined): boolean {
    const candidate = authorization?.startsWith('Bearer ') ? authorization.slice(7) : '';
    const expected = Buffer.from(this.options.executionToken, 'utf8');
    const actual = Buffer.from(candidate, 'utf8');
    return expected.length === actual.length && timingSafeEqual(expected, actual);
  }

  async execute(value: unknown, signal: AbortSignal): Promise<{ runId: string }> {
    const dispatch = validateDispatch(value);
    const root = await this.validateWorkspace(dispatch);
    try {
      await access(path.join(root, DESTINATION));
      return await this.reject(dispatch, 'DESTINATION_EXISTS');
    } catch (error) {
      if (error instanceof DestinationExistsError) throw error;
      if ((error as NodeJS.ErrnoException).code !== 'ENOENT') {
        if ((error as NodeJS.ErrnoException).code === undefined) throw error;
        return await this.reject(dispatch, 'OPERATION_INVALID');
      }
    }

    const nonce = randomBytes(32).toString('base64url');
    const proposed: PermitRequest = {
      runId: dispatch.runId,
      correlationId: dispatch.correlationId,
      operationId: dispatch.operationId,
      version: dispatch.version,
      workspaceId: dispatch.workspaceId,
      workspaceRoot: root,
      destinationRelativePath: dispatch.destinationRelativePath,
      content: CONTENT,
      writePolicy: dispatch.writePolicy,
      parameterHash: dispatch.parameterHash,
      nonce,
    };
    const permit = await this.backendRequest<PermitResponse>('/internal/agent/execution-permits', proposed);
    this.validatePermit(dispatch, nonce, permit);
    await this.backendRequest(`/internal/agent/executions/${dispatch.runId}/started`, { nonce });

    let result: ExecutionResult;
    try {
      result = await this.executor.execute(dispatch, root, signal);
    } catch (error) {
      result = {
        status: 'INDETERMINATE',
        exitCode: null,
        stdout: '',
        stderr: error instanceof Error ? error.message.slice(0, 512) : 'Execution outcome is unknown',
      };
    }
    await this.backendRequest(`/internal/agent/executions/${dispatch.runId}/result`, {
      nonce,
      parameterHash: dispatch.parameterHash,
      ...result,
    });
    return { runId: dispatch.runId };
  }

  private async validateWorkspace(dispatch: Dispatch): Promise<string> {
    if (dispatch.workspaceId !== this.options.workspaceId) return await this.reject(dispatch, 'WORKSPACE_MISMATCH');
    const configured = await realpath(this.options.workspaceRoot);
    const actual = await realpath(dispatch.workspaceRoot);
    const info = await lstat(configured);
    if (!info.isDirectory() || info.isSymbolicLink() || !samePath(configured, actual)
        || !samePath(dispatch.workspaceRoot, actual)
        || path.basename(dispatch.destinationRelativePath) !== DESTINATION) {
      return await this.reject(dispatch, 'WORKSPACE_MISMATCH');
    }
    const target = path.resolve(actual, dispatch.destinationRelativePath);
    if (!isWithin(actual, target)) return await this.reject(dispatch, 'WORKSPACE_MISMATCH');
    return actual;
  }

  private validatePermit(dispatch: Dispatch, nonce: string, permit: PermitResponse): void {
    const expiry = Date.parse(permit.expiresAt);
    const now = this.now();
    if (permit.runId !== dispatch.runId || permit.nonce !== nonce
        || permit.parameterHash !== dispatch.parameterHash
        || !Number.isFinite(expiry) || expiry <= now || expiry > now + 30_000) {
      throw new Error('Backend permit did not match the dispatch');
    }
  }

  private async reject(dispatch: Dispatch, reason: string): Promise<never> {
    await this.backendRequest(`/internal/agent/executions/${dispatch.runId}/rejected`, { reason });
    throw new Error(`Execution rejected: ${reason}`);
  }

  private async backendRequest<T = unknown>(route: string, body: unknown): Promise<T> {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), 3000);
    try {
      const response = await this.fetcher(new URL(route, this.backend), {
        method: 'POST',
        headers: {
          authorization: `Bearer ${this.options.backendToken}`,
          'content-type': 'application/json',
        },
        body: JSON.stringify(body),
        signal: controller.signal,
      });
      if (!response.ok) throw new Error(`Backend returned HTTP ${response.status}`);
      const text = await response.text();
      return (text ? JSON.parse(text) : undefined) as T;
    } finally {
      clearTimeout(timer);
    }
  }
}

function samePath(left: string, right: string): boolean {
  const a = path.resolve(left);
  const b = path.resolve(right);
  return process.platform === 'win32' ? a.toLocaleLowerCase('en-US') === b.toLocaleLowerCase('en-US') : a === b;
}

function isWithin(root: string, candidate: string): boolean {
  const relative = path.relative(root, candidate);
  return relative === DESTINATION || (!relative.startsWith(`..${path.sep}`) && relative !== '..' && !path.isAbsolute(relative));
}
