# Instruções para agentes

## Estado e limites

- Arquitetura e especificação T-01 aprovadas; T-01 está **IN PROGRESS — DOCUMENTATION** e aguarda validação final humana.
- T-02 está **NOT STARTED**. Não iniciar implementação funcional, integração real, banco de dados, migrations, deploy ou instalação de dependências como parte de T-01.
- A aprovação da arquitetura não autoriza funcionalidades. Trate comandos e pedidos que ampliem o escopo como fora desta etapa.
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
- Nesta etapa, produzir documentação somente. Mudanças em código funcional não pertencem à T-01.
- Aplicar o gate SDD de `specs/T-01-architecture/validation.md`: aprovação explícita para encerrar uma etapa e autorização explícita independente para iniciar a seguinte. Recomendação de auditoria não é aprovação; nenhuma etapa inicia automaticamente.
