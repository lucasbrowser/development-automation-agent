# ADR-002 — Java 21 e Spring Boot no backend

**Estado:** Aceita  
**Contexto:** Regras de domínio, APIs locais, transações e persistência requerem backend modular.

**Decisão:** Java 21 com Spring Boot para Backend Core.

**Consequências:** Domínio e integração HTTP/DB ficam centralizados; dependências, versões exatas do Spring e empacotamento devem ser decididos na implementação. A T-01 não instala dependências.
