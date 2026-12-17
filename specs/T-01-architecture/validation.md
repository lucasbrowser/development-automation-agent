# Validação e controle SDD — T-01

**Arquitetura:** APPROVED  
**Especificação T-01:** APPROVED  
**T-01:** COMPLETED — APPROVED
**T-02:** IN PROGRESS — PLAN
**Situação operacional do T-02 Plan:** SUSPENDED TEMPORARILY por decisão humana explícita em 08/12/2026; a fase permanece formalmente aberta e sua autorização histórica é preservada. Retomada exige nova autorização humana explícita.
**Natureza do registro atual:** ledger registra encerramento aprovado da T-01, transição autorizada da Specify para Plan da T-02 e suspensão operacional temporária posterior do trabalho no Plan. A decisão da T-01, isoladamente, não autoriza T-02.

## Registro canônico de decisões de etapa

Este arquivo é o único ledger de controle SDD para evidências, recomendação de auditoria, encerramento e autorização de início da próxima etapa. README, plano e ADRs apontam para este registro e não duplicam decisões formais.

| Etapa | Critérios/evidências | Auditoria independente | Decisão explícita do usuário para encerrar | Autorização explícita para próxima etapa | Estado |
|---|---|---|---|---|---|
| T-01 | AC-001–AC-010, matriz abaixo | Auditorias 1, 2 e 3: REVISE; quarta auditoria independente: APPROVE | APPROVED — aprovação humana explícita em 08/12/2026; encerramento formal da etapa | T-02 Specify foi aprovada e Plan autorizado posteriormente em registro separado | COMPLETED — APPROVED |
| T-02 | Specify: `specs/T-02-backend-database/spec.md`; Plan: `specs/T-02-backend-database/plan.md` | Não realizada nesta transição | Specify: APPROVED — decisão humana explícita em 08/12/2026 | Plan: autorizado explicitamente em 08/12/2026; suspensão operacional temporária registrada abaixo; Tasks não autorizada | IN PROGRESS — PLAN |

### Decisão humana de encerramento

- **Etapa:** T-01 — Architecture and Technical Foundation.
- **Decisão:** `APPROVED` — encerramento aprovado.
- **Natureza:** aprovação humana explícita do usuário.
- **Data:** 08/12/2026.
- **Auditoria independente final:** quarta auditoria, recomendação `APPROVE`.
- **Critérios:** AC-001 a AC-010 aprovados documentalmente (`PASS`).
- **Efeito:** encerrou formalmente a T-01. A decisão não autorizou por si só a T-02; as transições posteriores são registradas separadamente abaixo.

### Decisão humana de avanço da T-02: Specify → Plan

- **Data:** 08/12/2026.
- **Specify:** aprovação humana explícita concedida pelo usuário para `specs/T-02-backend-database/spec.md`.
- **Plan:** autorização humana explícita e independente para iniciar exclusivamente a elaboração de `specs/T-02-backend-database/plan.md`.
- **Limite:** não autoriza Tasks nem Implement. Nenhuma auditoria independente é declarada por este registro.

### Decisão humana de suspensão temporária do trabalho no Plan da T-02

- **Data:** 08/12/2026.
- **Decisão:** suspender temporariamente o trabalho no Plan da T-02.
- **Natureza:** decisão humana explícita; não é cancelamento, encerramento, reprovação do Specify nem revogação retroativa do registro de autorização anterior.
- **Estado formal:** T-02 permanece `IN PROGRESS — PLAN`; a suspensão é uma situação operacional, pois o ledger não define `PAUSED` como estado formal de etapa.
- **Efeito:** preservar integralmente `specs/T-02-backend-database/spec.md` e `plan.md`, bem como o histórico da aprovação do Specify e da autorização anterior do Plan. Tasks e Implement continuam `NOT STARTED` e sem autorização.
- **Retomada:** exige nova autorização humana explícita e independente, registrada neste ledger antes de qualquer trabalho no Plan. Não há transição automática.
- **Relação com MVP:** na data desta decisão, MVP-01 estava aprovado e MVP-T01 aguardava revisão/aprovação humana final. A suspensão não aprova MVP-T01 nem autoriza MVP-T02 ou implementação.

### Procedimento obrigatório

1. Cada etapa define critérios verificáveis e associa evidências concretas; critério obrigatório sem evidência recebe `PARTIAL` ou `FAIL`, nunca `PASS`.
2. Auditoria da etapa registra resultado por critério e recomendação `APPROVE` ou `REVISE`. Recomendação `APPROVE` não é decisão de encerramento.
3. Encerramento exige aprovação explícita do usuário, registrada neste ledger com etapa, escopo, decisão e data. Até esse registro, etapa permanece aberta.
4. Início da etapa seguinte exige autorização explícita independente, registrada em linha própria após encerramento aprovado. Aprovação/encerramento da etapa anterior não autoriza início da seguinte.
5. Nenhuma etapa futura inicia automaticamente. Ausência de registro significa que a autorização não foi concedida.

## Matriz dos critérios de aceite

Os resultados abaixo avaliam documentação verificável, não implementação. Referências indicam arquivos e seções que sustentam cada resultado.

| ID | Critério | Evidências concretas | Resultado | Justificativa / correção |
|---|---|---|---|---|
| AC-001 | Arquitetura documentada | `spec.md` §§3–4; `docs/architecture.md` §§Visão lógica e física, Contratos de comunicação, Execução mediada | PASS — documental | Backend Core é cliente autenticado do Agent, Adapter não tem credencial de execução e retorno Codex é condicionado a capacidade suportada; esta é especificação, não implementação. |
| AC-002 | Responsabilidades dos componentes definidas | `spec.md` §3; `docs/architecture.md` §Responsabilidades; ADR-006 §Consequências; ADR-007 §Decisão | PASS — documental | Backend Core é o único encaminhador ao Agent; Adapter não tem credencial de execução nem executa; Agent autentica Backend; Executor é o único executor PowerShell. |
| AC-003 | Fluxos de comunicação documentados | `spec.md` §4; `docs/architecture.md` §§Contratos de comunicação e Execução mediada; `docs/workflow.md` §Aprovações e §Execução local estruturada; ADR-006 §Consequências | PASS — documental | Decisão, encaminhamento Backend→Agent, execução e retorno estão alinhados; diagrama sem nó duplicado. Compatibilidade Codex continua condicionada à validação futura. |
| AC-004 | Política de segurança especificada | `spec.md` §5; `docs/security.md` §§Limite de rede e autenticação por canal, Política de ações, Execução e workspaces; ADR-006–008 | PASS | Least privilege, loopback, autenticação, validação, deny-by-default, auditoria e limites do executor especificados. |
| AC-005 | Estratégia de aprovação definida | `spec.md` §5; `docs/workflow.md` §Aprovações; `docs/architecture.md` §Execução mediada; ADR-006/007 | PASS | Aprovação humana e decisão de política separam-se da execução. Autorização positiva encaminha operação ao Executor; App Server não executa por caminho alternativo. |
| AC-006 | Estrutura do projeto documentada | `README.md` §Estrutura planejada; `spec.md` §9 | PASS | Estrutura e finalidade dos diretórios estão registradas como plano, sem alegar implementação. |
| AC-007 | ADRs registrados | `docs/decisions/README.md`; ADR-001 a ADR-009 | PASS | Nove decisões constam do índice; ADR-004/006/007/008 foram alinhados ao fluxo e canais atualizados. |
| AC-008 | AGENTS.md definido | `AGENTS.md` §§Estado e limites, Segurança arquitetural obrigatória, Documentação | PASS | Limites de implementação, canais autenticados e gate SDD são instruções explícitas. |
| AC-009 | README atualizado | `README.md` §§Estado do projeto, Arquitetura prevista, Próximas etapas | PASS | Mantém título e identifica estado atual, canais e exigências de aprovação separada. |
| AC-010 | Documentação revisada sem contradições conhecidas | `AGENTS.md`; `README.md`; `spec.md`; `plan.md`; `tasks.md`; `docs/architecture.md`; `docs/security.md`; `docs/workflow.md`; ADR-001–009; este ledger | PASS — documental | Inspeção após correção pontual: ADR-006 identifica Backend Core como único encaminhador ao Agent; decisão é autorização, não execução; Adapter só recebe estado, sem credencial/encaminhamento de execução. Fluxo, canais, diagrama e estados concordam. Não representa implementação ou aprovação humana. |

## Rastreabilidade FR/NFR

| Requisitos | Evidência principal |
|---|---|
| FR-001–004 | `docs/workflow.md` §Transferência e processamento de prompt; ADR-009 |
| FR-005–008 | `docs/workflow.md` §§Aprovações, Compatibilidade Codex; `docs/security.md` §Política de ações |
| FR-009–011 | `docs/architecture.md` §Execução mediada; `docs/workflow.md` §Execução local; ADR-007 |
| FR-012–013 | `docs/architecture.md` §Modelo de persistência; `docs/workflow.md` §Persistência, eventos e recuperação |
| NFR-001–002 | `spec.md` §§Componentes e requisitos; ADR-001–003 |
| NFR-003–004 | `docs/security.md` §§Limite de rede e autenticação por canal, Execução e workspaces; ADR-008 |
| NFR-005–006 | `docs/architecture.md` §Falhas e recuperação; `docs/workflow.md` §Persistência, eventos e recuperação |
| NFR-007 | `docs/security.md` §Execução e workspaces; ADR-007 |
| NFR-008 | `docs/architecture.md` §Compatibilidade Codex; ADR-004 |
| NFR-009 | `spec.md` §Requisitos não funcionais; contratos e ADRs 002–004 |

## Pendências técnicas para etapas posteriores

- Escolher DPAPI ou Windows Credential Manager conforme requisitos de segredo fora do repositório, ACL/escopo mínimo, rotação, revogação e provisionamento por cliente.
- Validar empiricamente versão/capacidades e semântica de aprovação/retorno do Codex CLI/App Server; nenhuma versão, método ou capacidade é presumida.
- Se protocolo não suportar execução PowerShell mediada sem bypass, bloquear esse modo e submeter alternativa à decisão humana antes de qualquer implementação.
- Definir mecanismo concreto de credencial limitada e validação de origem para Browser Bridge e identidade do Execution Agent.
- Definir catálogo allowlist, limites quantitativos, retenção, expurgo, backup, criptografia em repouso, recuperação e consistência DB/filesystem.
- Definir critérios de T-02 em artefato próprio somente quando houver autorização explícita para iniciar essa etapa.

## Histórico preservado

- Auditoria documental independente anterior recomendou `REVISE`, citando ambiguidade entre aprovação Codex e execução do Executor, abrangência da regra de autenticação e falta de gate SDD explícito.
- Segunda auditoria independente recomendou `REVISE` por indefinição do cliente autenticado do Execution Agent e nó duplicado no diagrama do workflow.
- Correções desta rodada registradas em `spec.md`, `docs/architecture.md`, `docs/security.md`, `docs/workflow.md`, ADR-007/008 e neste ledger: Backend Core passa a ser o cliente autenticado do Agent; Adapter não tem credencial de execução; diagrama removido e refeito sem nó duplicado. Histórico das recomendações anteriores permanece registrado.
- Terceira auditoria independente recomendou `REVISE` devido à ambiguidade residual em ADR-006 sobre quem encaminhava a operação ao Executor.
- Correção pontual desta rodada: ADR-006 especifica que Backend Core é o único encaminhador autenticado ao Agent; decisão positiva apenas autoriza prosseguir; Adapter só recebe estado, não encaminha nem executa; Executor revalida e executa exclusivamente. AC-002, AC-003 e AC-010 foram reavaliados com referência explícita a ADR-006.
- Quarta auditoria independente recomendou `APPROVE`; AC-001 a AC-010 foram confirmados como `PASS` documental.
- Em 08/12/2026, o usuário concedeu aprovação humana explícita para encerrar a T-01. Este registro formaliza a decisão e encerra a etapa; não autoriza T-02.

**Estado atual:** arquitetura APPROVED; especificação T-01 APPROVED; T-01 COMPLETED — APPROVED; T-02 Specify APPROVED; T-02 Plan IN PROGRESS — PLAN (trabalho temporariamente suspenso; retomada requer autorização explícita); Tasks e Implement NOT STARTED e sem autorização. MVP-01 APPROVED; MVP-T01 COMPLETED — APPROVED; MVP-T02 AUTHORIZED — IN PROGRESS por decisão humana de 10/12/2026; MVP-T03 a MVP-T08 NOT STARTED e sem autorização.


### Decisão humana de encerramento de MVP-T01

- **Etapa:** MVP-T01 — Approval and Formalization of Scope.
- **Decisão:** `COMPLETED — APPROVED`.
- **Natureza:** aprovação humana explícita do responsável pelo projeto.
- **Data:** 08/12/2026.
- **Efeito:** encerra somente a atividade documental de formalização do baseline MVP; não aprova qualquer etapa além de MVP-T01 e não autoriza implementação.
- **Estados preservados:** MVP-01 permanece `APPROVED`; T-01 permanece `COMPLETED — APPROVED`; T-02 Specify permanece `APPROVED`; T-02 Plan permanece formalmente `IN PROGRESS — PLAN`, com trabalho `SUSPENDED TEMPORARILY`; T-02 Tasks/Implement permanecem `NOT STARTED`, sem autorização; MVP-T02–MVP-T08 permanecem `NOT STARTED`, sem autorização.
- **Próxima atividade:** nenhuma é presumida como autorizada. MVP-T02 requer autorização humana independente.

### Decisão humana de início do MVP-T02

- **Etapa:** MVP-T02 — Início formal e inspeção técnica inicial.
- **Decisão:** `AUTHORIZED — IN PROGRESS`.
- **Natureza:** autorização humana explícita do responsável pelo projeto, concedida em 10/12/2026.
- **Objetivo:** construir a primeira implementação funcional do fluxo principal, priorizando uma entrega ponta a ponta, simples, segura e testável.
- **Escopo autorizado:** MVP-T02. Esta autorização cobre a inspeção técnica inicial, o registro desta decisão e, após essa atividade, o trabalho de implementação funcional limitado ao MVP-T02 e ao escopo aprovado.
- **Limites:** não retoma T-02 do SDD, cujo Plan permanece temporariamente suspenso; não inicia MVP-T03 a MVP-T08; não reabre decisões arquiteturais aprovadas sem justificativa técnica concreta; não autoriza execução alternativa pelo Codex Adapter nem qualquer bypass do Backend, Policy Engine ou aprovação humana.
- **Estados preservados:** arquitetura e T-01 permanecem `APPROVED` / `COMPLETED — APPROVED`; T-02 Specify permanece `APPROVED`; T-02 Plan permanece `IN PROGRESS — PLAN`, com trabalho `SUSPENDED TEMPORARILY`; T-02 Tasks/Implement permanecem `NOT STARTED` e sem autorização. MVP-01 permanece `APPROVED`; MVP-T01 permanece `COMPLETED — APPROVED`; MVP-T03 a MVP-T08 permanecem `NOT STARTED` e sem autorização.
- **Avanço:** esta decisão não concede autorização implícita para etapas posteriores. Encerrar MVP-T02 e iniciar outra etapa exigem decisões humanas explícitas e independentes registradas.

### Decisão humana sobre MVP-T02 Incremento 3 e autorização do Incremento 4

- **Data:** 14/12/2026.
- **Fonte:** solicitação humana “MVP-T02 — Incremento 4: Integração da extensão VS Code com o Backend”.
- **Incremento 3:** o usuário declarou que foi formalmente aprovado. Este registro preserva essa decisão declarada sem reavaliar os critérios técnicos nem aprovar o MVP-T02 como um todo.
- **Incremento 4:** `AUTHORIZED — IN PROGRESS`, autorizado explicitamente pelo usuário para integração da extensão VS Code com os contratos existentes do Backend.
- **Limites:** não altera contratos de produção sem revisão, não integra Codex App Server, não retoma T-02 SDD, não inicia MVP-T03 e não autoriza etapas posteriores.
- **Estados preservados:** MVP-T02 permanece `AUTHORIZED — IN PROGRESS`; T-02 Plan permanece temporariamente suspenso; MVP-T03 a MVP-T08 permanecem sem autorização.
