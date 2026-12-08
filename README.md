# Development Automation Agent

Agente local para organizar instruções de desenvolvimento, encaminhá-las ao Codex App Server e acompanhar execuções autorizadas em workspaces registrados.

## Estado do projeto

- Arquitetura: **APPROVED**.
- Especificação T-01: **APPROVED**.
- T-01: **IN PROGRESS — DOCUMENTATION**; documentação arquitetural aguardando validação final humana.
- T-02: **NOT STARTED**.

A aprovação da arquitetura não autoriza implementação funcional. O escopo atual limita-se a documentação; backend, extensões, adaptadores executáveis, banco de dados, migrations, integrações e deploy não fazem parte desta etapa.

## Arquitetura prevista

- Backend Core em Java 21 / Spring Boot para regras de negócio, tarefas, políticas, auditoria e configuração.
- Extensão VS Code em TypeScript para interação local e confirmação humana.
- Adaptadores TypeScript para Codex App Server e execução controlada do PowerShell.
- Extensão de navegador para transferência explícita de mensagens selecionadas, sujeita a confirmação do usuário e escolha do workspace.
- PostgreSQL para estado relacional e sistema de arquivos para conteúdo de prompts e artefatos.

O backend escuta somente em `127.0.0.1`; os mecanismos de autenticação são definidos por canal em [docs/security.md](docs/security.md). O Codex Adapter controla o App Server por stdio local; esse canal não usa token HTTP. Não há acesso remoto implícito.

## Estrutura planejada

```text
apps/api/                         Backend Core
apps/vscode-extension/            Interface VS Code
services/codex-adapter/            Cliente JSON-RPC do Codex App Server
services/execution-agent/          Executor controlado
browser-extension/                 Transferência explícita de prompts
docs/                              Arquitetura, segurança e fluxo
docs/decisions/                    ADRs
specs/T-01-architecture/            Especificação, plano, tarefas e validação
prompts/{incoming,processing,completed,failed}/ Conteúdo de prompts
scripts/powershell/                 Scripts operacionais revisáveis
tests/                              Testes de etapas futuras
```

## Documentação

- [Especificação T-01](specs/T-01-architecture/spec.md)
- [Plano T-01](specs/T-01-architecture/plan.md)
- [Tarefas T-01](specs/T-01-architecture/tasks.md)
- [Validação T-01](specs/T-01-architecture/validation.md)
- [Arquitetura](docs/architecture.md)
- [Segurança](docs/security.md)
- [Fluxo de trabalho](docs/workflow.md)
- [Índice de ADRs](docs/decisions/README.md)
- [Instruções para agentes](AGENTS.md)

## Próximas etapas

Concluir a nova auditoria e obter aprovação humana explícita de encerramento T-01; registrar a decisão no registro de controle SDD em [validation.md](specs/T-01-architecture/validation.md). T-02 permanece **NOT STARTED** e exige autorização explícita independente para iniciar. Nenhuma etapa avança automaticamente. As versões concretas compatíveis do Codex CLI/App Server e protocolo serão registradas durante a implementação; nenhum número de versão foi presumido nesta documentação.
