# Arquitetura

**Estado:** arquitetura APPROVED; T-01 COMPLETED — APPROVED; T-02 Specify APPROVED; T-02 Plan IN PROGRESS — PLAN; Tasks e Implement NOT STARTED.

## Visão lógica e física

Aplicação local modular no Windows 10. O Backend Core Java 21 / Spring Boot é o ponto de coordenação e escuta somente em `127.0.0.1`. Extensão VS Code, Browser Bridge local e Execution Agent usam APIs autenticadas; eventos usam WebSocket autenticado. Codex Adapter controla o processo Codex App Server por JSON-RPC 2.0 em stdio. PostgreSQL armazena estado relacional; filesystem guarda Markdown e artefatos. Não existe listener remoto ou acesso remoto implícito.

```text
Browser Bridge ── credencial limitada ─┐
VS Code Extension ── token ────────────┼── HTTP / WebSocket ── Backend Core
Codex Adapter ── credencial de serviço ─┘                           │
                                                                  ├── PostgreSQL / prompt filesystem
                                                                  ├── Policy Engine ↔ Approval Manager
                                                                  └── canal local autenticado (Backend é cliente)
                                                                        ↓
                                                             Execution Agent / PowerShell Executor
Codex Adapter ── JSON-RPC/stdio (subprocesso controlado) ── Codex App Server
Backend Core ── operação autorizada estruturada ──────────→ Execution Agent
```

O desenho é conceitual; não declara serviços ou canais implementados. Segredos ficam fora do repositório e fora dos dados ordinários da aplicação.

## Responsabilidades

| Componente | Responsabilidade | Limite |
|---|---|---|
| Backend Core | Prompt/task lifecycle, workspaces, políticas, aprovação, auditoria, configurações e APIs locais | Não executa shell arbitrário; decisões de política no servidor |
| VS Code Extension | Escolher workspace, mostrar tarefas/eventos, coletar confirmação, cancelar e consultar histórico | Não pode criar autorização abrangente nem ignorar backend |
| Codex Adapter | Processo, handshake, versão/capacidades, threads, turnos, notificações, interrupção; encaminhar pedidos ao Backend Core e decisão/resultado ao App Server pelo protocolo suportado | Sem credencial de execução PowerShell; não executa comandos nem aprova por conta própria; conteúdo Codex é não confiável |
| Execution Agent / PowerShell Executor | Único executor de operações PowerShell solicitadas pelo Codex; Backend Core é o cliente autenticado. Validar identidade do Backend Core, operação estruturada, escopo, executável/args e workspace, revalidar autorização e executar com limites/captura | Sem aceitar pedidos não autenticados, shell irrestrito, bypass de política, elevação implícita ou caminhos externos |
| Browser Bridge | Transferir mensagem explicitamente selecionada após confirmação e seleção do workspace, com credencial própria de escopo limitado | Sem scraping irrestrito, credencial compartilhada indiscriminadamente ou envio silencioso |
| PostgreSQL | Estado transacional, índices, relações, metadados e trilha auditável | Sem segredos em claro ou cópia obrigatória de conteúdo integral do prompt |
| Filesystem | Conteúdo Markdown de prompts e artefatos gerenciados | Canonicalização, contenção no diretório e proteção de acesso |

## Contratos de comunicação

- VS Code Extension ↔ backend: HTTP/WebSocket local com token de instalação, armazenamento protegido e escopo de cliente; validar token, origem, workspace e autorização por operação.
- Browser Bridge ↔ backend: credencial própria ou equivalente de escopo limitado, origem validada, provisionamento/revogação definidos; não compartilhar o token amplo de instalação sem delimitação.
- Codex Adapter ↔ backend: canal local autenticado para pedidos/resultados de decisão e tarefa.
- Backend Core → Execution Agent: canal local autenticado; Backend Core é o cliente autorizado. Agent valida identidade do Backend Core e restringe acesso ao serviço, workspaces e diretórios permitidos. Adapter não possui credencial de execução nem chama o Agent para executar.
- Codex Adapter ↔ App Server: JSON-RPC 2.0 sobre stdio. Adapter inicia e controla o subprocesso; pipe é protegido por controle do processo/acesso local, não por token HTTP. Risco residual: usuário/processo local comprometido pode interferir no host/pipe; permissões do processo e diretórios devem ser mínimos.
- Backend Core → Execution Agent/PowerShell Executor: envelope estruturado com operation ID, workspace ID, executável, argumentos separados, diretório de trabalho, limites, decisão de política/aprovação e correlation ID. Nenhuma concatenação de comando livre. Agent autentica o Backend; Executor revalida dados e autorização.
- Mensagens carregam schema version, IDs estáveis, timestamps UTC, estado e correlação. Comandos mutáveis devem suportar idempotência ou chave idempotente. Eventos são dicas; após reconexão, cliente consulta o estado durável.

## Execução mediada pelo Executor

Para operações PowerShell solicitadas pelo Codex, o Codex App Server não executa o comando por conta própria. Fluxo obrigatório: Codex solicita → App Server encaminha ao Adapter → Adapter envia dados ao Backend Core → Policy Engine avalia → Approval Manager coleta confirmação quando necessária → Backend Core encaminha operação estruturada autorizada ao Execution Agent como cliente autenticado → Agent valida identidade do Backend Core → Executor revalida autorização vinculada à operação, workspace, executável, argumentos, diretório, permissões e limites → executa e retorna resultado ao Backend Core → Backend Core/Adapter apresentam resultado ao fluxo Codex usando somente protocolo/capacidade efetivamente suportados. Adapter não possui credencial de execução nem executa comandos. Negadas, expiradas, desconhecidas ou inválidas nunca chegam a execução. Se App Server não permitir mediação sem caminho alternativo de execução, bloquear esse modo e documentar a limitação para decisão humana; nenhum método ou fallback é presumido.

## Compatibilidade Codex

No startup, registrar versão observada e versão/capacidades efetivamente validadas do Codex CLI/App Server e protocolo; negociar protocolo; confirmar métodos/capacidades necessários. A matriz de compatibilidade cobre início, handshake, thread, turno, notificações, cancelamento, pedidos/decisões de aprovação, erros e encerramento. A versão está **não definida até validação durante implementação**. Versão ou protocolo incompatível bloqueia novas tarefas e registra diagnóstico; não existe downgrade permissivo. Recurso opcional ausente fica desabilitado. Evidência de compatibilidade só pode ser declarada após teste real.

## Modelo de persistência inicial

| Entidade | Responsabilidade e ciclo de vida |
|---|---|
| `workspaces` | Raiz canonicalizada autorizada, estado ativo/inativo, rótulo e metadados; desativação impede novos trabalhos e preserva referências históricas |
| `prompts` | Texto/referência de arquivo, origem explícita, hash/tamanho, status (`incoming`, `processing`, `completed`, `failed`), timestamps e workspace; transições auditadas |
| `tasks` | Unidade de orquestração vinculada a prompt/workspace; estados queued/running/waiting_approval/completed/failed/cancelled, timestamps e erro resumido |
| `codex_threads` | Thread remota/local do Codex associada a task; IDs e versão/protocolo, status e timestamps; não contém credenciais |
| `approvals` | Solicitação por operação, parâmetros efetivos, classificação, solicitante, decisão, decisor, expiração, uso e correlação; decisão terminal/uso único |
| `execution_runs` | Uma tentativa de operação autorizada, executable/args estruturados, workspace, início/fim, timeout/exit code e referências a saída protegida |
| `audit_events` | Registro append-oriented de eventos relevantes, ator, tipo, objeto, decisão, correlation ID, timestamp e dados minimizados |
| `agent_settings` | Preferências e configuração não secreta por instalação; segredo/token referenciado por armazenamento protegido do SO |

Relacionamentos: workspace 1:N prompts e tasks; prompt 1:N tasks (retry explícito); task 1:N codex_threads e execution_runs; task 1:N approvals; uma approval autoriza no máximo uma execution_run; objetos relevantes 1:N audit_events por referência polimórfica/correlation ID. Política futura definirá chaves, índices, cardinalidade exata, retenção e expurgo. Conteúdo extenso pode ficar no filesystem, com referência, hash e tamanho no banco. Estados e transações precisam impedir execução sem aprovação correspondente. Nenhuma migration ou banco será criado na T-01.

## Falhas e recuperação

Persistir transições antes de emitir evento; reconectar clientes recuperando snapshot do backend; deduplicar comandos por ID; interrupções e timeouts tornam resultado explícito, sem repetir automaticamente operação não idempotente. Se Codex incompatível, não iniciar task. Se agente cair durante comando, marcar resultado indeterminado e exigir reconciliação; não supor falha segura nem repetir ação. Política de retenção, recuperação detalhada e consistência entre FS/DB são pendências de implementação.

## Decisões

Ver [índice de ADRs](decisions/README.md), ADR-001 a ADR-009. O gate SDD e o registro canônico de decisões de encerramento/início estão em [specs/T-01-architecture/validation.md](../specs/T-01-architecture/validation.md). Pendências e evidência da validação também constam ali.
