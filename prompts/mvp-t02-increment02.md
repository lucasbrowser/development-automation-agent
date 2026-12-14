# MVP-T02 — Incremento 2: Persistência PostgreSQL e API autenticada

Atue como engenheiro de software sênior responsável pela evolução do Backend Core do Development Automation Agent.

## 1. Contexto

O Incremento 1 foi implementado em `apps/api`.

Resultados informados:
- Java 21.
- Maven 3.9.16.
- 16 testes executados e aprovados.
- Domínio de autorização implementado.
- Porta AuthorizationPersistence definida.
- Adaptador de produção ainda inexistente.
- Nenhuma execução PowerShell.
- Codex App Server permanece `FAIL — EXECUTION BLOCKED`.

O MVP-T02 está autorizado.

## 2. Objetivo

Integrar o domínio existente a uma API HTTP autenticada e ao PostgreSQL, preservando a arquitetura e as decisões de segurança já aprovadas.

## 3. Inspeção antes da implementação

Leia o código efetivamente implementado no Incremento 1.

Verifique especialmente:
- AuthorizationPersistence.
- ApprovalManager.
- AuthorizationService.
- PolicyEngine.
- Contratos de auditoria.
- Testes existentes.
- Estrutura Maven.
- Decisões arquiteturais T-01.
- Documentação de segurança.

Não reescreva componentes que já funcionam sem justificativa técnica.

Identifique problemas de contrato ou segurança antes de iniciar alterações.

## 4. Verificação do ambiente PostgreSQL

Investigue se existe uma instância PostgreSQL acessível no Windows ou WSL.

Verifique:
- disponibilidade de servidor;
- conectividade;
- versão;
- possibilidade de criação de banco de desenvolvimento;
- disponibilidade de credenciais apropriadas.

Não exponha senhas nos logs.

Não altere configurações globais.

Não presuma que Docker está disponível.

Se não existir PostgreSQL acessível, apresente a alternativa mínima para disponibilizá-lo e não simule integração real.

## 5. Adaptador PostgreSQL

Implemente o adaptador da porta AuthorizationPersistence.

Requisitos:

- Migrations versionadas.
- Persistência durável.
- Transações.
- Consumo atômico de autorizações.
- Proteção contra replay entre múltiplas instâncias.
- Controle de expiração.
- Integridade referencial.
- Persistência correlacionada de auditoria.

O consumo de uma autorização e o registro de sua decisão devem possuir garantias transacionais.

Investigue a utilização de bloqueio de linha ou atualização condicional atômica para impedir consumo concorrente.

Não dependa exclusivamente de sincronização Java em memória.

## 6. API HTTP autenticada

Implemente somente os endpoints necessários para o fluxo inicial:

- Criar solicitação de operação.
- Consultar solicitação e seu estado.
- Aprovar solicitação.
- Rejeitar solicitação.

A identidade do aprovador deve vir do contexto autenticado.

Não confie em userId ou approverId fornecidos livremente pelo cliente.

Preserve as decisões de T-01:
- Backend vinculado a loopback.
- Autenticação por instalação.
- Proteção contra acesso não autorizado.
- Validação de origem quando aplicável.
- Respostas de erro sem exposição de informações sensíveis.

Não introduza autenticação desnecessariamente complexa.

## 7. Limites de execução

Esta etapa não autoriza:

- Criar arquivos reais.
- Iniciar processos PowerShell.
- Implementar o Execution Agent.
- Habilitar execução via Codex.
- Implementar a VS Code Extension.
- Iniciar MVP-T03.
- Retomar o T-02 do SDD.

O Backend deve continuar limitado à solicitação, decisão, aprovação, autorização e persistência.

## 8. Testes obrigatórios

Implemente testes de integração utilizando PostgreSQL real.

Cubra:

1. Persistência de solicitações.
2. Consulta de estados.
3. Aprovação autenticada.
4. Rejeição autenticada.
5. Rejeição de usuário não autenticado.
6. Identidade do aprovador derivada da autenticação.
7. Expiração persistida.
8. Consumo único em concorrência entre transações.
9. Replay após reinicialização do Backend.
10. Atomicidade entre consumo e auditoria.
11. Rollback diante de falha de persistência.
12. Recuperação dos registros após reinicialização.

Os testes unitários existentes devem continuar passando.

Se não houver PostgreSQL disponível, não declare os testes de integração aprovados.

## 9. Critérios de aceite

A implementação somente será considerada concluída quando:

- O Backend conseguir persistir e recuperar solicitações.
- A API exigir autenticação válida.
- A identidade do aprovador não puder ser falsificada pelo cliente.
- O consumo de autorização for atômico no PostgreSQL.
- O replay for bloqueado mesmo após reinicialização.
- A auditoria possuir garantias transacionais.
- Os testes de integração com PostgreSQL real forem aprovados.

## 10. Entrega

Apresente:
- Arquivos criados e modificados.
- Migrations.
- Contratos HTTP.
- Estratégia de autenticação.
- Garantias transacionais.
- Testes executados e resultados reais.
- Pendências e limitações.

Não faça commit.
Não altere autorizações futuras.
Não modifique o estado da spike Codex.