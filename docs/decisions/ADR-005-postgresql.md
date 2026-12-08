# ADR-005 — PostgreSQL para persistência relacional

**Estado:** Aceita  
**Contexto:** Tasks, approvals, threads e auditoria precisam de relações e transições duráveis.

**Decisão:** PostgreSQL como armazenamento relacional para estado, metadados e eventos de auditoria.

**Consequências:** Transações sustentam consistência de estados; schema, instalação/empacotamento local, backup, criptografia, retenção e migrações pertencem a etapas futuras. Nenhum banco ou migration na T-01.
