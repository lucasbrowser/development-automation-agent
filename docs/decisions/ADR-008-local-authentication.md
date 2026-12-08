# ADR-008 — Comunicação local autenticada

**Estado:** Aceita; mecanismo protegido de armazenamento a confirmar na implementação  
**Contexto:** Componentes locais não devem ser acessíveis a terceiros locais/remotos sem autenticação.

**Decisão:** Backend bind exclusivo em `127.0.0.1`; HTTP e WebSocket autenticados e validados conforme o canal. VS Code usa token aleatório de instalação com escopo de cliente. Browser Bridge recebe credencial própria ou equivalente de escopo limitado, sem compartilhamento indiscriminado. Execution Agent usa canal local autenticado com identidade e acesso restrito. Codex Adapter ↔ App Server usa JSON-RPC sobre stdio de subprocesso iniciado/controlado pelo Adapter, protegido por controle de processo/pipe, sem token HTTP. Segredos ficam fora do repositório e logs. WebSocket valida handshake/origem. Nenhum acesso remoto implícito.

**Ciclo do token:** gerar com CSPRNG (mínimo recomendado 256 bits) durante provisionamento; armazenar protegido via Credential Manager/DPAPI a selecionar, sob ACL mínima; entregar somente a clientes autorizados; rotacionar provisionando substituto e invalidando o anterior; revogar imediatamente, fechar sessões e negar novas conexões; perda exige nova rotação local, não recuperação do segredo. Auditar eventos sem valor do token.

**Consequências:** Provisionamento e reautenticação de componentes exigem fluxo local seguro; credenciais por cliente devem permitir revogação, preferencialmente individual. DPAPI versus Credential Manager permanece pendente. O canal stdio confia no controle do processo e permissões locais; não protege contra usuário/host comprometido. TLS local e mecanismos concretos de escopo são decisões de implementação; token não protege contra comprometimento do host.
