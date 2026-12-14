import { createServer } from 'node:http';
import type { IncomingMessage, ServerResponse } from 'node:http';
import { ExecutionAgent } from './agent.ts';
import { validateDispatch } from './contracts.ts';

const MAX_BODY_BYTES = 16 * 1024;

const required = (name: string): string => {
  const value = process.env[name];
  if (!value) throw new Error(`${name} is required`);
  return value;
};

const port = Number(process.env.AGENT_PORT ?? '8766');
const agent = new ExecutionAgent({
  backendUrl: process.env.BACKEND_URL ?? 'http://127.0.0.1:8765',
  backendToken: required('AGENT_BACKEND_TOKEN'),
  executionToken: required('EXECUTION_AGENT_TOKEN'),
  workspaceId: required('WORKSPACE_ID'),
  workspaceRoot: required('WORKSPACE_ROOT'),
});

const server = createServer(async (request, response) => {
  if (request.headers.origin !== undefined || !agent.authenticates(request.headers.authorization)) {
    send(response, 401, { error: 'Authentication required' });
    return;
  }
  if (request.method !== 'POST' || request.url !== '/internal/executions') {
    send(response, 404, { error: 'Not found' });
    return;
  }
  const controller = new AbortController();
  response.on('close', () => {
    if (!response.writableEnded) controller.abort();
  });
  try {
    const dispatch = validateDispatch(await readJson(request));
    const result = await agent.execute(dispatch, controller.signal);
    send(response, 202, result);
  } catch (error) {
    const knownInvalid = error instanceof SyntaxError || error instanceof TypeError;
    send(response, knownInvalid ? 400 : 409, { error: knownInvalid ? 'Invalid execution request' : 'Execution was not completed' });
  }
});

server.listen(port, '127.0.0.1');
server.on('error', () => process.exitCode = 1);

function readJson(request: IncomingMessage): Promise<unknown> {
  return new Promise((resolve, reject) => {
    let body = '';
    let size = 0;
    request.setEncoding('utf8');
    request.on('data', (part: string) => {
      size += Buffer.byteLength(part);
      if (size > MAX_BODY_BYTES) {
        reject(new Error('Request too large'));
        request.destroy();
      } else body += part;
    });
    request.on('end', () => {
      try { resolve(JSON.parse(body)); } catch (error) { reject(error); }
    });
    request.on('error', reject);
  });
}

function send(response: ServerResponse, status: number, body: unknown): void {
  if (response.destroyed) return;
  response.writeHead(status, { 'content-type': 'application/json', 'cache-control': 'no-store' });
  response.end(JSON.stringify(body));
}
