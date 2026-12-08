# ADR-007 — Executor PowerShell restrito

**Estado:** Aceita  
**Contexto:** Necessidade de executar operações de desenvolvimento locais sem transformar Codex em shell irrestrito.

**Decisão:** PowerShell Executor é o único componente que executa operações PowerShell solicitadas pelo Codex. App Server encaminha pedido ao Adapter; Adapter consulta backend/política, aguarda aprovação humana se necessária e, autorizada, envia operação estruturada ao Executor. Executor autentica canal/identidade e revalida workspace, executável, argumentos, diretório, permissões, ambiente, limites e autorização antes de executar. Retorna resultado ao Adapter; Adapter o devolve ao Codex somente via capacidade de protocolo validada.

**Consequências:** Captura stdout/stderr/exit code, timeout e cancelamento são explícitos e auditados. Não há execução administrativa implícita, concatenação livre, execução alternativa pelo App Server ou repetição automática não idempotente. Se o protocolo não permitir mediação, bloquear esse modo e solicitar decisão humana; não inventar fallback. Catálogo allowlist concreto, identidade/canal entre processos e defesa efetiva de TOCTOU são pendências de implementação.
