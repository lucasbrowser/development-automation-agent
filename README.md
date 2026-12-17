# Development Automation Agent

Agente local para organizar instruções de desenvolvimento, encaminhá-las ao Codex App Server e acompanhar execuções autorizadas em workspaces registrados.

## Estado do projeto

- Arquitetura: **APPROVED**.
- Especificação T-01: **APPROVED**.
- T-01: **COMPLETED — APPROVED**; encerramento aprovado por decisão humana explícita em 08/12/2026, conforme ledger em [validation.md](specs/T-01-architecture/validation.md).
- T-02 Specify: **APPROVED** em 08/12/2026.
- T-02 Plan: **IN PROGRESS — PLAN**, com autorização histórica preservada; **SUSPENDED TEMPORARILY** por decisão humana em 08/12/2026. Retomada exige autorização explícita registrada no ledger.
- T-02 Tasks e Implement: **NOT STARTED** e sem autorização.
- MVP-01: **APPROVED**. MVP-T01: **COMPLETED — APPROVED** por decisão humana explícita em 08/12/2026; formalização documental do escopo concluída.
- MVP-T02: **AUTHORIZED — IN PROGRESS** por decisão humana explícita em 10/12/2026; Incremento 4 autorizado em 14/12/2026 conforme [ledger](specs/T-01-architecture/validation.md).
- MVP-T03 a MVP-T08: **NOT STARTED** e sem autorização.

A autorização vigente limita o trabalho ao MVP-T02; não retoma o Plan da T-02 nem inicia MVP-T03 ou etapas posteriores. O Plan da T-02 continua temporariamente suspenso; sua retomada exige nova autorização explícita registrada no ledger.

## Estado da implementação MVP-T02

`apps/api` contém o Backend Java 21/Spring Boot com API autenticada, PostgreSQL, aprovação, auditoria e integração com Execution Agent. `apps/execution-agent` contém o Agent e o PowerShell Executor para a operação fixa `workspace.create_demo_file`. `apps/vscode-extension` integra comandos nativos do VS Code com a API autenticada do Backend, confirmação explícita e consulta do resultado. O Incremento 4 está em implementação/revisão; sua conclusão depende de validação humana. Codex App Server permanece fora do fluxo funcional e bloqueado.

## Arquitetura prevista

- Backend Core em Java 21 / Spring Boot para regras de negócio, tarefas, políticas, auditoria e configuração.
- Extensão VS Code em TypeScript para interação local e confirmação humana.
- Adaptadores TypeScript para Codex App Server e execução controlada do PowerShell.
- Extensão de navegador para transferência explícita de mensagens selecionadas, sujeita a confirmação do usuário e escolha do workspace.
- PostgreSQL para estado relacional e sistema de arquivos para conteúdo de prompts e artefatos.

O backend escuta somente em `127.0.0.1`; os mecanismos de autenticação são definidos por canal em [docs/security.md](docs/security.md). O Codex Adapter controla o App Server por stdio local; esse canal não usa token HTTP. Não há acesso remoto implícito.

## Estrutura atual e planejada

```text
apps/api/                         Backend Core
apps/vscode-extension/            Interface VS Code (implementação MVP-T02)
services/codex-adapter/            Cliente JSON-RPC do Codex App Server
services/execution-agent/          Executor controlado
browser-extension/                 Transferência explícita de prompts
docs/                              Arquitetura, segurança e fluxo
docs/decisions/                    ADRs
specs/T-01-architecture/            Especificação, plano, tarefas e validação
specs/T-02-backend-database/         Especificação, plano, tarefas e validação da T-02
prompts/{incoming,processing,completed,failed}/ Conteúdo de prompts
scripts/powershell/                 Scripts operacionais revisáveis
tests/                              Testes de etapas futuras
```

## Documentação

- [Especificação T-01](specs/T-01-architecture/spec.md)
- [Plano T-01](specs/T-01-architecture/plan.md)
- [Tarefas T-01](specs/T-01-architecture/tasks.md)
- [Validação T-01](specs/T-01-architecture/validation.md)
- [Especificação T-02](specs/T-02-backend-database/spec.md)
- [Plano T-02](specs/T-02-backend-database/plan.md)
- [Arquitetura](docs/architecture.md)
- [Segurança](docs/security.md)
- [Fluxo de trabalho](docs/workflow.md)
- [Índice de ADRs](docs/decisions/README.md)
- [Instruções para agentes](AGENTS.md)

## Próximos gates

MVP-T02 permanece **AUTHORIZED — IN PROGRESS**; a conclusão do Incremento 4 exige revisão e decisão humana. MVP-T03 a MVP-T08 permanecem **NOT STARTED** e sem autorização. O Plan da T-02 permanece formalmente aberto, porém temporariamente suspenso conforme [ledger SDD](specs/T-01-architecture/validation.md); retomada exige nova autorização explícita. Nenhuma integração Codex App Server está habilitada.
