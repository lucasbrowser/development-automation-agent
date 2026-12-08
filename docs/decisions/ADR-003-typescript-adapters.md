# ADR-003 — TypeScript para extensões e adaptadores

**Estado:** Aceita  
**Contexto:** VS Code, processo Codex e execução local precisam de integração próxima ao ecossistema Node/TypeScript.

**Decisão:** TypeScript para VS Code Extension, Codex Adapter, Execution Agent e Browser Bridge, preservando contratos com backend Java.

**Consequências:** Tipos ajudam a documentar envelopes e eventos; validação de runtime continua obrigatória. Runtime, bundler e versões de SDK serão escolhidos na implementação.
