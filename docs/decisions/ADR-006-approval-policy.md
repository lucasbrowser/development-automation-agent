# ADR-006 — Aprovação específica e negação por padrão

**Estado:** Aceita  
**Contexto:** Sugestões do Codex e execuções locais podem ter efeitos relevantes; aprovação ampla é insegura.

**Decisão:** Backend Policy Engine classifica `ALLOWLIST`, `REQUIRE_APPROVAL` e `DENY`. Regra ausente/desconhecida, erro e inconsistência negam. `ALLOWLIST` autoriza automaticamente apenas operação delimitada. `REQUIRE_APPROVAL` solicita decisão humana por operação. `DENY` nunca é contornável pela UI.

**Consequências:** A aprovação vincula operation ID, task/workspace, parâmetros exatos, validade e uso único; mudança requer nova decisão. Toda decisão é auditada. Backend retorna decisão ao Adapter; uma decisão positiva permite somente encaminhar a operação estruturada ao PowerShell Executor, que revalida antes de executar. Não significa que App Server possa executar por conta própria. Sem “aprovar tudo” ou autorização para ações futuras. A resposta ao App Server depende de semântica/capacidade de protocolo validada; se não suportada, operação não prossegue.
