# ADR-009 — Persistência dividida de prompt

**Estado:** Aceita  
**Contexto:** Prompt pode ser extenso e exige ciclo de vida, rastreabilidade e processamento por arquivo.

**Decisão:** PostgreSQL guarda identidade, workspace, origem, estado, tamanho/hash, timestamps e referência. Conteúdo Markdown e artefatos podem ficar em diretórios gerenciados `incoming/`, `processing/`, `completed/`, `failed/`.

**Consequências:** Caminhos são gerados pelo agente, canonicalizados e contidos na raiz de armazenamento; movimento/rename e reconciliação DB/FS precisam tratar falha parcial. Limite para roteamento direto versus arquivo, retenção, ACL e política de conteúdo sensível serão definidos na implementação. Nenhum arquivo de prompt real é criado nesta T-01.
