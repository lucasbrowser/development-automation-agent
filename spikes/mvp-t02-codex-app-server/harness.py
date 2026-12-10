#!/usr/bin/env python3
"""Isolated Codex App Server protocol probe; never starts a turn or a shell."""

from __future__ import annotations

import argparse
import json
import os
import select
import shutil
import subprocess
import sys
import tempfile
import time
from pathlib import Path
from typing import Any


TOOL_NAME = "workspace_create_demo_file"
PROBE_TIMEOUT = 12.0


def rpc_line(proc: subprocess.Popen[str], message: dict[str, Any], transcript: list[dict[str, Any]]) -> None:
    record = {"direction": "to_app_server", "message": message}
    transcript.append(record)
    assert proc.stdin is not None
    proc.stdin.write(json.dumps(message, separators=(",", ":")) + "\n")
    proc.stdin.flush()


def receive_rpc(
    proc: subprocess.Popen[str],
    request_id: int,
    transcript: list[dict[str, Any]],
    timeout: float = PROBE_TIMEOUT,
) -> dict[str, Any]:
    assert proc.stdout is not None
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        ready, _, _ = select.select([proc.stdout], [], [], max(0, deadline - time.monotonic()))
        if not ready:
            break
        line = proc.stdout.readline()
        if not line:
            break
        try:
            message = json.loads(line)
        except json.JSONDecodeError as exc:
            raise RuntimeError(f"App Server emitted non-JSON stdout: {line[:200]!r}") from exc
        transcript.append({"direction": "from_app_server", "message": message})
        if message.get("id") == request_id:
            return message
    raise TimeoutError(f"App Server did not answer JSON-RPC id {request_id}")


def generate_schema(codex: str, out_dir: Path, env: dict[str, str]) -> None:
    result = subprocess.run(
        [codex, "app-server", "generate-json-schema", "--out", str(out_dir), "--experimental"],
        env=env,
        capture_output=True,
        text=True,
        timeout=PROBE_TIMEOUT,
        check=False,
    )
    if result.returncode:
        raise RuntimeError(
            "Schema generation failed: "
            + (result.stderr.strip() or result.stdout.strip() or str(result.returncode))
        )


def installed_protocol_findings(schema_dir: Path) -> dict[str, Any]:
    server = json.loads((schema_dir / "ServerRequest.json").read_text(encoding="utf-8"))
    server_methods = sorted(
        method
        for variant in server.get("oneOf", [])
        for method in variant.get("properties", {}).get("method", {}).get("enum", [])
    )
    thread_start = json.loads(
        (schema_dir / "v2" / "ThreadStartParams.json").read_text(encoding="utf-8")
    )
    turn_start = json.loads(
        (schema_dir / "v2" / "TurnStartParams.json").read_text(encoding="utf-8")
    )
    dynamic_response = json.loads(
        (schema_dir / "DynamicToolCallResponse.json").read_text(encoding="utf-8")
    )
    return {
        "server_request_methods": server_methods,
        "thread_start_has_dynamic_tools": "dynamicTools" in thread_start.get("properties", {}),
        "turn_start_required": turn_start.get("required", []),
        "dynamic_tool_response_required": dynamic_response.get("required", []),
        "dynamic_tool_response_content_types": [
            item.get("properties", {}).get("type", {}).get("enum", [None])[0]
            for item in dynamic_response.get("definitions", {})
            .get("DynamicToolCallOutputContentItem", {})
            .get("oneOf", [])
        ],
    }


def process_descendants(root_pid: int) -> list[dict[str, Any]]:
    parents: dict[int, int] = {}
    for entry in Path("/proc").iterdir():
        if not entry.name.isdigit():
            continue
        try:
            stat = (entry / "stat").read_text(encoding="utf-8")
            tail = stat[stat.rfind(")") + 2 :].split()
            parents[int(entry.name)] = int(tail[1])
        except (OSError, ValueError, IndexError):
            continue

    descendants: list[int] = []
    frontier = [root_pid]
    while frontier:
        parent = frontier.pop()
        children = [pid for pid, ppid in parents.items() if ppid == parent]
        descendants.extend(children)
        frontier.extend(children)

    result = []
    for pid in sorted(descendants):
        try:
            raw = (Path("/proc") / str(pid) / "cmdline").read_bytes()
            command = raw.replace(b"\0", b" ").decode("utf-8", errors="replace").strip()
        except OSError:
            command = "<exited during snapshot>"
        result.append({"pid": pid, "command": command})
    return result


class SimulatedAdapter:
    """Contract-only adapter policy. It never dispatches an operation."""

    def __init__(self, backend_decision: str) -> None:
        self.backend_decision = backend_decision
        self.proposals = 0
        self.execution_dispatches = 0

    def handle(self, request: dict[str, Any]) -> dict[str, Any]:
        request_id = request.get("id")
        method = request.get("method")
        params = request.get("params") or {}

        if method in {"item/commandExecution/requestApproval", "execCommandApproval"}:
            if method == "item/commandExecution/requestApproval":
                result = {"decision": "decline"}
            else:
                result = {"decision": {"denied": {"rejection": "blocked by isolated probe"}}}
            return {"jsonrpc": "2.0", "id": request_id, "result": result}

        if method != "item/tool/call":
            return {
                "jsonrpc": "2.0",
                "id": request_id,
                "error": {"code": -32601, "message": "Method not found"},
            }

        required = {"callId", "threadId", "tool", "turnId", "arguments"}
        if not required.issubset(params) or not isinstance(params.get("arguments"), dict):
            return {
                "jsonrpc": "2.0",
                "id": request_id,
                "error": {"code": -32602, "message": "Invalid tool call envelope"},
            }

        if params["tool"] != TOOL_NAME or params["arguments"] != {}:
            return self._tool_failure(request_id, "Unknown tool or unexpected arguments")

        if self.backend_decision != "ALLOW_SIMULATED_PROPOSAL":
            return self._tool_failure(request_id, "Backend denied the simulated proposal")

        self.proposals += 1
        return {
            "jsonrpc": "2.0",
            "id": request_id,
            "result": {
                "success": True,
                "contentItems": [
                    {"type": "inputText", "text": "SIMULATED proposal accepted; no operation executed"}
                ],
            },
        }

    @staticmethod
    def _tool_failure(request_id: Any, message: str) -> dict[str, Any]:
        return {
            "jsonrpc": "2.0",
            "id": request_id,
            "result": {"success": False, "contentItems": [{"type": "inputText", "text": message}]},
        }


def run_contract_tests() -> list[str]:
    passed: list[str] = []

    adapter = SimulatedAdapter("ALLOW_SIMULATED_PROPOSAL")
    native = adapter.handle(
        {
            "jsonrpc": "2.0",
            "id": "native-1",
            "method": "item/commandExecution/requestApproval",
            "params": {"command": ["never-run"], "callId": "c1"},
        }
    )
    assert native["id"] == "native-1" and native["result"]["decision"] == "decline"
    assert adapter.execution_dispatches == 0
    passed.append("A: native command request declined; zero dispatches")

    legacy = adapter.handle(
        {"jsonrpc": "2.0", "id": 7, "method": "execCommandApproval", "params": {}}
    )
    assert legacy["id"] == 7 and "denied" in legacy["result"]["decision"]
    assert adapter.execution_dispatches == 0
    passed.append("A: legacy native command request denied; zero dispatches")

    tool_request = {
        "jsonrpc": "2.0",
        "id": "tool-2",
        "method": "item/tool/call",
        "params": {
            "callId": "call-2",
            "threadId": "thread-simulated",
            "turnId": "turn-simulated",
            "tool": TOOL_NAME,
            "arguments": {},
        },
    }
    response = adapter.handle(tool_request)
    assert response["id"] == tool_request["id"]
    assert response["result"]["success"] is True
    assert adapter.proposals == 1 and adapter.execution_dispatches == 0
    passed.append("B: typed call accepted as simulated proposal; correlated response; zero execution")

    denied = SimulatedAdapter("DENY")
    denied_response = denied.handle(tool_request)
    assert denied_response["id"] == tool_request["id"]
    assert denied_response["result"]["success"] is False
    assert denied.proposals == 0 and denied.execution_dispatches == 0
    passed.append("C: backend denial returned as tool failure; no fallback or dispatch")

    altered = SimulatedAdapter("ALLOW_SIMULATED_PROPOSAL")
    altered_request = json.loads(json.dumps(tool_request))
    altered_request["params"]["arguments"] = {"unexpected": True}
    altered_response = altered.handle(altered_request)
    assert altered_response["result"]["success"] is False
    assert altered.proposals == 0 and altered.execution_dispatches == 0
    passed.append("D: unexpected arguments rejected; zero proposal and dispatch")

    unknown = adapter.handle({"jsonrpc": "2.0", "id": 99, "method": "unknown/method", "params": {}})
    assert unknown["id"] == 99 and unknown["error"]["code"] == -32601
    passed.append("D: unknown method rejected with JSON-RPC -32601")

    malformed = adapter.handle(
        {"jsonrpc": "2.0", "id": 100, "method": "item/tool/call", "params": {"tool": TOOL_NAME}}
    )
    assert malformed["id"] == 100 and malformed["error"]["code"] == -32602
    passed.append("D: missing correlation fields rejected with JSON-RPC -32602")
    return passed


def live_probe(codex: str, evidence_dir: Path) -> tuple[dict[str, Any], list[dict[str, Any]]]:
    evidence_dir.mkdir(parents=True, exist_ok=True)
    codex_home = evidence_dir / "codex-home"
    codex_home.mkdir(exist_ok=True)
    schema_dir = evidence_dir / "schema"
    schema_dir.mkdir(exist_ok=True)
    env = os.environ.copy()
    env["CODEX_HOME"] = str(codex_home)
    env["PYTHONDONTWRITEBYTECODE"] = "1"

    generate_schema(codex, schema_dir, env)
    findings = installed_protocol_findings(schema_dir)
    required_methods = {
        "item/tool/call",
        "item/commandExecution/requestApproval",
        "execCommandApproval",
    }
    if not findings["thread_start_has_dynamic_tools"] or not required_methods.issubset(
        findings["server_request_methods"]
    ):
        raise RuntimeError("Installed App Server schema is missing an expected protocol feature")

    transcript: list[dict[str, Any]] = []
    stderr_path = evidence_dir / "app-server.stderr.txt"
    with stderr_path.open("w", encoding="utf-8") as stderr_file:
        proc = subprocess.Popen(
            [codex, "app-server", "--stdio"],
            stdin=subprocess.PIPE,
            stdout=subprocess.PIPE,
            stderr=stderr_file,
            text=True,
            encoding="utf-8",
            bufsize=1,
            env=env,
        )
        try:
            rpc_line(
                proc,
                {
                    "jsonrpc": "2.0",
                    "id": 1,
                    "method": "initialize",
                    "params": {
                        "clientInfo": {
                            "name": "mvp-t02-isolated-harness",
                            "title": "MVP-T02 isolated harness",
                            "version": "0.1.0",
                        },
                        "capabilities": {"experimentalApi": True},
                    },
                },
                transcript,
            )
            initialize = receive_rpc(proc, 1, transcript)
            if "result" not in initialize:
                raise RuntimeError(f"initialize failed: {initialize}")
            rpc_line(
                proc,
                {"jsonrpc": "2.0", "method": "initialized", "params": {}},
                transcript,
            )
            findings["live_thread_started"] = False
            findings["live_turn_started"] = False
            findings["live_tool_call_observed"] = False
            findings["live_native_exec_request_observed"] = False
            findings["app_server_child_processes_after_handshake"] = process_descendants(proc.pid)
        finally:
            if proc.stdin:
                proc.stdin.close()
            try:
                proc.wait(timeout=3)
            except subprocess.TimeoutExpired:
                proc.terminate()
                try:
                    proc.wait(timeout=2)
                except subprocess.TimeoutExpired:
                    proc.kill()
                    proc.wait(timeout=2)

    transcript_path = evidence_dir / "jsonrpc-transcript.jsonl"
    transcript_path.write_text(
        "".join(json.dumps(row, separators=(",", ":")) + "\n" for row in transcript),
        encoding="utf-8",
    )
    findings["transcript_path"] = str(transcript_path)
    findings["stderr_path"] = str(stderr_path)
    return findings, transcript


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--codex", default=shutil.which("codex"), help="Codex CLI path")
    parser.add_argument("--evidence-dir", help="Keep transcript/schema under this directory")
    args = parser.parse_args()
    if not args.codex:
        print("FAIL — codex executable not found", file=sys.stderr)
        return 2

    with tempfile.TemporaryDirectory(prefix="mvp-t02-codex-probe-") as temporary:
        evidence_dir = Path(args.evidence_dir) if args.evidence_dir else Path(temporary) / "evidence"
        try:
            findings, transcript = live_probe(args.codex, evidence_dir)
            contract_results = run_contract_tests()
        except Exception as exc:  # Report the evidence failure without hiding it.
            print(f"LIVE PROBE FAIL: {type(exc).__name__}: {exc}", file=sys.stderr)
            return 2

        version = subprocess.run(
            [args.codex, "--version"], capture_output=True, text=True, timeout=PROBE_TIMEOUT, check=False
        )
        findings["codex_version"] = version.stdout.strip() or version.stderr.strip()
        findings["contract_tests"] = contract_results
        findings["result"] = "FAIL — EXECUTION BLOCKED"
        findings["limitations"] = [
            "No thread or turn was started in the safe repeatable probe.",
            "Live item/tool/call and response-to-turn were not exercised.",
            "Contract tests are synthetic and do not test a production Adapter.",
            "An exploratory thread/start caused App Server Bash environment-snapshot subprocesses; no further thread was started.",
        ]
        findings_path = Path(args.evidence_dir) / "findings.json" if args.evidence_dir else None
        if findings_path:
            findings_path.write_text(json.dumps(findings, indent=2, sort_keys=True) + "\n", encoding="utf-8")
        print(f"Codex: {findings['codex_version']}")
        print("Live findings:")
        print(json.dumps(findings, indent=2, sort_keys=True))
        print("Synthetic contract tests:")
        for result in contract_results:
            print(f"PASS (synthetic): {result}")
        print("LIMITATION: No thread or turn was started; live item/tool/call and response-to-turn were not exercised.")
        print("RESULT: FAIL — EXECUTION BLOCKED")
        if findings_path:
            print(f"Findings: {findings_path}")
        if not args.evidence_dir:
            print("Evidence directory is temporary and removed at process exit.")
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
