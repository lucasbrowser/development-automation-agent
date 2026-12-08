# SDD T-01 — Arquitetura e fundação técnica

**Identificador:** T-01  
**Prioridade:** Crítica  
**Tipo:** Arquitetura / Fundação  
**Plataforma inicial:** Windows 10  
**Arquitetura:** APPROVED  
**Especificação:** APPROVED  
**T-01:** COMPLETED — APPROVED
**T-02:** NOT STARTED

## 1. Objetivo

Definir a arquitetura de um agente local de automação de desenvolvimento que receba instruções explicitamente transferidas, associe-as a um workspace autorizado, encaminhe-as ao Codex App Server e acompanhe tarefas. Execução de processos exige políticas, autorização, auditoria e recuperação. Esta T-01 entrega documentação; não implementa funcionalidades.

## 2. Escopo e exclusões

Inclui arquitetura lógica/física, responsabilidades, contratos, segurança, persistência conceitual, ADRs, estrutura do repositório e critérios rastreáveis. Exclui backend, extensões, adaptadores executáveis, execução real do Codex ou PowerShell, banco/migrations, integração funcional com ChatGPT e navegador, instalação de dependências e deploy. T-02 permanece NOT STARTED.

## 3. Componentes e limites

1. **Backend Core (Java 21 / Spring Boot):** regras de negócio, prompt/task lifecycle, workspace registry, approval manager, policy engine, auditoria e configuração. API local autenticada; não executa diretamente comandos arbitrários.
2. **VS Code Extension (TypeScript):** seleciona workspace, apresenta prompts/tarefas/eventos, solicita decisão humana específica e permite cancelamento. Não decide política no lugar do backend.
3. **Codex Adapter (TypeScript):** inicia e supervisiona Codex App Server, negocia JSON-RPC 2.0 sobre stdio, controla threads/turnos, normaliza eventos e encaminha solicitações de operação/aprovação ao Backend Core. Não possui credencial de execução PowerShell, não executa comandos e não contorna a política.
4. **Execution Agent / PowerShell Executor (TypeScript):** único componente que executa operações PowerShell solicitadas pelo Codex. Backend Core é seu cliente autenticado e encaminha a operação estruturada autorizada. Agent autentica Backend Core; Executor revalida autorização vinculada à operação, workspace, executável, argumentos, diretório, permissões e limites. Nunca oferece shell irrestrito. Codex App Server e Adapter não podem executar PowerShell por caminho alternativo.
5. **Browser Bridge:** transfere conteúdo explicitamente selecionado pelo usuário; confirma envio e workspace. Usa somente APIs permitidas da plataforma, sem scraping irrestrito.
6. **PostgreSQL:** estado relacional, configuração operacional e auditoria estruturada, com segredos excluídos.
7. **Filesystem:** Markdown de prompts e artefatos sob diretórios gerenciados, com validação de caminho e permissões locais.

## 4. Topologia e contratos

Todos os serviços são locais. O backend escuta exclusivamente em `127.0.0.1`. Autenticação é especificada por canal em `docs/security.md`: token de instalação para VS Code; credencial de escopo limitado para Browser Bridge; Backend Core é o cliente autenticado do Execution Agent. Codex Adapter fala JSON-RPC 2.0 sobre stdio com App Server, como subprocesso iniciado/controlado pelo Adapter; esse pipe não usa token HTTP e tem fronteira de confiança própria. HTTP local transporta operações síncronas; WebSocket autenticado transporta eventos de tarefa e aprovações. Após autorização, Backend Core encaminha ao Agent uma operação estruturada (ID, workspace, executável, argumentos, limites, decisão e correlação), nunca shell livre. Adapter comunica-se com Backend Core e não recebe credencial de execução. Browser Bridge envia prompt e workspace após confirmação explícita.

Contratos devem carregar identificadores estáveis de instalação, workspace, prompt/task, thread/turn, operação, aprovação e correlação; timestamps UTC; versão do esquema; estado; e erros normalizados sem segredo. Requests mutáveis devem ser idempotentes ou usar chave de idempotência. Notificações WebSocket são informativas; estado durável é recuperado por consulta autenticada após reconexão. Executor revalida os dados e autorização no momento de execução. Se protocolo Codex não suportar a mediação sem execução alternativa pelo App Server, bloquear esse modo e registrar limitação para decisão humana; não inventar método/capacidade nem implementar fallback.

## 5. Segurança e aprovações

Princípio least privilege e decisão padrão de negar. Workspace precisa estar registrado e autorizado. Validar canonicalização de caminhos, traversal, symlinks/reparse points, executáveis e argumentos; limitar ambiente, diretório de trabalho, timeout e recursos. Sem elevação administrativa implícita. Logs não incluem token, credenciais nem conteúdo sensível desnecessário.

Classificações: `ALLOWLIST` (operação delimitada pode ser autorizada automaticamente); `REQUIRE_APPROVAL` (consentimento humano por operação); `DENY` (bloqueio); classificação ausente/desconhecida = não autorizada. Aprovação identifica operação, parâmetros efetivos, workspace, solicitante, contexto, expiração e uso único. Qualquer alteração de parâmetros exige nova decisão. Não há aprovação abrangente de futuras ações. Cada decisão e transição é auditada.

Fluxo detalhado e gestão do token: [docs/security.md](../../docs/security.md). Sequência operacional: [docs/workflow.md](../../docs/workflow.md).

## 6. Codex App Server e compatibilidade

Adaptador inicia processo, registra versão observada/validada de CLI/App Server, negocia protocolo, verifica capacidades e valida método/forma de mensagens antes de uso. A validação cobre inicialização, threads, turnos, notificações, interrupções, erros e solicitações/decisões de aprovação. Versão validada permanece **PENDENTE — preencher durante implementação**; não presumir número. Incompatibilidade bloqueia o início de tarefas e gera diagnóstico auditável sem fallback permissivo. Capacidades opcionais ausentes desabilitam o recurso dependente; incompatibilidade de segurança/protocolo impede conexão.

## 7. Persistência inicial

Entidades e relações conceituais constam em [docs/architecture.md](../../docs/architecture.md). PostgreSQL guarda metadados e estado transacional; conteúdo de prompts/artefatos pode residir em arquivos e o banco guarda referência, hash, tamanho e estado. Segredos não são persistidos em texto claro nas entidades de negócio. Ciclo de vida terminal e retenção devem ser configuráveis; exclusão/expurgo precisa preservar integridade da auditoria conforme política futura. Nenhuma migration ou banco será criado nesta T-01.

## 8. Requisitos

### Funcionais

- FR-001 receber prompts por transferência explícita e confirmada.
- FR-002 identificar workspace registrado e destino confirmado.
- FR-003 encaminhar prompt ao Codex pelo Adapter.
- FR-004 gravar prompt extenso como Markdown seguro e referenciado.
- FR-005 gerenciar threads e turnos.
- FR-006 acompanhar eventos e recuperar estado após desconexão.
- FR-007 identificar solicitações de aprovação.
- FR-008 aplicar allowlist, require-approval e deny; desconhecido nega.
- FR-009 executar apenas operação PowerShell estruturada autorizada.
- FR-010 capturar stdout, stderr, exit code, timeout e erro.
- FR-011 permitir cancelamento rastreável.
- FR-012 auditar transições e decisões relevantes.
- FR-013 apresentar estado e aprovações na extensão VS Code.

### Não funcionais

- NFR-001 execução local no Windows 10.
- NFR-002 modularidade e contratos versionados.
- NFR-003 comunicação local autenticada.
- NFR-004 isolamento por workspace.
- NFR-005 rastreabilidade ponta a ponta.
- NFR-006 recuperação de falhas e reconexão.
- NFR-007 execução controlada de processos.
- NFR-008 compatibilidade Codex versionada e verificada na inicialização.
- NFR-009 testabilidade por componentes e contratos.

## 9. Estrutura planejada

`apps/api`, `apps/vscode-extension`, `services/codex-adapter`, `services/execution-agent`, `browser-extension`, `docs/`, `docs/decisions/`, `specs/T-01-architecture/`, `prompts/{incoming,processing,completed,failed}/`, `scripts/powershell/` e `tests/`. Pastas funcionais podem ser criadas em etapas posteriores; a T-01 registra a estrutura sem iniciar implementação.

## 10. Estados e critérios de conclusão

Aprovação humana explícita em 08/12/2026 encerrou formalmente a T-01 após AC-001 a AC-010 receberem PASS documental e a quarta auditoria recomendar APPROVE; o registro canônico está em [validation.md](validation.md). Estado corrente: arquitetura/especificação APPROVED; T-01 COMPLETED — APPROVED; T-02 NOT STARTED. A autorização para iniciar T-02 não foi concedida e exige decisão independente; o encerramento da T-01 não inicia T-02 automaticamente.
