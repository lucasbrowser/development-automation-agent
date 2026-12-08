# Plano T-02 — Backend e Banco de Dados

**T-01:** COMPLETED — APPROVED  
**T-02 Specify:** APPROVED — decisão humana explícita em 08/12/2026  
**T-02 Plan:** IN PROGRESS — PLAN  
**T-02 Tasks:** NOT STARTED  
**T-02 Implement:** NOT STARTED

Este artefato é planejamento técnico, não implementação. A autorização atual cobre somente este `plan.md`. Nenhuma decisão aqui inicia Tasks/Implement nem altera ADR-001–009. Propostas técnicas estão identificadas como plano; pontos dependentes de evidência real ou escolha humana permanecem pendentes.

## 1. Contexto e objetivos

Planejar a realização futura do Backend Core Java 21/Spring Boot e persistência PostgreSQL descritos em [spec.md](spec.md). O Backend permanece autoridade de estado/política, escuta apenas em `127.0.0.1`, autentica clientes por canal e encaminha operações estruturadas ao Execution Agent como seu único cliente autenticado. O PowerShell Executor permanece o único executor; Backend e Codex Adapter não executam comandos.

Objetivos do Plan:

- converter os requisitos FR-201–FR-209 e NFR-201–NFR-208 em arquitetura modular, contratos, modelo físico proposto e estratégia de validação;
- especificar estados e invariantes para concorrência, integridade, aprovação e recuperação;
- propor migrations versionadas, APIs, eventos, segurança, operação e sequência futura de implementação;
- manter riscos, dependências e decisões sem evidência explícitos, sem afirmar que qualquer controle foi implementado.

## 2. Referências normativas e decisão de conformidade

Normas: `specs/T-02-backend-database/spec.md`; T-01 `spec.md`, `validation.md`; `docs/architecture.md`, `docs/security.md`, `docs/workflow.md`; ADR-001–ADR-009.

Conferência de compatibilidade: a proposta mantém arquitetura híbrida local, Backend Java, adaptadores TypeScript, PostgreSQL, prompts Markdown gerenciados, bind IPv4 loopback, autenticação por canal, política deny-by-default, aprovações específicas e execução exclusivamente mediada. Codex App Server continua subordinado ao Adapter por JSON-RPC/stdio controlado. Versão e capacidades Codex não estão validadas; integração fica atrás de contrato e bloqueada para operação que não possa ser mediada sem bypass. Não identifiquei contradição arquitetural conhecida nas referências consultadas. Este registro não é auditoria independente nem aprovação de implementação.

## 3. Arquitetura técnica proposta

### 3.1 Estilo e organização

Adotar um **monólito modular** Spring Boot no processo Backend Core, com módulos organizados por domínio e dependências internas orientadas a portas. A escolha mantém um único limite operacional/porta local e transações PostgreSQL simples, sem introduzir serviços distribuídos para domínios que compartilham estado. Codex Adapter, Browser Bridge e Execution Agent continuam processos/componentes separados conforme T-01.

Pacote raiz ilustrativo a confirmar antes de Implement: `com.developmentautomationagent.backend`. Group ID e nome reverso de domínio devem ser confirmados antes do bootstrap, sem afetar contratos.

| Área/pacote | Responsabilidade e dependências permitidas |
|---|---|
| `bootstrap` | Composição Spring, startup/shutdown e readiness; depende de configuração/ports, não contém domínio. |
| `shared` | IDs, UTC, correlation, tipos comuns de erro e validação de invariantes sem regras de domínio cruzadas. |
| `workspace` | Domínio, aplicação e persistência de workspaces; fornece autorização de escopo aos demais módulos. |
| `prompt` | Recepção, metadata, integração com filesystem, hash e reconciliação de conteúdo. |
| `task` | Máquina de estados, retries explícitos, cancelamento e coordenação de fluxo. |
| `codex` | Porta para Codex Adapter e registros de threads; não implementa JSON-RPC/App Server. |
| `approval` | Policy Engine, Approval Manager, decisão humana e consumo único. |
| `execution` | Porta autenticada para Execution Agent e registro/reconciliação de runs; sem `ProcessBuilder`/shell no Backend. |
| `audit` | Registro append-oriented e consultas autorizadas de eventos. |
| `settings` | Configuração não secreta e referências para cofre do SO. |
| `api` | Adaptadores de entrada REST/WebSocket, DTOs, autenticação, validação HTTP e mapeamento de erros. |
| `infrastructure` | Implementações de repositórios PostgreSQL, filesystem, clientes HTTP autenticados, outbox de eventos, logs e configuração. |

Cada feature mantém separação `domain`, `application`, `adapter.in` e `adapter.out` (ou equivalente idiomático), evitando camada global genérica sem necessidade. Domain não depende de Spring, HTTP, SQL nem SDK externo. Application implementa casos de uso e transações via interfaces. Adapters de entrada convertem DTO em comandos; adapters de saída implementam ports. Dependências são injetadas por construtor; sem service locator ou estado global mutável.

### 3.2 Portas e limites

- **REST/UI:** controller chama casos de uso; nunca acessa repositório diretamente.
- **Codex Adapter:** cliente de serviço autenticado e escopado para criar/consultar tasks, relatar eventos/threads e receber estados/decisões. A credencial não é válida perante Execution Agent e não autoriza execução.
- **Execution Agent:** única porta de saída para operação estruturada autorizada. A identidade autenticada é Backend Core. Antes do envio, persistir decisão/run; Agent/Executor revalidam novamente. Sem chamada pelo Adapter ou execução local no backend.
- **Browser Bridge:** recebe somente submissão explicitamente confirmada com credencial própria e escopo mínimo; não recebe API administrativa geral.
- **PostgreSQL:** fonte de verdade para estados, metadata relacional, aprovação, execução e auditoria.
- **Filesystem:** conteúdo Markdown de prompts e saída/artefatos protegidos, acessados por serviço interno que só aceita IDs e caminhos gerados/canonicalizados, nunca path livre do cliente.

### 3.3 Transações e ciclo operacional

Transações curtas de aplicação delimitam uma mudança de domínio, escrita de auditoria e outbox no PostgreSQL. Não manter transação aberta em chamadas de rede, Codex, Agent ou I/O extenso.

Para consumir Approval, uma única transação bloqueia/valida estado e prazo, confirma workspace/task/operação/hash/regra, grava `CONSUMED`, cria `execution_runs(DISPATCH_PENDING)` e evento de auditoria antes de confirmar. Constraint de unicidade limita um run por Approval. Depois do commit, um dispatcher inicia uma única tentativa externa identificada por operation ID. Perda de resposta após possibilidade de envio vira `INDETERMINATE`; não repetir automaticamente. Se a confirmação não puder ser obtida, reconciliação e eventual nova tentativa exigem decisão explícita e novo escopo de autorização. Este plano não assume endpoint de consulta ou idempotência do Agent: validar contrato antes de ligar a execução real, caso contrário modo permanece bloqueado.

### 3.3.1 Ciclo de vida da Task

Cada transição é compare-and-set sobre estado e `version`, com evento de auditoria na mesma transação. A disputa concorrente é vencida por uma única transição válida; perdedores relêem o estado e recebem conflito, sem repetir efeito externo. Reinicialização recupera o último estado confirmado no PostgreSQL. Dispatcher não retoma automaticamente tarefas de execução incerta; a reconciliação abaixo prevalece.

| Origem | Destino | Evento | Condição necessária | Responsável | Terminal? | Concorrência | Reinicialização |
|---|---|---|---|---|---|---|---|
| `QUEUED` | `RUNNING` | scheduler inicia | prompt íntegro/disponível, workspace ativo e dependências compatíveis | Backend Orchestrator | Não | CAS; só um iniciador | Continua `RUNNING` apenas se não houver side effect pendente; reconcilia execução ligada antes de retomar |
| `QUEUED` | `CANCELLED` | cancelamento confirmado | nenhum turno/operação externa iniciado | Backend | Sim | concorre com start via CAS; um vence | Estado final preservado |
| `QUEUED` | `FAILED` | rejeição/falha pré-início | causa terminal conhecida; nenhuma operação externa foi enviada | Backend | Sim | CAS; falha só se start não venceu | Estado final e causa preservados |
| `RUNNING` | `WAITING_APPROVAL` | operação classificada `REQUIRE_APPROVAL` | operação bloqueada antes de qualquer encaminhamento; approval pendente criada | Approval Manager/Backend | Não | estado + approval + audit commit coordenados; duplicatas retornam a mesma solicitação idempotente | Permanece aguardando; pendência expirada é reconciliada para falha conforme regra de fluxo |
| `RUNNING` | `COMPLETED` | término normal | Codex turn/task terminou e não há operação ou efeito externo incerto | Backend Orchestrator | Sim | CAS; apenas evidência terminal permite | Preservado; não reabre |
| `RUNNING` | `FAILED` | falha terminal confirmada | falha conhecida e ausência de despacho/efeito ambíguo | Backend Orchestrator | Sim | CAS após evidência; incerto usa `INDETERMINATE` | Preservado |
| `RUNNING` | `CANCELLED` | cancelamento concluído | não existe processo ativo e cessação/ausência de efeito foi confirmada | Backend após confirmação válida do componente responsável | Sim | concorre com conclusão; primeiro fato terminal confirmado vence | Preservado somente se confirmação foi persistida |
| `RUNNING` | `INDETERMINATE` | timeout, crash ou perda de canal | pode ter ocorrido efeito, sem evidência conclusiva | Backend recovery | Não | monotônica; não pode sobrepor resultado terminal já confirmado | Permanece bloqueada para reexecução e aguarda reconciliação explícita |
| `WAITING_APPROVAL` | `RUNNING` | decisão permite prosseguir | decisão vigente revalidada e retorno ao Codex suportado pela capacidade validada; aprovação não executa | Backend/Approval Manager | Não | decisão/expiração/cancelamento disputam CAS e relógio de validade | Prossegue apenas após estado e decisão persistidos; não reenvia operação incerta |
| `WAITING_APPROVAL` | `FAILED` | rejeição, expiração ou invalidação encerra fluxo | nenhuma execução daquela operação ocorreu; resultado conhecido | Backend | Sim | disputa com decisão positiva resolvida atomicamente; somente uma vence | Preservado |
| `WAITING_APPROVAL` | `CANCELLED` | cancelamento confirmado | approvals não consumidas invalidadas; nenhum efeito ativo/incerto | Backend | Sim | CAS e invalidação atômica com cancelamento | Preservado; approvals invalidadas não reabrem |
| `WAITING_APPROVAL` | `INDETERMINATE` | falha de protocolo/processo durante resolução | não se pode determinar se houve encaminhamento/efeito | Backend recovery | Não | somente com evidência de possível side effect; CAS | Não retoma automaticamente; reconciliação exige evidência ou decisão explícita |
| `INDETERMINATE` | `COMPLETED` | reconciliação positiva | evidência autoritativa confirma conclusão integral e ausência de efeitos pendentes | Backend após verificação documentada e decisão humana quando não houver fonte verificável | Sim | CAS contra falha/cancelamento; não cria novo despacho | Persiste resultado reconciliado |
| `INDETERMINATE` | `FAILED` | reconciliação negativa | evidência autoritativa confirma falha terminal e resultado conhecido, sem efeito ativo | Backend após verificação documentada e decisão humana quando necessária | Sim | CAS; conflito exige nova revisão da evidência | Persiste resultado reconciliado |
| `INDETERMINATE` | `CANCELLED` | cancelamento posteriormente confirmado | componente responsável confirma cessação e inexistência de efeito em curso; decisão de cancelamento registrada | Backend após confirmação | Sim | CAS; mera solicitação não basta | Persiste apenas após confirmação |

`COMPLETED`, `FAILED` e `CANCELLED` são terminais. Transições não listadas, inclusive qualquer saída de um estado terminal, são proibidas; repetição do mesmo evento não muda estado e retorna resultado idempotente quando aplicável. Em especial, `INDETERMINATE` nunca volta a `QUEUED`/`RUNNING`. Reconciliação sem evidência suficiente mantém `INDETERMINATE`; uma decisão humana explícita é necessária antes de qualquer nova operação independente, mas não converte o resultado antigo em sucesso/falha/cancelamento nem autoriza replay. Retry é uma nova Task, com novo ID/idempotency key, `retry_of_task_id`, nova avaliação e nova autorização/aprovação; nunca é reabertura nem retry automático da operação anterior.

### 3.3.2 Fluxos de autorização e encaminhamento

Todos os fluxos autenticam o principal e validam workspace ativo, operação estruturada, operation ID e hash dos parâmetros canônicos. Identidade, regra/revisão, classificação, hash, decisão, encaminhamento e resultado são correlacionados e auditados. Só o Backend Core encaminha ao Execution Agent autenticado; o PowerShell Executor revalida parâmetros e autorização. Esses passos não criam rota alternativa pelo Adapter ou App Server.

**`ALLOWLIST`** — (1) Policy Engine avalia operação e escopo; (2) registra ID/revisão da regra, classificação e hash; (3) valida workspace e parâmetros exatamente dentro da regra; (4) persiste decisão automática positiva e evento de auditoria; não cria Approval humana; (5) cria Run `DISPATCH_PENDING` na mesma transação da evidência de autorização; (6) após commit, Backend encaminha uma única tentativa autenticada; (7) Agent/Executor revalidam e o resultado/estado é persistido e auditado. A regra deve ser explicitamente allowlisted; classificação desconhecida ou escopo divergente não entra neste fluxo.

**`REQUIRE_APPROVAL`** — (1) persiste solicitação e Approval `PENDING`, vinculadas a operation ID, task/workspace, regra/revisão, solicitante, validade e hash; Task fica bloqueada em `WAITING_APPROVAL`; (2) pessoa autorizada decide `APPROVE` ou `REJECT` para aqueles parâmetros; decisão e ator/horário tornam-se imutáveis; (3) validade é verificada na decisão e novamente no consumo; vencer antes do consumo leva a `EXPIRED`; (4) Backend reconstitui/revalida escopo, política vigente e hash canônico; qualquer divergência invalida e bloqueia; (5) uma transação concorrente consome uma única vez e cria exatamente um Run `DISPATCH_PENDING`; (6) depois do commit, Backend faz uma única tentativa autenticada ao Agent; (7) Agent/Executor revalidam, e confirmação, falha ou incerteza é persistida e auditada. Aprovação autoriza prosseguir; não executa nem permite contornar o Executor.

**`DENY` ou classificação desconhecida/ausente/erro/inconsistente** — bloquear; não criar pedido de despacho nem chamar Agent/Executor. Registrar evento sanitizado com operation ID/correlation ID, regra se conhecida, classificação observada, hash quando seguro e motivo categorizado. Não persistir argumentos sensíveis em auditoria, não permitir que UI converta DENY em approval e não expor segredo na resposta.

### 3.3.3 Recuperação segura de despacho

`DISPATCH_PENDING` é commitado junto com Run, autorização consumida quando aplicável e audit event antes de qualquer chamada externa. Um identificador único por operação/tentativa é enviado ao Agent, mas não é tratado como chave idempotente do Agent sem contrato validado. Cenários de crash têm o seguinte tratamento:

| Ponto da falha | Evidência segura possível | Estado/ação após recuperação |
|---|---|---|
| Commit `DISPATCH_PENDING`, crash antes da chamada | Após reinício não é possível provar duravelmente que o processo morreu antes da chamada | Não reenviar; marcar `INDETERMINATE` e reconciliar. Mesmo se a janela provavelmente ocorreu antes da chamada, ausência de prova não autoriza replay. |
| Durante a chamada ao Agent | Pode ter havido entrega parcial/aceitação | Marcar `INDETERMINATE`; não repetir. Consultar somente se futuramente houver contrato de consulta autenticado e validado; não presumido. |
| Possível execução concluída, crash antes de persistir resposta | Efeito pode ter ocorrido; resposta ausente não prova falha | `INDETERMINATE`; preservar Run/Approval consumida e coletar evidência sem reenviar. |
| Backend reinicia com Run `DISPATCH_PENDING`, `DISPATCHED`, `RUNNING` ou `CANCEL_REQUESTED` sem confirmação terminal | Estado recuperado do banco, mas agente/protocolo pode não fornecer reconciliação | Quarentena lógica do despacho, sem worker que o reenvie; `INDETERMINATE` quando aceite/execução é incerta. Solicitação de cancelamento permanece não confirmada até resposta. |
| Rejeição comprovada antes de qualquer aceite/efeito | Resposta autenticada/categorizada prova não execução | Marcar `FAILED` com motivo conhecido; não repetir a mesma operação. Uma nova operação requer autorização nova. |

Reconciliação é somente leitura até existir evidência verificável. Primeiro consultar ledger/audit local; consulta remota ao Agent só se contrato real validado permitir identificar inequivocamente o operation ID e seu resultado. Não inferir sucesso/falha por timeout, processo encerrado, ausência em consulta não autoritativa ou conteúdo de stdout parcial. Sem evidência suficiente, manter `INDETERMINATE`; decisão humana explícita pode registrar resultado desconhecido e/ou autorizar uma nova operação independente, nunca transformar a antiga em reenvio. A execução permanece desabilitada se não for possível garantir essa barreira contra bypass/replay.

### 3.4 Ambientes, startup e shutdown

Perfis previstos: `local`, `test` e `production`/empacotado, com defaults seguros compartilhados. Porta/host e paths de armazenamento são validados na inicialização; endereço remoto distinto de `127.0.0.1` causa falha de startup. Segredos são obtidos por referência a armazenamento protegido do SO, não em YAML versionado, variáveis permanentes, argumento de processo ou log. Política de provisionamento/ACL continua pendente.

Startup: validar configuração e permissões de diretório; conectar ao PostgreSQL; executar verificação de migrations conforme ambiente autorizado; validar schema esperado; reconciliar prompts incompletos antes de habilitar processamento; verificar ports/configuração das integrações sem afirmar compatibilidade Codex não testada. Estado `READY` só após dependências mandatórias verificadas. Sem banco ou schema compatível, não aceitar mutações.

Shutdown: parar novos trabalhos, fechar admissão, finalizar transações curtas, solicitar cancelamento/drain segundo limite definido em Plan de Tasks futura, preservar estados de dispatch incertos como `INDETERMINATE`, fechar WebSockets e registrar saída sanitizada. Timeout e limite de drain dependem de ensaio operacional futuro.

## 4. Modelo físico PostgreSQL proposto

### 4.1 Convenções comuns

- Schema lógico inicial `daa`; nome e permissão de criação do schema devem ser confirmados no empacotamento local.
- IDs internos `UUID` gerados pela aplicação; horários `TIMESTAMPTZ` em UTC; valores monetários não aplicáveis.
- Estados como `VARCHAR` com `CHECK` constraints, não ENUM nativo, para permitir evolução por migration explícita sem tipo enum difícil de reverter.
- Texto descritivo em `TEXT`; payloads estruturados pequenos em `JSONB` somente quando preservam estrutura variável; campos usados em autorização/consulta são colunas tipadas e não apenas JSON.
- Hash SHA-256 em representação hexadecimal lowercase de 64 caracteres (`CHAR(64)`/`VARCHAR(64)` + validação); algoritmos futuros identificados por metadado antes de qualquer troca.
- Foreign keys usam `RESTRICT`/`NO ACTION`; não há `ON DELETE CASCADE` nos registros de trabalho/auditoria. Workspace é inativado, não apagado enquanto referenciado.
- Precisão de tamanho, limites de string e tipos de enum permanecem sujeitos a teste de carga e validação com API, mas os tipos abaixo são base para Tasks futura.

### 4.2 Entidades iniciais

| Tabela | Colunas propostas e restrições principais | Índices/consultas prioritárias |
|---|---|---|
| `workspaces` | `id UUID PK`; `name TEXT NOT NULL`; `canonical_root TEXT NOT NULL`; `status VARCHAR NOT NULL CHECK (ACTIVE, INACTIVE)`; `created_at`, `updated_at`, `deactivated_at TIMESTAMPTZ`; `version BIGINT NOT NULL`. Raiz normalizada validada pelo serviço; identidade preservada após inativação. | `UNIQUE(canonical_root)` segundo canonicalização Windows decidida abaixo; `(status, updated_at)` para workspace ativo. Consultas por ID e listar ativos. |
| `prompts` | `id UUID PK`; `workspace_id UUID NOT NULL FK RESTRICT`; `source_component VARCHAR NOT NULL`; `source_ref TEXT NULL`; `content_rel_path TEXT NOT NULL`; `content_sha256 VARCHAR(64) NOT NULL CHECK` (64 dígitos hexadecimais minúsculos); `content_bytes BIGINT NOT NULL CHECK >= 0`; `status VARCHAR NOT NULL CHECK` (`incoming`, `processing`, `completed`, `failed`); `content_integrity VARCHAR NOT NULL CHECK` (valores §4.2.1); `created_at`, `updated_at`, `available_at TIMESTAMPTZ`; `version BIGINT`. Conteúdo sempre arquivo Markdown gerenciado; path relativo opaco gerado internamente. | `UNIQUE(content_rel_path)`; `UNIQUE(id, workspace_id)` para FK composta; `(workspace_id, created_at DESC)`; `(status, content_integrity, created_at)` para reconciliação/fila. |
| `tasks` | `id UUID PK`; `workspace_id UUID NOT NULL FK RESTRICT`; `prompt_id UUID NOT NULL`, FK composta `(prompt_id, workspace_id)` → `prompts(id, workspace_id)` RESTRICT; `state VARCHAR NOT NULL CHECK` (valores §4.2.1); `idempotency_scope`, `idempotency_key`, `idempotency_request_sha256 CHAR(64)`; `retry_of_task_id UUID FK tasks RESTRICT NULL`; `error_code TEXT NULL`; `created_at`, `started_at`, `finished_at`, `updated_at TIMESTAMPTZ`; `version BIGINT NOT NULL`. Retry é nova linha e chave; task não é reutilizada. | `UNIQUE(id, workspace_id)` para FKs compostas; `UNIQUE(idempotency_scope, idempotency_key)`; `(workspace_id, state, created_at DESC)`; `(prompt_id, created_at)`; `retry_of_task_id`. |
| `codex_threads` | `id UUID PK`; `task_id UUID FK RESTRICT`; `server_scope_id TEXT NOT NULL`; `external_thread_id TEXT NOT NULL`; `protocol_version TEXT NULL`; `state VARCHAR NOT NULL CHECK` (`PROVISIONING`, `ACTIVE`, `CLOSED`, `FAILED`, `INCOMPATIBLE`); `created_at`, `last_event_at`, `closed_at TIMESTAMPTZ`; `version BIGINT`. Uma thread interna associada a uma única task sem reatribuição. | Índice `(task_id, state)`; `UNIQUE(server_scope_id, external_thread_id)` somente se escopo estável for confirmado no protocolo/adapter. Se o escopo externo não puder ser validado, bloquear associação ambígua, não enfraquecer a regra. |
| `approvals` | `id UUID PK`; `task_id UUID NOT NULL`, `workspace_id UUID NOT NULL`, FK composta `(task_id, workspace_id)` → `tasks(id, workspace_id)` RESTRICT; `operation_id UUID NOT NULL UNIQUE`; `status VARCHAR NOT NULL CHECK` (valores §4.2.1); `policy_rule_id TEXT NOT NULL`, `policy_revision TEXT NOT NULL`; `parameter_sha256 VARCHAR(64) NOT NULL CHECK` (64 hex minúsculos); `parameters JSONB NOT NULL` minimizados/estruturados sem segredo; `requester_id TEXT NOT NULL`; `decided_by`, `decided_at`, `expires_at TIMESTAMPTZ NOT NULL`, `consumed_at TIMESTAMPTZ`; `created_at`, `updated_at TIMESTAMPTZ NOT NULL`; `version BIGINT NOT NULL`. O status é a única fonte do resultado da decisão (`APPROVED` ou `REJECTED`); `decision` não é coluna redundante. Ator e instante da decisão são imutáveis; evento audit preserva o ato humano. | `UNIQUE(id, task_id, workspace_id, operation_id, parameter_sha256)` para FK composta do Run; `UNIQUE(id, task_id, workspace_id)`; `(task_id, created_at)`; `(status, expires_at)` para pendências/expiração. |
| `execution_runs` | `id UUID PK`; `operation_id UUID NOT NULL UNIQUE`; `task_id UUID NOT NULL`, `workspace_id UUID NOT NULL`, FK composta `(task_id, workspace_id)` → `tasks(id, workspace_id)` RESTRICT; `approval_id UUID NULL`; `policy_classification VARCHAR NOT NULL CHECK` (`ALLOWLIST`, `REQUIRE_APPROVAL`); `policy_rule_id TEXT NOT NULL`, `policy_revision TEXT NOT NULL`; `parameter_sha256 VARCHAR(64) NOT NULL CHECK` (64 hex minúsculos); `executable TEXT NOT NULL`; `arguments JSONB NOT NULL` em forma de lista sem shell concatenado; `working_directory_rel TEXT NOT NULL`; limites aplicados e obrigatórios; `state VARCHAR NOT NULL CHECK` (valores §4.2.1); timestamps de despacho/início/fim; exit/timeout/erro resumido; `agent_receipt_id TEXT NULL`; `output_rel_path TEXT NULL`; `version BIGINT NOT NULL`. `CHECK` exige `(policy_classification='ALLOWLIST' AND approval_id IS NULL)` ou `(policy_classification='REQUIRE_APPROVAL' AND approval_id IS NOT NULL)`. | FK composta de `(approval_id, task_id, workspace_id, operation_id, parameter_sha256)` para tuple única em approvals, garantindo correspondência exata; `UNIQUE(approval_id)` quando não nulo; `(task_id, created_at)`; `(state, updated_at)` para reconciliação; `operation_id UNIQUE`. Sem corpo de stdout/stderr na linha. |
| `audit_events` | `id UUID PK`; `occurred_at TIMESTAMPTZ NOT NULL`; `actor_type`, `actor_id`, `action`, `resource_type`, `resource_id`; `task_id`, `workspace_id`, `operation_id`, `correlation_id UUID`; `policy_rule_id/revision`, `classification`, `parameter_sha256`; `decision`, `outcome`; `payload JSONB` com allowlist de campos minimizados; `causation_event_id UUID NULL`. Inserção append-only pela aplicação. | `(correlation_id, occurred_at, id)`; `(operation_id, occurred_at)`; `(task_id, occurred_at)`; `(workspace_id, occurred_at)`; `(occurred_at)` para retenção/consulta. Evitar índices JSON sem consulta comprovada. |
| `agent_settings` | `id UUID PK`; `setting_key TEXT NOT NULL`; `scope TEXT NOT NULL`; `value JSONB NULL` para valores não secretos; `secret_ref TEXT NULL`; `updated_at TIMESTAMPTZ`; `updated_by TEXT`; `version BIGINT`; `CHECK` impede secret value e referencia simultaneamente quando inadequado. | `UNIQUE(scope, setting_key)`; consulta por scope. Nunca guardar segredo/credential value aqui. |
| `event_outbox` (tabela técnica adicional) | `id UUID PK`; `event_id UUID NOT NULL UNIQUE`; `event_type VARCHAR NOT NULL`, `schema_version INTEGER NOT NULL`; `resource_type/id`, `workspace_id`, `correlation_id UUID`; `payload JSONB NOT NULL` minimizado e imutável; `created_at TIMESTAMPTZ NOT NULL`; `available_at`, `next_attempt_at`, `last_attempt_at`, `delivered_at`, `dead_lettered_at TIMESTAMPTZ`; `status VARCHAR NOT NULL CHECK` (valores §4.2.1); `attempt_count INTEGER NOT NULL DEFAULT 0 CHECK >= 0`; `max_attempts INTEGER NOT NULL CHECK > 0`; `lease_until TIMESTAMPTZ NULL`; `last_error_code TEXT NULL`. Sem conteúdo de prompt ou segredo. | `(status, next_attempt_at, created_at)` para publicação; `UNIQUE(event_id)`; CHECK impede `attempt_count > max_attempts`; checks de estado/lease/timestamps consistentes (§4.2.1). Reentrega é somente do evento, consumidor deduplica por `event_id`; não aciona execução. |

### 4.2.1 Domínios de estado e transições de Approval/Execution Run

As listas abaixo são os valores propostos para `CHECK` constraints, como defesa persistente de invariantes de domínio; elas não substituem validação da máquina de estados nem as transações/CAS. Uma linha com valor fora do domínio é rejeitada. Invariantes entre linhas exigem FK/unique/constraint quando expressável e validação transacional do domínio quando dependem de relógio, evidência ou dados externos.

| Campo | Valores permitidos propostos | Invariantes adicionais |
|---|---|---|
| `workspaces.status` | `ACTIVE`, `INACTIVE` | Inativo não aceita nova Task; histórico permanece. |
| `prompts.status` | `incoming`, `processing`, `completed`, `failed` | Mantém os valores conceituais da Specify; status de fluxo não declara integridade do conteúdo. |
| `prompts.content_integrity` | `PENDING_WRITE`, `AVAILABLE`, `WRITE_INCOMPLETE`, `MISSING`, `HASH_MISMATCH`, `INVALID_REFERENCE` | Campo `NOT NULL CHECK` nesses valores. Estados aplicam-se somente a Prompt registrado no PostgreSQL. Só `AVAILABLE` com hash/tamanho/referência revalidados pode ser lido ou despachado. Arquivo sem metadata é ocorrência operacional `ORPHANED`, fora desta coluna e da entidade `prompts` (§8.3). |
| `tasks.state` | `QUEUED`, `RUNNING`, `WAITING_APPROVAL`, `COMPLETED`, `FAILED`, `CANCELLED`, `INDETERMINATE` | Matriz completa em §3.3.1; terminais não reabrem. |
| `codex_threads.state` | `PROVISIONING`, `ACTIVE`, `CLOSED`, `FAILED`, `INCOMPATIBLE` | Thread pertence a uma Task; transição/semântica externa só após validar protocolo real. |
| `approvals.status` | `PENDING`, `APPROVED`, `REJECTED`, `EXPIRED`, `CONSUMED`, `INVALIDATED` | Campo `NOT NULL CHECK`; matriz abaixo; hash `NOT NULL CHECK` 64 hex; `CONSUMED` no máximo um Run; estados terminais não reabrem. |
| `execution_runs.policy_classification` | `ALLOWLIST`, `REQUIRE_APPROVAL` | Campo `NOT NULL CHECK` combinado com `approval_id` via constraint XOR/obrigatoriedade abaixo; `DENY`/desconhecida nunca cria Run despachável. |
| `execution_runs.state` | `DISPATCH_PENDING`, `DISPATCHED`, `RUNNING`, `SUCCEEDED`, `FAILED`, `CANCEL_REQUESTED`, `CANCELLED`, `INDETERMINATE` | Campo `NOT NULL CHECK`; matriz abaixo; hash `NOT NULL CHECK` 64 hex; nenhum estado incerto autoriza reenvio. |
| `event_outbox.status` | `PENDING`, `IN_FLIGHT`, `RETRY_WAIT`, `DELIVERED`, `DEAD_LETTER` | Campo `NOT NULL CHECK`; matriz abaixo; tentativas finitas para notificação somente; payload imutável; nunca transporta comando de execução. |

**Constraints relacionais de autorização.** `approvals.parameter_sha256` e `execution_runs.parameter_sha256` são `VARCHAR(64) NOT NULL` com CHECK de 64 dígitos hexadecimais minúsculos; `operation_id`, `task_id`, `workspace_id`, `policy_rule_id` e `policy_revision` também são `NOT NULL` nos registros de autorização/run. A tuple `UNIQUE(id, task_id, workspace_id, operation_id, parameter_sha256)` em `approvals` é alvo da FK composta do Run, exigindo que Approval e Run correspondam exatamente em ID, Task, Workspace, operation ID e hash. `UNIQUE(approval_id)` em `execution_runs` impede mais de um Run por Approval. CHECK de classificação garante ALLOWLIST com `approval_id IS NULL` e REQUIRE_APPROVAL com `approval_id IS NOT NULL`; regra desconhecida/DENY não é valor permitido em Run.

Para `REQUIRE_APPROVAL`, a aplicação bloqueia a Approval e, em uma única transação PostgreSQL, faz update condicional de `APPROVED` vigente para `CONSUMED` antes de inserir Run `DISPATCH_PENDING`; se qualquer passo falhar, ambos sofrem rollback. Propõe-se constraint trigger diferida na inserção/alteração relevante para rejeitar no commit qualquer Run `REQUIRE_APPROVAL` cuja Approval correspondente não esteja `CONSUMED`, além da validação transacional da aplicação. Dispatcher só consulta/encaminha Runs depois do commit. A FK composta/UNIQUE implementa correspondência e exclusividade; o trigger e o CAS implementam estado/ordem que CHECK/FK simples não conseguem expressar. SQL exato e concorrência do trigger serão detalhados e testados antes de Implement; a invariável semântica já é obrigatória neste Plan.

`prompts.status` e `prompts.content_integrity` são `NOT NULL` com CHECK de seus domínios; hash do conteúdo é obrigatório e validado como SHA-256 hexadecimal. `status` representa ciclo do recurso e `content_integrity` integridade de seu conteúdo. Constraints simples garantem valores e presença; regra “somente AVAILABLE é consumível” é validada no domínio/consulta e rechecagem imediatamente antes de leitura/despacho.

Para `event_outbox`, CHECK de status enumera apenas os cinco valores definidos. CHECKs adicionais propostos exigem `0 <= attempt_count <= max_attempts`, `max_attempts > 0`, lease presente somente em `IN_FLIGHT`, `delivered_at` somente em `DELIVERED`, `dead_lettered_at` somente em `DEAD_LETTER`, e `last_error_code` presente em `RETRY_WAIT`/`DEAD_LETTER`; `attempt_count=0` somente em `PENDING`. Status `PENDING`/`RETRY_WAIT` não mantém lease. Mudanças de estado e contador são atômicas. `last_error_code` guarda categoria sanitizada, nunca corpo de resposta/segredo, e pode ser mantido após a falha mais recente até eventual sucesso.

**Approval.** `status` é a fonte canônica do ciclo e incorpora o resultado humano nos estados `APPROVED` e `REJECTED`. Portanto, não persistir outra coluna `decision` em `approvals`: duplicaria a semântica e permitiria divergência. `decided_by`/`decided_at` são nulos enquanto nunca houve decisão humana; uma vez definidos, permanecem imutáveis inclusive após `CONSUMED` ou expiração/invalidação de uma approval anteriormente aprovada. O evento append-only de auditoria registra a decisão, ator e instante. Uma constraint `CHECK` condicional valida combinações representáveis; histórico de eventos distingue expiração/invalidação antes ou depois de aprovação. `expires_at` é obrigatório e posterior a `created_at`; o instante corrente e consumo são validados transacionalmente, pois não cabem em CHECK estático. Decisão e parâmetros vinculados ficam imutáveis; correção exige nova Approval.

| Origem | Destino | Evento e condição | Concorrência/reinício |
|---|---|---|---|
| `PENDING` | `APPROVED` | decisor humano autenticado aprova hash/regra/operação exatos antes do prazo | CAS com versão e comparação do prazo; decisão vencedora persiste ator/hora; reconstruída do banco após restart |
| `PENDING` | `REJECTED` | decisor humano autenticado rejeita | Disputa com aprovação/expiração via CAS; terminal e imutável após commit |
| `PENDING` | `EXPIRED` | relógio de serviço constata `now >= expires_at` sem consumo | Transição condicional; após restart reconciliar pendências vencidas antes de consumo |
| `PENDING` | `INVALIDATED` | task/workspace cancelado/inativo, parâmetros ou política/contexto alterados | Invalidar no mesmo fluxo transacional que altera contexto; não reutilizável após restart |
| `APPROVED` | `CONSUMED` | transação valida validade, identidade/escopo/hash/regra e cria único Run | CAS/lock + `UNIQUE(approval_id)`; um concorrente vence. Estado é durável antes do despacho |
| `APPROVED` | `EXPIRED` | prazo vence antes do consumo | Consumo e expiração disputam a mesma condição de prazo/lock; após restart, não consumida vencida expira |
| `APPROVED` | `INVALIDATED` | contexto/política/parâmetros mudaram ou Task cancelada antes do consumo | Invalidar antes de qualquer despacho; corrida com consume resolvida transacionalmente |

`REJECTED`, `EXPIRED`, `CONSUMED` e `INVALIDATED` são terminais. Todas as transições não listadas, inclusive retorno a `PENDING`, são proibidas. Expiração não apaga decisão humana prévia; approval consumida permanece consumida mesmo se encaminhamento falhar ou ficar indeterminado. Hash diferente, operation ID/task/workspace divergente, policy revision revogada ou replay bloqueia sem mutação permissiva e audita resultado sanitizado.

**Event Outbox.** `event_id` identifica o evento lógico e permanece estável em todas as tentativas; `payload` e identidade do evento são imutáveis. `attempt_count` conta claims de envio (incrementado atomicamente ao reservar cada tentativa, antes da chamada ao publisher); `max_attempts` é limite finito configurado e persistido na linha ao enfileirar; `available_at` é primeira elegibilidade e `next_attempt_at` controla nova tentativa; `last_attempt_at`, `last_error_code`, `dead_lettered_at` e `lease_until` registram recuperação/resultado. Falhas transitórias são timeout/conexão interrompida, indisponibilidade e throttling temporário; falhas definitivas para aquela mensagem são envelope/schema/event type inválido ou rejeição permanente de contrato/autorização. Falha definitiva vai direto a dead-letter; transitória entra em `RETRY_WAIT` apenas se restarem tentativas. O backoff é exponencial, limitado por teto configurado e com jitter; cálculo grava o próximo instante em `next_attempt_at`, nunca mantém worker bloqueado. Limite numérico, teto, fator, jitter e tempos de lease são parâmetros operacionais pendentes de dimensionamento, não deixam a regra semântica pendente.

| Origem | Destino | Evento/condição | Retry e recuperação |
|---|---|---|---|
| (novo) | `PENDING` | evento de domínio confirmado; linha inserida na mesma transação do estado/auditoria | `attempt_count=0`, `next_attempt_at=available_at=created_at`; payload imutável |
| `PENDING` | `IN_FLIGHT` | worker autorizado reserva atomicamente evento com `now >= available_at` | lease exclusivo; incrementa `attempt_count` antes de tentar publicar; concorrentes não reservam a mesma lease |
| `RETRY_WAIT` | `IN_FLIGHT` | `next_attempt_at` venceu e `attempt_count < max_attempts` | reserva nova lease e incrementa contador; reinício recupera pelo lease persistido |
| `IN_FLIGHT` | `DELIVERED` | publisher/destino configurado confirma aceitação conforme contrato validado | terminal; grava `delivered_at`; é confirmação de handoff, não prova de que toda UI recebeu/processou; snapshot continua recuperação |
| `IN_FLIGHT` | `RETRY_WAIT` | falha transitória e `attempt_count < max_attempts` | grava erro sanitizado/instante e calcula backoff; repetição somente após `next_attempt_at`; consumidor pode receber duplicata |
| `IN_FLIGHT` | `DEAD_LETTER` | falha definitiva para a mensagem ou `attempt_count >= max_attempts` após falha transitória | terminal; grava `dead_lettered_at`, código/categoria e evidência sanitizada; sem retry automático |
| `IN_FLIGHT` | `RETRY_WAIT` ou `DEAD_LETTER` | lease venceu por crash de worker e não há confirmação de entrega | classificar como resultado incerto de notificação: repetir com mesmo `event_id` se houver tentativas; caso limite atingido, dead-letter. Duplicidade é esperada e deduplicada |

`DELIVERED` e `DEAD_LETTER` são terminais; transições não listadas são proibidas. Falha transitória nunca é registrada como falha definitiva; falha terminal não é mascarada por sucesso nem apagada. Dead-letter preserva a linha e o motivo sanitizado para diagnóstico; não é reaberta automaticamente. O tratamento operacional sinaliza/contabiliza dead-letters, permite diagnóstico por código e metadados sanitizados, corrige a causa no publisher/contrato e recupera a visão do cliente por snapshot REST; não altera a linha terminal para `PENDING` nem reenvia automaticamente a mensagem. Consumidor durável mantém inbox/registro de `event_id` com unicidade e confirma efeitos somente uma vez; clientes UI descartam `event_id` já visto no cursor/sessão e aplicam `stateVersion` monotônica, consultando snapshot após gap. Em todo caso, reentrega serve apenas notificação e não reexecuta efeito de domínio.

O Outbox é exclusivamente transporte de notificações/eventos de domínio. Nunca inclui uma instrução, chamada, chave de retry ou payload que possa acionar PowerShell. Execução usa o ciclo `execution_runs` e a barreira anti-replay de §3.3.3; nenhum retry do Outbox pode chamar Execution Agent/Executor.

**Execution Run.** Um Run representa uma única operação identificada por `operation_id` e tentativa de despacho. Origina-se somente de decisão `ALLOWLIST` persistida ou Approval `CONSUMED`; Task, workspace e hash devem coincidir. Persistir Run antes da chamada externa; estados e saída observada nunca são inferidos somente da Task.

| Origem | Destino | Evento/condição necessária | Concorrência/reinicialização |
|---|---|---|---|
| (novo) | `DISPATCH_PENDING` | transação de autorização confirmada: decisão allowlist persistida ou Approval consumida | chave de operação única; após restart não reenvia e segue §3.3.3 |
| `DISPATCH_PENDING` | `DISPATCHED` | Agent autenticado confirma recebimento/aceite inequivocamente | CAS; apenas confirmação de contrato validado; após restart preservar recibo |
| `DISPATCH_PENDING` | `FAILED` | rejeição autenticada comprova que não houve aceite/efeito ou falha local prova que chamada não iniciou | CAS; sem retry do mesmo Run; decisão nova cria novo operation ID |
| `DISPATCH_PENDING` | `CANCELLED` | cancelamento local vence comprovadamente antes de iniciar a chamada e não houve efeito | disputa CAS com dispatcher; após restart, sem prova de não envio usar `INDETERMINATE` |
| `DISPATCH_PENDING` | `CANCEL_REQUESTED` | cliente solicita cancelamento após o Run persistido; ainda não prova que dispatcher não iniciou | CAS contra início do despacho; reinício mantém pedido e reconcilia; se envio possível, resultado incerto não é cancelado automaticamente |
| `DISPATCH_PENDING` | `INDETERMINATE` | crash/timeout/perda de conexão após a janela em que chamada poderia ter iniciado | CAS; restart coloca em reconciliação sem replay |
| `DISPATCHED` | `RUNNING` | evidência autenticada de início pelo Agent/Executor | CAS por versão/recibo; após restart restaurar; sem consulta disponível pode virar indeterminado |
| `DISPATCHED` | `SUCCEEDED` | resultado final autenticado confirma sucesso sem fase RUNNING observada | CAS; persistir resultado antes de notificar |
| `DISPATCHED` | `FAILED` | falha final autenticada e resultado conhecido | CAS; persistir erro sanitizado |
| `DISPATCHED` | `CANCEL_REQUESTED` | pedido de cancelamento registrado; ainda sem confirmação | CAS; restart mantém pedido pendente, não afirma cancelamento |
| `DISPATCHED` | `INDETERMINATE` | timeout/crash/perda de resposta pode ocultar execução | CAS; nenhum reenvio após restart |
| `RUNNING` | `SUCCEEDED` | resultado final autenticado confirma conclusão | CAS; terminal após commit |
| `RUNNING` | `FAILED` | falha final conhecida e ausência de efeito ativo | CAS; timeout ambíguo não é falha confirmada |
| `RUNNING` | `CANCEL_REQUESTED` | pedido de cancelamento enviado/registrado | CAS; reinício aguarda confirmação ou reconciliação |
| `RUNNING` | `INDETERMINATE` | canal/processo terminou sem resultado conclusivo | CAS; bloquear repetição |
| `CANCEL_REQUESTED` | `CANCELLED` | Agent/Executor confirma cessação e ausência de execução ativa | CAS; terminal confirmado e restaurado após restart |
| `CANCEL_REQUESTED` | `SUCCEEDED` | conclusão foi confirmada antes de cancelamento efetivo | CAS; resultado factual vence pedido |
| `CANCEL_REQUESTED` | `FAILED` | falha final confirmada antes/independente do cancelamento | CAS; só se resultado conhecido |
| `CANCEL_REQUESTED` | `INDETERMINATE` | sem confirmação se cancelamento ou efeito terminou | CAS; restart não converte intenção em cancelamento |
| `INDETERMINATE` | `SUCCEEDED` | evidência autoritativa e correlacionada confirma sucesso | CAS e audit da evidência/revisor; sem novo dispatch |
| `INDETERMINATE` | `FAILED` | evidência autoritativa confirma falha final sem efeito pendente | CAS e audit; sem novo dispatch |
| `INDETERMINATE` | `CANCELLED` | confirmação autoritativa de cessação mais registro da decisão de cancelar | CAS e audit; sem novo dispatch |

`SUCCEEDED`, `FAILED` e `CANCELLED` são terminais. Todo par não listado é proibido, especialmente transições de `INDETERMINATE` para estados de despacho/execução. Timeout é atributo/causa, não prova automática de `FAILED`; cancelamento solicitado é distinto de `CANCELLED`. A consulta de estado/recibo do Agent só será usada se sua capacidade e autoridade forem comprovadas; sem evidência suficiente o Run permanece `INDETERMINATE`.

FKs compostas propostas garantem coerência de escopo: `workspaces` fornece `UNIQUE(id)`; `prompts` fornece `UNIQUE(id, workspace_id)` e `tasks(prompt_id, workspace_id)` referencia esse par, impedindo prompt de outro workspace. `tasks` também fornece `UNIQUE(id, workspace_id)`; `approvals(task_id, workspace_id)` e `execution_runs(task_id, workspace_id)` referenciam esses pares. `approvals` fornece `UNIQUE(id, task_id, workspace_id, operation_id, parameter_sha256)`; Run `REQUIRE_APPROVAL` tem FK composta `(approval_id, task_id, workspace_id, operation_id, parameter_sha256)` para essa tuple. CHECK obriga approval nula em `ALLOWLIST` e não nula em `REQUIRE_APPROVAL`; hash e IDs essenciais não aceitam NULL. A Approval deve estar `CONSUMED` antes do dispatcher poder enviar: update condicional/lock de Approval e inserção do Run `DISPATCH_PENDING` são atômicos na mesma transação, e constraint trigger diferida proposta valida estado `CONSUMED` no commit. Uma approval referencia no máximo um Run por `UNIQUE(approval_id)`. Essas constraints protegem coincidência entre registros; autorização atual/regra vigente também é validada pelo domínio no mesmo fluxo. SQL exato e concorrência do trigger serão validados antes de Implement.

`parameters JSONB` é cópia minimizada do objeto canônico avaliado para auditoria/debug controlado; SHA-256 cobre serialização canônica versionada definida antes de implementação. Segredos não podem ser incluídos; somente valores necessários à revalidação com redaction/allowlist. Em caso de conflito, hash e identidade do envelope são autoritativos; não reconstruir do texto de log.

### 4.3 Integridade, exclusão e concorrência

- Workspaces, prompts, tasks, threads e decisões de approval são historicamente preservados; exclusão física não é API de domínio. Inativação e tombstone/retenção são conceitos diferentes.
- FKs usam `RESTRICT`, evitando apagar uma raiz histórica por cascade. `audit_events` não é apagado por exclusão de recursos.
- Transições de estado são validadas pelo domínio e atualizadas com compare-and-set/coluna `version` ou lock de linha. Estado inesperado responde conflito; não sobrescreve estado recente.
- Consumir Approval usa lock/atualização condicional dentro da mesma transação que cria `execution_runs`; `UNIQUE(approval_id)` fecha a corrida em banco. Uma Approval não gera dois runs.
- Idempotência de criação usa unique scope/key; mesma chave e mesmo request hash devolve o recurso existente. Mesma chave com conteúdo divergente responde conflito e audita.
- Não manter lock/transaction durante I/O externo. Task/Run em estado de despacho ambíguo vai para reconciliação; não repetir chamadas PowerShell automaticamente.
- Níveis de isolamento e necessidades de `SERIALIZABLE` devem ser medidos; proposta inicial usa padrão PostgreSQL `READ COMMITTED`, constraints, locking dirigido e testes concorrentes; elevar isolamento somente com evidência de anomalia.
- Timestamps usam `TIMESTAMPTZ`; escrita UTC e serialização ISO 8601 com offset `Z`. IDs de correlação são propagados e indexados conforme consulta.
- `agent_settings.value` contém somente configuração validada, não secreta, em JSON tipado pelo domínio; `secret_ref` contém identificador opaco do provider de segredos do SO, nunca o segredo ou caminho recuperável arbitrário. CHECK proposto exige exatamente um entre `value` e `secret_ref` conforme tipo de setting; chaves permitidas e schema por setting são allowlisted. Leitura de segredo ocorre por provider autorizado e nunca devolve valor via API/log.
- `audit_events` é append-only para clientes de domínio: credencial normal da aplicação não recebe `UPDATE`/`DELETE`; papel de escrita de auditoria tem apenas `INSERT` e leitura mínima, papel de consulta somente `SELECT` autorizado, e proprietário/migrator do schema usa credencial separada não disponível ao processo de runtime. Nenhum role operacional de runtime é owner/superuser nem pode conceder grants. Isso reduz alteração por credenciais comuns, mas não impede administrador PostgreSQL/host comprometido; segregação operacional, backup, retenção e integridade criptográfica permanecem pendências. Correções são novos eventos referenciando o anterior.
- Constraints/checks, FKs e unicidades documentam invariantes persistentes; CAS/máquinas de estado validam transições, e transação valida conjuntamente regras entre tabelas/tempo, por exemplo consumo Approval + criação Run. Invariante que depende de evidência externa não pode ser provado por SQL e falha fechada no domínio.

### 4.4 Consultas de domínio previstas

1. Listar workspaces ativos e localizar workspace pelo ID/raiz canonicalizada.
2. Obter prompt e validar `content_integrity=AVAILABLE` antes de leitura/dispatch.
3. Listar Tasks por workspace/estado/recência; recuperar task e timeline; localizar retry pai/filhos.
4. Listar threads de uma task e validar associação externa sem reassignment.
5. Listar approvals `PENDING` por task/workspace e expirar as que passaram do prazo.
6. Consumir Approval e criar Run em uma transação curta com concorrência segura.
7. Localizar runs em `DISPATCH_PENDING`/`INDETERMINATE` para reconciliação, nunca disparo cego.
8. Reconstruir operação pelo `correlation_id`/`operation_id` em ordem total estável `occurred_at,id`.
9. Paginar eventos e tarefas por cursor/keyset para evitar paginação instável em trilhas crescentes.

## 5. Migrations e bootstrap

### Decisão proposta: Flyway, migrations SQL versionadas e forward-only

Adotar Flyway como ferramenta de versionamento do schema quando a implementação for autorizada. Migrations versionadas são executadas em ordem, uma vez, e registram checksums; a orientação oficial recomenda migrations versionadas novas para mudanças subsequentes em vez de editar migrações já aplicadas. O comando `validate` verifica divergência entre migrações resolvidas e histórico/checksums. Rollback de aplicação por migration reversa não será padrão: corrigir com migration complementar forward; recuperação destrutiva exige procedimento de backup/restore aprovado e testado. A capacidade Flyway Undo depende de edição e tem limitações documentadas, portanto não é pressuposta.

Convenção proposta: `V001__create_core_tables.sql`, sequencial e única por branch integrada; sem timestamps, evitando não determinismo local, salvo decisão futura sobre colaboração paralela. Versões aplicadas não são alteradas. Migration de correção recebe próximo número. Repeatable migration não será usada para schema crítico na base inicial. Seed de dados de sistema somente idempotente e separado de dados pessoais.

Bootstrap de ambiente novo: provisionar PostgreSQL e credencial protegida externamente; validar conexão/schema; Flyway aplica migrations pendentes; `validate`; serviço verifica versão esperada e inicia readiness. Hibernate/JPA, se escolhido na implementação, usa `ddl-auto=validate` ou `none`; nunca `create`, `update` ou geração automática de schema fora de Flyway. Ambiente de produção não usa `clean` nem `repair` automático.

Flyway e SQL migration permanecem planejados, mas não há dependência Maven, migration, servidor PostgreSQL ou alteração de build criada nesta fase.

Referências oficiais consultadas: [Flyway versioned migrations](https://documentation.red-gate.com/flyway/flyway-concepts/migrations/versioned-migrations), [Flyway validate](https://documentation.red-gate.com/flyway/reference/commands/validate), [Undo migrations and limitations](https://documentation.red-gate.com/flyway/flyway-concepts/migrations/undo-migrations).

## 6. REST e eventos

### 6.1 Convenções da API

Base proposta `/api/v1`; JSON UTF-8; timestamps ISO-8601 UTC; UUID opacos; request/response DTO separados de entidade persistida; tamanho máximo e rate limit definidos antes da implementação. Correlation ID aceito/gerado pelo Backend e devolvido no header `X-Correlation-ID` e envelope. Comandos mutáveis recebem `Idempotency-Key` de escopo cliente/endpoint.

Sucesso usa DTO explícito com `data`, `requestId`/`correlationId` e paginação cursor quando aplicável. Erros seguem Problem Details (RFC 9457) com `type`, `title`, `status`, `detail` sanitizado, `instance`, `code`, `correlationId` e `fieldErrors` opcionais; sem stack trace, token, segredo ou caminho sensível.

### 6.2 Recursos e operações propostos

| Verbo e recurso | Propósito/resultado | Respostas e proteção relevantes |
|---|---|---|
| `POST /api/v1/workspaces` | Registrar root selecionada; Backend canonicaliza e verifica access. | `201`, `400`, `401/403`, `409`; não aceitar root enviada sem validação. |
| `GET /api/v1/workspaces` / `GET /{id}` | Listar/read workspace dentro do escopo autenticado. | `200`, `404`; filtros status e cursor. |
| `PATCH /api/v1/workspaces/{id}` | Alterar metadados ou inativar; sem alterar silenciosamente identidade/root. | `200`, `409` por versão/estado. |
| `POST /api/v1/prompts` | Receber metadata e conteúdo (JSON limitado ou multipart stream para grande conteúdo); Backend gera ID/path e grava Markdown. | `201` somente após arquivo publicado, hash validado e commit de `content_integrity=AVAILABLE`; `202` se aceito para processamento assíncrono ainda indisponível; nunca retornar sucesso como disponível antes disso. |
| `GET /api/v1/prompts/{id}` | Consultar metadata/status. Conteúdo bruto não incluso por padrão. | `200` com `available=false` para integridade pendente/inválida, `404`; não apresentar estado inconsistent como pronto. |
| `POST /api/v1/tasks` | Criar Task para prompt/workspace, opcionalmente indicar retry pai. | `202`; auth workspace; idempotency key; conflito em key reutilizada com payload diferente. |
| `GET /api/v1/tasks` / `GET /{id}` | Listar/consultar estado, timeline resumida, threads e runs autorizados. | `200`, `404`; filtros workspace/state/cursor. |
| `POST /api/v1/tasks/{id}/cancel` | Solicitar cancelamento rastreável. | `202`/`409`; resultado indeterminado não é apresentado como cancelado. |
| `GET /api/v1/approvals` / `GET /{id}` | Ler solicitações permitidas ao cliente autenticado. | Sem dados de outro workspace; valores sensíveis minimizados. |
| `POST /api/v1/approvals/{id}/decision` | Registrar decisão `APPROVE`/`REJECT` para a solicitação vigente e exata. | `200`/`409` em expiração, replay ou estado já decidido; autenticação humana explícita e auditada. Nunca envia comando direto. |
| `GET /api/v1/execution-runs/{id}` | Consultar estado e resultado sanitizado. | Read-only para UI; conteúdo de saída separado/protegido. |
| `GET /api/v1/audit-events` | Consulta paginada e autorizada por filtros correlation/task/operation. | Acesso auditado; sem alteração/deleção. |
| `GET/PATCH /api/v1/settings` | Ler/atualizar apenas configuração permitida e não secreta. | Campos sensíveis omitidos; mudança auditada e otimista por versão. |

Rotas privadas do Codex Adapter e Agent serão segregadas por principal e escopo; o contrato exato de retorno/approval Codex depende de capacidade App Server validada. O endpoint de Agent é contrato externo, não é exposto como endpoint de API geral a UI.

#### Semântica de criação e disponibilidade do Prompt

`POST /api/v1/prompts` não declara conteúdo disponível só porque o request foi recebido ou metadata gravada. A resposta inclui `promptId`, `contentIntegrity`, `available`, `correlationId` e status/URL de consulta; somente `contentIntegrity=AVAILABLE` mais validação de referência/hash/tamanho permite `available=true`.

| Resultado de gravação/publicação | Resposta proposta | Consequência |
|---|---|---|
| Pedido autenticado foi aceito e a escrita/reconciliação ainda não terminou | `202 Accepted`, `available=false`, `PENDING_WRITE` ou estado incompleto | Cliente consulta recurso; nenhuma Task/Codex pode processar conteúdo ainda. |
| Arquivo final foi publicado, hash/tamanho/referência conferem e transação PostgreSQL confirmou `AVAILABLE` | `201 Created`, `available=true` | Recurso pode ser usado após revalidação de integridade no ponto de leitura/dispatch. |
| Falha de gravação comprovada | `503 Service Unavailable` para falha recuperável ou `500` para falha interna não recuperável, erro sanitizado e ID/correlation se metadata existir | Estado `WRITE_INCOMPLETE`/`FAILED`; nunca responder como disponível. Repetição usa idempotency key e mesmo hash, não duplica conteúdo. |
| Hash esperado/observado diverge | `409 Conflict`, código `PROMPT_HASH_MISMATCH`, `available=false` | Marcar `HASH_MISMATCH`, auditar hashes minimizados, bloquear leitura/dispatch; não corrigir hash silenciosamente. |
| Arquivo ausente ou referência inválida | `409 Conflict` ao consultar/consumir recurso inconsistente (`PROMPT_MISSING`/`PROMPT_INVALID_REFERENCE`); durante upload, falha HTTP sanitizada | Marcar `MISSING`/`INVALID_REFERENCE`; não abrir fallback nem liberar Task. Correção exige reconciliação autorizada. |

Se `202` for usado, eventual término assíncrono é observado por GET/evento, sem mudar silenciosamente o resultado da resposta original. Se gravação ocorre sincronamente, o endpoint aguarda até estado `AVAILABLE` ou retorna falha; nunca responde `201` com arquivo pendente. `GET` pode representar a metadata e estado inconsistente com `200`, mas deve incluir `available=false`; não fornecer bytes do conteúdo nem sinal de pronto. Todos os caminhos para criar Task/encaminhar Codex consultam o integrity gate e rejeitam qualquer estado diferente de `AVAILABLE`.

### 6.3 DTOs, validação e HTTP

DTOs conceituais incluem `CreateWorkspaceRequest`, `CreatePromptRequest`, `CreateTaskRequest`, `ApprovalDecisionRequest`, `CancelTaskRequest`, `ResourceResponse`, `PageResponse` e `ProblemDetailResponse`. Validar tipos/enum, tamanho, charset, UUID, campos obrigatórios, número de argumentos, tamanho de payload, objeto desconhecido e cross-field rules antes de invocar domínio. Rejeitar campos de estado/autorização enviados por clientes quando server-owned.

Códigos propostos: `200` leitura/atualização; `201` registro criado; `202` processamento assíncrono aceito; `204` somente para operação sem corpo; `400` formato; `401` não autenticado; `403` autenticado sem escopo; `404` recurso oculto/inexistente segundo regra; `409` conflito de estado/idempotência/concorrência; `413` payload excedido; `415` media type; `422` semântica inválida se distinção adotada; `429` limitação; `500` falha interna sanitizada; `503` dependência indisponível/incompatível. Matriz final de status é decisão de Tasks após contratos com consumidores.

Listagens usam cursor opaco ordenado por `(created_at,id)` e filtros allowlisted. Sem `offset` arbitrário sobre audit/tables que crescem. Versionamento inicial via `/v1`; mudanças incompatíveis recebem novo major path ou estratégia explicitada em ADR futuro somente se necessária.

### 6.4 WebSocket e entrega de eventos

Canal proposto `GET /api/v1/events` com upgrade WebSocket, reservado a consumidores autorizados (VS Code e adapters compatíveis); Browser Bridge usa REST para submissão e não recebe subscription ampla.

Tipos planejados: `task.state_changed`, `approval.pending`, `approval.resolved`, `execution_run.state_changed`, `prompt.integrity_changed`, `integration.compatibility_changed`. Envelope: `eventId`, `schemaVersion`, `occurredAt`, `correlationId`, `resourceType`, `resourceId`, `workspaceId`, `eventType`, `stateVersion`, payload minimizado. Evento não é fonte da verdade.

Autenticar antes de completar handshake, com token em `Authorization` header e origem permitida explícita; nunca token em URL. Para clientes/browser cuja API não permita header no handshake, usar fluxo de credencial efêmera de escopo mínimo ou manter REST polling; não flexibilizar segredo por query string. Validar `Origin`, Host, workspace scope, limites de conexão e autorização por canal. Não usar cookie ambient sem CSRF protection.

Entrega planejada: mudança de estado + audit event + linha imutável `event_outbox` em uma transação; publisher usa os estados `PENDING` → `IN_FLIGHT` → `DELIVERED`, ou `RETRY_WAIT` com backoff limitado após falha transitória, e `DEAD_LETTER` após erro definitivo/esgotamento. `event_id` é estável em toda reentrega. `DELIVERED` confirma handoff ao publisher/destino conforme contrato, não processamento do cliente; cliente deduplica `eventId`, aplica `stateVersion` monotônica, mantém cursor e em reconexão consulta snapshot REST; gap/retention exige snapshot completo. Consumidores duráveis mantêm inbox com unicidade por `event_id`. Backpressure remove apenas notificações recuperáveis por snapshot; approvals pendentes nunca dependem exclusivamente do evento. Heartbeat, TTL, tamanho, limite/backoff e retenção do outbox são pendências quantitativas. Outbox não despacha nem retenta execução PowerShell.

## 7. Autenticação, autorização e segurança

- Bind `127.0.0.1` exclusivo, falha de startup para endereço diferente; nenhuma exposição remota implícita.
- Principais/canais separados: VS Code token de instalação/cliente; Browser Bridge credencial limitada; Codex Adapter service credential para Backend; Backend Core credential para Agent. Credenciais não são intercambiáveis nem concedem privilégios implícitos.
- Header Authorization para APIs; comparar segredo em tempo seguro conforme runtime; rotação/revogação invalida sessão ativa e novas conexões; valor de segredo nunca aparece em URL, prompt, erro, log ou evento.
- Authorize por principal, ação, resource ID e workspace. Global admin não é pressuposto; política server-side e deny-by-default. UI não pode sobrescrever `DENY`.
- WebSocket valida autenticação, `Origin`, Host, escopo e revogação no handshake; expira/fecha sessões após revogação. Browser Bridge não recebe token genérico do backend.
- CSRF: preferir bearer header não ambientado; rejeitar origins não allowlisted e content types inesperados; se qualquer cookie for necessário, require anti-CSRF token/SameSite policy escolhida em Tasks e testes negativos.
- Path defense: aceitar ID, nunca path arbitrário; mapear IDs a relativo gerado; canonicalizar raiz e alvo, verificar containment, symlink/reparse behavior imediatamente antes de I/O e planejar defesa TOCTOU. Path root canonicalization/case semantics no Windows precisam de ensaio.
- SQL só parametrizado via repositories/ORM; jamais concatenar filtro do usuário. JSONB validado por schema do domínio; limite de nesting/tamanho.
- Segredos usam provider de SO (DPAPI ou Credential Manager ainda não selecionado); configuração guarda referência. Escolha/provisionamento/ACL é ponto de decisão humana antes de credenciais reais.
- Rate limit, request size, timeouts, WebSocket count e quotas usam limites explícitos antes de implantação. Sem telemetria remota por padrão.
- Auth/authorization failure, regra desconhecida, stale approval, parameter hash mismatch, mismatch de workspace ou capacidade Codex incompatível falham fechados e geram auditoria sanitizada.
- Execution Agent valida identidade do Backend, envelope, assinatura/credencial, operation ID, workspace, executável/args, validade e hash. Backend não executa `ProcessBuilder`, PowerShell nem shell; Adapter não tem credencial de execução.

Threat cases obrigatórios em testes: credential missing/invalid/revoked; cross-workspace read/write; origin/CSRF/WebSocket; replay; idempotency-key collision; approval race; hash mutation; path traversal; symlink/reparse escape; SQL injection; oversized/deep JSON; secret in logs/errors; Agent auth mismatch; App Server unsupported execution response.

## 8. Consistência PostgreSQL e filesystem

### 8.1 Escolha proposta

Persistir **todo conteúdo durável de prompt** como Markdown em filesystem privado gerenciado; banco guarda metadata, hash SHA-256, byte count, status e path relativo gerado pelo Backend. Conteúdo pequeno pode ser recebido como JSON limitado; o serviço também aceita streaming multipart para corpos maiores, sujeito a quota. Isso mantém o banco sem corpo integral e aplica um único fluxo seguro de persistência, mantendo compatibilidade com ADR-009. Limiar/modo de API exato depende de medição e limite máximo.

### 8.2 Sequência planejada (sem atomicidade DB/FS presumida)

1. Validar identidade, workspace, formato e quota; gerar prompt UUID e path interno, nunca confiar em nome/path de origem.
2. Criar metadata `prompts` com `content_integrity=PENDING_WRITE`, sem tornar prompt elegível para Task/Codex.
3. Gravar stream em staging privado no mesmo volume/filesystem do destino, com limite de bytes, contagem e SHA-256 incremental; flush/close controlado. Staging não é visível ao leitor/worker.
4. Confirmar que escrita fechou sem erro e que hash/tamanho batem com valor calculado; atomic rename para path final no mesmo volume, sem sobrescrever destino existente.
5. Atualizar metadata para `AVAILABLE`, gravar audit event e outbox quando pertinente em uma transação PostgreSQL. Somente após esse commit responde prompt pronto.
6. Em falha em qualquer fase, não encaminhar conteúdo; manter estado incompleto/ausente, registrar diagnóstico e deixar reconciliação segura. Não apagar metadata/audit para simular rollback.

### 8.3 Reconciliação e estados

Reconciliador executa antes de aceitar processamento após startup e em varredura periódica com limite de custo. Intervalo/quota dependem de carga. `content_integrity` descreve exclusivamente conteúdo de Prompt já registrado no PostgreSQL, com valores definidos em §4.2.1. `ORPHANED` não é valor da coluna nem estado de `prompts`: é ocorrência operacional de arquivo encontrado sem registro de metadata correspondente. Não se cria linha Prompt artificial nem tabela adicional; a ocorrência é auditada sem vínculo a workspace/task/prompt, usando ID opaco de reconciliação e metadata técnica mínima. Comportamento do Plan:

| Ocorrência | Ação planejada |
|---|---|
| Staging parcial ou arquivo final sem metadata válida | Registrar ocorrência `ORPHANED` em auditoria como observação filesystem sem workspace/task/prompt associado; isolar/quarentenar usando identificador opaco de reconciliação, nunca processar; remoção somente após janela/ACL e evento de limpeza definidos. Não inferir identidade, workspace, autorização ou conteúdo esperado por nome, caminho de origem ou leitura do conteúdo. |
| Metadata `PENDING_WRITE` + staging íntegro | Validar SHA-256/tamanho e completar rename/commit para `AVAILABLE`; caso contrário marcar `WRITE_INCOMPLETE`. |
| Metadata `PENDING_WRITE` + final file íntegro | Verificar referência/hash e confirmar `AVAILABLE`; se não coincidir, `HASH_MISMATCH`. |
| Metadata existente + nenhum arquivo/staging | `MISSING`; bloquear leitura/dispatch, preservar registro. Recuperação somente de backup/cópia cuja hash confira. |
| Arquivo parcialmente escrito/inacessível | `WRITE_INCOMPLETE` ou `MISSING`, sem leitura; tentativas controladas e sem marcar disponível. |
| Arquivo alterado externamente/hash diferente | `HASH_MISMATCH`; bloquear processamento e preservar evidência; correção como nova revisão/prompt explicitamente validada, sem atualizar hash silenciosamente. |
| Path nulo, absoluto indevido, fora da raiz, traversal, reparse/symlink escape ou tipo incorreto | `INVALID_REFERENCE`; não abrir/resolver fallback; auditar identificadores e exigir correção autorizada. |

Arquivo órfão é uma observação de reconciliação fora dos estados persistidos de Prompt; auditoria registra `reconciliation_id` opaco, instante e local/identificador técnico gerenciado, sem preencher `workspace_id`, `task_id`, `prompt_id` ou autorização. Não abrir, interpretar, hashear nem associar o arquivo por filename, caminho original ou conteúdo. A quarentena usa local privado isolado e identidade gerada pelo serviço; eventual associação exige procedimento humano explícito com evidência independente, nunca heurística do nome/conteúdo.

Staging temporário e final ficam sob ACL restrita ao processo e fora de diretório de workspace executável público. Resolução de path sempre parte de root configurada, normaliza, verifica containment e tipo, sem seguir reparse point fora da policy. Nome arquivo usa UUID sem conteúdo sensível. Nenhum conteúdo é executado como script.

### 8.4 Compensação/outbox e limites

Não há transação distribuída nem compensação que apague evidência. A compensação lógica é manter prompt inelegível, marcar estado de integridade, auditar e reconciliar; ocorrência `ORPHANED` de arquivo sem registro é auditada separadamente e não altera estados de Prompt; limpeza física segue retenção futura. `event_outbox` é adotada para notificação recuperável com tentativas limitadas, deduplicação por `event_id` e dead-letter (transação de domínio + evento no mesmo PostgreSQL). **Nunca usar a Outbox para retry ou encaminhamento de execução PowerShell.** Despacho ao Agent é uma única tentativa após persistência e consumo da autorização; timeout após possível entrega vira `INDETERMINATE`, nunca replay cego. Uma tabela extra `event_outbox` é justificada por confiabilidade de notificações e snapshot; outra outbox de execução é proibida por este plano.

## 9. Migrations e evolução do modelo

(Estratégia normativa proposta está em §5; esta seção define gate e ordem.) Migration base cria schema e oito entidades na ordem FK: workspaces; agent_settings; prompts; tasks; codex_threads; approvals; execution_runs; audit_events; depois constraints/indexes quando necessário. `event_outbox` é tabela técnica adicional criada na mesma fase inicial por causa de entrega durável de evento. Seeds apenas para dados imutáveis e sem segredo; allowlist não é semeada permissivamente.

Antes de startup produtivo, migration valida compatibilidade; falha deixa readiness false e preserva dados. Migration aplicada não é editada; nova migration forward corrige. Mudanças destrutivas exigem expansão/contração em etapas compatíveis (add nullable/default-safe → backfill controlado → deploy compatível → constraint/remoção posterior), backup testado e validação de janela. Não prometer downgrade automático; restore requer procedimento aprovado. Nenhum schema, seed ou migration é criado neste Plan.

## 10. Estratégia de testes para Implement futura

| Camada | Cobertura planejada | Evidência de saída futura |
|---|---|---|
| Domínio/unitário | Matriz completa de Task/Approval/Run; invariantes, expiração, estados terminais, policy classification, retry. | Cobertura de transições permitidas e proibidas, resultado reproduzível sem I/O. |
| Application/service | Sequenciamento de use cases, auth context, transação, idempotência, cancelamento, error mapping. | Fluxos positivos/negativos sem chamar rede real. |
| Repository/PostgreSQL | constraints, FK, índices/queries críticas, rollback transacional, locks/optimistic version e consumo único concorrente. | Testes com PostgreSQL real isolado/descartável, schema Flyway migrado e validate. |
| API | DTO validation, HTTP statuses, Problem Details, cursors, idempotency, resource scoping. | Contratos verificados e nenhum campo server-owned aceito do cliente. |
| Segurança | principal por canal, workspace isolation, CSRF/origin, revocation, replay, path/symlink, injection, log redaction. | Testes negativos com evidência de operação bloqueada e evento auditado. |
| Prompt FS | conteúdo stream grande/pequeno, corte de escrita, crash em cada ponto, arquivo ausente/modificado/orphan, referência inválida, hash. | Reconciliação determinística; nenhum estado inválido é encaminhado. |
| Integração/contract | Adapter Backend, Backend Agent, VS Code e Browser Bridge com contratos versionados/stubs. | Pact-like/schema contract ou teste HTTP/WS equivalente; protocolo real só se validado/autorizado. |
| Concorrência | decisões simultâneas, approval consumption, same idempotency key, task state race, events duplicate/gap. | No máximo um run/approval e ausência de dispatch repetido inseguro. |
| Observability | correlation propagation, safe logs, metric cardinality, failure diagnosis. | Sem token/prompt sensível em logs; correlation reconstitui operação. |
| Resiliência | DB unavailable, Agent timeout, process restart, migration mismatch, shutdown com run ativo. | Estados `INDETERMINATE`/readiness/shutdown coerentes; sem retry de side effect ambíguo. |

Testes unitários usam fake ports; testes de integração não dependem de Codex/Agent produtivos. Testes reais de integração são opt-in e isolados. Testar migrations sempre de schema vazio e, em cenários apropriados, de versão anterior com dados sintéticos. Não executar nenhum teste nem instalar ferramenta nesta fase Plan.

## 11. Observabilidade, falhas e operação

- Logs estruturados locais com UTC, level, service/component, trace/correlation ID, actor, resource IDs, operation ID, state transition, outcome/duration e código seguro. Redact allowlist; não logar request body completo, token, args contendo segredo, Markdown ou stdout/stderr integral.
- Métricas de domínio: taxa/duração por operação, tasks por estado, approvals pendentes/expiradas, runs por estado, dispatches ambíguos, prompts em reconciliação, conexões/erros de canal, migration/startup readiness. Labels não incluem usuário, path, prompt, token ou ID de alta cardinalidade.
- Health: liveness prova processo; readiness exige loopback configurado, PostgreSQL/schema válido e directories ACL/integrity prontos. Diagnóstico público é sanitizado; detalhado apenas principal local autorizado.
- Timeouts de rede/DB e máximo de corpo devem ser explicitados em implementação com teste; timeout nunca converte pedido em aprovado ou falha confirmada automaticamente.
- Retry automático permitido somente para leitura/idempotente e entrega de notificações Outbox após falhas transitórias, com `attempt_count`, `max_attempts` e backoff limitado; após falha definitiva ou limite, registrar `DEAD_LETTER` e depender de snapshot REST/diagnóstico. Nunca usar Outbox como retry de execução PowerShell, nem repetir operação com entrega/efeito desconhecido.
- Cancelamento propaga intenção e registra `CANCEL_REQUESTED`; status `CANCELLED` só após confirmação. Persistir run/task `INDETERMINATE` após shutdown/crash com efeito possível.
- Sem telemetria externa por padrão. Retenção de logs, rotações, ACL e exportação local exigem decisão de operação e minimização.

## 12. Sequência de implementação futura (plano, não Tasks)

| Ordem/bloco | Dependências | Resultado esperado e critério de conclusão | Riscos/gate |
|---|---|---|---|
| P0 — decisões e ambiente local | Autorizações de Tasks/Implement; confirmar group/package, PostgreSQL distribution, secret store, quotas e suporte Windows. | Decisões operacionais aprovadas, ambiente de dev/test isolado e threat model refinado. | Não acessar rede/credenciais reais; não abrir listener fora loopback. |
| P1 — bootstrap, migrations e configuração | P0; toolchain aprovada. | App inicia em perfil seguro; Flyway schema base migra/valida; readiness fail-closed; nenhuma feature aceita sem auth. | Migração destrutiva/config secret leakage. |
| P2 — API/security foundation + workspace/settings | P1. | Auth por canal, error envelope, audit base, Workspace CRUD/inativação e settings não secretos cobertos por testes. | Cross-workspace, CSRF, segredo em logs. |
| P3 — prompt store/reconciliation | P2; filesystem raiz/ACL definidos. | Stream->staging->hash->rename->AVAILABLE; recovery matrix coberta; arquivo nunca usado por path externo. | Falha DB/FS e alteração externa. |
| P4 — task lifecycle, audit e events/outbox | P2–P3. | Máquina de estado Task, retries, timeline/correlation, outbox WebSocket e reconexão snapshot cobertos. | Evento duplicado/lost, estados inconsistentes. |
| P5 — policy/approval e execution-run ledger | P4; policy catalog, auth humanos e contrato Agent decididos. | Approval consume-once concorrente, DENY/default block, registro do run e audit proven. Ainda sem execução PowerShell se Agent protocol não foi validado. | Replay e corrida de dispatch. |
| P6 — integrações de Codex Adapter/VS Code/Browser | P4–P5; contratos consumidores aprovados; versão/capacidades Codex validadas. | Contract tests e fluxo de prompt/eventos/aprovação; execução Codex bloqueada se mediação bypass-safe não demonstrada. | Capabilities/version drift, credential scope. |
| P7 — hardening/operation readiness | P1–P6. | Testes de concorrência/segurança/falha/shutdown; restore/reconciliation exercise; docs operacionais; aceite humano antes de release. | Backup, retenção, Windows ACL, performance. |

Esses blocos organizam dependências e não são tasks executáveis. A fase Tasks deve decompô-los em itens aprováveis somente depois da aprovação humana do Plan e autorização independente registrada.

## 13. Dependências, riscos e decisões pendentes

### Dependências

- Java 21 e Spring Boot com versão compatível a selecionar durante Implement/Tasks, sem número fixado neste Plan.
- PostgreSQL local compatível; versão, instalação, lifecycle e backup não decididos.
- Flyway escolhido em princípio; edição/licença e integração Maven/version catalog a confirmar antes de dependency change.
- filesystem privado e ACL Windows; armazenamento protegido de token/credenciais.
- Contratos com Codex Adapter e Execution Agent. Nenhuma versão/capacidade do Codex presumida.

### Riscos

1. App Server não permite retorno de approval/execução mediada sem bypass: bloquear execution mode e levar alternativa a decisão humana.
2. Backend crash entre aprovação consumida/DB commit e chamada Agent pode deixar run sem dispatch ou ambíguo; reconcile manually/with verified Agent query, never auto replay.
3. FS e DB podem divergir por crash, antivírus, edição externa ou falta de espaço; somente prompt AVAILABLE/hash-valid é processável.
4. Windows case-folding/reparse/TOCTOU pode divergir de path normalization simples; validar em host real e manter fail-closed.
5. Event outbox pode acumular; definir quota/cleanup preservando eventos pendentes e recuperação snapshot.
6. Dados de prompt/saída podem conter segredos; conteúdo não vai para logs nem JSONB/auditoria integral.
7. Escolha de Flyway edition ou Spring dependencies pode impor licença/compatibilidade; validar antes de instalar e sem inventar versão alvo.
8. Sem política de retenção/backup, auditoria e filesystem podem crescer sem limite; bloquear implantação ampla até política aprovada.

### Decisões técnicas propostas neste Plan

- Monólito modular Spring Boot; feature packages com domain/application/inbound/outbound adapters.
- PostgreSQL é fonte de estado; UUID, UTC, FK RESTRICT, VARCHAR + CHECK para estados, migrations forward-only.
- Flyway para migration versionada SQL, sem editar migration aplicada e sem downgrade automático.
- Todo prompt durável em Markdown no FS, SHA-256 e metadata no DB; staging same-volume + rename, reconciliation, `content_integrity` fail-closed.
- Event outbox transactional para eventos recuperáveis; não usar retry de outbox para execução PowerShell.
- Lock/conditional state update e unique constraints para aprovação de uso único; Approval consumida + Run criado antes de dispatch.
- REST versionada; Problem Details; cursor pagination; WebSocket autenticado com Origin, no token URL; REST snapshot após reconnect.
- Sem telemetria remota; health/readiness local e logs redacted.

### Pendências para decisão humana/Tasks

1. Confirmar package/group ID, JDK distribution e versions of Spring Boot/PostgreSQL/Flyway compatíveis no momento da implementação.
2. Escolher Credential Manager versus DPAPI e identidade/credencial do Backend→Agent; T-01 exige segredo fora do repositório.
3. Aprovar provisionamento/rotação/revogação, scopes por cliente e processo local de reautorização.
4. Definir limites de prompt, corpo REST, workspace count, logs, outbox e saída do Executor.
5. Windows path canonicalization, case sensitivity, symlink/reparse/TOCTOU e ACL operacional devem ser demonstrados por testes em Windows.
6. Confirmar estabilidade/namespace externo de thread ID e contratos de query/reconcile do App Server/Agent; bloqueio se desconhecido.
7. Decidir retenção/expurgo/auditoria, backup/restore, encryption at rest, recovery objectives e política de conteúdo sensível.
8. Validar se Flyway edição disponível/licença atende; se não, decisão humana sobre alternativa antes de instalar.
9. Fechar quotas/rate limits, CORS/Origin allowlist e WebSocket auth para cada consumidor.
10. Definir quando consentimento humano é solicitado para side effects além de PowerShell, sem ampliar ALLOWLIST automaticamente.

## 14. Critérios documentais de aceite do Plan

Critérios verificáveis por inspeção deste `plan.md`; não indicam comportamento implementado:

| ID | Critério documental |
|---|---|
| T02-P-001 | Arquitetura modular, camadas, pacotes, injeção, ports/adapters e limites externos estão descritos sem violar ADR-001–009. |
| T02-P-002 | As entidades têm colunas/tipos propostos, domínios de estado/constraints NOT NULL/CHECK, FKs coerentes de workspace/task/approval/run, hashes de autorização obrigatórios, correspondência de operação/hash, índices, consultas e regras de exclusão/concorrência. |
| T02-P-003 | Matrizes Task/Approval/Run, concorrência, consumo único, recuperação por crash e reconciliação sem retry ambíguo têm tratamento planejado fail-closed. |
| T02-P-004 | Flyway/naming/bootstrap/validation/versionamento/forward-fix e ausência de migrations nesta fase estão descritos. |
| T02-P-005 | REST, DTO, validação, status/error, idempotência, paginação/versionamento estão especificados como proposta. |
| T02-P-006 | WebSocket, autenticação/origin, eventos, reconnect/snapshot e outbox têm fluxo definido sem credencial em URL; estados, falhas transitórias/terminais, retry finito, backoff, dead-letter e deduplicação por `event_id` estão definidos sem retry de execução. |
| T02-P-007 | Consistência PostgreSQL/filesystem cobre staging, SHA-256, interruption, missing/mismatch/invalid reference, semântica HTTP e recovery; arquivo sem registro é ocorrência operacional `ORPHANED` sem associação heurística; só conteúdo `AVAILABLE` é elegível. |
| T02-P-008 | Segurança preserva loopback, auth por canal, credenciais separadas, deny-by-default, fluxos ALLOWLIST/REQUIRE_APPROVAL/DENY, proteção append-only de auditoria e execução somente via Backend autenticado→Agent→Executor. |
| T02-P-009 | Estratégia de testes cobre domínios, DB, API, security, concorrência, contratos e reconciliação sem executar testes agora. |
| T02-P-010 | Observabilidade, readiness, falhas, timeouts, cancelamento, indeterminate e shutdown/drain estão planejados. |
| T02-P-011 | Sequência futura mostra dependências, resultados, riscos e gates sem criar arquivo/tasks executáveis. |
| T02-P-012 | Decisões propostas e pendências humanas/validação futura estão separadas; nenhuma versão/capacidade Codex é inventada. |
| T02-P-013 | Rastreabilidade FR/NFR com seções/entregáveis do plano permite localizar como cada requisito será tratado. |

### Rastreabilidade FR/NFR para o Plan

| Requisitos | Seções/partes deste Plan |
|---|---|
| FR-201 / FR-208 | §§3, 4.2, 6.2, 7, 10 |
| FR-202 | §§4.2, 4.4, 6.2, 8, 10 |
| FR-203 | §§3.3, 4.2–4.4, 6.2, 10–12 |
| FR-204 | §§3.2, 4.2, 6.2, 7, 10, 13 |
| FR-205 | §§3.3, 4.2–4.3, 6.2, 7, 10, 12 |
| FR-206 | §§3.2–3.3, 4.2–4.4, 6.2, 7–8, 10–12 |
| FR-207 | §§3.2–3.3, 4.2–4.4, 6.4, 10–11 |
| FR-209 | §§3.2, 6, 7, 10 |
| NFR-201–202 | §§3.4, 6, 7, 10–11 |
| NFR-203–204 | §§3.3–3.4, 4.3, 5, 8–11 |
| NFR-205–206 | §§3.3, 4.2–4.4, 6, 11 |
| NFR-207 | §10 |
| NFR-208 | §§2, 3.2, 6, 10, 13 |

## 15. Estado SDD e limites de avanço

T-01 permanece `COMPLETED — APPROVED`. A fase Specify da T-02 foi aprovada pelo usuário em 08/12/2026 e a autorização independente para Plan foi concedida na mesma data. T-02 Plan está `IN PROGRESS — PLAN` e este documento aguarda avaliação humana; sua redação não representa aprovação do Plan. Tasks e Implement continuam `NOT STARTED` e sem autorização. A próxima transição exige aprovação explícita do Plan e autorização independente para Tasks registrada no ledger canônico `specs/T-01-architecture/validation.md`.
