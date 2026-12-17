# Architecture Decision Records

ADRs aprovados para documentação da T-01. Alteração de decisão exige ADR substituto ou emenda com justificativa e impacto nos documentos dependentes. As decisões não autorizam implementação funcional.

O registro canônico do gate SDD e das decisões de encerramento/início de etapa é [validation.md](../../specs/T-01-architecture/validation.md); este índice não duplica esse estado.

| ADR | Decisão | Estado |
|---|---|---|
| [ADR-001](ADR-001-hybrid-architecture.md) | Arquitetura híbrida local | Aceita |
| [ADR-002](ADR-002-java-spring-backend.md) | Java 21 / Spring Boot no backend | Aceita |
| [ADR-003](ADR-003-typescript-adapters.md) | TypeScript para extensões e adaptadores | Aceita |
| [ADR-004](ADR-004-codex-json-rpc-stdio.md) | JSON-RPC 2.0 sobre stdio para Codex | Aceita; versão concreta pendente |
| [ADR-005](ADR-005-postgresql.md) | PostgreSQL para estado relacional | Aceita |
| [ADR-006](ADR-006-approval-policy.md) | Policy engine deny-by-default | Aceita |
| [ADR-007](ADR-007-powershell-executor.md) | Executor PowerShell estruturado e restrito | Aceita |
| [ADR-008](ADR-008-local-authentication.md) | Loopback e token por instalação | Aceita; detalhes de implementação pendentes |
| [ADR-009](ADR-009-prompt-storage.md) | Banco para metadados, filesystem para conteúdo | Aceita |
| [ADR-010](ADR-010-execution-agent-permit.md) | Permit de execução local do Agent | Aceita para o fluxo MVP-T02 autorizado |
