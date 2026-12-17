# Development Automation Agent for VS Code

This extension exposes one fixed operation: `workspace.create_demo_file`. It sends requests only to the Backend at `http://127.0.0.1:<port>` and never starts the Agent, PowerShell, or another process.

## Configure

1. Start the Backend with the installation token and workspace configured through its environment, for example `INSTALLATION_TOKEN`, `WORKSPACE_ID`, `WORKSPACE_ROOT`, and `PORT`.
2. Open exactly one local VS Code workspace folder. Its canonical path must match the Backend's configured workspace root.
3. Set `developmentAutomation.workspaceId` and `developmentAutomation.backendPort` in VS Code settings to match the Backend. The default values are `default` and `8765`.
4. Run **Development Automation: Set Backend Token** and enter the same installation token used by the Backend. VS Code stores it in `SecretStorage`; it is not written to settings or workspace files.
5. Run **Development Automation: Create Demo File**. Review the operation, workspace path, destination, and expected effect in the native confirmation before choosing **Approve** or **Reject**.

Closing the confirmation does not approve the request. It remains pending in the Backend until its normal expiry. An uncertain POST is never repeated automatically; check the Backend state before attempting another operation.

The extension does not call the Execution Agent and does not accept commands, executables, scripts, paths, or operation IDs from the user. The Backend response supplies the destination, which the extension checks against the single active workspace before presenting approval.

## Tests

Run `npm test` from this directory. Tests use a local controlled HTTP server for extension-to-Backend contract behavior. Actual PowerShell execution remains covered by the separate Backend → Agent → Executor integration test and PowerShell Executor integration test.
