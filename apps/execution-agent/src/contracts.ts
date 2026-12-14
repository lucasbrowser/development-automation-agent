export const OPERATION_ID = 'workspace.create_demo_file';
export const OPERATION_VERSION = '1';
export const DESTINATION = '.mvp-t02-demo.txt';
export const CONTENT = 'Development Automation Agent demo file.\n';
export const WRITE_POLICY = 'CREATE_NEW_ONLY';

export interface Dispatch {
  runId: string;
  approvalId: string;
  correlationId: string;
  operationId: string;
  version: string;
  workspaceId: string;
  workspaceRoot: string;
  destinationRelativePath: string;
  content: string;
  writePolicy: string;
  parameterHash: string;
}

export interface PermitRequest extends Omit<Dispatch, 'approvalId'> {
  nonce: string;
}

export interface PermitResponse {
  runId: string;
  nonce: string;
  parameterHash: string;
  expiresAt: string;
}

export type RunStatus = 'SUCCEEDED' | 'FAILED' | 'REJECTED' | 'TIMED_OUT' | 'CANCELLED' | 'INDETERMINATE';

export interface ExecutionResult {
  status: RunStatus;
  exitCode: number | null;
  stdout: string;
  stderr: string;
}

export function hasExactKeys(value: Record<string, unknown>, keys: readonly string[]): boolean {
  const actual = Object.keys(value).sort();
  const expected = [...keys].sort();
  return actual.length === expected.length && actual.every((key, index) => key === expected[index]);
}

export function validateDispatch(value: unknown): Dispatch {
  if (value === null || typeof value !== 'object' || Array.isArray(value)) throw new Error('Invalid dispatch');
  const v = value as Record<string, unknown>;
  const keys = ['runId', 'approvalId', 'correlationId', 'operationId', 'version', 'workspaceId',
    'workspaceRoot', 'destinationRelativePath', 'content', 'writePolicy', 'parameterHash'];
  if (!hasExactKeys(v, keys) || keys.some((key) => typeof v[key] !== 'string')) throw new Error('Invalid dispatch fields');
  const d = v as unknown as Dispatch;
  if (!d.runId || !d.approvalId || !d.correlationId || !/^[a-f0-9]{64}$/.test(d.parameterHash)) {
    throw new Error('Invalid dispatch identity');
  }
  if (d.operationId !== OPERATION_ID || d.version !== OPERATION_VERSION
      || d.destinationRelativePath !== DESTINATION || d.content !== CONTENT || d.writePolicy !== WRITE_POLICY) {
    throw new Error('Unsupported operation contract');
  }
  return d;
}
