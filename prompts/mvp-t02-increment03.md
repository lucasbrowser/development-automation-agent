# MVP-T02 — Incremento 3: Execution Agent e PowerShell Executor

Atue como engenheiro de software sênior especializado em segurança de execução local, Java 21, PowerShell e comunicação entre processos.

## 1. Contexto

O projeto Development Automation Agent possui:

- Backend Core em `apps/api`.
- Domínio de autorização implementado.
- API HTTP autenticada.
- Persistência PostgreSQL.
- Migrations Flyway.
- 23 testes aprovados no Incremento 2.
- Operação inicial `workspace.create_demo_file`.

A operação cria, quando executada, o arquivo `.mvp-t02-demo.txt`, com conteúdo fixo, sem sobrescrita.

O MVP-T02 está autorizado.

A execução via Codex App Server permanece completamente bloqueada, com resultado `FAIL — EXECUTION BLOCKED`.

## 2. Objetivo

Implementar o Execution Agent e o PowerShell Executor, integrados ao Backend existente.

O Agent deverá receber operações autorizadas do Backend, validar novamente seus parâmetros e encaminhá-las exclusivamente ao Executor.

O PowerShell Executor será o único componente autorizado a criar processos PowerShell.

## 3. Inspeção obrigatória

Antes de implementar:

- Leia `AGENTS.md`.
- Inspecione integralmente `apps/api`.
- Analise os contratos de autorização existentes.
- Analise o consumo atômico da autorização.
- Analise a persistência e auditoria.
- Consulte ADRs e documentos de segurança de T-01.
- Verifique a localização e a disponibilidade do Windows PowerShell 5.1 no ambiente de execução.

Não reescreva o Backend sem necessidade.

Identifique os contratos mínimos que precisam ser acrescentados.

## 4. Comunicação Backend → Agent

Implemente uma comunicação autenticada e restrita ao ambiente local.

Requisitos:

- Somente o Backend pode solicitar execução.
- O Agent não aceita solicitações anônimas.
- O Agent não confia em dados enviados diretamente pela Extension ou Codex.
- A autorização deve ser validada no Backend antes do despacho.
- O Agent deve validar novamente a operação e os parâmetros.
- O despacho deve ser correlacionado com a autorização e a solicitação original.
- Não permita execução de operações arbitrárias.

O Agent não deve possuir mecanismo para conceder aprovações.

## 5. PowerShell Executor

O Executor deverá:

- Ser o único componente que cria processos PowerShell.
- Aceitar exclusivamente operações tipadas conhecidas.
- Rejeitar comandos, scripts e argumentos arbitrários.
- Validar o workspace autorizado.
- Validar o caminho de destino.
- Validar que o arquivo não existe.
- Utilizar conteúdo fixo definido pelo contrato.
- Criar somente `.mvp-t02-demo.txt`.
- Não sobrescrever arquivos.
- Aplicar timeout.
- Capturar resultado e erros de forma controlada.

Não construa comandos concatenando entradas do usuário.

Não aceite caminho de executável, script ou parâmetros PowerShell fornecidos pelo cliente.

Utilize a API de processos de forma segura, com argumentos estruturados.

## 6. Segurança e autorização

A autorização precisa permanecer vinculada a:

- Operação e versão.
- Workspace.
- Destino.
- Conteúdo.
- Identificador da autorização.
- Prazo de validade.
- Estado de consumo.

O Backend deve ser a autoridade central de autorização.

O Agent não pode transformar uma autorização negada em execução.

Uma autorização consumida não pode ser reutilizada.

Em caso de dúvida sobre o estado de execução, não repetir automaticamente a operação.

A aprovação humana continua sendo requisito. O principal `local-installation` representa a instalação autenticada, não uma identidade pessoal. Não apresente essa identidade como comprovação nominal de uma pessoa.

## 7. Auditoria e falhas

Registrar:

- Despacho solicitado.
- Autorização validada.
- Execução iniciada.
- Execução concluída.
- Execução rejeitada.
- Timeout.
- Cancelamento.
- Resultado indeterminado.

Não registrar segredos.

Não repetir automaticamente execuções interrompidas ou com resultado ambíguo.

## 8. Testes obrigatórios

Criar testes para:

1. Operação autorizada.
2. Operação desconhecida.
3. Autorização inexistente.
4. Autorização expirada.
5. Autorização já consumida.
6. Parâmetros divergentes.
7. Workspace não autorizado.
8. Arquivo de destino já existente.
9. Falha de autenticação Backend-Agent.
10. Timeout.
11. Cancelamento.
12. Resultado indeterminado.
13. Garantia de que somente o Executor cria processos PowerShell.

Utilize processos simulados nos testes unitários.

Para testes reais, utilize workspace temporário isolado e PowerShell controlado.

Não utilize o workspace real do projeto como destino de teste.

## 9. Limites

Não implementar:

- Codex App Server.
- Codex Adapter funcional.
- VS Code Extension.
- Operações adicionais.
- Execução arbitrária de comandos.
- MVP-T03 ou etapas posteriores.

Não retomar o T-02 do SDD.

## 10. Entrega

Apresente:

1. Arquitetura implementada.
2. Contratos Backend-Agent.
3. Implementação do Executor.
4. Arquivos criados e modificados.
5. Testes executados e resultados reais.
6. Evidências de que somente o Executor cria processos PowerShell.
7. Limitações e riscos restantes.

Não faça commit.
Não altere autorizações futuras.
Não habilite execução pelo Codex.