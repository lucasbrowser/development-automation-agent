'use strict';

const INSTALLATION_TOKEN_KEY = 'developmentAutomation.installationToken';

class BackendError extends Error {
  constructor(message, statusCode = undefined) {
    super(message);
    this.name = 'BackendError';
    this.statusCode = statusCode;
  }
}

function createBackendClient({ port, token, fetchImpl = fetch, timeoutMs = 5000 }) {
  if (!Number.isInteger(port) || port < 1 || port > 65535) {
    throw new BackendError('Backend port configuration is invalid.');
  }
  if (typeof token !== 'string' || token.length < 43) {
    throw new BackendError('Backend token is missing or invalid.');
  }
  const baseUrl = `http://127.0.0.1:${port}`;

  async function request(path, { method = 'GET', body = undefined, timeout = timeoutMs } = {}) {
    let response;
    try {
      response = await fetchImpl(new URL(path, baseUrl), {
        method,
        headers: {
          authorization: `Bearer ${token}`,
          ...(body === undefined ? {} : { 'content-type': 'application/json' })
        },
        ...(body === undefined ? {} : { body: JSON.stringify(body) }),
        signal: AbortSignal.timeout(timeout)
      });
    } catch (error) {
      if (error && error.name === 'TimeoutError') {
        throw new BackendError(`Backend request timed out (${method}); its outcome may be unknown.`);
      }
      throw new BackendError('Could not communicate with the local Backend.');
    }

    const text = await response.text();
    let data;
    try { data = text ? JSON.parse(text) : undefined; }
    catch { throw new BackendError('Backend returned an invalid response.', response.status); }
    if (!response.ok) {
      if (response.status === 401) throw new BackendError('Backend authentication failed.', 401);
      throw new BackendError(`Backend rejected the request (HTTP ${response.status}).`, response.status);
    }
    return data;
  }

  return {
    submit: (requestBody) => request('/api/operations', { method: 'POST', body: requestBody }),
    getOperation: (id) => request(`/api/operations/${encodeURIComponent(id)}`),
    approve: (id) => request(`/api/operations/${encodeURIComponent(id)}/approve`, { method: 'POST', body: {} }),
    reject: (id) => request(`/api/operations/${encodeURIComponent(id)}/reject`, { method: 'POST' }),
    execute: (id, requestBody) => request(`/api/operations/${encodeURIComponent(id)}/execute`, {
      method: 'POST', body: requestBody, timeout: Math.max(timeoutMs, 20_000)
    }),
    getExecution: (id) => request(`/api/executions/${encodeURIComponent(id)}`)
  };
}

module.exports = { BackendError, INSTALLATION_TOKEN_KEY, createBackendClient };
