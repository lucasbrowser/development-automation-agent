# ADR-010 — Permit local de execução do Agent

**Estado:** Aceita para o fluxo MVP-T02 autorizado  
**Contexto:** O Backend consome aprovações persistidas e precisa autorizar o Agent de forma verificável antes de cada execução local.

**Decisão:** Backend e Execution Agent comunicam-se por HTTP exclusivamente em `127.0.0.1`. Cada direção usa um token aleatório distinto, com pelo menos 256 bits, configurado fora do Git e nunca registrado em logs. O Agent autentica o despacho do Backend e, antes de executar, gera nonce criptográfico de uso único e pede ao Backend um permit. O Backend revalida aprovação consumida, validade, operação, workspace e hash dos parâmetros; grava o hash do nonce e o permit em transação antes de responder. O permit vale no máximo 30 segundos e autoriza somente o contrato persistido daquela execução. O Agent confere nonce, hash, execução e prazo, e encaminha a operação somente ao PowerShell Executor.

**Consequências:** O Executor é o único módulo que cria processo PowerShell. A execução não é repetida automaticamente. Falha ou resultado ambíguo torna a execução `INDETERMINATE`; chamadas repetidas retornam o registro existente. O Backend mantém auditoria correlacionada e impede reutilização da aprovação/permit. No ambiente local MVP-T02, os tokens são fornecidos por variáveis de ambiente; armazenamento protegido e provisionamento de produção permanecem pendentes. O Adapter/Codex não participa deste canal nem recebe credencial do Agent.
