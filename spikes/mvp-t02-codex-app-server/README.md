# MVP-T02 Codex App Server probe

Isolated protocol harness for the installed Codex CLI. It uses Python's standard library, writes generated schemas/transcript only under the selected evidence directory, starts `codex app-server --stdio`, and performs only `initialize` / `initialized`. It does not create a thread or send `turn/start`.

Run from the repository root:

```sh
python3 spikes/mvp-t02-codex-app-server/harness.py --evidence-dir /tmp/mvp-t02-codex-spike-evidence
```

The nonzero exit status and `FAIL — EXECUTION BLOCKED` are intentional: contract fixtures are synthetic and do not prove an actual dynamic tool request/response within a Codex turn. Evidence includes the installed protocol schema, sanitized JSON-RPC transcript, and App Server stderr. No production module is imported or modified.

The synthetic cases cover denial of both current and legacy native execution approvals; a simulated typed call and response; backend denial without fallback; unexpected arguments; missing correlation fields; and unknown methods. They validate the proposed adapter contract only. A live model turn with a controlled provider and observation of its exact process tree remains necessary before execution can be approved.

During the initial investigation, `thread/start` accepted a dynamic tool whose name matched `^[a-zA-Z0-9_-]+$`. That request also caused App Server to start Bash environment-snapshot processes that invoked shell utilities. The call was removed from the repeatable harness to honor the no-external-command constraint. The exploratory transcript is outside the repository at `/tmp/mvp-t02-codex-spike-evidence/`; it is evidence of the subprocess side effect, not a passing safety test.
