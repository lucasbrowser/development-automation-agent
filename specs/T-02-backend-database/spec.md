# SDD T-02 — Especificação: Backend e Banco de Dados

**Identificador:** T-02  
**Área:** Backend Core e persistência  
**Arquitetura de referência:** T-01 APPROVED  
**T-01:** COMPLETED — APPROVED  
**T-02 Specify:** APPROVED
**T-02 Plan:** IN PROGRESS — PLAN
**Tasks:** NOT STARTED  
**Implement:** NOT STARTED

## 1. Contexto e objetivo

Esta fase Specify define os requisitos do Backend Core Java 21/Spring Boot e sua camada de persistência PostgreSQL para o Development Automation Agent. O Backend Core é a autoridade de estado e política: recebe solicitações autenticadas dos componentes locais, coordena prompts, workspaces, tarefas, threads, aprovações e execuções mediadas, mantém auditoria e publica estado aos clientes.

A autorização original cobriu somente a produção desta especificação. Specify foi aprovada pelo usuário em 08/12/2026 e uma autorização explícita independente iniciou a fase Plan; Tasks e Implement, instalação de dependências, banco, migrations, endpoints executáveis, serviços e mudanças de infraestrutura continuam não autorizados. Cada transição SDD exige aprovação humana explícita independente registrada no ledger canônico `specs/T-01-architecture/validation.md`.

## 2. Escopo

Documentar módulos e limites; responsabilidades dos domínios; requisitos funcionais e não funcionais; modelo relacional conceitual; contratos REST e eventos; integrações com Codex Adapter, VS Code Extension, Browser Bridge e Execution Agent; segurança; observabilidade, tratamento de erros, consistência, testabilidade e critérios verificáveis.

## 3. Fora de escopo

- Código Java/TypeScript, classes, interfaces ou endpoints implementados.
- Arquivo Maven, dependências, configuração de build ou testes executáveis.
- Banco PostgreSQL, schema físico, migrations, dados ou Docker.
- WebSocket funcional ou integração real com qualquer componente.
- Catálogo definitivo de operações PowerShell ou política allowlist completa.
- Decisões arquiteturais que alterem ADR-001 a ADR-009.
- Fases Plan, Tasks, Implement, Validate e Close da T-02.

## 4. Referências normativas e restrições

T-01 e ADR-001 a ADR-009 são a fonte normativa para arquitetura híbrida local; Backend Java 21/Spring Boot; adaptadores TypeScript; Codex App Server via JSON-RPC sobre stdio controlado pelo Adapter; PostgreSQL e arquivos Markdown para prompts extensos; backend em `127.0.0.1`; autenticação por canal; deny-by-default; aprovações por operação; e execução PowerShell exclusivamente pelo PowerShell Executor, chamado pelo Backend Core autenticado. O Backend não executa comandos.

Compatibilidade efetiva do Codex CLI/App Server permanece pendente de validação. Nenhum método, capacidade, semântica, versão ou thread assumida da extensão oficial pode ser tratado como garantido. Se não houver mediação sem bypass, o modo de execução afetado fica bloqueado e requer decisão humana.

## 5. Requisitos funcionais

### FR-201 — Workspaces

O Backend deve registrar workspaces com identificador estável, rótulo, raiz canonicalizada, estado ativo/inativo e timestamps. Deve validar acesso e contenção da raiz, impedir traversal e rejeitar trabalhos novos para workspace inativo. Desativar preserva referências históricas; remoção física e efeitos sobre dados dependem de política de retenção ainda pendente.

### FR-202 — Prompts

O Backend deve aceitar prompts de origens explicitamente autenticadas, registrar workspace, origem, hash, tamanho, estado e timestamps, e associar cada prompt a zero ou mais tentativas/task conforme retry explícito. Conteúdo pequeno pode trafegar no pedido autenticado; conteúdo grande usa Markdown em diretórios gerenciados com nome gerado pelo serviço, referência no banco, canonicalização, contenção na raiz e reconciliação de falha parcial.

O limiar entre envio direto e arquivo, limites de tamanho, charset, normalização, classificação de sensibilidade e retenção são pendências para Plan. Nunca confiar em caminho ou nome fornecido pelo prompt. Não registrar conteúdo integral em logs.

### FR-203 — Orquestração de tarefas

O Backend deve criar tarefas vinculadas a workspace e prompt, controlar transições válidas e persistir estado antes de notificar clientes. Estados conceituais: `QUEUED`, `RUNNING`, `WAITING_APPROVAL`, `COMPLETED`, `FAILED`, `CANCELLED` e `INDETERMINATE` quando não for possível reconciliar o resultado de uma execução interrompida. Deve suportar cancelamento rastreável, idempotência/deduplicação e recuperação por consulta após desconexão; não repetir automaticamente operação não idempotente.

#### Transições conceituais de Task

| Estado atual | Próximo estado permitido | Condição conceitual |
|---|---|---|
| `QUEUED` | `RUNNING` | Pré-condições verificadas e início aceito pelo orquestrador. |
| `QUEUED` | `CANCELLED` | Cancelamento confirmado antes de qualquer execução externa. |
| `QUEUED` | `FAILED` | Falha terminal antes de iniciar, incluindo dependência incompatível ou solicitação inválida. |
| `RUNNING` | `WAITING_APPROVAL` | Uma operação requer decisão humana; operação permanece bloqueada enquanto aguarda. |
| `RUNNING` | `COMPLETED` | Turno/tarefa terminou e não há operação ou efeito pendente. |
| `RUNNING` | `FAILED` | Falha terminal conhecida, sem resultado externo ambíguo pendente. |
| `RUNNING` | `CANCELLED` | Cancelamento concluído e ausência de operação ativa ou efeito incerto confirmada. |
| `RUNNING` | `INDETERMINATE` | Processo/canal caiu ou houve timeout após possível efeito externo, sem confirmação conclusiva. |
| `WAITING_APPROVAL` | `RUNNING` | Decisão e política vigentes permitem prosseguir, e essa decisão foi comunicada ao fluxo Codex por capacidade validada. A aprovação não executa. |
| `WAITING_APPROVAL` | `FAILED` | Operação negada/expirada/inválida encerra o trabalho por regra do fluxo, ou dependência/protocolo impede continuar com segurança. A operação recusada nunca é encaminhada ao Executor. |
| `WAITING_APPROVAL` | `CANCELLED` | Task cancelada antes de autorização/execução, com cancelamento confirmado. |
| `WAITING_APPROVAL` | `INDETERMINATE` | Perda de estado/resultado externo impede saber se houve ação após uma decisão/encaminhamento. |
| `INDETERMINATE` | `COMPLETED` | Reconciliação confirma conclusão integral e ausência de efeitos pendentes. |
| `INDETERMINATE` | `FAILED` | Reconciliação confirma falha terminal e resultado conhecido, sem ação ainda em curso. |
| `INDETERMINATE` | `CANCELLED` | Somente após confirmação de que execução/efeitos cessaram e o cancelamento foi concluído. |

`COMPLETED`, `FAILED` e `CANCELLED` são terminais; nenhuma transição posterior é permitida. Transições não listadas são proibidas, rejeitadas e auditadas. Permanecer em `INDETERMINATE` é válido enquanto não houver evidência suficiente: timeout ou indisponibilidade não equivalem a falha nem a cancelamento. Reconciliação usa evidências do Adapter/Agent quando disponíveis e não presume capacidade de consulta ainda não validada. Se o resultado não puder ser provado, requer decisão humana e não retoma a execução.

Retry é nova Task, com novo ID/idempotency key e vínculo explícito `retry_of_task_id` à tentativa anterior, mantendo prompts e histórico. Repetição exige solicitação explícita, nova avaliação de política e nova aprovação específica quando aplicável; aprovação anterior não se transfere. Uma Task `INDETERMINATE` não é reaberta nem reenfileirada automaticamente. Deduplicação de requisição idêntica impede criação acidental de duplicatas, mas não é autorização para repetir efeito externo. Cancelar Task em `WAITING_APPROVAL` invalida aprovações ainda não consumidas; cancelamento durante despacho não declara a operação cancelada até confirmação do Agent/Executor.

### FR-204 — Threads Codex

O Backend mantém metadados e associação das threads controladas pelo Codex Adapter, incluindo ID externo, task, estado, timestamps e versão/protocolo observados. Criação, turnos, notificações, interrupção e encerramento são operados pelo Adapter conforme capacidades validadas do App Server. Não presumir importação/adoção de threads da extensão oficial. Incompatibilidade bloqueia novas tarefas.

Cada registro `codex_threads` pertence exclusivamente a uma Task durante todo o seu ciclo de vida. Uma thread não pode ser reutilizada, transferida ou associada a outra Task; se uma tarefa precisar de novo contexto/thread, cria-se outro registro associado à mesma Task, quando suportado. A associação histórica permanece mesmo após encerramento ou falha, sem apagar nem reatribuir o ID externo. Falha/encerramento da thread deve ser refletido no registro e correlacionado à Task; não prova por si só o sucesso ou fracasso de efeitos externos, podendo exigir `INDETERMINATE`. IDs externos duplicados ou com escopo ambíguo bloqueiam a associação e são auditados. Unicidade e escopo exatos do ID dependem do protocolo real e serão definidos após validação, sem presumir comportamento do App Server.

### FR-205 — Aprovações

O Policy Engine classifica operação como `ALLOWLIST`, `REQUIRE_APPROVAL` ou `DENY`; classificação ausente, desconhecida, erro ou inconsistência nega. `ALLOWLIST` permite somente o escopo delimitado pela regra. `REQUIRE_APPROVAL` exige decisão humana por operação. `DENY` não pode ser sobrescrito pela UI.

Uma solicitação de aprovação deve vincular operation ID, task, workspace, solicitante, parâmetros efetivos normalizados/hash, decisão, decisor, validade e uso. A decisão humana, uma vez registrada, é imutável; o estado da autorização segue o ciclo abaixo e só pode ser consumido uma vez. Qualquer alteração, expiração, duplicidade ou retry exige nova avaliação/decisão. Aprovar autoriza prosseguir, não executa. Apenas Backend Core encaminha a operação estruturada ao Execution Agent autenticado; o Executor revalida autorização e parâmetros.

#### Estados e ciclo de vida conceitual de Approval

| Estado | Significado e transições |
|---|---|
| `PENDING` | Solicitação `REQUIRE_APPROVAL` aguardando uma decisão humana. Pode ir a `APPROVED`, `REJECTED`, `EXPIRED` ou `INVALIDATED`; não autoriza execução. |
| `APPROVED` | Decisão humana positiva registrada para os parâmetros exatos, dentro da validade. É autorização ainda não consumida; pode ir a `CONSUMED`, `EXPIRED` ou `INVALIDATED`. |
| `REJECTED` | Decisão negativa registrada. Terminal; nunca pode ser reaberta ou usada para encaminhamento. |
| `EXPIRED` | Validade venceu antes do consumo. Terminal; não pode ser renovada/reutilizada. |
| `INVALIDATED` | Política, contexto, parâmetros, workspace, task ou vínculo mudaram, ou a solicitação foi cancelada. Terminal; nova operação exige nova avaliação/solicitação. |
| `CONSUMED` | A autorização foi reivindicada uma única vez para um único despacho/run. Terminal mesmo se o resultado do despacho for desconhecido. |

A decisão `APPROVED` representa consentimento para prosseguir; `CONSUMED` registra o uso da autorização ao iniciar um único despacho, não sucesso nem conclusão da execução. Validade é conferida ao decidir e imediatamente antes de consumir/encaminhar. Ao vencer, uma solicitação ainda `PENDING` ou `APPROVED` torna-se `EXPIRED`; uma decisão `REJECTED`, `EXPIRED`, `INVALIDATED` ou `CONSUMED` não pode voltar a `PENDING`/`APPROVED`.

Consumo deve ser indivisível no nível de requisito: solicitações concorrentes para a mesma Approval/operation disputam um único uso; exatamente uma pode obter a autorização para criar/despachar seu run. As demais são recusadas como replay/conflito, não criam despacho e geram evento de auditoria. A associação compara operation ID, task/workspace, identidade/escopo e hash da representação canônica dos parâmetros efetivos, além da validade e versão/regra de política aplicável. Qualquer diferença ou alteração após a decisão invalida a Approval; não se “atualiza” a aprovação existente.

O Backend registra/consome a aprovação antes de iniciar a chamada externa ao Agent para que falhas e concorrência não permitam replay. Se o envio falhar comprovadamente antes do despacho, se o Agent rejeitar, ou se a resposta se perder após possível recebimento, a aprovação continua `CONSUMED`; o run registra falha conhecida ou `INDETERMINATE` conforme a evidência. Não reenviar usando a mesma Approval. Uma nova tentativa exige reconciliação do run anterior, nova operation ID quando representar nova operação, nova avaliação de política e nova aprovação humana se exigida. O Agent/Executor continua revalidando autorização e parâmetros; detalhes de confirmação, idempotência e reconciliação entre serviços são pendentes para Plan. Nenhuma dessas transições faz a Approval executar comando.

### FR-206 — Execuções

O Backend deve criar e acompanhar registros de execução para operações autorizadas enviadas ao Execution Agent, com operation ID, workspace, executável/argumentos estruturados, limites, referências a aprovação/regra, início/fim, resultado, exit code/timeout/cancelamento e referência protegida de saída. Não compor shell livre nem executar PowerShell no Backend. Falha ou perda de resposta pode resultar em estado indeterminado que exige reconciliação, sem retry automático inseguro.

Estados conceituais do run: `DISPATCH_PENDING`, `DISPATCHED`, `RUNNING`, `SUCCEEDED`, `FAILED`, `CANCEL_REQUESTED`, `CANCELLED` e `INDETERMINATE`. A progressão para `DISPATCHED`/`RUNNING` requer evidência de aceite/início pelo Agent; resposta perdida após possível envio leva a `INDETERMINATE`. `CANCEL_REQUESTED` não significa `CANCELLED`; só confirmação de cessação permite o estado terminal. `SUCCEEDED`, `FAILED` e `CANCELLED` são terminais. Corrigir ou repetir uma operação cria novo run e nova autorização quando exigida; nunca reabrir/reutilizar uma aprovação consumida. Protocolo de confirmação e reconciliação do Agent permanece pendente de Plan/validação de integração.

### FR-207 — Auditoria

Registrar eventos de segurança e domínio relevantes: autenticação/revogação, mudanças de estado, solicitações, avaliação de política, decisão humana, encaminhamento, resultado de execução, erros de integração e alterações de configuração. Evento inclui ator/componente, ação, objeto, horário UTC, correlation ID, resultado e dados minimizados. Segredos e conteúdo integral sensível são excluídos. Auditoria deve ser append-oriented e não alterável por clientes comuns; retenção, integridade criptográfica e exportação são decisões pendentes.

Para cada operação, os eventos correlacionados devem permitir reconstruir, em ordem temporal, a solicitação de origem (IDs de prompt/task/thread e origem autenticada; conteúdo sensível não precisa ser copiado), operation ID, workspace, identidade solicitante, regra/versão avaliada, classificação (`ALLOWLIST`, `REQUIRE_APPROVAL`, `DENY` ou desconhecida), hash dos parâmetros efetivos avaliados, decisão humana/ator/horário quando houver, validade/consumo, tentativa de encaminhamento ao Agent, reconhecimento ou incerteza do despacho e resultado final do Executor (incluindo falha/timeout/exit code e referência protegida à saída). `correlation_id` é propagado entre componentes e cada tentativa de despacho tem identificador próprio; ausência de confirmação deve ser registrada como desconhecida, não presumida como sucesso/falha.

Imutabilidade lógica exige que eventos confirmados não sejam editados nem removidos por operações normais do domínio; correções são novos eventos que referenciam o evento corrigido. Leitura/exportação é restrita a clientes autorizados e registrada; clientes não podem alterar nem apagar trilha. Logs operacionais e payloads de auditoria aplicam minimização e nunca armazenam credenciais ou prompt/saída integral por padrão. Modelo de permissões administrativas, retenção/expurgo, backup, detecção de adulteração e integridade criptográfica permanecem decisões para Plan.

### FR-208 — Configurações

Gerenciar configurações não secretas por instalação, com validação, origem e timestamps. Segredos são apenas referenciados no banco/configuração; ficam em armazenamento protegido do SO ou mecanismo aprovado, nunca em claro em `agent_settings`. Alterações que afetam segurança exigem auditoria e não podem relaxar bind loopback, autenticação, política ou mediação.

### FR-209 — Integrações

O Backend expõe contratos autenticados e versionados aos clientes locais e integrações. O Codex Adapter tem credencial de serviço limitada para trocar pedidos/estado; isso não concede autorização de execução. Browser Bridge tem credencial própria de escopo limitado e origem validada. Execution Agent aceita identidade do Backend Core, não do Adapter. VS Code recebe estado e submete decisão humana específica; não substitui Policy Engine. Todo canal aplica autorização por operação e workspace.

## 6. Requisitos não funcionais

- **NFR-201 Localidade:** bind exclusivo em `127.0.0.1`; rejeitar exposição remota implícita; IPv6 requer decisão explícita equivalente.
- **NFR-202 Segurança:** least privilege, autenticação por canal, credenciais separadas, deny-by-default, validação de entrada, proteção contra replay, CSRF/origem e path traversal, sem segredos em logs.
- **NFR-203 Integridade:** restrições e transações preservam invariantes; nenhuma execução sem autorização atual correspondente; estado persistido precede notificação.
- **NFR-204 Recuperação:** idempotência onde aplicável, consultas de estado após reconexão, erros normalizados e estado indeterminado em falha não reconciliável; sem repetição automática não segura.
- **NFR-205 Rastreabilidade:** correlation IDs propagados entre API, Adapter, Approval Manager, Agent, persistência e eventos.
- **NFR-206 Observabilidade:** logs estruturados e métricas/diagnósticos úteis sem tokens, credenciais ou conteúdo sensível; política de retenção e redaction deve ser definida em Plan.
- **NFR-207 Testabilidade:** módulos isoláveis por portas/contratos; testes de domínio, integração PostgreSQL, API, segurança, migrações futuras e contratos de adaptadores. Nenhum teste é executado nesta fase Specify.
- **NFR-208 Compatibilidade:** contratos de API/eventos versionados; incompatibilidade do Codex bloqueia tarefas e não ativa fallback permissivo.

### Rastreabilidade requisito–critério

| Requisitos | Critérios documentais |
|---|---|
| FR-201, FR-202 | T02-S-002, T02-S-006, T02-S-011 |
| FR-203, FR-204 | T02-S-002, T02-S-007, T02-S-011 |
| FR-205 | T02-S-003, T02-S-007, T02-S-008, T02-S-011 |
| FR-206 | T02-S-004, T02-S-008, T02-S-009, T02-S-011 |
| FR-207, FR-208 | T02-S-005, T02-S-006, T02-S-011 |
| FR-209 | T02-S-007, T02-S-008, T02-S-011 |
| NFR-201, NFR-202 | T02-S-008, T02-S-010, T02-S-011 |
| NFR-203, NFR-204, NFR-205 | T02-S-004, T02-S-006, T02-S-009, T02-S-011 |
| NFR-206, NFR-207 | T02-S-009, T02-S-010, T02-S-011 |
| NFR-208 | T02-S-007, T02-S-010, T02-S-011 |

## 7. Arquitetura lógica e módulos

Organização lógica proposta, sem fixar ainda estrutura física de pacotes:

| Módulo | Responsabilidade | Limite |
|---|---|---|
| API/Transport | REST, autenticação, validação de envelope, erros e conexão de eventos | Sem regra de domínio ou acesso direto a execução |
| Workspace | Cadastro, canonicalização, autorização e estado dos workspaces | Não concede permissões de SO por si só |
| Prompt | Metadados, conteúdo/referência, estados e encaminhamento solicitado | Arquivo gerenciado; não executa conteúdo |
| Task Orchestration | Ciclo de vida, idempotência, coordenação e correlação | Não implementa protocolo Codex diretamente |
| Codex Integration Port | Contrato backend-adapter para tarefas, threads, eventos e decisões | App Server/stdio é responsabilidade do Codex Adapter |
| Policy & Approval | Avaliação deny-by-default, solicitações e decisões específicas | Não executa nem autoriza operações futuras |
| Execution Port | Submissão e reconciliação de operação estruturada no Agent | Backend é cliente autenticado; sem shell local |
| Audit | Eventos append-oriented, minimização e correlação | Sem segredo ou conteúdo sensível integral |
| Settings | Configuração não secreta e referências a segredos protegidos | Não armazena segredo em claro |
| Persistence | Repositórios, transações, restrições e consultas | Sem regra de negócio duplicada no controller |

Dependências entre módulos devem apontar para o domínio/contratos, sem ciclos; chamadas externas ficam atrás de portas. A divisão concreta de pacotes e estratégia de módulos Spring é pendente para Plan.

## 8. Modelo de dados conceitual

Modelo inicial não definitivo; nomes abaixo representam entidades lógicas, não tabelas criadas. IDs devem ser estáveis e não revelar dados sensíveis. Datas persistidas em UTC. Campos precisos, tipos SQL, chaves e índices físicos serão detalhados em Plan antes de qualquer migration.

| Entidade | Responsabilidade e dados conceituais | Relações e invariantes/ciclo de vida |
|---|---|---|
| `workspaces` | ID, label, raiz canonicalizada, estado, criação/alteração | 1:N prompts e tasks; raiz validada; inativação impede novas tasks, preservando histórico |
| `prompts` | ID, workspace, origem, conteúdo pequeno ou referência gerenciada, hash, tamanho, estado, timestamps | N:1 workspace; 1:N tasks/retries explícitos; arquivo contido na raiz gerenciada; estados incoming/processing/completed/failed |
| `tasks` | ID, workspace, prompt, estado, idempotency key, `retry_of_task_id` opcional, erro resumido, timestamps | N:1 workspace/prompt; 1:N threads, approvals, runs; transições da matriz FR-203; retry é nova Task |
| `codex_threads` | ID interno, task exclusiva, ID externo, versão/protocolo, estado, timestamps | N:1 task sem reatribuição; uma thread não atravessa tasks; ciclo controlado pelo Adapter |
| `approvals` | ID, task, operation ID, hash dos parâmetros, regra/versão, solicitante, estado/decisor, validade, consumo e run associado | N:1 task; estados FR-205; consumo único; no máximo um run/despacho; parâmetros vinculados e imutáveis |
| `execution_runs` | ID, task/approval, operation ID, workspace, executável/args estruturados, limites, estado, timestamps, resultado e referência de saída | N:1 task; approval opcional apenas quando ALLOWLIST aplicável; autorização deve corresponder exatamente à operação |
| `audit_events` | ID, ator, tipo, objeto, decisão/resultado, correlation ID, UTC, payload minimizado | Associada por referência de objeto/correlação; append-oriented; sem credenciais ou prompt integral |
| `agent_settings` | ID, chave/configuração não secreta, escopo instalação, referência de segredo, timestamps | Sem segredo em claro; alterações validadas e auditadas |

Cardinalidades principais: workspace 1:N prompts/tasks; prompt 1:N tasks por retry explícito; task 1:N codex_threads/approvals/execution_runs; uma thread pertence a uma única task; approval autoriza no máximo um despacho/run; audit_events correlaciona múltiplos objetos sem impor exclusão em cascata. Uma task pode não ter thread ou run se falhar antes desses passos. Histórico de tentativas mantém tasks anteriores e liga cada retry explicitamente à task precedente, sem reuso da Approval ou da thread.

Invariantes transacionais: transição de task e evento correspondente devem ser atômicos quando no mesmo banco; decisão de aprovação, consumo de uso único e criação do run devem impedir corrida/replay; evento WebSocket só é publicado após persistência confirmada. Coordenação com filesystem exige estados de integridade e reconciliação, pois DB e filesystem não compartilham transação. Exclusão lógica, retenção, expurgo, backup, criptografia em repouso e integridade da auditoria permanecem pendentes de política.

#### Integridade entre PostgreSQL e filesystem

Metadados do prompt e conteúdo em arquivo formam um único recurso lógico sem transação distribuída presumida. O sistema distingue o estado do ciclo do prompt (`incoming`, `processing`, `completed`, `failed`) de `content_integrity`: `PENDING_WRITE`, `AVAILABLE`, `WRITE_INCOMPLETE`, `MISSING`, `HASH_MISMATCH`, `INVALID_REFERENCE` e `ORPHANED`. Apenas `AVAILABLE`, com referência contida na raiz gerenciada e hash/tamanho conferidos, pode ser lido ou encaminhado ao Codex. Os nomes de estado são conceituais; schema e transições físicas são de Plan.

| Condição observada | Comportamento obrigatório nesta especificação |
|---|---|
| Arquivo criado, mas nenhum registro PostgreSQL confirmado | Não processar nem associar automaticamente. Tratar como artefato órfão/quarentenável; registrar diagnóstico seguro. Política e prazo de limpeza ficam para Plan. |
| Registro confirmado, mas arquivo não encontrado/indisponível | Marcar conteúdo `MISSING`, bloquear leitura/encaminhamento e manter metadados/histórico. Restaurar somente conteúdo cuja identidade/hash sejam verificados; não substituir silenciosamente. |
| Interrupção durante gravação | Não marcar `AVAILABLE` nem liberar task; registrar `WRITE_INCOMPLETE`/falha recuperável. Conteúdo parcial não é prompt utilizável e exige reconciliação antes de retomar. |
| Arquivo alterado externamente | Detectar na verificação de integridade; marcar `HASH_MISMATCH`, impedir uso e preservar evidência. Alteração cria novo conteúdo/revisão explicitamente identificada; não sobrescrever nem aprovar silenciosamente. |
| Hash divergente do valor persistido | Tratar como corrupção/adulteração ou inconsistência: `HASH_MISMATCH`, bloquear execução, auditar IDs/hash esperado e observado sem expor conteúdo, exigir reconciliação. |
| Arquivo sem referência/registro válido | Diagnosticar como órfão operacional (`ORPHANED`), isolar de filas e impedir processamento. Não inferir workspace, prompt ou aprovação pelo caminho/nome. |
| Referência armazenada inválida, fora da raiz, não canonicalizável ou apontando a tipo inesperado | Marcar `INVALID_REFERENCE`, não abrir o alvo nem tentar fallback; registrar evento e exigir correção/recriação autorizada. |

As verificações não podem seguir caminho fornecido pelo prompt nem confiar somente no nome do arquivo. Uma inconsistência não deve ser “consertada” apagando metadados ou recalculando silenciosamente o hash esperado. Staging, ordenação exata de commits/movimentos, varredura e janela de órfãos, reconciliação, quarentena, compensação, outbox e algoritmo de hash são decisões para Plan; este documento define resultados fail-closed, não a implementação técnica.

Índices conceituais: chaves primárias; unicidade por ID externo de thread dentro do escopo definido; lookup por workspace/estado e task/estado; operação/aprovação pendente e validade; correlation ID e timestamps para auditoria; chaves idempotentes com escopo. Colunas, seletividade, índices compostos, concorrência e particionamento serão justificados em Plan com base em consultas previstas.

## 9. Contratos e integrações

### REST

API local autenticada, versionada e com JSON validado. Recursos candidatos: `/workspaces`, `/prompts`, `/tasks`, `/tasks/{id}`, `/tasks/{id}/cancel`, `/approvals/{id}/decision`, `/execution-runs/{id}`, `/settings` e consulta paginada de auditoria conforme escopo autorizado. Métodos e esquemas devem ser idempotentes onde apropriado; comandos mutáveis usam chave de idempotência ou identificador de operação. Respostas incluem IDs, estado, timestamps UTC, correlation ID e erro normalizado; nunca segredo.

Paths, verbos finais, paginação, filtros, envelope, códigos HTTP, limites de payload e política de compatibilidade são decisões de Plan, não contratos implementados nesta Specify.

### WebSocket/eventos

WebSocket autenticado é justificado para atualização em tempo real de task, pedido de aprovação e resultado, conforme T-01. Handshake valida credencial, origem, autorização de canal e workspace; credencial não vai em URL. Eventos são notificações, não fonte de verdade: persistir antes de publicar e recuperar snapshot por REST após reconexão. Definir envelope versionado, tipos, replay/cursor, backpressure, heartbeat, expiração e estratégia contra CSRF/origem em Plan. Se o canal não puder ser protegido, manter consultas REST e não relaxar segurança.

### Integrações

- **Codex Adapter:** Backend recebe intents/eventos normalizados e devolve decisão/resultado; Adapter controla App Server via stdio. Versão/capacidades efetivas e semântica de retorno são validadas antes da integração. Nenhuma credencial do Adapter autoriza PowerShell.
- **VS Code Extension:** REST/WebSocket autenticados para workspace, prompt, task e estado; decisões de aprovação referenciam operação/parâmetros específicos, exigem identidade autorizada e são auditadas.
- **Browser Bridge:** submissão explícita de conteúdo selecionado e workspace confirmado, com credencial separada, origem validada, tamanho limitado e sem acesso amplo a APIs administrativas.
- **Execution Agent:** cliente é exclusivamente Backend Core autenticado. Enviar envelope estruturado com operação, workspace, executável, argumentos, limites, autorização e correlação. Agent/Executor revalidam; resultados retornam ao Backend. Falha de autenticação, autorização, validade ou consistência bloqueia execução.

## 10. Segurança

- Bind exclusivo do backend em `127.0.0.1`; não assumir que loopback impede ataque por cliente local, navegador ou CSRF.
- Cada canal autentica cliente e escopo; credenciais separadas e revogáveis. Token aleatório por instalação, segredo fora do repositório e armazenamento seguro ainda a escolher entre opções aprovadas na T-01.
- Verificar `Origin`/host e proteção CSRF em Browser Bridge e WebSocket; política concreta de CORS, cookies/headers, handshake e provisionamento em Plan.
- Validar autenticação e autorização por requisição, recurso, workspace e ação; rate limits, tamanho de payload e proteção contra replay devem ser dimensionados em Plan.
- Deny-by-default; solicitação desconhecida, erro ou divergência bloqueia. Política distingue ALLOWLIST, REQUIRE_APPROVAL e DENY. UI não pode sobrepor DENY.
- Aprovação é escopo/uso único, associada a parâmetros imutáveis, validade e operação; autorização positiva nunca equivale a execução. Backend não executa shell; não existe caminho alternativo ao Executor.
- SQL parametrizado/ORM seguro; validar limites e formatos; canonicalizar caminhos; impedir traversal, symlink/reparse escape e conteúdo que indique caminho fora do diretório gerenciado.
- Logs e eventos minimizam dados e excluem tokens, credenciais e conteúdo sensível integral. Erros não revelam segredo, caminhos ou detalhes internos sem necessidade.
- Segredos de `agent_settings` são referências a armazenamento protegido do SO; esquema de provisionamento, rotação, revogação e ACL concreta depende de escolha pendente.

## 11. Erros, transações e ciclo operacional

Erros devem ter categoria estável (validação, não autenticado, não autorizado, não encontrado, conflito de estado/idempotência, dependência indisponível, incompatibilidade, timeout e erro interno), mensagem segura, correlation ID e indicação de retry apenas quando seguro. Não expor stack trace pela API.

Transações curtas protegem mudanças relacionais. Não manter transação aberta durante chamada ao Codex ou Agent. Coordenação distribuída usa estados persistidos e passos idempotentes/reconciliáveis, sem afirmar atomicidade entre PostgreSQL, filesystem e processos externos. Outbox pode ser avaliada para publicar eventos após commit, decisão técnica a detalhar em Plan. Inicialização valida configuração, bind e conectividade/migração de forma controlada; incompatibilidade crítica impede servir operações. Encerramento para aceitar, drenar ou cancelar trabalho ativo e reconciliar runs é pendente de política operacional em Plan.

## 12. Observabilidade e testabilidade

Logs estruturados com correlation ID, ator/componente, tipo de operação, estado e duração; mascarar dados pessoais e nunca registrar segredo. Métricas desejadas incluem contagem/duração/erro por domínio, tarefas em cada estado, aprovações pendentes/expiradas, falhas de integração e runs indeterminados, sem rótulos de alta cardinalidade com conteúdo do usuário. Retenção e exportação local requerem decisão.

Estratégia futura deve cobrir: testes unitários de regras e transições; integração com PostgreSQL real ou isolado; contratos REST e eventos; autorização por canal/workspace; concorrência e consumo único de aprovação; falha/replay/idempotência; persistência de prompt e reconciliação DB/filesystem; contratos simulados e validados com cada Adapter; e segurança de logs. Testes que exijam Codex/Agent reais ficam em suíte separada, explícita e controlada. Nenhum teste funcional foi executado nesta fase documental.

## 13. Critérios de aceite propostos

Critérios **documentais**, verificáveis nesta Specify:

| ID | Critério documental |
|---|---|
| T02-S-001 | Módulos Backend e limites de responsabilidade estão definidos sem transferir execução PowerShell ao Backend. |
| T02-S-002 | Workspaces e prompts têm ciclo de vida; Tasks têm matriz explícita de transições, reconciliação, retry não automático; Threads pertencem exclusivamente a uma Task. |
| T02-S-003 | Aprovações distinguem ALLOWLIST, REQUIRE_APPROVAL, DENY e desconhecido; estados, decisão versus consumo, validade, concorrência e replay estão definidos. |
| T02-S-004 | Execution Runs registram despacho e resultado/indeterminação; Backend não executa comandos e falha de encaminhamento não permite reutilizar autorização. |
| T02-S-005 | Auditoria permite reconstruir ciclo da operação e Agent Settings exclui segredos em claro; imutabilidade lógica e acesso são especificados. |
| T02-S-006 | Modelo conceitual cobre oito entidades, relações, invariantes, ciclo de vida, índices conceituais, estados de integridade DB/filesystem e retenção pendente. |
| T02-S-007 | Contratos e integrações REST/eventos e quatro componentes consumidores/provedores estão descritos, incluindo autenticação e limites. |
| T02-S-008 | Segurança preserva T-01: loopback, auth por canal, deny-by-default e execução exclusivamente mediada pelo Executor. |
| T02-S-009 | Erros, transações, consistência DB/filesystem, observabilidade e estratégia de teste estão especificados ou marcados como decisão de Plan. |
| T02-S-010 | Dependências, riscos e decisões pendentes estão explícitos; não há decisão arquitetural não aprovada apresentada como fato. |
| T02-S-011 | Cada requisito é rastreável a domínio/critério e diferencia validação documental de evidência que só existe após implementação. |

Critérios que somente podem ser verificados após fases futuras: funcionamento e segurança real da API/WebSocket; schema/migrations e integridade PostgreSQL; concorrência, recuperação, desempenho e retenção; armazenamento seguro de credenciais; compatibilidade Codex/Adapter/Agent; e controles efetivos contra CSRF, origem, traversal e vazamento. Esta Specify não declara tais critérios implementados ou aprovados.

## 14. Dependências e restrições

- T-01 APPROVED e ADR-001–009 como decisões normativas.
- Codex App Server/CLI instalado e capacidade disponível só será validada numa etapa de implementação autorizada.
- PostgreSQL é a persistência relacional aprovada; modalidade de instalação/empacotamento local permanece aberta.
- Armazenamento de segredos (DPAPI ou Credential Manager), esquema concreto de credenciais por canal, limites quantitativos e retenção ainda não foram escolhidos.
- Windows 10 é plataforma inicial documentada na T-01; matriz de suporte a versões e requisitos de instalação deverá ser confirmada em Plan.
- Esta fase não instala dependências nem altera infraestrutura ou artefatos funcionais.

## 15. Riscos

- Divergência ou mudança de protocolo/capacidades do Codex pode impedir integração mediada; fail closed e decisão humana são obrigatórios.
- Concorrência entre decisão, expiração e execução pode permitir replay se o consumo de aprovação e criação do run não forem atômicos.
- Falha entre banco e filesystem pode deixar conteúdo órfão ou referência quebrada; staging e reconciliação precisam de procedimento concreto.
- Conteúdo de prompt, argumentos e saída podem conter segredos ou dados pessoais; minimização, ACL e retenção ainda exigem decisão.
- Loopback não impede abuso por processo local ou origem de browser indevida; configuração de origem/CSRF e credenciais é requisito de segurança.
- PostgreSQL embutido/instalado localmente traz impacto de atualização, backup, ACL e recuperação ainda não dimensionado.

## 16. Decisões pendentes para Plan

1. Limiares de tamanho e quotas para prompts, payloads, paginação e eventos.
2. Layout de módulos/pacotes Spring, estratégia de DTO/API e versionamento.
3. Endpoints, verbos, envelopes de erro, idempotência, filtros e códigos HTTP definitivos.
4. Se WebSocket será canal primário de eventos ou otimização sobre REST; protocolo de reconexão/cursor e proteção de origem/CSRF.
5. Tipos, constraints, chaves, índices físicos, locking e isolamento transacional PostgreSQL.
6. Estratégia de migrations futura, ferramenta, bootstrap e política de rollback; nenhuma migration nesta Specify.
7. Padrão de consistência/outbox e reconciliação de banco, filesystem e processos externos.
8. Retenção, expurgo, backup, criptografia em repouso, ACL, integridade de auditoria e tratamento de dados sensíveis.
9. Armazenamento concreto de segredos, provisionamento/revogação por componente, autenticação Browser Bridge/CSRF e identidade Backend–Agent.
10. Política de inicialização, shutdown, drenagem, timeout, retry e tratamento de execução indeterminada.
11. Stack de observabilidade, limites e política local de logs/saídas.
12. Matriz e ferramentas de testes, incluindo ambientes isolados para PostgreSQL e contratos externos.
13. Compatibilidade alvo Codex somente após validação empírica autorizada; não inventar versão nem método.
14. Modelo de workspace para acesso simultâneo, alteração de raiz, symlinks e comportamento após inativação.

## 17. Rastreabilidade com T-01

| Base T-01 | Aplicação nesta especificação |
|---|---|
| ADR-001–003; arquitetura híbrida | §7 separa Backend Java e adaptadores/clientes TypeScript por portas |
| ADR-004; Codex JSON-RPC stdio | §§5, 9, 14 condicionam integração a processo controlado e capacidade validada |
| ADR-005; PostgreSQL | §§8, 11 definem persistência conceitual e deixam detalhes físicos para Plan |
| ADR-006; política/aprovação | §§5, 8, 10 preservam deny-by-default, aprovação específica e sem execução pela decisão |
| ADR-007; PowerShell Executor | §§5, 7, 9, 10 mantêm Backend como cliente Agent e Executor como único executor |
| ADR-008; autenticação local | §§9, 10 preservam loopback e autenticação por canal |
| ADR-009; armazenamento de prompt | §§5, 8, 11 tratam conteúdo Markdown referenciado e reconciliação DB/filesystem |

## 18. Estado SDD

T-01 permanece `COMPLETED — APPROVED`. T-02 Specify foi aprovada pelo usuário em 08/12/2026; T-02 Plan está `IN PROGRESS — PLAN` por autorização explícita independente e aguarda avaliação humana. Tasks e Implement permanecem `NOT STARTED` e sem autorização. O ledger canônico é `specs/T-01-architecture/validation.md`.
