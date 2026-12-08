# ADR-001 — Arquitetura híbrida local

**Estado:** Aceita  
**Contexto:** O sistema precisa integrar regras de negócio, experiência VS Code, Codex, processos PowerShell e transferência explícita pelo navegador em Windows.

**Decisão:** Separar Backend Core, extensões TypeScript, Codex Adapter, Execution Agent e armazenamento local. Backend é autoridade de estado/política; integrações ficam atrás de adaptadores.

**Consequências:** Interfaces e ciclos de vida são explícitos e testáveis; há mais processos e contratos a manter. Comunicação autenticada e recuperação de processo são requisitos. A decisão é arquitetural, não início da implementação.
