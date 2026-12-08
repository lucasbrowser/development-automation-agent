# ADR-004 — Codex via JSON-RPC sobre stdio

**Estado:** Aceita; compatibilidade concreta pendente  
**Contexto:** Adapter precisa controlar processo e receber notificações sem expor controle remoto.

**Decisão:** Usar JSON-RPC 2.0 sobre stdio para falar com Codex App Server. Adapter inicia e controla o subprocesso/pipe; o canal usa controle local de processo e não token HTTP. Negociar protocolo e consultar capacidades no startup; registrar versão observada e versão validada. Validar threads, turnos, notificações, interrupção e pedidos/respostas de aprovação sem presumir métodos ou semântica não confirmados.

**Consequências:** Ciclo de vida do processo, acesso ao pipe e framing stdio pertencem ao Adapter. Operações PowerShell solicitadas pelo Codex devem ser mediadas pelo Backend/Policy Engine e executadas exclusivamente pelo PowerShell Executor; App Server não pode usar caminho alternativo. Adapter devolve resultado somente por capacidade efetivamente validada. Se protocolo não suportar a mediação, bloquear esse modo e pedir decisão humana sobre alternativa. Versão validada é preenchida somente após verificação real; incompatibilidade bloqueia novas tasks e não há fallback permissivo.
