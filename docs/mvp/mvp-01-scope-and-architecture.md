# MVP-01 — Escopo e reavaliação de arquitetura

**Status desta atividade:** `APPROVED` — escopo MVP-01 aprovado formalmente pelo responsável. A data específica da aprovação original não foi informada neste registro.

**Natureza:** análise e documentação; não declara implementação nem altera decisões SDD.
**Referência normativa atual:** T-01 e ADR-001–009 aprovados; T-02 Specify aprovado; T-02 Plan formalmente aberto e temporariamente suspenso conforme ledger canônico.

## 1. Resumo executivo

A documentação existente define uma plataforma local completa: backend Java/Spring, três integrações TypeScript, PostgreSQL, arquivos de prompts, comunicação HTTP/WebSocket, aprovação, política, auditoria, reconciliação e outbox. O repositório observado contém apenas `docs/`, `specs/`, `AGENTS.md` e `README.md`; não há módulos executáveis, testes ou infraestrutura. A estrutura do README é planejada, não existente.

Para demonstrar valor cedo, o MVP deve entregar um único fluxo vertical local: submeter uma solicitação pela extensão VS Code, enviar ao Codex pelo Adapter, receber uma operação estruturada, avaliá-la com política deny-by-default, obter decisão humana específica quando necessária, executar somente por meio do PowerShell Executor, retornar resultado e persistir um histórico mínimo.

Preservam-se as fronteiras de segurança aprovadas. Simplificar significa reduzir consumidores, tipos de operação, estados e mecanismos de recuperação no primeiro incremento; não significa remover a decisão central do Backend, o consentimento humano, a autenticação ou a validação final pelo Executor.

O escopo deste documento foi aprovado como MVP-01. A aprovação não encerra MVP-T01, cujo baseline documental ainda aguarda revisão/aprovação humana final, e não altera T-01, a Specify aprovada, o conteúdo do Plan da T-02 ou ADRs, nem autoriza tarefas posteriores ou implementação. Execução pelo Codex permanece bloqueada até validação de protocolo e aprovações/autorização próprias.

## 2. Diagnóstico da arquitetura e do repositório

### 2.1 O que já está decidido documentalmente

- Backend Core Java 21/Spring Boot como autoridade de estado e política; bind em `127.0.0.1`.
- VS Code Extension, Codex Adapter e Execution Agent/PowerShell Executor em TypeScript.
- Codex App Server controlado pelo Adapter via JSON-RPC 2.0 sobre stdio. A versão e as capacidades efetivamente suportadas ainda não foram validadas.
- PostgreSQL para estado relacional e filesystem gerenciado para prompts extensos/artefatos.
- Aprovação humana por operação e regras `ALLOWLIST`, `REQUIRE_APPROVAL`, `DENY`; desconhecido nega.
- Somente Backend autenticado encaminha a operação ao Execution Agent; somente PowerShell Executor executa. App Server e Adapter não podem contornar a política.

### 2.2 Excesso de escopo para a primeira entrega

O Plan da T-02 cobre muitos assuntos antes de existir um fluxo funcional: oito entidades de domínio e tabela técnica adicional, WebSocket com outbox e inbox, reconciliação detalhada DB/filesystem, retry e recuperação distribuída, migrations/evolução, retenção/backup, paginação, observabilidade operacional abrangente e múltiplos consumidores. São decisões úteis para uma versão durável, mas várias podem esperar até o primeiro ciclo demonstrar o caminho Codex → autorização → Executor.

Os riscos que não podem esperar são a mediação real do Codex sem caminho alternativo, a autenticação entre processos, o escopo da operação exibida para aprovação, a validação de argumentos/workspace no Executor e a não repetição após resultado incerto. Eles condicionam qualquer execução funcional.

### 2.3 Estrutura real versus planejada

Na inspeção, existem `docs/`, `specs/`, `AGENTS.md` e `README.md`. Não existem `apps/api/`, `apps/vscode-extension/`, `services/codex-adapter/`, `services/execution-agent/`, `browser-extension/`, `prompts/`, `scripts/powershell/`, `tests/`, arquivos Maven, migrations ou configuração de execução. O README descreve esses caminhos como estrutura planejada. Portanto, não há evidência de módulos implementados nem de integração real, e a primeira tarefa de implementação futura precisará criar o esqueleto após aprovação própria.

### 2.4 Relação com SDD existente

O ledger canônico [validation.md](../../specs/T-01-architecture/validation.md) mantém T-01 `COMPLETED — APPROVED`, T-02 Specify `APPROVED`, T-02 Plan formalmente `IN PROGRESS — PLAN` e Tasks/Implement `NOT STARTED`. O ledger registra separadamente que o trabalho do Plan está temporariamente suspenso por decisão humana em 08/12/2026; sua autorização histórica permanece preservada e retomada exige autorização explícita nova. MVP-01 não altera o conteúdo do Plan, e MVP-T01 ainda aguarda aprovação humana final.

## 3. Matriz de componentes

| Componente | Classificação | Proposta para MVP e justificativa |
|---|---|---|
| VS Code Extension | **KEEP** | Interface primária para selecionar workspace, submeter solicitação, acompanhar estado e apresentar aprovação humana. Começar com poucos comandos/telas e consulta periódica; evitar personalização ampla. |
| Codex App Server | **KEEP — gate de viabilidade** | É o runtime Codex previsto. Antes de execução, validar versão observada, negociação, solicitações de operação, interrupção e retorno sem bypass. Se não suportar mediação segura, bloquear execução e pedir decisão humana; não inventar fallback. |
| Codex Adapter | **SIMPLIFY** | Manter um processo/adapter TypeScript responsável por iniciar e controlar o subprocesso, stdio, framing/protocolo validado e correlação. Não executa comandos, não decide política e não recebe credencial do Agent. |
| Backend Spring Boot | **SIMPLIFY** | Preservar Java/Spring e sua autoridade. Implementar um monólito modular com poucos casos de uso/contratos necessários ao caminho vertical; não iniciar microserviços nem cobrir toda a API conceitual. |
| PowerShell Execution Agent | **SIMPLIFY** | Preservar a fronteira de processo e o agente como cliente autenticado do Backend, com um contrato estreito de operação estruturada. Um catálogo mínimo reduz validações, mas Agent/Executor continuam sendo os únicos capazes de executar a operação PowerShell. |
| Policy Engine | **KEEP** | Necessário para deny-by-default. Começar com regras explícitas, versionadas e pequenas; `ALLOWLIST`, `REQUIRE_APPROVAL`, `DENY` e desconhecido precisam ter comportamento distinto desde o primeiro uso. |
| Approval Manager | **KEEP — mínimo** | Necessário para demonstrar consentimento. Uma aprovação pendente por operation ID, vinculada a workspace e hash exato dos parâmetros, uso único, expiração e auditoria. Não há aprovação em lote ou genérica. |
| PostgreSQL | **SIMPLIFY** | Preservar ADR-005 e usar persistência relacional local para estado durável. Limitar o esquema inicial ao necessário para workspace, solicitação/task, thread se suportada, approval, run e audit. Adiar índices e otimizações sem consulta comprovada. Empacotamento/instalação continua decisão explícita. |
| Event Outbox | **DEFER** | Adiar entrega confiável em tempo real e inbox. No MVP, estado durável consultado via REST/consulta periódica é suficiente. Não usar outbox para despacho ou retry de execução. |
| Browser Bridge | **DEFER** | Não é necessária para demonstrar o fluxo de automação. Entrada inicial vem da extensão VS Code; reduz superfície de autenticação, origem e permissões de navegador. |
| WebSocket | **DEFER** | Usar REST e polling de baixa frequência para estado e aprovações no primeiro corte. Reavaliar latência e custo de polling após uso real; não reduzir requisitos de autenticação quando WebSocket for introduzido. |
| Sistema de auditoria | **SIMPLIFY** | Persistir eventos essenciais append-oriented: solicitação, policy decision, pedido/decisão humana, despacho, resultado e erro, correlacionados. Adiar retenção configurável, exportação, integridade criptográfica e analytics. Nunca registrar token ou conteúdo sensível integral. |
| Reconciliação de arquivos | **SIMPLIFY** | Manter gravação gerenciada, hash e estado fail-closed para prompts persistidos. Começar com um tamanho máximo documentado e verificação antes da leitura; detectar arquivo ausente/hash divergente no acesso/startup. Adiar varredura periódica ampla, quarentena automatizada sofisticada e recuperação de backup. |
| Idempotência | **SIMPLIFY** | Deduplicar criação repetida da solicitação por chave e impedir segundo despacho da mesma operação/approval. Não criar framework geral de retry; timeout após possível despacho vira `INDETERMINATE` e exige reconciliação/decisão humana. |
| Autenticação e autorização | **KEEP** | Essenciais desde o primeiro uso, mesmo em loopback. Backend somente em `127.0.0.1`; credenciais por canal/processo, segredo fora do repositório, escopo mínimo e revogação. Política e Executor revalidam independentemente. |

**REMOVE:** nenhum dos 15 componentes aprovados é removido nesta proposta. Funcionalidades sem justificativa para o MVP são adiadas; descartar componentes exigiria reabrir as decisões arquiteturais correspondentes.

## 4. Arquitetura MVP proposta

```text
VS Code Extension
  ├─ REST autenticado: workspace, solicitação, estado, decisão humana
  └─ consulta periódica de estado
          │
          ▼
Backend Core (Java 21 / Spring Boot; 127.0.0.1)
  ├─ estado mínimo, Policy Engine, Approval Manager e auditoria
  ├─ filesystem gerenciado para conteúdo extenso de prompt
  ├─ PostgreSQL local para estado relacional
  ├─ Codex Adapter (TypeScript) ── stdio/JSON-RPC ── Codex App Server
  └─ canal autenticado como único cliente do Execution Agent
          │
          ▼
Execution Agent / PowerShell Executor (TypeScript)
  └─ revalida operação autorizada, workspace, executable/args e limites
```

Fluxo de solicitação Codex e aprovação/execução é descrito na seção 5. Browser Bridge, WebSocket e Event Outbox não são necessários para este caminho. O Adapter e App Server podem trocar solicitações e resultados apenas conforme capacidades realmente testadas. Se o retorno de resultado ou a substituição do mecanismo de execução do App Server não puder ser demonstrada sem bypass, o caminho de execução não pode ser habilitado.

### 4.1 Contratos mínimos propostos

- **Extension → Backend:** solicitar operação de automação para workspace explícito; consultar task e approval; submeter decisão humana para operation ID; solicitar cancelamento. Todas as mutações têm identificador idempotente e resposta com correlation ID.
- **Backend → Adapter:** iniciar/continuar a tarefa e receber intent/eventos Codex normalizados. Mensagens de entrada são dados não confiáveis; Adapter controla somente o subprocesso Codex.
- **Adapter → Backend:** reportar operação proposta com task/thread/turn/correlation IDs e representação tipada; receber status/resultado autorizado. Adapter não encaminha ao Agent.
- **Backend → Execution Agent:** única chamada autenticada para despacho, com operation ID, workspace ID, classificação/regra, hash e parâmetros efetivos, executável permitido, argumentos como array, diretório de trabalho, limites e correlation ID.
- **Execution Agent ↔ Backend:** recibo e estado/resultados autenticados. Executor recusa qualquer divergência, decisão expirada/consumida ou campo ausente; saída é limitada e sanitizada.

Os nomes e formatos concretos dos métodos Codex, envelope REST, autenticação Agent e contratos de saída ficam pendentes de validação/Specify. Esta proposta não inventa versões nem capacidades.

### 4.2 Prova de autorização Backend ↔ Agent

Proposta para MVP: validação online de uso único. A classificação, o approval ID e o hash enviados com o pedido identificam seus dados, mas isoladamente não provam autorização. Antes do despacho inicial ao Agent, o Backend persiste o Run e consome a Approval se exigida. Imediatamente antes de criar processo, o Agent consulta o Backend por canal autenticado, apresentando nonce novo e a operação efetiva: operation ID, workspace, executável, argumentos, diretório, limites e parâmetros. O Backend confere a identidade do Agent e compara os valores com o Run/registro persistido, prova de policy vigente, escopo, hash canônico recalculado, validade e Approval `CONSUMED` quando aplicável. A validação e o consumo atômico do permit de despacho são registrados antes de responder.

A resposta autenticada do Backend vincula permit curto e de uso único ao nonce, operation ID, workspace e hash canônico dos parâmetros efetivos, incluindo executável, argumentos e diretório de trabalho. O Agent compara a resposta com o pedido local e só então permite um despacho. Backend registra nonce/operation ID consumidos para negar replay e segundo despacho. Pedido repetido, resposta expirada, divergência, Approval revogada/invalidada/expirada, ou indisponibilidade resulta em bloqueio. Se o permit foi consumido e a confirmação se perdeu depois de possível início do processo, o estado é `INDETERMINATE`; não se emite outro permit automaticamente. Revogação antes da validação impede emissão; depois do consumo, cancelamento é uma solicitação e não prova ausência de efeito.

O Agent recebe credencial de serviço apenas para consultar/consumir autorização e reportar resultado; não pode alterar policy ou conceder autorização. Identidade/escopo do Agent, proteção do canal, formato do nonce, registro transacional do permit, validade curta e semântica de revogação/cancelamento permanecem decisões a aprovar antes de Implement. Não se escolhe aqui protocolo criptográfico, tecnologia de segredo ou transporte novo.

### 4.3 Complexidade operacional prevista

Topologia proposta, ainda não implementada:

| Processo/parte | Início | Encerramento e dependências | Health mínimo |
|---|---|---|---|
| Host VS Code e extensão | Usuário/VS Code existente | A extensão para de submeter/consultar ao desativar; não é dona dos demais processos. | Backend autenticado alcançável; offline nunca libera operação. |
| Backend JVM | Usuário inicia pelo procedimento local único, após PostgreSQL. Proposta: Backend inicia Adapter e Agent como subprocessos gerenciados, sem fundir seus limites de confiança. | Para novas tasks, pede interrupção/cancelamento, aguarda respostas por tempo limitado, encerra Agent e Adapter; Adapter encerra App Server. Persiste estado conhecido e fecha canais antes do PostgreSQL. | Liveness do processo; readiness exige bind `127.0.0.1`, PostgreSQL pronto e dependências necessárias ao recurso. |
| Codex Adapter e subprocesso App Server | Backend inicia Adapter; Adapter inicia e controla App Server conforme ADR-004. | Adapter fecha subprocesso/stdio no shutdown; crash ou handshake incompatível bloqueia novas tasks e execuções Codex. | Processo, handshake e versão/capacidades compatíveis. |
| Execution Agent / PowerShell Executor | Backend inicia Agent em processo separado; Agent só cria processo PowerShell depois da prova de autorização da seção 4.2. | Recusa novos despachos no shutdown, tenta cancelamento quando suportado e reporta estado; queda durante operação pode deixar `INDETERMINATE`. | Processo e canal autenticado; falha ou Backend indisponível impede despacho. |
| PostgreSQL local | Usuário/provisionamento local inicia ou confirma a instância antes do Backend; método/instalador a decidir. | Permanece disponível até Backend e processos dependentes encerrarem; perda bloqueia mutações e despacho. | Conexão e schema esperado; sem recuperação permissiva. |

Contagem prevista: host VS Code já aberto, Backend, Adapter, processo Codex filho, Agent e instância PostgreSQL (modo de execução depende do provisionamento). Não há Browser Bridge, worker de outbox ou WebSocket no primeiro corte. Backend é o iniciador/gestor de ciclo de vida do Adapter e Agent; Adapter continua gestor do App Server; Agent controla seus filhos PowerShell. O procedimento local inicia a dependência PostgreSQL antes do Backend. Isso reduz os passos do usuário sem fundir processos nem alterar os executores autorizados.

Oportunidades de simplificação compatíveis com as ADRs: uma única instrução/rotina local de inicialização pode coordenar ordem e health sem fundir fronteiras de confiança; Adapter continua dono apenas do subprocesso Codex; Agent expõe apenas contrato tipado mínimo; extensão consulta REST; PostgreSQL é uma única instância local sem HA/cluster. Não adicionar supervisor, broker, container ou serviço externo. Escolha do inicializador, provisionamento/atualização do PostgreSQL, armazenamento protegido de credenciais e autenticação Agent ↔ Backend requerem decisão humana. Em crash inesperado, readiness fica falso, não há retry de operação possivelmente despachada, e estado ambíguo exige reconciliação antes de retomar.

## 5. Fluxo funcional mínimo

1. Usuário escolhe workspace registrado/ativo e submete uma solicitação na extensão VS Code. Backend autentica o cliente e persiste task/prompt com correlation ID.
2. Backend inicia a tarefa pelo Codex Adapter. Adapter inicia/controla o subprocesso App Server usando JSON-RPC sobre stdio e protocolo compatível validado. Falha no handshake/capacidade bloqueia novas tarefas.
3. Codex interpreta a solicitação e propõe uma operação tipada. A proposta inclui identificador, workspace, executável, argumentos, diretório e efeitos; texto de prompt ou saída Codex nunca é autorização.
4. Adapter valida formato/correlação e comunica a intenção ao Backend. Backend normaliza/canonicaliza os parâmetros, calcula hash e executa Policy Engine.
5. `DENY`, solicitação desconhecida, erro, parâmetro fora do catálogo ou inconsistência são recusados e auditados. `ALLOWLIST` só libera operações pré-delimitadas. `REQUIRE_APPROVAL` cria approval específica e a extensão apresenta a operação e seus efeitos ao usuário.
6. Decisão humana explícita aprova ou rejeita aquela operação. Backend revalida estado, validade, policy, workspace e hash. Aprovação apenas autoriza prosseguir; não executa. Rejeição, expiração ou alteração bloqueia o despacho.
7. Para autorização válida, Backend envia uma única vez a operação estruturada ao Execution Agent autenticado. Agent/Executor revalidam autorização, identidade, workspace ativo, executável, argumentos, diretório, limites, timeout e cancelamento; o Executor é o único que cria o processo PowerShell. Segunda invocação da mesma operation ID é rejeitada.
8. Resultado conhecido retorna do Executor ao Backend, é persistido e auditado; Backend/Adapter o entregam ao fluxo Codex somente se a capacidade de retorno tiver sido validada. A extensão consulta e apresenta o estado. Timeout ou perda após possível despacho vira `INDETERMINATE`, sem retry automático.

## 6. Modelo mínimo de dados

| Entidade | Campos/propósito mínimo para o MVP | Ciclo/relacionamento |
|---|---|---|
| `workspaces` | ID, nome, raiz canonicalizada, ativo/inativo, timestamps | Um workspace tem solicitações/tasks; inativo não aceita novas tasks. |
| `prompts` | ID, workspace, origem, referência gerenciada, hash, tamanho, integridade, timestamps | Conteúdo Markdown em filesystem conforme ADR-009; task referencia prompt. |
| `tasks` | ID, workspace, prompt, estado, idempotency key, correlation ID, timestamps, erro sanitizado | Uma solicitação/task tem zero ou mais threads e runs e uma timeline de auditoria. |
| `codex_threads` | ID interno, task ID, ID externo/escopo quando validável, versão observada, estado | Uma associação imutável a uma task; recurso condicionado ao protocolo comprovado. |
| `approvals` | ID, task/workspace/operation ID, classificação/regra, hash e parâmetros minimizados, decisor/decisão, expiração, estado | Aprovação específica de uso único; aprovação rejeitada/expirada não despacha. |
| `execution_runs` | ID, task/workspace/operation ID, approval ID opcional, classificação, hash, executável/args estruturados, estado, timestamps, recibo/erro | No máximo um run por approval; nunca registrar shell concatenado ou segredo. |
| `audit_events` | ID, instante, ator, ação, recurso, task/workspace/operation/correlation IDs, regra/classificação/decisão/resultado | Append-oriented, minimizado e consultável por ciclo de operação. |

`agent_settings` e `event_outbox` podem ser adiados. A forma física exata, constraints, migrations, índices e transações pertencem a planejamento posterior. Nenhum segredo ou conteúdo integral de prompt deve ser armazenado nos eventos de auditoria. Conteúdo somente é elegível se o registro e hash conferirem; divergência bloqueia o uso.

## 7. Escopo funcional

### Obrigatório no primeiro MVP

- Uma única entrada pela VS Code Extension com workspace explicitamente selecionado.
- Conexão real ao Codex App Server via Adapter, após validação de protocolo e sem bypass de execução.
- Uma operação tipada mínima ponta a ponta, definida antes de Tasks; nada de shell livre.
- Policy Engine deny-by-default com `ALLOWLIST`, `REQUIRE_APPROVAL`, `DENY` e desconhecido bloqueado.
- Interface de decisão humana específica por operation ID e parâmetros imutáveis.
- Execution Agent autenticado e único PowerShell Executor, com revalidação e limites.
- Persistência mínima de task, aprovação, run e auditoria; retorno de resultado/error/correlation ID.
- Timeout, cancelamento quando suportado e estado `INDETERMINATE`; sem repetição automática de efeito incerto.
- Testes automatizados para política, aprovação, validação do Executor, concorrência/replay e fluxo de integração.

### Simplificado

- Monólito modular Spring Boot e apenas contratos de backend consumidos pelo fluxo vertical.
- Uma tela/comando principal na extensão e consulta periódica REST; sem painel operacional completo.
- Um workspace ativo por operação, limites baixos configurados e operação PowerShell restrita a catálogo pequeno.
- Auditoria com eventos de domínio essenciais; sem analytics, cadeia criptográfica ou exportação.
- Prompt filesystem gerenciado com hash e verificação fail-closed, sem reconciliador complexo.
- PostgreSQL mantido, mas somente entidades/consultas indispensáveis; sem tuning prematuro.

### Adiado

- Browser Bridge e suporte a múltiplas origens de prompt.
- WebSocket, Event Outbox, inbox durável, replay/cursor e notificação em tempo real.
- Varredura periódica/quarentena avançada de arquivos órfãos, backup/restore automatizados e migração de conteúdo.
- Gerenciamento avançado de muitos workspaces, múltiplos usuários, papéis, compartilhamento e colaboração.
- Event sourcing, workflow genérico, execução paralela, filas, distribuição remota, dashboards, analytics e telemetria externa.
- Retenção configurável, expurgo, criptografia/backup operacional avançados, exportação e integridade criptográfica da auditoria.

### Descartado do MVP

- Aprovação ampla, autoaprovação implícita ou aprovação reutilizável.
- Shell arbitrário, execução direta pelo Adapter/App Server/backend, execução administrativa ou fallback de protocolo não validado.
- Retry de operação PowerShell após resultado ambíguo.
- Acesso remoto implícito, secrets em URL/log/repositório ou uso de outbox para execução.

Os itens adiados não são removidos do produto. Qualquer descarte permanente ou mudança de tecnologia precisa de decisão explícita e, quando afetar ADRs aprovados, revisão formal dessas decisões.

## 8. Segurança mínima não negociável

- Backend escuta somente em `127.0.0.1`; loopback não substitui autenticação, proteção de origem ou autorização.
- Autenticação por cliente/canal/processo com escopo mínimo; segredo aleatório protegido fora do repositório, rotacionável e revogável. stdio Adapter–App Server é protegido pelo controle do subprocesso/pipe, não por token HTTP.
- Backend é a autoridade de política e único cliente autorizado do Execution Agent. Adapter não recebe credencial de execução.
- `ALLOWLIST` somente para operação e limites definidos; `REQUIRE_APPROVAL` exige confirmação explícita por operation ID; `DENY`, desconhecido e erro bloqueiam.
- Decisão vincula workspace, operation ID e hash canônico de executável/argumentos/diretório/parâmetros; qualquer alteração requer nova decisão.
- Executor revalida autorização vigente/consumida corretamente, unicidade, caminho, diretório, executável, argumentos, ambiente, timeout, cancelamento e limites de saída no momento do despacho.
- Nenhum conteúdo de prompt vira comando diretamente. Entrada Codex é não confiável. Args são estruturados; sem composição de shell livre.
- Evento de auditoria para solicitação, policy, decisão humana, dispatch, resultado e erro, com correlation ID. Minimizar dados, mascarar saída e nunca registrar segredos.
- Cancelamento/timeout sem prova conclusiva não declara sucesso/falha e não autoriza repetição. O sistema para fail-closed.

## 9. Critérios de aceite verificáveis

| ID | Critério de MVP funcional | Evidência/teste esperado |
|---|---|---|
| MVP-AC-01 | Extensão estabelece conexão autenticada com Backend somente em loopback e mostra workspace ativo | Teste de integração do cliente/backend e verificação de bind; credencial inválida e origem não permitida são recusadas. |
| MVP-AC-02 | Solicitação submetida cria task/prompt rastreáveis e retorna IDs/correlation ID | Teste REST de integração verifica persistência e deduplicação de request repetida. |
| MVP-AC-03 | Backend inicia conversa com versão/capacidade Codex efetivamente registrada e recebe proposta de operação pelo protocolo real | Teste de contrato contra versão fixada após validação; handshake incompatível falha fechada. Nenhuma versão é presumida nesta proposta. |
| MVP-AC-04 | Operação proposta é normalizada e recebe avaliação explícita `ALLOWLIST`, `REQUIRE_APPROVAL` ou `DENY` | Testes unitários de tabela de política incluem desconhecido, erro, parâmetro inválido e escopo divergente como bloqueados. |
| MVP-AC-05 | `REQUIRE_APPROVAL` exige ação humana explícita e mostra os parâmetros efetivos; decisão é vinculada a operation ID/hash e uso único | Teste de UI/API e teste concorrente confirmam um só consumo; replay, expiração e alteração de args são recusados. |
| MVP-AC-06 | Somente Executor executa operação autorizada após validação online de uso único pelo Backend e revalidação local | Testes de integração do Agent/Executor verificam prova autenticada vinculada a operation ID/workspace/hash/executável/args/diretório, expiração, replay, revogação, parâmetros alterados, deny, workspace fora da raiz, executável não permitido e limites; nenhuma rota Adapter→Executor existe. |
| MVP-AC-07 | Resultado conhecido volta ao Backend, é persistido e apresentado na extensão e, se suportado, ao fluxo Codex | Teste ponta a ponta registra recibo/exit code/erro e confirma associação com task e correlation ID; protocolo de retorno real validado. |
| MVP-AC-08 | Estado mínimo sobrevive a reinício e prompt com hash inválido/arquivo ausente não é processado | Testes de persistência/restart e filesystem verificam fail-closed e ausência de inferência/recriação automática. |
| MVP-AC-09 | Falhas de autenticação, política, Codex, Agent, timeout e cancelamento produzem erro seguro e estado auditável | Testes automatizados verificam códigos estáveis, logs sem segredo, estado `INDETERMINATE` em resultado ambíguo e ausência de retry automático. |
| MVP-AC-10 | Tarefas/decisões/runs são rastreáveis e duplicidade não causa segundo despacho | Testes concorrentes e revisão da timeline confirmam operação, policy, decisão, dispatch, resultado e IDs correlacionados. |

Esses critérios são proposta de aceite funcional futura. Ainda não foram executados e não aprovam Specify, Plan, Tasks ou Implement.

## 10. Roadmap sugerido após aprovação e autorização próprias

Os IDs abaixo são decomposição proposta, não arquivo `tasks.md`, não tarefas aprovadas e não autorização para executá-las. A ordem prioriza descobrir primeiro se o fluxo Codex pode ser mediado com segurança.

| ID | Objetivo | Componentes | Dependências | Aceite e testes esperados |
|---|---|---|---|---|
| MVP-T01 | Aprovar escopo MVP e resolver sua relação com o SDD T-02 ativo | Responsável do projeto, ledger/planejamento | Decisão humana | Escopo e relação T-02/MVP definidos por decisão explícita; nenhum documento aprovado é sobrescrito implicitamente. |
| MVP-T02 | Spike documental/técnico de compatibilidade Codex e prova do caminho sem bypass | Codex CLI/App Server, Adapter, Executor | MVP-T01 aprovado e autorização explícita para validação técnica | Registrar versão observada e validada, inicialização/handshake e envio/recebimento de mensagens; identificar uma operação proposta antes de qualquer execução; demonstrar interceptação e mediação pelo Backend. Evidências observáveis: registro sanitizado da versão e negociação; transcrição protocolar sanitizada de ida/volta; evento da operação interceptada antes de criação de processo; trilha Backend da decisão; chamada/ausência de chamada no Agent e contagem de processos filhos do Executor. Testes: handshake compatível e incompatível; mensagem de ida e volta; operação identificada; pedido sem autorização bloqueado com zero despacho/processo; operação autorizada gera no máximo um despacho; replay, expiração e parâmetros alterados bloqueados; retorno ao fluxo Codex testado se suportado. Inspecionar que App Server não executa em paralelo nem há bypass. Usar operação inócua em workspace isolado. Se não for possível provar interceptação, bloqueio ou ausência de bypass, registrar `FAIL — EXECUTION BLOCKED`; não implementar alternativa nem fallback automático. |
| MVP-T03 | Criar esqueleto do Backend e persistência mínima local | Spring Boot, PostgreSQL, migrations | Especificação/Plan/Tasks aprovados e decisões de instalação/credenciais | Health/bind loopback, conexão DB, migrations aplicadas em DB de teste, workspace/task/prompt persistidos; testes de repository e isolamento. |
| MVP-T04 | Submeter prompt pela extensão e obter resposta Codex sem execução | VS Code, Backend, Adapter, App Server | MVP-T02 PASS, MVP-T03 | Fluxo autenticado com IDs/correlation; incompatibilidade/erro mostrados de forma segura; testes de API/UI/contrato. Primeiro vertical slice sem side effect. |
| MVP-T05 | Avaliar operação e concluir decisão humana na UI | Backend Policy/Approval, VS Code | MVP-T04 | Matriz allow/approval/deny/desconhecido, aprovação específica não reutilizável; testes unitários, concorrência e replay. |
| MVP-T06 | Despachar operação restrita por Agent/Executor e retornar resultado | Backend, Execution Agent, PowerShell Executor | MVP-T05; MVP-T02 PASS sem bypass; contrato de autorização da seção 4.2 aprovado; catálogo de operação aprovado | Uma operação tipada com validação dupla, prova online de autorização de uso único, timeout/cancelamento, recibo e estado; testes de segurança e cenário de falha/indeterminado sem retry. |
| MVP-T07 | Fechar persistência, auditoria e recuperação mínima do fluxo | Backend, PostgreSQL, filesystem, extensão | MVP-T06 | Restart preserva histórico; integridade de prompt falha fechada; timeline reconstituível; testes de integração/reconciliação mínima. |
| MVP-T08 | Validar aceite funcional em Windows e preparar decisão de release MVP | Todos | MVP-T07 | Rodar suíte automatizada e smoke test real no ambiente Windows/Codex suportado; revisar checklist de segurança, instalação e limitações; decisão humana separada de release. |

## 11. Riscos, dependências e decisões humanas pendentes

### Riscos e dependências

1. **Compatibilidade/controle Codex:** ainda não foi validado se App Server aceita a mediação pretendida e retorno da operação sem caminho concorrente; bloqueador absoluto para execução Codex.
2. **Dois runtimes e processos locais:** Java/Spring e Node/TypeScript exigem empacotamento, inicialização, health, credenciais e encerramento coordenados; reduzir serviços ajuda, mas não elimina essa integração.
3. **PostgreSQL local:** instalação, inicialização, atualização, backup e recuperação tornam a primeira experiência mais complexa. ADR-005 foi aprovada; alternativa ou mudança requer decisão arquitetural humana.
4. **Autenticação local:** processos no mesmo host e navegador podem atacar portas loopback; origem, credencial, escopo e proteção de segredo precisam ser exercitados em Windows.
5. **Execução PowerShell:** validação de caminhos/reparse points, argumentos, ambiente e grupo de processos é sensível a TOCTOU e diferenças do Windows; não aprovar um catálogo até testes no host-alvo.
6. **Resultado ambíguo:** crash entre consumo de Approval e confirmação do Agent não pode ser resolvido com retry cego; exige estado indeterminado e processo humano de reconciliação.
7. **Persistência de prompts:** simplificar reconciliador aumenta dependência de limites, ACL e verificações por acesso; o fluxo precisa falhar fechado sem tentar adivinhar identidade de arquivos órfãos.

### Decisões que exigem aprovação humana

- Matriz KEEP/SIMPLIFY/DEFER e critérios de aceite: aprovados como parte do escopo MVP-01. Qualquer alteração posterior exige revisão e decisão humana explícita.
- A decisão de 08/12/2026 suspendeu temporariamente o trabalho no Plan da T-02 enquanto o baseline MVP-T01 aguarda revisão. A retomada, revisão ou replanejamento do Plan e o rastreamento de FR-201–FR-209/NFR-201–NFR-208 no recorte MVP continuam dependentes de autorização/decisão humana explícita; esta atualização não altera o Plan.
- Decidir se PostgreSQL permanece obrigatório no primeiro MVP apesar do custo de instalação local; mudança de tecnologia afeta ADR-005.
- Aprovar o primeiro conjunto fechado de tipos de operação, incluindo qual operação concreta servirá ao teste ponta a ponta e sua classificação de política.
- Aprovar limites de aprovação, timeout, cancelamento, tamanho de prompt e saídas, além do comportamento de reconciliação manual.
- Decidir mecanismo de provisionamento/armazenamento de credenciais para os processos MVP, sem segredos no repositório.
- Aprovar que Backend inicie/encerre Adapter e Agent, Adapter controle App Server e operador/provisionamento local controle PostgreSQL; definir procedimento de crash, timeout de shutdown e health/readiness.
- Aprovar o contrato Agent ↔ Backend de validação online: identidade do Agent, canal autenticado, nonce/uso único, consumo atômico do permit, validade curta e limites de cancelamento/revogação.
- Aprovar as evidências e o gate binário do MVP-T02; falha em provar interceptação e ausência de bypass resulta em `FAIL — EXECUTION BLOCKED`.
- Só depois de aprovada uma especificação MVP, autorizar explicitamente Plan/Tasks/Implement pelas regras SDD; a aprovação desta proposta não inicia automaticamente etapa alguma.

## 12. Verificações desta atividade e limites da evidência

- Foram inspecionados `AGENTS.md`, `README.md`, documentos T-01, Specify e Plan T-02, arquitetura/segurança/workflow e ADR-001–ADR-009.
- Foi inspecionada a árvore do repositório: somente documentação e metadados Git existem; nenhum módulo de aplicação/teste/infraestrutura foi encontrado.
- Não foram executados testes de software porque não há código ou testes executáveis neste repositório.
- Não foi verificada uma versão instalada/operacional do Codex App Server; compatibilidade e capacidades permanecem dependências a provar, não fatos.
- Nenhum arquivo oficial T-01/T-02, ADR, README, código, dependência, migration ou infraestrutura foi modificado/criado por esta proposta.

## 13. Estado e gate

**MVP-01:** `APPROVED` — aprovação formal informada; a data específica da decisão original não foi fornecida aqui.
**MVP-T01:** baseline documental formalizado; `AWAITING FINAL HUMAN REVIEW/APPROVAL`.

**T-01:** `COMPLETED — APPROVED`.

**T-02 Specify:** `APPROVED`.

**T-02 Plan:** `IN PROGRESS — PLAN` como estado formal da fase, com trabalho `SUSPENDED TEMPORARILY` por decisão humana em 08/12/2026, conforme ledger. A autorização histórica permanece registrada; retomada depende de autorização explícita nova.
**T-02 Tasks/Implement:** `NOT STARTED`, sem autorização.
**MVP-T02–MVP-T08:** `NOT STARTED`, sem autorização.

A aprovação do MVP-01 não aprova o baseline MVP-T01 nem autoriza automaticamente alteração/retomada do Plan da T-02, criação de Tasks, implementação, instalação ou release. Cada avanço exige escopo e autorização humana próprios registrados no mecanismo de governança aplicável.
