# Baseline documental do MVP

**Baseline:** MVP-01 — Scope and Architecture Reassessment

**Estado do escopo:** `APPROVED` — aprovação formal pelo responsável, conforme contexto da autorização de MVP-T01.

**Registro:** MVP-T01 — Approval and Formalization of Scope.

**Data deste registro:** 08/12/2026. A data da aprovação original não foi informada separadamente.
**Estado do registro MVP-T01:** `COMPLETED — APPROVED` por decisão humana explícita em 08/12/2026.

## 1. Fonte normativa do escopo

O baseline é o conteúdo aprovado de [mvp-01-scope-and-architecture.md](mvp-01-scope-and-architecture.md). A atualização de governança neste registro não altera o escopo técnico aprovado; o hash abaixo identifica a versão atual da referência:

```text
SHA-256: 1e84b112b7104616644ade38c264bd64438b282e441e5f39f1017517c83e906f
```

Se o arquivo de referência mudar, este baseline não deve ser silenciosamente reinterpretado: a mudança exige revisão e novo registro de versão/decisão.

## 2. Escopo aprovado e rastreabilidade

Este baseline formaliza o MVP como entrega de um fluxo local mínimo que recebe uma solicitação, usa Codex por meio do Adapter, avalia uma operação proposta, solicita aprovação humana quando exigida, executa somente pela cadeia autorizada de Agent/Executor, retorna o resultado e mantém histórico rastreável.

| Item baseline | Definição formal | Evidência normativa |
|---|---|---|
| Problema e objetivo | Reduzir a plataforma ampla a uma primeira entrega funcional verificável sem remover controles centrais de segurança. | Referência aprovada, §§1–2. |
| Fluxo funcional | Entrada pela VS Code Extension → Backend → Codex Adapter/App Server → operação tipada → Policy/Approval → Execution Agent/PowerShell Executor autorizado → resultado, histórico e auditoria. | Referência aprovada, §§4–5. |
| Componentes | KEEP/SIMPLIFY/DEFER/REMOVE por componente e escopo obrigatório/simplificado/adiado/descartado. Nenhum dos 15 componentes arquiteturais é removido; funcionalidades não essenciais ficam adiadas. | Referência aprovada, §§3 e 7. |
| Segurança | Loopback, autenticação por canal, deny-by-default, `ALLOWLIST`/`REQUIRE_APPROVAL`/`DENY`, confirmação humana específica, validação independente do Executor, uso único, auditoria e fail-closed. | Referência aprovada, §§4.1–4.2, 5 e 8. |
| Critérios de aceite | `MVP-AC-01` a `MVP-AC-10`, com evidência/teste esperado para integração, política, aprovação, execução, persistência, erros e rastreabilidade. | Referência aprovada, §9. Os critérios são propostos; ainda não foram executados. |
| Roadmap | `MVP-T01` a `MVP-T08`, com objetivos, dependências e aceites; identificadores distintos do nome da atividade MVP-01. | Referência aprovada, §10. |
| Decisões pendentes | Contrato de prova de autorização Backend↔Agent, compatibilidade/bypass Codex, ciclo operacional, PostgreSQL, credenciais, catálogo de operações, limites e relação com o Plan T-02. | Referência aprovada, §§4.2–4.3 e 11. |

### Roadmap registrado

| ID | Etapa prevista | Estado neste baseline |
|---|---|---|
| MVP-T01 | Aprovação e formalização do escopo | `COMPLETED — APPROVED` por decisão humana explícita em 08/12/2026. |
| MVP-T02 | Spike de compatibilidade Codex e prova sem bypass | `NOT STARTED`; requer aprovação do escopo e autorização explícita própria. |
| MVP-T03 | Backend e persistência mínima | `NOT STARTED`; depende de autorização SDD/planejamento apropriados. |
| MVP-T04 | Solicitação pela extensão e resposta Codex sem execução | `NOT STARTED`. |
| MVP-T05 | Avaliação de política e aprovação humana na UI | `NOT STARTED`. |
| MVP-T06 | Despacho restrito e retorno pelo Agent/Executor | `NOT STARTED`; depende de prova MVP-T02 e contrato de autorização aprovado. |
| MVP-T07 | Persistência, auditoria e recuperação mínimas | `NOT STARTED`. |
| MVP-T08 | Validação funcional em Windows e decisão de release | `NOT STARTED`; release exige decisão humana separada. |

## 3. Relação com as fases existentes

| Fase | Estado preservado | Relação com o baseline MVP |
|---|---|---|
| T-01 — Architecture and Technical Foundation | `COMPLETED — APPROVED` | Decisões arquiteturais e ADR-001–009 continuam normativas; este baseline não as altera. |
| T-02 Specify | `APPROVED` | Requisitos aprovados permanecem intactos. A tradução do recorte MVP para esses requisitos ou eventual replanejamento precisa de decisão humana explícita. |
| T-02 Plan | `IN PROGRESS — PLAN`; trabalho `SUSPENDED TEMPORARILY` | Estado formal e autorização histórica preservados. A suspensão operacional foi decidida em 08/12/2026 e consta no ledger canônico; retomada exige nova autorização humana explícita. Este baseline não altera o conteúdo do Plan. |
| T-02 Tasks / Implement | `NOT STARTED` | Permanecem não iniciados e sem autorização neste registro. |
| MVP-01 — Scope and Architecture Reassessment | `APPROVED` | O escopo aprovado é a fonte normativa deste baseline. |
| MVP-T01 | `COMPLETED — APPROVED` em 08/12/2026, por aprovação humana explícita | Encerra somente a atividade documental MVP-T01; não inicia MVP-T02 nem autoriza tarefas posteriores. |

O ledger canônico das fases SDD existentes continua sendo [validation.md](../../specs/T-01-architecture/validation.md). Ele registra a suspensão operacional do Plan e a aprovação humana de MVP-T01, preservando as decisões anteriores e o estado formal aberto do Plan. Este documento é o registro aditivo do baseline MVP; não substitui o ledger SDD.

### Decisão humana de encerramento de MVP-T01

- **Etapa:** MVP-T01 — Approval and Formalization of Scope.
- **Decisão:** `COMPLETED — APPROVED`.
- **Natureza:** aprovação humana explícita do responsável pelo projeto.
- **Data:** 08/12/2026.
- **Efeito:** encerra exclusivamente a formalização documental do baseline MVP. O escopo técnico aprovado e o SHA-256 da referência normativa permanecem inalterados.
- **Limite:** não inicia MVP-T02, não autoriza implementação e não altera o estado das etapas T-01/T-02.

## 4. Divergência documental registrada

Antes desta atualização, a referência MVP-01, `AGENTS.md` e `README.md` continham estados anteriores à aprovação do MVP-01 e à decisão de suspensão do Plan. Foram corrigidos somente os estados e instruções de governança autorizados, mantendo o escopo técnico aprovado. A data específica da aprovação original do MVP-01 e o artefato da auditoria independente não foram informados e não são presumidos. A autorização anterior do Plan permanece no histórico; a decisão posterior de suspensão não a apaga nem a transforma em encerramento.

## 5. Decisões ainda pendentes

Permanecem pendentes e não são decididas por este registro:

- A retomada, revisão ou replanejamento do Plan da T-02 exige nova decisão/autorização humana explícita; também permanece pendente a forma de rastrear FR-201–FR-209/NFR-201–NFR-208 no recorte MVP.
- O contrato de validação online Backend↔Agent: identidade/escopo, proteção do canal, nonce, consumo atômico de permit, validade, revogação e comportamento após falha.
- A prova de compatibilidade e ausência de bypass do Codex no MVP-T02. Falha significa `FAIL — EXECUTION BLOCKED`; não haverá fallback automático.
- O catálogo concreto de operações e a classificação de política da operação demonstrativa.
- Provisionamento e ciclo de vida do PostgreSQL; armazenamento, escopo, rotação e revogação das credenciais.
- Inicialização/encerramento coordenados, health/readiness, timeouts e tratamento de crash dos processos.
- Limites de prompt/saída, timeout, cancelamento e procedimento humano para estados indeterminados.
- Data e artefato de evidência da aprovação/auditoria do MVP-01, caso devam constar em registro formal futuro.

Nenhuma dessas pendências autoriza iniciar MVP-T02, T-02 Tasks/Implement ou qualquer implementação. Cada avanço requer aprovação/autorização humana específica e registro conforme governança SDD aplicável.

## 6. Estado de implementação

Este registro formaliza o baseline documental. MVP-T01 foi concluída com aprovação humana explícita; não foram criadas tarefas executáveis, código, migrations, módulos, dependências ou infraestrutura. MVP-T02 e as etapas posteriores continuam sem autorização.
