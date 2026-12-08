# Tarefas T-01

**Estado da T-01:** COMPLETED — APPROVED
**T-02:** NOT STARTED

| ID | Tarefa | Evidência | Estado |
|---|---|---|---|
| T01-01 | Definir arquitetura lógica e topologia local | architecture.md, ADR-001 | Concluída |
| T01-02 | Definir responsabilidades e limites | spec.md, architecture.md | Concluída |
| T01-03 | Definir contratos e fluxos de comunicação | architecture.md, workflow.md, ADR-003/004/008 | Concluída |
| T01-04 | Definir segurança, token e política de aprovação | security.md, ADR-006/007/008 | Concluída |
| T01-05 | Definir persistência conceitual e ciclo de vida | architecture.md, ADR-005/009 | Concluída |
| T01-06 | Registrar decisões arquiteturais | docs/decisions/ADR-*.md | Concluída |
| T01-07 | Documentar estrutura de diretórios | README.md, spec.md | Concluída |
| T01-08 | Elaborar instruções para agentes | AGENTS.md | Concluída |
| T01-09 | Atualizar README preservando conteúdo válido | README.md | Concluída |
| T01-10 | Revisar consistência e critérios | validation.md | Concluída; quarta auditoria APPROVE e encerramento humano registrado |

Conclusão das tarefas documentais encerrou T-01 após aprovação humana registrada no ledger; não representa autorização para iniciar T-02.

## Gate de etapa

O registro canônico de decisões de encerramento/início é `validation.md`; não manter cópias divergentes em README ou ADRs. T-01 está encerrada com aprovação explícita registrada ali após evidências e auditoria. T-02 só inicia com autorização explícita e independente, também registrada ali. No estado atual, essa autorização não foi concedida; T-02 permanece `NOT STARTED`.
