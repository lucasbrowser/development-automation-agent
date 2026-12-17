'use strict';

const assert = require('node:assert/strict');
const fs = require('node:fs');
const http = require('node:http');
const os = require('node:os');
const path = require('node:path');
const { after, before, beforeEach, test } = require('node:test');
const {
  DESTINATION_NAME,
  INSTALLATION_TOKEN_KEY,
  OPERATION_ID,
  createExtension
} = require('../src/extension');

const TOKEN = 'extension-test-installation-token-0123456789-abcdefghijklmnopqrstuvwxyz';
let workspaceRoot;
let server;
let backendPort;
let behavior;
let requests;

beforeEach(() => { behavior = {}; });

before(async () => {
  workspaceRoot = fs.mkdtempSync(path.join(os.tmpdir(), 'daa-vscode-extension-test-'));
  server = http.createServer(async (request, response) => {
    const chunks = [];
    for await (const chunk of request) chunks.push(chunk);
    const bodyText = Buffer.concat(chunks).toString('utf8');
    const item = {
      method: request.method,
      path: request.url,
      authorization: request.headers.authorization,
      origin: request.headers.origin,
      body: bodyText ? JSON.parse(bodyText) : undefined
    };
    requests.push(item);
    if (behavior?.handler) return behavior.handler(item, response);
    const approval = operationView();
    if (item.method === 'POST' && item.path === '/api/operations') return send(response, 201, approval);
    if (item.method === 'GET' && item.path === '/api/operations/approval-1') return send(response, 200, approval);
    if (item.method === 'POST' && item.path === '/api/operations/approval-1/approve') {
      return send(response, 200, { ...approval, status: 'APPROVED' });
    }
    if (item.method === 'POST' && item.path === '/api/operations/approval-1/reject') {
      return send(response, 200, { ...approval, status: 'REJECTED' });
    }
    if (item.method === 'POST' && item.path === '/api/operations/approval-1/execute') {
      return send(response, 200, runView(behavior?.initialStatus ?? 'SUCCEEDED'));
    }
    if (item.method === 'GET' && item.path === '/api/executions/run-1') {
      const status = behavior?.statuses?.shift() ?? behavior?.finalStatus ?? 'SUCCEEDED';
      return send(response, 200, runView(status));
    }
    return send(response, 404, { error: 'not found' });
  });
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  backendPort = server.address().port;
});

after(async () => {
  await new Promise((resolve) => server.close(resolve));
  fs.rmSync(workspaceRoot, { recursive: true, force: true });
});

function operationView(overrides = {}) {
  return {
    id: 'approval-1',
    operationId: OPERATION_ID,
    workspaceId: 'default',
    status: 'PENDING',
    effects: {
      operationId: OPERATION_ID,
      version: '1',
      workspaceId: 'default',
      destination: path.join(workspaceRoot, DESTINATION_NAME),
      content: 'Development Automation Agent demo file.\n',
      writePolicy: 'CREATE_NEW_ONLY'
    },
    ...overrides
  };
}

function runView(status, overrides = {}) {
  return {
    id: 'run-1',
    approvalId: 'approval-1',
    operationId: OPERATION_ID,
    workspaceId: 'default',
    status,
    stdout: '',
    stderr: status === 'SUCCEEDED' ? '' : 'Backend reported a controlled failure',
    ...overrides
  };
}

function send(response, status, body) {
  response.writeHead(status, { 'content-type': 'application/json' });
  response.end(JSON.stringify(body));
}

function createHarness({ decision = 'Approve', token = TOKEN, workspaceFolders = [workspaceRoot], timeoutMs = undefined, wait = undefined, fetchImpl = undefined } = {}) {
  requests = [];
  const messages = [];
  const registrations = new Map();
  const secrets = new Map(token ? [[INSTALLATION_TOKEN_KEY, token]] : []);
  const context = {
    subscriptions: [],
    secrets: {
      get: async (key) => secrets.get(key),
      store: async (key, value) => secrets.set(key, value),
      delete: async (key) => secrets.delete(key)
    }
  };
  const vscode = {
    ProgressLocation: { Notification: 15 },
    commands: {
      registerCommand: (name, callback) => {
        registrations.set(name, callback);
        return { dispose() {} };
      }
    },
    workspace: {
      workspaceFolders: workspaceFolders.map((folder) => ({ uri: { scheme: 'file', fsPath: folder } })),
      getConfiguration: () => ({ get: (key, fallback) => key === 'backendPort' ? backendPort : fallback })
    },
    window: {
      showInputBox: async () => undefined,
      showInformationMessage: async (...args) => {
        messages.push({ type: 'info', args });
        return args[1]?.modal ? decision : undefined;
      },
      showErrorMessage: async (message) => { messages.push({ type: 'error', message }); },
      withProgress: async (_options, callback) => callback()
    }
  };
  createExtension(vscode, context, { randomId: () => 'correlation', timeoutMs, wait, fetchImpl });
  return { context, messages, registrations, secrets, vscode };
}

test('registers operation and credential commands', () => {
  const harness = createHarness();
  assert.deepEqual([...harness.registrations.keys()], [
    'developmentAutomation.setInstallationToken',
    'developmentAutomation.clearInstallationToken',
    'developmentAutomation.createDemoFile'
  ]);
  assert.equal(harness.context.subscriptions.length, 3);
});

test('uses authenticated real HTTP contract and presents the operation before explicit approval', async () => {
  const harness = createHarness();
  await harness.registrations.get('developmentAutomation.createDemoFile')();

  const submit = requests.find((request) => request.path === '/api/operations' && request.method === 'POST');
  assert.equal(submit.authorization, `Bearer ${TOKEN}`);
  assert.equal(submit.origin, undefined);
  assert.deepEqual(submit.body, {
    operationId: OPERATION_ID,
    version: '1',
    workspaceId: 'default',
    correlationId: 'vscode-correlation',
    arguments: {}
  });
  assert.ok(requests.some((request) => request.method === 'GET' && request.path === '/api/operations/approval-1'));
  const modal = harness.messages.find((message) => message.type === 'info' && message.args[1]?.modal);
  assert.ok(modal);
  assert.match(modal.args[0], /workspace\.create_demo_file/);
  assert.match(modal.args[1].detail, new RegExp(workspaceRoot.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')));
  assert.ok(requests.some((request) => request.path.endsWith('/approve')));
  assert.ok(requests.some((request) => request.path.endsWith('/execute')));
  assert.ok(requests.some((request) => request.method === 'GET' && request.path === '/api/executions/run-1'));
  assert.ok(harness.messages.some((message) => message.type === 'info' && /Operation succeeded/.test(message.args[0])));
});

test('rejects through Backend without approval or execution', async () => {
  const harness = createHarness({ decision: 'Reject' });
  await harness.registrations.get('developmentAutomation.createDemoFile')();
  assert.ok(requests.some((request) => request.path.endsWith('/reject')));
  assert.equal(requests.some((request) => request.path.endsWith('/approve')), false);
  assert.equal(requests.some((request) => request.path.endsWith('/execute')), false);
});

test('closing the native confirmation does not approve, reject, or execute', async () => {
  const harness = createHarness({ decision: null });
  await harness.registrations.get('developmentAutomation.createDemoFile')();
  assert.equal(requests.some((request) => /\/(approve|reject|execute)$/.test(request.path)), false);
  assert.ok(harness.messages.some((message) => message.type === 'info' && /No approval was given/.test(message.args[0])));
});

test('does not call Backend when SecretStorage has no installation token', async () => {
  const harness = createHarness({ token: null });
  await harness.registrations.get('developmentAutomation.createDemoFile')();
  assert.equal(requests.length, 0);
  assert.ok(harness.messages.some((message) => message.type === 'error' && /token is not configured/.test(message.message)));
});

test('requires exactly one local workspace folder', async () => {
  const harness = createHarness({ workspaceFolders: [] });
  await harness.registrations.get('developmentAutomation.createDemoFile')();
  assert.equal(requests.length, 0);
  assert.ok(harness.messages.some((message) => message.type === 'error' && /exactly one local workspace/.test(message.message)));
});

test('rejects a Backend operation that does not match the fixed operation contract', async () => {
  const harness = createHarness();
  behavior = { handler: (request, response) => {
    if (request.path === '/api/operations' && request.method === 'POST') return send(response, 403, { error: 'denied' });
    return send(response, 404, {});
  } };
  await harness.registrations.get('developmentAutomation.createDemoFile')();
  assert.equal(requests.length, 1);
  assert.equal(harness.messages.some((message) => message.args?.[1]?.modal), false);
});

test('does not approve if Backend workspace destination differs from the open workspace', async () => {
  const harness = createHarness();
  behavior = { handler: (request, response) => {
    if (request.path === '/api/operations' && request.method === 'POST') return send(response, 201, operationView());
    if (request.path === '/api/operations/approval-1') {
      return send(response, 200, operationView({ effects: { ...operationView().effects, destination: path.join(os.tmpdir(), DESTINATION_NAME) } }));
    }
    return send(response, 404, {});
  } };
  await harness.registrations.get('developmentAutomation.createDemoFile')();
  assert.equal(requests.some((request) => request.path.endsWith('/approve')), false);
  assert.ok(harness.messages.some((message) => message.type === 'error' && /does not match/.test(message.message)));
});

test('does not present approval when Backend effects differ from the fixed demo content', async () => {
  const harness = createHarness();
  behavior = { handler: (request, response) => {
    if (request.path === '/api/operations' && request.method === 'POST') return send(response, 201, operationView());
    if (request.path === '/api/operations/approval-1') {
      return send(response, 200, operationView({ effects: { ...operationView().effects, content: 'different content' } }));
    }
    return send(response, 404, {});
  } };
  await harness.registrations.get('developmentAutomation.createDemoFile')();
  assert.equal(harness.messages.some((message) => message.args?.[1]?.modal), false);
  assert.equal(requests.some((request) => request.path.endsWith('/approve')), false);
});

test('authentication failure is shown without retry', async () => {
  const harness = createHarness();
  behavior = { handler: (request, response) => send(response, 401, { error: 'unauthorized' }) };
  await harness.registrations.get('developmentAutomation.createDemoFile')();
  assert.equal(requests.length, 1);
  assert.ok(harness.messages.some((message) => message.type === 'error' && /authentication failed/i.test(message.message)));
});

test('transport timeout is not retried and does not imply approval', async () => {
  const harness = createHarness({ timeoutMs: 40 });
  behavior = { handler: (request, response) => {
    if (request.path === '/api/operations') return;
    send(response, 404, {});
  } };
  await harness.registrations.get('developmentAutomation.createDemoFile')();
  assert.equal(requests.filter((request) => request.path === '/api/operations').length, 1);
  assert.equal(requests.some((request) => /\/(approve|execute)$/.test(request.path)), false);
  assert.ok(harness.messages.some((message) => message.type === 'error' && /outcome may be unknown/.test(message.message)));
});

test('an uncertain execute timeout is never retried automatically', async () => {
  let executeCalls = 0;
  const fetchImpl = async (url, options) => {
    if (String(url).endsWith('/execute')) {
      executeCalls++;
      throw Object.assign(new Error('simulated transport timeout'), { name: 'TimeoutError' });
    }
    return fetch(url, options);
  };
  const harness = createHarness({ fetchImpl });
  await harness.registrations.get('developmentAutomation.createDemoFile')();
  assert.equal(executeCalls, 1);
  assert.equal(requests.filter((request) => request.path.endsWith('/execute')).length, 0);
  assert.ok(harness.messages.some((message) => message.type === 'error' && /outcome may be unknown/.test(message.message)));
});

test('polls execution at a bounded interval and presents the persisted terminal status', async () => {
  behavior = { initialStatus: 'RUNNING', statuses: ['RUNNING', 'RUNNING', 'SUCCEEDED'] };
  const waits = [];
  const fakeWait = async (milliseconds) => waits.push(milliseconds);
  const harness = createHarness({ decision: 'Approve', wait: fakeWait });
  await harness.registrations.get('developmentAutomation.createDemoFile')();
  assert.deepEqual(waits, [2000, 2000]);
  assert.ok(harness.messages.some((message) => message.type === 'info' && /Operation succeeded/.test(message.args[0])));
});

test('reports a persisted failed result', async () => {
  const harness = createHarness();
  behavior = { finalStatus: 'FAILED' };
  await harness.registrations.get('developmentAutomation.createDemoFile')();
  assert.ok(harness.messages.some((message) => message.type === 'error' && /Operation FAILED/.test(message.message)));
});

test('stores credentials only in SecretStorage and does not expose them in UI or workspace files', async () => {
  const harness = createHarness({ token: null });
  harness.vscode.window.showInputBox = async (options) => {
    assert.equal(options.password, true);
    return TOKEN;
  };
  await harness.registrations.get('developmentAutomation.setInstallationToken')();
  assert.equal(await harness.context.secrets.get(INSTALLATION_TOKEN_KEY), TOKEN);
  const files = fs.readdirSync(workspaceRoot);
  assert.deepEqual(files, []);
  assert.equal(JSON.stringify(harness.messages).includes(TOKEN), false);
});

test('clears the token from SecretStorage', async () => {
  const harness = createHarness();
  await harness.registrations.get('developmentAutomation.clearInstallationToken')();
  assert.equal(await harness.context.secrets.get(INSTALLATION_TOKEN_KEY), undefined);
});

test('extension source does not launch PowerShell or another process', () => {
  const source = fs.readFileSync(path.join(__dirname, '../src/extension.js'), 'utf8');
  assert.doesNotMatch(source, /child_process|powershell\.exe|spawn\s*\(/i);
});
