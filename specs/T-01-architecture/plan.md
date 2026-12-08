# Plano T-01 — Documentação arquitetural

**Estado:** COMPLETED — APPROVED
**Arquitetura/especificação:** APPROVED  
**T-02:** NOT STARTED

## Objetivo

Concluir especificação técnica revisável, com contratos, políticas, persistência conceitual e decisões registradas. Nenhuma implementação funcional nesta etapa.

## Sequência

1. Registrar estados e escopo aprovado; inventariar arquivos existentes.
2. Descrever topologia, componentes, contratos e fluxos.
3. Especificar autenticação local e gestão de token.
4. Documentar fluxo de aprovação fechado e deny-by-default.
5. Documentar validação de compatibilidade Codex sem inventar versão.
6. Definir entidades, relações e ciclos de vida conceituais sem migrations.
7. Registrar ADRs 001–009 e relações entre decisões.
8. Atualizar AGENTS.md, README, arquitetura, segurança e workflow.
9. Rastrear requisitos e verificar consistência cruzada; registrar pendências.
10. Registrar validação documental e decisão humana explícita de encerramento em `validation.md`. Não iniciar T-02 automaticamente.

## Gate SDD obrigatório

`specs/T-01-architecture/validation.md` é o registro canônico de controle da etapa. T-01 foi encerrada por decisão explícita do usuário registrada nesse artefato após evidências e auditoria. Iniciar T-02 é decisão independente: exige autorização explícita registrada separadamente, após o encerramento aprovado de T-01. Recomendação ou aprovação de uma etapa não inicia a seguinte. T-02 permanece `NOT STARTED` enquanto essa autorização não for registrada.

## Entregáveis

`spec.md`, `plan.md`, `tasks.md`, `validation.md`; `docs/architecture.md`, `docs/security.md`, `docs/workflow.md`; ADRs em `docs/decisions/`; `AGENTS.md`; `README.md`.

## Fora do plano

Código executável, dependências, banco ou migrations, integração real, testes funcionais, deploy, credenciais e mudanças fora do workspace autorizado.

## Critério de saída

Todos os critérios AC-001–AC-010 possuem evidência documental registrada em `validation.md`; estados coerentes; nenhuma pendência crítica escondida. Saída alcançada: T-01 COMPLETED — APPROVED por decisão humana explícita registrada no ledger. T-02 continua NOT STARTED e sem autorização para iniciar.
