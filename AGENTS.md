# Instruções para agentes

## Estado e limites

- Arquitetura e especificação T-01 aprovadas; T-01 está **COMPLETED — APPROVED** por decisão humana explícita registrada em `specs/T-01-architecture/validation.md`.
- MVP-01 — Scope and Architecture Reassessment está **APPROVED**; MVP-T01 — Approval and Formalization of Scope está **COMPLETED — APPROVED** por decisão humana explícita em 08/12/2026, registrada no ledger canônico.
- T-02 Specify está **APPROVED**. T-02 Plan permanece formalmente **IN PROGRESS — PLAN**, mas está **SUSPENDED TEMPORARILY** por decisão humana de 08/12/2026, registrada no ledger canônico. A autorização anterior e os documentos do Plan são preservados; retomada exige nova autorização humana explícita. Tasks e Implement continuam **NOT STARTED** e sem autorização.
- MVP-T02 a MVP-T08 permanecem **NOT STARTED** e sem autorização. A aprovação do MVP-01 não aprova MVP-T01, não inicia etapas seguintes e não autoriza implementação funcional.
- A aprovação da arquitetura não autoriza funcionalidades. MVP-T01 está encerrada; nenhuma próxima atividade é presumida como autorizada. Trate solicitações para iniciar outra etapa como não autorizadas sem decisão humana explícita e registro aplicável.
- Preserve informação válida; documente mudanças de decisão em ADRs e atualize referências cruzadas.

## Segurança arquitetural obrigatória

- Backend restrito ao loopback IPv4 `127.0.0.1`; sem exposição remota implícita.
- Autentique cada canal conforme seu mecanismo e escopo documentados em `docs/security.md`. HTTP/WebSocket do backend e o canal do Execution Agent exigem credenciais; Codex Adapter ↔ App Server usa stdio do subprocesso controlado, sem token HTTP. Nunca grave tokens ou outros segredos em Git, prompts, logs ou auditoria.
- Nenhum comando arbitrário do Codex pode ser executado. Aplicar política deny-by-default, escopo de workspace, validação de executável/argumentos e auditoria.
- `ALLOWLIST` pode autorizar automaticamente operações previamente delimitadas; `REQUIRE_APPROVAL` exige decisão humana específica; `DENY` bloqueia. Desconhecido é não autorizado.
- Nunca transformar uma decisão em autorização genérica para operações futuras.

## Documentação

- Manter estados, requisitos FR/NFR, fluxo, componentes e ADRs consistentes.
- Registrar pendências técnicas e decisões ainda não validadas; não inventar versões validadas, resultados de testes ou controles implementados.
- Se o Plan da T-02 for retomado após autorização humana explícita, produzir somente `specs/T-02-backend-database/plan.md`; não criar tasks executáveis, código, migrations, dependências ou infraestrutura durante essa fase.
- Aplicar o gate SDD de `specs/T-01-architecture/validation.md`: aprovação explícita para encerrar uma etapa e autorização explícita independente para iniciar a seguinte. Recomendação de auditoria não é aprovação; nenhuma etapa inicia automaticamente.
