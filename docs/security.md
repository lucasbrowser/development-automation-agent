# Segurança

**Princípio:** least privilege, isolamento por workspace e negação por padrão. A política e este documento definem requisitos futuros; não afirmam que controles funcionais já existam.

## Limite de rede e autenticação por canal

- Backend deve bindar apenas em `127.0.0.1`; rejeitar configuração `0.0.0.0` e não habilitar interface remota automaticamente. Comunicação IPv6 não é assumida; se adotada, requer decisão explícita e regra equivalente de loopback.
- Cada instalação gera token criptograficamente aleatório, com entropia apropriada (mínimo recomendado 256 bits), na primeira configuração local. Gerar com CSPRNG do sistema operacional; nunca derivar de nome de usuário, máquina ou projeto.
- Mecanismo protegido ainda será escolhido (Credential Manager ou DPAPI não decidido). Qualquer opção deve manter segredo fora do repositório/logs, restringir ACL/escopo a processos necessários, impedir leitura por clientes não autorizados e permitir rotação e revogação. Configuração não protegida guarda apenas referência, nunca segredo.
- **Backend ↔ VS Code Extension:** token de instalação, provisionado por canal local protegido e armazenado em armazenamento protegido no cliente. Validar identidade, escopo de cliente, workspace e autorização por requisição/canal.
- **Backend ↔ Browser Bridge:** credencial própria ou mecanismo equivalente de escopo limitado, sem compartilhar indiscriminadamente credencial de instalação. Provisionamento e revogação seguros; validar origem/identidade do cliente. Não expor segredo em páginas, conteúdo transferido, logs, URL, histórico ou mensagens.
- **Backend Core → Execution Agent / PowerShell Executor:** Backend Core é o cliente autenticado. Agent autentica a identidade do Backend Core e limita acesso ao serviço, workspace e diretórios autorizados. Operação tipada não substitui autenticação. Codex Adapter não recebe credencial de execução e não pode chamar o Agent para executar.
- **Codex Adapter ↔ Codex App Server:** JSON-RPC sobre stdio. Adapter inicia e controla subprocesso e acesso ao pipe; proteção é controle local de processo/pipe, não token HTTP. Fronteira de confiança: App Server e seu conteúdo não são autoridade de autorização. Risco residual inclui interferência por usuário/processo comprometido no mesmo host; minimizar permissões e diretórios.
- **Codex Adapter ↔ Backend:** canal local autenticado, com escopo de serviço para encaminhar solicitações Codex e receber decisões/resultados. Essa credencial não autoriza execução PowerShell e não é aceita pelo Execution Agent como identidade do Backend Core.
- HTTP e WebSocket autenticam cada cliente aplicável. WebSocket valida credencial no handshake, origem e autorização por canal. Credenciais nunca vão em URL, referrer, conteúdo de prompt ou mensagem de erro.
- Rotação: gerar token novo, provisionar clientes autorizados, invalidar o antigo e exigir reconexão; rotação é atômica ou tem janela curta explicitamente limitada. Auditar ator/horário/resultado, nunca valores.
- Revogação: invalidar credencial/token imediatamente, fechar sessões WebSocket e negar novas conexões; exigir reautorização local e novo segredo. Revogação deve funcionar mesmo se cliente continuar ativo. Procedimento de recuperação de segredo perdido é nova provisão/rotação local, sem recuperar segredo anterior. Revogar credenciais de clientes individualmente quando o mecanismo permitir.
- Não permitir acesso remoto implícito. Firewall ou segredo não substitui bind exclusivo de loopback.

## Política de ações

Cada operação candidata tem tipo, alvo, workspace, executável, argumentos, efeitos e parâmetros normalizados. Policy Engine decide no backend usando regra versionada:

| Classe | Comportamento |
|---|---|
| `ALLOWLIST` | Pode autorizar automaticamente apenas a operação previamente descrita e dentro dos parâmetros/limites permitidos |
| `REQUIRE_APPROVAL` | Aguarda decisão humana específica, explícita, válida e de uso único |
| `DENY` | Bloqueia sem possibilidade de aprovação pela UI |
| Desconhecida/ausente/inconsistente | Não autorizada; bloquear e auditar |

Não existe opção “aprovar tudo”. Decisão está vinculada ao hash/canonicalização dos parâmetros efetivos, task, workspace, solicitante, validade e operation ID. Mudança de comando, argumentos, alvo, workspace ou escopo invalida a decisão. Aprovação não se propaga a operações futuras nem retries.

## Execução e workspaces

- Só executar em raiz workspace registrada e ativa. Canonicalizar e confirmar que caminho final permanece dentro da raiz; verificar symlinks/reparse points e TOCTOU na implementação.
- Permitir executáveis explicitamente identificados; argumentos em array, sem interpolação em shell. Validar caminho, extensão/localização, opções perigosas e diretório de trabalho.
- Sem execução administrativa implícita. Aplicar timeout, cancelamento, limites de saída/ambiente e captura separada de stdout/stderr/exit code.
- Não executar conteúdo de prompt como comando. Não aceitar solicitação Codex como autorização. Operação aprovada passa pelo mesmo verificador no momento da execução.
- Cancelamento interrompe processo/grupo de processos quando possível e registra resultado; estado incerto requer reconciliação humana antes de repetição.

## Dados, auditoria e ameaças

Nunca registrar token, credenciais ou segredos; mascarar saídas e minimizar conteúdo pessoal. Auditoria registra ator, ação, regra, decisão, operação/correlação, workspace, horário e resultado, sem reproduzir segredos. Restringir ACLs de arquivos e banco local; criptografia em repouso, retenção, expurgo e backup são pendências explícitas. Proteger contra command injection, path traversal, workspace confuso, replay, conexões locais não autenticadas, origem WebSocket indevida, prompt injection, adulteração de artefatos e vazamento por logs.

Solicitações desconhecidas, credencial inválida, falha de política, discrepância de hash e incompatibilidade de protocolo falham fechadas. Mensagens de erro não revelam segredos. Detalhes operacionais adicionais em [workflow.md](workflow.md) e ADR-006–009.
