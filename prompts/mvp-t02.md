# MVP-T02 — Incremento 1: Backend Core e núcleo de autorização

Atue como engenheiro de software sênior, responsável pela implementação segura do Backend Core do Development Automation Agent.

## 1. Autorização e escopo

O responsável autorizou formalmente:

- MVP-T02: `AUTHORIZED — IN PROGRESS`.
- Primeira entrega vertical iniciada diretamente pela VS Code Extension.
- Fluxo pelo Backend Core e Execution Agent.
- Codex App Server completamente bloqueado até comprovação técnica futura.

O T-02 do SDD permanece suspenso temporariamente.

MVP-T03 a MVP-T08 continuam sem autorização.

## 2. Objetivo desta implementação

Implementar o primeiro incremento funcional do Backend Core, concentrado no domínio de autorização.

A primeira operação suportada será:

`workspace.create_demo_file`

Características da operação:

- Cria `.mvp-t02-demo.txt`.
- Utiliza conteúdo fixo definido pelo Backend.
- Atua somente em workspace previamente autorizado.
- Não recebe comandos PowerShell do usuário ou do Codex.
- Não permite sobrescrever arquivo existente.
- É classificada como `REQUIRE_APPROVAL`.

Nesta etapa, nenhuma execução real de PowerShell será realizada.

## 3. Inspeção obrigatória

Antes de alterar arquivos:

1. Leia `AGENTS.md`.
2. Leia a documentação do MVP-01 e o baseline atualizado.
3. Leia as decisões arquiteturais e de segurança aplicáveis.
4. Inspecione a spike Codex e preserve seu estado `FAIL — EXECUTION BLOCKED`.
5. Verifique a estrutura atual do repositório.
6. Verifique Java, Maven e ferramentas disponíveis no ambiente atual.

Não presuma que o ambiente WSL e o Windows possuem os mesmos PATHs.

Não altere configurações globais para contornar problemas de execução.

## 4. Implementação do domínio

Implemente os componentes mínimos necessários:

### Operation Contract

Defina um contrato tipado para `workspace.create_demo_file`.

O contrato deve identificar:

- ID da operação.
- Versão.
- Workspace autorizado.
- Destino fixo.
- Conteúdo fixo.
- Identificador de correlação.

Rejeite argumentos adicionais ou campos não previstos.

### Policy Engine

Implemente as classificações:

- `ALLOWLIST`
- `REQUIRE_APPROVAL`
- `DENY`

Regras:

- A operação inicial exige aprovação.
- Operações desconhecidas são negadas.
- Parâmetros inválidos são negados.
- Workspace fora do escopo é negado.
- Nenhuma decisão implícita concede autorização.

### Approval Manager

Implemente:

- Criação de solicitação de aprovação.
- Apresentação dos efeitos da operação.
- Aprovação explícita.
- Rejeição explícita.
- Expiração.
- Uso único.
- Vinculação ao hash dos parâmetros efetivos.

A aprovação deve estar vinculada à operação, versão, workspace, destino e conteúdo.

Uma alteração em qualquer parâmetro deve invalidar a autorização.

Implemente proteção contra replay e consumo concorrente da mesma autorização.

### Audit

Registre eventos correlacionados:

- Solicitação recebida.
- Decisão da política.
- Aprovação solicitada.
- Aprovação concedida ou negada.
- Autorização consumida ou rejeitada.

Não registre segredos ou credenciais.

## 5. Persistência e limites

Implemente o domínio de forma independente da tecnologia de persistência.

Para testes unitários, podem ser utilizados adaptadores em memória claramente identificados como exclusivos de teste.

Não trate armazenamento em memória como solução de produção para autorizações de uso único ou auditoria.

Não introduza banco alternativo para substituir PostgreSQL.

Não declare persistência integrada concluída enquanto PostgreSQL não estiver disponível e validado.

## 6. Segurança obrigatória

- Backend é autoridade central de política.
- Codex Adapter não possui credencial de execução.
- Codex App Server permanece bloqueado.
- Nenhum componente deste incremento cria processos PowerShell.
- Nenhum comando arbitrário é aceito.
- Nenhuma operação desconhecida é executada.
- Hash não substitui autenticação nem autorização.
- A autorização deve ser validada novamente no consumo.
- Erros e estados indeterminados devem falhar fechados.

## 7. Testes automatizados

Cubra, no mínimo:

1. Operação conhecida classificada como `REQUIRE_APPROVAL`.
2. Operação desconhecida classificada como `DENY`.
3. Workspace inválido negado.
4. Argumentos adicionais rejeitados.
5. Aprovação explícita concedida.
6. Rejeição humana respeitada.
7. Aprovação expirada rejeitada.
8. Replay rejeitado.
9. Alteração do hash rejeitada.
10. Consumo concorrente com apenas um sucesso.
11. Eventos de auditoria correlacionados.
12. Falha de persistência sem concessão de autorização.

Não simule aprovação humana automaticamente nos testes de produção.

## 8. Organização e qualidade

Respeite a arquitetura modular já aprovada.

Evite abstrações desnecessárias, frameworks adicionais e novos documentos extensos.

Implemente somente o Backend Core e seus testes.

Não implemente ainda:

- VS Code Extension.
- Codex Adapter funcional.
- Execution Agent.
- PowerShell Executor.
- Execução de processos.
- MVP-T03 ou etapas posteriores.

## 9. Validação

Execute os testes disponíveis.

Se Maven ou Java não puderem ser executados corretamente:

- Identifique o problema real.
- Não declare testes aprovados sem executá-los.
- Não altere configurações globais.
- Apresente uma orientação objetiva para corrigir o ambiente.

Ao terminar, apresente:

1. Arquivos criados e modificados.
2. Arquitetura implementada.
3. Regras de segurança.
4. Testes executados e resultados reais.
5. Pendências e limitações.
6. Próximo incremento recomendado.

Não faça commit e não altere o estado de autorização de etapas futuras.