# Fluxos de trabalho

**Estado:** documentação da T-01; não representa integração implementada.

## Transferência e processamento de prompt

1. Usuário seleciona explicitamente mensagem/conteúdo na Browser Bridge ou entrada local.
2. Interface apresenta o destino e exige confirmação do envio e workspace.
3. Backend autentica a chamada, confirma workspace ativo/autorizado, gera prompt ID e registra origem/hash/tamanho.
4. Prompt pequeno pode ser incluído no pedido ao Adapter; grande é gravado como Markdown em `prompts/incoming/`, movido/transicionado para `processing/`, e ao terminar para `completed/` ou `failed/`. Limite de tamanho ainda será definido. Escrita usa nome gerado pelo agente, sem confiar em nome/caminho fornecido pelo prompt.
5. Backend cria task; Adapter verifica versão/capacidades e encaminha instrução ao Codex. Eventos são persistidos antes de notificação WebSocket.
6. UI acompanha task e pode pedir cancelamento autenticado; backend/Adapter propagam interrupção e registram resultado.

## Aprovações

```text
Codex App Server
  → Codex Adapter (stdio; subprocesso iniciado/controlado)
  → Backend Approval Manager
  → Policy Engine
  → VS Code Extension (se REQUIRE_APPROVAL)
  → decisão humana
  → Backend (revalida política, escopo, hash e validade)
  → Execution Agent (Backend Core é o cliente autenticado)
  → PowerShell Executor (somente operação autorizada)
  → Backend Core (resultado)
  → Codex Adapter
  → Codex App Server (somente retorno suportado pelo protocolo validado)
```

1. Codex solicita operação ao App Server; App Server encaminha ao Adapter pelo JSON-RPC sobre stdio estabelecido. Adapter valida estrutura e correlação com thread/turn/task. Conteúdo Codex é dado não confiável e não é autorização.
2. Adapter encaminha a operação ao Backend Core. Approval Manager envia representação normalizada ao Policy Engine. `ALLOWLIST` autoriza automaticamente somente o escopo descrito pela regra. `DENY` bloqueia. Desconhecido, erro ou inconsistência também bloqueia.
3. `REQUIRE_APPROVAL` cria solicitação pendente e notifica VS Code autenticado. UI mostra operação, executável/parâmetros, workspace, efeitos, origem e validade. Usuário aprova/rejeita aquele operation ID e parâmetros exatos; decisão não se estende a retries ou operações futuras.
4. Backend revalida estado pendente, validade, task/workspace ativos, parâmetros inalterados e regra vigente. Decisão é persistida e auditada. Expiração, duplicidade, alteração ou rejeição bloqueiam a execução.
5. Para operação autorizada, Backend Core é o cliente autenticado e encaminha a operação estruturada ao Execution Agent. Adapter não possui credencial de execução nem chama o Agent para executar. App Server também não executa PowerShell por caminho alternativo.
6. Execution Agent autentica Backend Core. Executor valida novamente identidade, workspace, executável, argumentos, diretório, permissões, limites e autorização vigente vinculada ao operation ID. Somente então executa; operação negada, expirada, inválida ou sem autorização nunca executa. Resultado retorna ao Backend Core para auditoria/correlação.
7. Backend Core e Adapter disponibilizam resultado ao fluxo Codex somente por método/resposta suportado pela versão/capacidade real validada do App Server. Esta documentação não presume nomes de métodos, capacidades nem semântica de aprovação do protocolo. Se não houver suporte para mediar execução e devolver resultado sem bypass, bloquear execução Codex desse tipo e documentar limitação para decisão humana. Não criar fallback.
8. Falha/timeout de decisão ou executor nunca implica aprovação. Toda solicitação, decisão e resultado é auditada. Não existe aprovação genérica para operações futuras.

## Compatibilidade Codex no início

1. Iniciar processo com configuração local restrita.
2. Capturar identificação e versão reportadas; registrar versão observada separada da última versão validada.
3. Negociar JSON-RPC/protocolo e verificar capacidades requeridas.
4. Validar formatos de thread, turn, eventos/notificações, cancelamento e fluxo de aprovação.
5. Se validação requerida falhar ou versão não for suportada, bloquear novas tarefas, registrar diagnóstico sanitizado e exibir estado incompatível. Nunca habilitar fallback permissivo.
6. Atualização de CLI/App Server requer nova validação documentada. Número da versão é pendente até implementação; não inventar valor.

## Execução local estruturada

1. Backend envia operação tipada após política e decisão apropriadas.
2. Backend Core autentica-se no Execution Agent; Agent valida sua identidade e autorização delegada. Executor confere workspace e operação, canonicaliza caminhos, valida executável e cada argumento contra catálogo/regra.
3. Cria execução correlacionada, inicia processo sem composição de shell livre, aplica timeout/cancelamento e limites.
4. Captura stdout/stderr, exit code, duração e estado; sanitiza segredos, guarda saída protegida e audita referência/resultado.
5. Falha, timeout ou interrupção não repetem automaticamente ação não idempotente. Queda no meio pode deixar estado indeterminado, exigindo reconciliação.

## Persistência, eventos e recuperação

Banco é fonte do estado durável. Eventos ao vivo podem se perder; cliente reconecta, autentica e consulta snapshot/cursor. IDs idempotentes previnem duplicação de criação. Transição de estado e evento de auditoria devem ser transacionais quando possível. Arquivo e DB não compartilham transação; escrita temporária/rename e reconciliação são estratégias a decidir na implementação. Nenhuma migration é parte da T-01.

## Gate SDD entre etapas

`specs/T-01-architecture/validation.md` é o registro canônico (sem cópias de estado em outros documentos). Cada etapa define ACs verificáveis e evidências; AC obrigatório sem evidência não passa. Auditoria independente registra resultados e recomendação `APPROVE`/`REVISE`, que não substitui decisão humana. O usuário encerra a etapa por aprovação explícita registrada no ledger. A etapa seguinte exige autorização explícita independente, também registrada após o encerramento aprovado. Uma decisão não inicia automaticamente a etapa seguinte. Estado sem decisão registrada permanece aberto/NOT STARTED.
