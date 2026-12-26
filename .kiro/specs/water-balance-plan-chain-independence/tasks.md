# Implementation Plan: cadeia independente por plano e plano ativo por flag (water-balance-plan-chain-independence)

## Overview

Plano em fases, no ritmo do projeto: ao fim de cada fase, compilar, rodar os testes, informar o que foi feito, as decisões e as pendências, e aguardar a aprovação do usuário antes da fase seguinte. Uma fase só é dada como concluída depois de verificar build e testes de fato, conferindo os números em `build/test-results` e no JaCoCo, não só o `BUILD SUCCESSFUL`.

Java 21, Spring Boot 3.3.5, Gradle Kotlin DSL. Documentação nova em pt-br; identificadores em inglês.

Comando de verificação (PowerShell, a partir de `c:\dev\saas-manejo-irrigacao-be`):
```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-21.0.13.1"; $env:GRADLE_EXIT_CONSOLE = "1"; .\gradlew.bat test integrationTest --no-daemon --console=plain
```
As fases com `integrationTest` precisam do Docker Desktop aberto (`docker version`). A última fase roda `clean test integrationTest jacocoTestCoverageVerification`.

Regras para todas as fases:
- Não alterar `requirements.md` nem `design.md` sem aprovação do usuário.
- Não alterar fórmula do `WaterBalanceCalculator` (ETc, CAD, AFDi, AFDf, DH, recomendação, LA).
- Nos testes existentes mudam só nomes, dados de entrada e dublês, nunca valores esperados.
- Nenhum nome de constraint ou índice pode conter `manual_irrigation`.
- A V12 vai no mesmo release do código.

## Tasks

- [x] 1. Fase 1: Domínio do cálculo (cadeia por plano)
  - [x] 1.1 Ler `WaterBalanceCalculator`, `WaterBalanceInputs` e `NoRecommendationReason` e documentar, em teste, como o primeiro dia é decidido hoje
    - _Requirements: 1.6_
  - [x] 1.2 Renomear `firstDayOfFirstPlan` para `firstDayOfPlan` em `WaterBalanceInputs`
    - Sem `firstPlanOfArea` (Requisito 2 removido).
    - Nota da execução: o calculador (metodologia 3.0) não emite motivo de bloqueio nem tem regra de referência do TR. O usuário aprovou remover o Requisito 2.
    - _Requirements: 1.1, 1.6_
  - [x] 1.3 Testes do calculador: primeiro dia de plano (AFDi = CAD × F, DH = AFDi − AFDf) e validações do record
    - _Requirements: 1.1, 1.6_
  - [x] 1.4 Subir `METHODOLOGY_VERSION` para "5.0" e atualizar os testes que citam a versão
    - _Requirements: 7.1_
  - [x] 1.5 Verificação da fase (`test`) e relato
- [x] 2. Fase 2: Plano ativo (domínio, banco e API do plano)
  - [x] 2.1 Conferir os nomes reais de colunas em V5 a V11 e criar a V12 (coluna `active`, preenchimento de `end_date`, `NOT NULL`, índice único parcial)
    - _Requirements: 6.1, 6.2, 6.3, 6.5_
  - [x] 2.2 `ManagementPlan`: campo `active`, `endDate` obrigatória, remover `isActive()` por data; ajustar entidade, mapeadores, DTOs e MapStruct
    - _Requirements: 4.1, 4.2, 4.8_
  - [x] 2.3 `ManagementPlanService`: remover a checagem de sobreposição, validar um ativo por área (422), manter a regra do último dia calculado
    - _Requirements: 4.3, 4.4, 4.5, 4.6, 4.9_
  - [x] 2.4 Repositório: `findActiveByArea` e `findActiveCoveringDate`; tradução da violação do índice parcial para o 422
    - _Requirements: 4.4, 4.7, 5.1_
    - Nota da execução: `findActiveByArea` passou a ler a flag e o índice traduzido é `uq_management_plan_one_active_per_area`. `findCoveringDate` só perdeu o caso `end_date` nulo; a troca por `findActiveCoveringDate` fica para a 3.1, junto com o `resolvePlan`.
  - [x] 2.5 Testes unitários e de integração (`MigrationIntegrationTest` com planos antigos, API de planos 400/422, índice parcial)
    - _Requirements: 4, 6_
  - [x] 2.6 Verificação da fase (`test integrationTest`) e relato
- [x] 3. Fase 3: Serviço de balanço (cálculo)
  - [x] 3.1 `resolvePlan` pelo plano ativo e período (422 sem plano ativo e fora do período; fim do 400 anterior ao primeiro plano)
    - _Requirements: 5.1, 5.2, 5.3, 5.4_
  - [x] 3.2 Cadeia por plano em `calculate`: lacuna de `startDate` a `date − 1`, repositório por `plan_id` (`findCurrentByPlan`, `firstMissingDateForPlan`), mensagem nova
    - Nota da execução: a leitura do dia anterior usa `findCurrent` filtrado pelo `plan_id` do plano, sem criar `findCurrentByPlan` (há uma linha corrente por área e data). Domínio ganhou `activate()` e `deactivate()`; o harness dos testes unitários ativa o plano que cobre o dia antes de calcular.
    - _Requirements: 1.1 a 1.7_
  - [x] 3.3 Testes unitários e de integração: plano novo sem dias intermediários, lacuna dentro do plano, plano antigo inativo, datas fora do período
    - _Requirements: 1, 5_
  - [x] 3.4 Verificação da fase (`test integrationTest`) e relato
- [x] 4. Fase 4: Reprocessamento
  - [x] 4.1 Plano de cada dia pelo `plan_id` do balanço; cadeia por plano e fronteira entre planos
    - _Requirements: 3.1, 3.2, 3.3_
    - Nota da execução: antecipada para a Fase 3. Sem ela, cálculo (cadeia por plano) e reprocessamento (cadeia contínua da área) dariam valores diferentes para os mesmos dados, e os testes ponta a ponta de troca de plano não fechariam.
  - [x] 4.2 Testes: reprocessar plano inativo, cadeia com dois planos, tudo-ou-nada preservado, LA já gravado
    - _Requirements: 3_
  - [x] 4.3 Propriedade jqwik: a cadeia de um plano não depende dos balanços do plano anterior
    - _Requirements: 1.1, 1.3_
  - [x] 4.4 Verificação da fase (`test integrationTest`) e relato
- [x] 5. Fase 5: Documentação e verificação final
  - [x] 5.1 ADR-009 (cadeia independente e plano ativo por flag), README (rollback manual da V12, contrato do plano) e OpenAPI
    - _Requirements: 7.4, 8.1_
  - [x] 5.2 Corrigir o handoff (`.kiro/steering/project-handoff.md`): decisões 16 a 18, definição de plano ativo, versão "5.0", V12 e contagem de testes
    - _Requirements: 7.4_
  - [x] 5.3 Verificação completa `clean test integrationTest jacocoTestCoverageVerification`, conferindo números nos relatórios e a cobertura de 80%
    - _Requirements: 8.3_
  - [x] 5.4 Aguardar a aprovação do usuário para encerrar a spec (aprovada em 25/12/2026)
- [x] 6. Fase 6: Taxa do aspersor opcional no pivô central (acrescentada em 25/12/2026)
  - [x] 6.1 Domínio e serviço: taxa obrigatória só no aspersor (POST e PUT), sistema inválido continua exigindo a taxa
    - _Requirements: 9.1 a 9.5_
  - [x] 6.2 Calculador, persistência, DTOs e OpenAPI aceitando taxa nula; V13 com CHECKs
    - _Requirements: 9.6, 9.7_
  - [x] 6.3 Testes unitários (`PivotWithoutSprinklerRateTest`) e de integração (`PivotWithoutSprinklerRateApiIntegrationTest`), ajustes da propriedade 14 e do teste de entradas nulas
    - _Requirements: 9_
  - [x] 6.4 README (contrato e rollback da V13), nota no ADR-009 e handoff
  - [x] 6.5 Verificação completa `clean test integrationTest jacocoTestCoverageVerification`