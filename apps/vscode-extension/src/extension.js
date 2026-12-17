'use strict';

const crypto = require('node:crypto');
const fs = require('node:fs');
const path = require('node:path');
const { BackendError, INSTALLATION_TOKEN_KEY, createBackendClient } = require('./backendClient');

const OPERATION_ID = 'workspace.create_demo_file';
const OPERATION_VERSION = '1';
const DESTINATION_NAME = '.mvp-t02-demo.txt';
const OPERATION_CONTENT = 'Development Automation Agent demo file.\n';
const OPERATION_DESCRIPTION = 'Create one fixed demo text file only if it does not already exist; no overwrite. The Backend and its Execution Agent perform the operation.';
const TERMINAL_STATES = new Set(['SUCCEEDED', 'FAILED', 'REJECTED', 'TIMED_OUT', 'CANCELLED', 'INDETERMINATE']);
const MAX_POLLS = 30;
const POLL_INTERVAL_MS = 2000;

function activate(context) {
  const vscode = require('vscode');
  return createExtension(vscode, context);
}

function createExtension(vscode, context, dependencies = {}) {
  const fetchImpl = dependencies.fetchImpl ?? fetch;
  const wait = dependencies.wait ?? ((milliseconds) => new Promise((resolve) => setTimeout(resolve, milliseconds)));
  const randomId = dependencies.randomId ?? (() => crypto.randomUUID());
  const registrations = [
    vscode.commands.registerCommand('developmentAutomation.setInstallationToken', () => setInstallationToken(vscode, context)),
    vscode.commands.registerCommand('developmentAutomation.clearInstallationToken', () => clearInstallationToken(vscode, context)),
    vscode.commands.registerCommand('developmentAutomation.createDemoFile', () => createDemoFile(vscode, {
      secrets: context.secrets, fetchImpl, timeoutMs: dependencies.timeoutMs, wait, randomId
    }))
  ];
  context.subscriptions.push(...registrations);
  return { dispose: () => registrations.forEach((registration) => registration.dispose()) };
}

async function setInstallationToken(vscode, context) {
  const token = await vscode.window.showInputBox({
    prompt: 'Enter the installation token configured for the local Backend.',
    password: true,
    ignoreFocusOut: true
  });
  if (token === undefined) return;
  if (token.length < 43) {
    await vscode.window.showErrorMessage('The Backend token must contain at least 43 characters.');
    return;
  }
  await context.secrets.store(INSTALLATION_TOKEN_KEY, token);
  await vscode.window.showInformationMessage('Backend token stored in VS Code SecretStorage.');
}

async function clearInstallationToken(vscode, context) {
  await context.secrets.delete(INSTALLATION_TOKEN_KEY);
  await vscode.window.showInformationMessage('Backend token removed from VS Code SecretStorage.');
}

async function createDemoFile(vscode, { secrets, fetchImpl, timeoutMs, wait, randomId }) {
  const token = await secrets.get(INSTALLATION_TOKEN_KEY);
  if (!token) {
    await vscode.window.showErrorMessage('Backend token is not configured. Run “Development Automation: Set Backend Token” first.');
    return;
  }

  const folders = vscode.workspace.workspaceFolders ?? [];
  if (folders.length !== 1 || folders[0].uri.scheme !== 'file') {
    await vscode.window.showErrorMessage('Open exactly one local workspace folder before requesting this operation.');
    return;
  }
  let activeRoot;
  try { activeRoot = fs.realpathSync.native(folders[0].uri.fsPath); }
  catch { await vscode.window.showErrorMessage('The active workspace folder is not accessible.'); return; }

  const configuration = vscode.workspace.getConfiguration('developmentAutomation');
  const port = configuration.get('backendPort', 8765);
  const workspaceId = configuration.get('workspaceId', 'default');
  if (typeof workspaceId !== 'string' || workspaceId.trim() === '') {
    await vscode.window.showErrorMessage('Configure a valid Backend workspace ID.');
    return;
  }

  let backend;
  try { backend = createBackendClient({ port, token, fetchImpl, timeoutMs }); }
  catch (error) { await showSafeError(vscode, error); return; }

  const request = {
    operationId: OPERATION_ID,
    version: OPERATION_VERSION,
    workspaceId: workspaceId.trim(),
    correlationId: `vscode-${randomId()}`,
    arguments: {}
  };

  let operation;
  try {
    const submitted = await backend.submit(request);
    if (!submitted || typeof submitted.id !== 'string') {
      throw new BackendError('Backend returned an invalid operation request.');
    }
    operation = await backend.getOperation(submitted.id);
    validateOperation(operation, request);
    const destination = operation.effects.destination;
    if (!samePath(path.dirname(destination), activeRoot)
        || path.basename(destination) !== DESTINATION_NAME) {
      throw new BackendError('Backend workspace does not match the single active VS Code folder; no approval was sent.');
    }
  } catch (error) {
    await showSafeError(vscode, error);
    return;
  }

  const decision = await vscode.window.showInformationMessage(
    `Operation: ${OPERATION_ID}`,
    { modal: true, detail: [
      `Workspace: ${activeRoot}`,
      `File to create: ${operation.effects.destination}`,
      `Expected effect: ${OPERATION_DESCRIPTION}`
    ].join('\n') },
    'Approve', 'Reject'
  );

  if (decision == null) {
    await vscode.window.showInformationMessage('No approval was given. The operation remains pending in the Backend.');
    return;
  }
  if (decision === 'Reject') {
    try {
      const rejected = await backend.reject(operation.id);
      await vscode.window.showInformationMessage(rejected.status === 'REJECTED'
        ? 'Operation rejected.' : `Backend returned operation state: ${rejected.status}.`);
    } catch (error) { await showSafeError(vscode, error); }
    return;
  }
  if (decision !== 'Approve') return;

  try {
    const approved = await backend.approve(operation.id);
    if (approved.status !== 'APPROVED') {
      throw new BackendError(`Backend did not approve this operation (state: ${approved.status}).`);
    }
    await vscode.window.withProgress({
      location: vscode.ProgressLocation.Notification,
      title: 'Development Automation: executing approved operation',
      cancellable: false
    }, async () => {
      const run = await backend.execute(operation.id, request);
      validateRun(run, operation.id);
      const finalRun = await followExecution(backend, run, wait);
      await showResult(vscode, finalRun, operation.effects.destination);
    });
  } catch (error) {
    await showSafeError(vscode, error);
  }
}

function validateOperation(operation, request) {
  if (!operation || typeof operation.id !== 'string' || operation.status !== 'PENDING'
      || operation.operationId !== request.operationId || operation.workspaceId !== request.workspaceId
      || !operation.effects || operation.effects.operationId !== request.operationId
      || operation.effects.version !== request.version || operation.effects.workspaceId !== request.workspaceId
      || operation.effects.writePolicy !== 'CREATE_NEW_ONLY'
      || operation.effects.content !== OPERATION_CONTENT
      || typeof operation.effects.destination !== 'string') {
    throw new BackendError('Backend returned an operation that does not match the fixed request.');
  }
}

function validateRun(run, approvalId) {
  if (!run || typeof run.id !== 'string' || run.approvalId !== approvalId
      || run.operationId !== OPERATION_ID || typeof run.status !== 'string') {
    throw new BackendError('Backend returned an invalid execution result.');
  }
}

async function followExecution(backend, initial, wait) {
  let current = await backend.getExecution(initial.id);
  validateRun(current, initial.approvalId);
  for (let poll = 0; poll < MAX_POLLS && !TERMINAL_STATES.has(current.status); poll++) {
    await wait(POLL_INTERVAL_MS);
    current = await backend.getExecution(initial.id);
    validateRun(current, initial.approvalId);
  }
  if (!TERMINAL_STATES.has(current.status)) {
    throw new BackendError('Execution is still processing. Check its status in the Backend; it will not be resubmitted.');
  }
  return current;
}

async function showResult(vscode, run, destination) {
  if (run.status === 'SUCCEEDED') {
    await vscode.window.showInformationMessage(`Operation succeeded. Created: ${destination}`);
    return;
  }
  const detail = typeof run.stderr === 'string' && run.stderr ? ` ${run.stderr}` : '';
  await vscode.window.showErrorMessage(`Operation ${run.status}.${detail}`);
}

async function showSafeError(vscode, error) {
  const message = error instanceof BackendError ? error.message : 'Operation could not be completed. Check the local Backend and try again only after verifying its state.';
  await vscode.window.showErrorMessage(message);
}

function samePath(left, right) {
  const a = path.resolve(left);
  const b = path.resolve(right);
  return process.platform === 'win32' ? a.toLocaleLowerCase('en-US') === b.toLocaleLowerCase('en-US') : a === b;
}

module.exports = {
  DESTINATION_NAME,
  INSTALLATION_TOKEN_KEY,
  OPERATION_DESCRIPTION,
  OPERATION_ID,
  activate,
  createExtension,
  followExecution,
  setInstallationToken,
  clearInstallationToken
};
