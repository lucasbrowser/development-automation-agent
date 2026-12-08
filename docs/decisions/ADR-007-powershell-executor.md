# ADR-007 — Executor PowerShell restrito

**Estado:** Aceita  
**Contexto:** Necessidade de executar operações de desenvolvimento locais sem transformar Codex em shell irrestrito.

**Decisão:** PowerShell Executor é o único componente que executa operações PowerShell solicitadas pelo Codex. App Server encaminha pedido ao Adapter; Adapter consulta backend/política e aguarda aprovação humana se necessária. Após autorização, Backend Core (cliente autenticado) envia operação estruturada ao Execution Agent. Agent autentica Backend Core. Executor revalida workspace, executável, argumentos, diretório, permissões, ambiente, limites e autorização vinculada à operação antes de executar. Resultado retorna ao Backend Core; Backend/Adapter o devolvem ao Codex somente via capacidade de protocolo validada. Adapter não possui credencial de execução.

**Consequências:** Captura stdout/stderr/exit code, timeout e cancelamento são explícitos e auditados. Não há execução administrativa implícita, concatenação livre, execução alternativa pelo App Server/Adapter ou repetição automática não idempotente. Se o protocolo não permitir mediação, bloquear esse modo e solicitar decisão humana; não inventar fallback. Catálogo allowlist concreto, mecanismo de credencial do Backend Core ao Agent e defesa efetiva de TOCTOU são pendências de implementação.
