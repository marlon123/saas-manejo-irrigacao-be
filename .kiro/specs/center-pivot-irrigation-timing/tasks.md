# Implementation Plan: Tempo de irrigação do pivô central (center-pivot-irrigation-timing)

## Overview

Plano de implementação em fases, no ritmo do projeto: ao fim de cada fase, compilar, rodar os testes, informar o que foi feito, as decisões e as pendências, e aguardar a aprovação do usuário antes da fase seguinte. Uma fase só é dada como concluída depois de verificar build e testes de fato, conferindo os números nos relatórios (`build/test-results` e JaCoCo), não só o `BUILD SUCCESSFUL`.

A linguagem de implementação é Java 21 (Spring Boot 3.3.5, Gradle Kotlin DSL), a mesma do restante do projeto. Documentação nova em pt-br; identificadores de código em inglês.

Esta revisão do plano move o tipo de sistema de irrigação para o **plano de manejo**: o enum `ManagementPlanIrrigationSystem` (`SPRINKLER`, `CENTER_PIVOT`) vira campo obrigatório `irrigationSystem` do `ManagementPlan`, gravado em `management_plans.irrigation_system` pela migração **V10**. As colunas do pivô em `daily_water_balance` passam para a migração **V11**. O critério de aplicação é o plano do dia (`resolvePlan`), sem `findById` da `Area`. O campo `irrigationSystemType` da área fica como legado, obsoleto no OpenAPI e fora de qualquer cálculo. A Fase 1 (domínio do pivô) foi preservada; foi inserida a nova Fase 2 (plano de manejo) e as fases seguintes foram renumeradas (antigas 2 a 7, agora 3 a 8).

Esta revisão também faz o balanço gravar o sistema de irrigação do plano do dia (`daily_water_balance.irrigation_system`, na V11; exposto em `inputs.irrigationSystem`), nulo nos balanços anteriores e sem backfill (Requisito 12).

Comando de verificação de cada fase (PowerShell, a partir de `C:\dev\saas-manejo-irrigacao`):

```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-21.0.13.0.3"; $env:GRADLE_EXIT_CONSOLE = "1"; .\gradlew.bat test integrationTest --no-daemon --console=plain
```

A Fase 1 usa só `test` (não precisa de Docker). Da Fase 2 em diante, a verificação inclui `integrationTest` (Docker Desktop aberto; confirmar com `docker version`). A Fase 8 roda `clean test integrationTest jacocoTestCoverageVerification`.

Regras que valem para todas as fases:

- Não alterar `requirements.md` nem `design.md` desta spec.
- Não alterar nenhuma fórmula do `WaterBalanceCalculator` (ETc, CAD, AFDi, AFDf, DH, recomendação, LA). Só a constante `METHODOLOGY_VERSION` e o Javadoc mudam.
- Nos testes existentes mudam só nomes, rótulos, dados de entrada (`irrigationSystem` dos planos) e dublês, nunca valores esperados de ETc, CAD, AFDi, AFDf, DH, recomendação ou LA. Nos dados de teste, o padrão é `SPRINKLER`, para preservar o `DH ÷ Sprinkler_Rate` esperado.
- Nenhum nome de constraint de `daily_water_balance` ou de `management_plans` pode conter `manual_irrigation` (`ForeignKeyViolationTranslator`).
- O `IrrigationSystemType` e o campo `irrigationSystemType` da área não mudam de tipo, de opcionalidade nem de coluna. Nenhum código de cálculo os lê.
- As migrações V10 e V11 vão no mesmo release do código (`ddl-auto: validate`).
- Trabalhar somente em `C:\dev\saas-manejo-irrigacao`.

## Tasks

- [x] 1. Fase 1: Domínio da seleção do pivô
  - [x] 1.1 Criar `PivotTimingStatus`, `PivotConfiguration` e `PivotTimingResult`
    - Em `com.irrigation.domain.waterbalance`: enum com `CONFIGURATION_FOUND` e `REIRRIGATION_REQUIRED`.
    - `PivotConfiguration` (record): `int speedPercent`, `BigDecimal depthMm`, `BigDecimal lapTimeHours`. Exigir valores positivos e `depthMm` com no máximo 1 casa (`DecimalPlaces.exceeds`), sem normalizar nem arredondar.
    - `PivotTimingResult` (record): `status` e `configuration`, com `speedPercent()`, `depthMm()` e `lapTimeHours()` por delegação.
    - Sem dependência de Spring, JPA ou relógio.
    - _Requirements: 1.3, 1.6_

  - [x] 1.2 Criar `PivotDepthTable` com as 19 configurações
    - `standard()` com as 19 linhas do Requisito 1.2, nesta ordem, em `BigDecimal` criado de `String` (preservar escalas `2.2`, `9.30`, `4.0` e `22.0`).
    - `of(List<PivotConfiguration>)` valida as invariantes (lista não vazia, velocidade estritamente decrescente, lâmina e tempo estritamente crescentes, valores maiores que zero, lâmina com no máximo 1 casa) e lança `IllegalStateException` em caso de violação. `standard()` chama `of`.
    - `rows()` devolve lista imutável e `max()` devolve a última linha (10%, 22,0, 74,40).
    - _Requirements: 1.1, 1.2, 1.3, 1.4, 1.5, 1.6_

  - [x] 1.3 Criar `PivotTimingCalculator`
    - Construtor recebe a `PivotDepthTable`. `select(BigDecimal waterDeficit)`: `NullPointerException` para nulo e `IllegalArgumentException` para DH menor ou igual a zero.
    - Calcular `roundedDh = dh.setScale(1, HALF_UP)` em uma única etapa sobre o valor exato. Percorrer a tabela e devolver a primeira linha com `depthMm.setScale(1, HALF_UP).compareTo(roundedDh) >= 0` como `CONFIGURATION_FOUND`. Se nenhuma cobrir, devolver `table.max()` como `REIRRIGATION_REQUIRED`.
    - Devolver os valores da tabela sem cálculo, interpolação nem arredondamento. O arredondamento existe só dentro do método.
    - _Requirements: 2.1, 2.2, 2.3, 2.4, 2.5, 2.6, 2.10, 3.1, 3.3, 3.4, 3.5, 4.8_

  - [x] 1.4 Estender `WaterBalanceResult` com `pivotTiming`
    - Novo componente anulável `PivotTimingResult pivotTiming` (último da lista). Manter o construtor de 9 argumentos delegando com `pivotTiming = null`.
    - `withPivotTiming(PivotTimingResult)` devolve cópia com `pivotTiming` e `operatingTimeHours = lapTimeHours.setScale(10)`. `withAppliedDepth` passa a copiar `pivotTiming`.
    - Invariante no construtor: `pivotTiming != null` implica `recommended` e `operatingTimeHours.compareTo(pivotTiming.lapTimeHours()) == 0`.
    - Não alterar `WaterBalanceCalculator` nesta fase (a versão "4.0" entra na Fase 3).
    - _Requirements: 4.2, 5.1, 5.2, 5.3, 5.5_

  - [x] 1.5 Escrever testes da tabela (Propriedade 1 e exemplos)
    - `PivotDepthTableInvariantsPropertyTest` (jqwik, mínimo de 100 tentativas): listas livres de `PivotConfiguration`, oráculo escrito de forma independente das invariantes.
    - **Property 1: Validação da tabela na construção**
    - **Validates: Requirements 1.4, 1.5**
    - `PivotDepthTableTest` (JUnit 5): as 19 linhas exatas (parametrizado, com `compareTo` e escala), lista imutável, `max()` igual à linha 19 e `standard()` construída pela mesma validação.
    - _Requirements: 1.2, 1.3, 1.4, 1.5, 9.1_

  - [x] 1.6 Escrever testes de propriedade da seleção (Propriedades 2 a 6)
    - `PivotTimingSelectionPropertyTest` (jqwik): DH em `[0,0001; 22,0499]`, em `[22,05; 10000]` (faixas separadas) e DH não positivo, `BigDecimal` com até 4 casas. Oráculo: filtro da tabela e `findFirst`. Um teste de propriedade por propriedade, com o comentário `Feature: center-pivot-irrigation-timing, Property N: <texto>`.
    - **Property 2: Seleção da primeira configuração que cobre o DH**
    - **Validates: Requirements 2.1, 2.5, 2.7, 2.8, 2.10**
    - **Property 3: Invariância sob o arredondamento a 1 casa**
    - **Validates: Requirements 2.2, 2.3**
    - **Property 4: Monotonicidade da seleção**
    - **Validates: Requirements 2.9**
    - **Property 5: Partição do status e configuração máxima**
    - **Validates: Requirements 3.1, 3.3, 3.6, 3.7**
    - **Property 6: DH não positivo é rejeitado**
    - **Validates: Requirements 2.6**

  - [x] 1.7 Escrever testes de exemplo do `PivotTimingCalculator` e do `WaterBalanceResult`
    - `PivotTimingCalculatorTest`: uma seleção por linha da tabela (DH igual à lâmina); fronteiras 2,2499 (linha 1), 2,25 (linha 2, 95%) e 2,2501; DH 0,0001, 2,0, 2,2, 22,0 e 22,04 (`CONFIGURATION_FOUND`); DH 22,05, 22,5 e 100,0 (`REIRRIGATION_REQUIRED`); exemplo de que o arredondamento em duas etapas daria resultado diferente (2,2499 não pode virar 2,3).
    - Testes de `WaterBalanceResult`: `withPivotTiming` (tempo igual ao de volta, escala 10), `withAppliedDepth` preservando `pivotTiming`, invariante do construtor e construtor de 9 argumentos com `pivotTiming` nulo.
    - _Requirements: 2.2, 2.3, 2.4, 3.4, 3.5, 5.1, 5.2, 9.2, 9.3_

  - [x] 1.8 Verificação da Fase 1
    - Rodar `test` (comando do Overview, só `test`), conferir os números em `build/test-results` e informar o que foi feito, as decisões e as pendências. Aguardar a aprovação do usuário antes da Fase 2.
    - Ensure all tests pass, ask the user if questions arise.

- [x] 2. Fase 2: Tipo de sistema de irrigação no plano de manejo (migração V10)
  - [x] 2.1 Criar o enum `ManagementPlanIrrigationSystem` e estender o agregado `ManagementPlan`
    - Em `com.irrigation.domain.model.enums`: `SPRINKLER` e `CENTER_PIVOT`, com `parse(String)` sensível a maiúsculas e minúsculas e sem `trim`, que lança `IllegalArgumentException` para nulo, vazio ou valor diferente dos dois, com mensagem "valor inválido; use SPRINKLER ou CENTER_PIVOT". Independente do `IrrigationSystemType`, que não é alterado. Sem dependência de Spring, JPA ou Jackson.
    - `ManagementPlan`: novo campo `irrigationSystem` como último parâmetro dos dois construtores e de `updateParameters(factor, rate, interval, irrigationSystem)`; novo método estático `validateIrrigationSystem` (`IllegalArgumentException("sistema de irrigação do plano é obrigatório")` se nulo), chamado na construção; `updateParameters` valida os quatro antes de alterar qualquer um; getter `getIrrigationSystem()`; Javadoc atualizado.
    - Para o projeto continuar compilando, ajustar provisoriamente os pontos de chamada em `src/main` (serviço e mapeador de persistência passam `SPRINKLER` até as tarefas 2.2 e 2.3) e em `src/test` (`new ManagementPlan(`), com `SPRINKLER` nos dados de teste.
    - _Requirements: 10.1, 10.2, 10.12_

  - [x] 2.2 Criar a migração V10 e mapear o campo na persistência do plano
    - `src/main/resources/db/migration/V10__management_plan_irrigation_system.sql`, só DDL, no padrão da V7: `ADD COLUMN irrigation_system VARCHAR(20) NOT NULL DEFAULT 'SPRINKLER'`, `ALTER COLUMN ... DROP DEFAULT` e `ADD CONSTRAINT chk_management_plans_irrigation_system CHECK (irrigation_system IN ('SPRINKLER', 'CENTER_PIVOT'))`. Sem `UPDATE`, sem tocar em `daily_water_balance` e sem copiar `areas.irrigation_system_type`.
    - `ManagementPlanEntity`: campo `irrigationSystem` com `@Enumerated(EnumType.STRING)` e `@Column(name = "irrigation_system", nullable = false, length = 20)`, com getter e setter.
    - `ManagementPlanPersistenceMapper` (manual): `toDomain` e `toEntity` passam a levar o campo, substituindo o `SPRINKLER` provisório da tarefa 2.1.
    - _Requirements: 10.3, 10.4, 10.12, 10.13, 11.5_

  - [x] 2.3 Estender `ManagementPlanInput`, `ManagementPlanOutput` e `ManagementPlanService`
    - `ManagementPlanInput`: novo componente `String irrigationSystem` (último), com Javadoc atualizado. `ManagementPlanOutput`: novo componente `ManagementPlanIrrigationSystem irrigationSystem`, preenchido em `from(plan)`.
    - `ManagementPlanService.create` e `update`: acrescentar ao bloco de formato (400) `v.build("irrigationSystem", input.irrigationSystem(), ManagementPlanIrrigationSystem::parse)`, acumulado com as demais violações em `violations[]` e antes das verificações 404 e 422. Sem valor padrão (nulo gera "é obrigatório").
    - `update` passa o sistema ao `new ManagementPlan(...)`. A troca do sistema é permitida a qualquer momento, inclusive com balanços já gravados (sem 422 novo); `plans.hasBalances` continua restrito à troca de cultura e solo. Atualizar Javadoc e comentário do método.
    - O log de criação e atualização do plano ganha `irrigationSystem`.
    - _Requirements: 10.5, 10.6, 10.7, 10.10, 8.8_

  - [x] 2.4 Estender os DTOs de apresentação do plano e marcar o campo da área como obsoleto
    - `ManagementPlanRequest`: componente final `String irrigationSystem` com `@Schema` em pt-br (obrigatório, valores `SPRINKLER` e `CENTER_PIVOT`, efeito no tempo de irrigação: aspersor `DH ÷ taxa`; pivô pela tabela). `ManagementPlanResponse`: `ManagementPlanIrrigationSystem irrigationSystem` com `@Schema` equivalente. `ManagementPlanDtoMapper` (MapStruct, `unmappedTargetPolicy = ERROR`) mapeia por nome, sem método novo. Nenhuma anotação de Bean Validation no campo (a validação é do serviço).
    - `AreaRequest.irrigationSystemType` e `AreaResponse.irrigationSystemType`: `@Schema(deprecated = true, nullable = true, description = "Obsoleto. Não é usado em nenhum cálculo. Informe o sistema de irrigação no plano de manejo (campo irrigationSystem)")`. Sem `@Deprecated` do Java, sem mudar tipo, opcionalidade, validação nem mapeamento. `Area`, `AreaService`, `AreaInput` e `AreaOutput` ficam sem alteração.
    - _Requirements: 10.8, 10.9, 11.1, 11.2, 11.3_

  - [x] 2.5 Atualizar os testes existentes que criam ou inserem planos (rótulo e contrato)
    - Localizar por busca `new ManagementPlan(`, `ManagementPlanInput(`, `ManagementPlanRequest(`, JSON de corpo de plano em testes de API e `INSERT INTO management_plans` em SQL de teste (por exemplo `ManagementPlanTrMigrationIntegrationTest`, `WaterBalanceTrIntervalApiIntegrationTest`, `LegacyBalanceBeforeV8ApiIntegrationTest`, `ManualIrrigationApiIntegrationTest`, `ApiLifecycleIntegrationTest` e os testes unitários de plano e de balanço) e acrescentar `irrigationSystem` (`SPRINKLER` por padrão). Testes de migração com destino anterior à V10 não mudam.
    - Mudam só dados de entrada e rótulos, nunca valores esperados. Conferir por diff.
    - _Requirements: 9.6, 9.15_

  - [x] 2.6 Escrever testes de exemplo do plano
    - `ManagementPlanIrrigationSystemTest`: `parse` dos dois valores e de `null`, `""`, `"sprinkler"`, `" SPRINKLER"` e `"DRIP"`; `values()` com exatamente dois elementos; o enum não é o `IrrigationSystemType`.
    - `ManagementPlanTest` (estender): construção e `updateParameters` com sistema nulo lançam `IllegalArgumentException` e nada muda; troca entre `SPRINKLER` e `CENTER_PIVOT`.
    - `ManagementPlanServiceTest` (estender): `create` e `update` com `irrigationSystem` ausente, inválido (`DRIP`) e válido; violação acumulada com outra (TR ausente) em `violations[]` com o campo `irrigationSystem`; troca do sistema com `hasBalances` verdadeiro não é recusada; troca de cultura e solo continua recusada.
    - `ManagementPlanControllerTest` e `ManagementPlanPersistenceMapperTest` (estender): `irrigationSystem` no corpo da resposta, no 400 e nas duas direções do mapeamento.
    - _Requirements: 10.1, 10.2, 10.5, 10.6, 10.7, 10.8, 10.10, 10.13_

  - [x] 2.7 Escrever teste de propriedade da conversão e validação (Propriedade 14)
    - `ManagementPlanIrrigationSystemPropertyTest` (jqwik): strings arbitrárias (os dois nomes válidos, minúsculas, espaços, nomes de `IrrigationSystemType` como `DRIP` e `FURROW`, vazio e nulo) e combinações de outras violações (F, taxa, TR) no `ManagementPlanInput`, com `ManagementPlanService` e repositórios dublê.
    - **Property 14: Conversão e validação do sistema de irrigação do plano**
    - **Validates: Requirements 10.1, 10.5, 10.6, 10.10**

  - [x] 2.8 Escrever teste de propriedade da ida e volta do plano (Propriedade 15)
    - `ManagementPlanIrrigationSystemPersistencePropertyTest` (jqwik): `ManagementPlan` gerados com os dois sistemas; `ManagementPlanPersistenceMapper` (domínio, entidade, domínio) e `ManagementPlanOutput.from` devolvem o mesmo `irrigationSystem`.
    - **Property 15: Ida e volta do plano com o sistema de irrigação**
    - **Validates: Requirements 10.8, 10.12, 10.13**

  - [x] 2.9 Escrever `ManagementPlanIrrigationSystemMigrationIntegrationTest`
    - Testcontainers (PostgreSQL 16, `@Tag("integration")`, base `PostgresIntegrationTest`): Flyway com destino V9, inserir planos, aplicar a V10 e verificar que todos ficaram com `SPRINKLER`, que a coluna é `NOT NULL` sem `DEFAULT` (`information_schema.columns`), que a constraint recusa valor fora de `SPRINKLER` e `CENTER_PIVOT`, que a V10 não copiou o `irrigation_system_type` da área (área `CENTER_PIVOT` com plano `SPRINKLER`) e que nenhum balanço foi alterado ou recriado (contagem e `revision`).
    - _Requirements: 10.3, 10.4, 11.5, 9.9_

  - [x] 2.10 Escrever `ManagementPlanIrrigationSystemApiIntegrationTest`
    - Criação, atualização, consulta e listagem de plano com `irrigationSystem` (ida e volta pelo banco); 400 com `violations[]` para campo ausente, valor inválido (`DRIP`, minúsculas) e para a combinação com outra violação.
    - _Requirements: 10.5, 10.6, 10.7, 10.8, 10.10, 10.13, 9.10_

  - [x] 2.11 Verificação da Fase 2
    - Rodar `test integrationTest`, conferir os números nos relatórios e informar o que foi feito, as decisões e as pendências (inclusive a mudança de contrato de `POST` e `PUT` de planos e o PV-12). Aguardar a aprovação do usuário antes da Fase 3.
    - Ensure all tests pass, ask the user if questions arise.

- [ ] 3. Fase 3: Aplicação, versão "4.0" e orquestração pelo plano do dia
  - [ ] 3.1 Ajustar `WaterBalanceService` para acionar o pivô pelo plano do dia
    - Campo `PivotTimingCalculator` criado no construtor com `PivotDepthTable.standard()` (a tabela inconsistente derruba a criação do bean). A assinatura do construtor do serviço não muda.
    - **Manter `areas.existsById` (404) em `calculate` e `reprocess`; não ler a `Area` nem o `IrrigationSystemType`** (nenhum `findById` de `Area`). A ordem das verificações não muda.
    - Método estático de pacote `applyOperatingTime(ManagementPlanIrrigationSystem, WaterBalanceResult, PivotTimingCalculator)`: só em `CENTER_PIVOT` com dia recomendado chama `withPivotTiming(select(DH))`; demais casos devolvem o resultado inalterado. Em `calculate`, chamar depois de `calculator.calculate(inputs)` com `plan.getIrrigationSystem()` do plano resolvido por `resolvePlan`. Em `reprocess`, chamar dentro do laço, antes do `if (laAlreadyRecorded(old))`, com o plano resolvido para a data de cada dia.
    - Tornar `laAlreadyRecorded` visível no pacote para teste e manter a regra de versão maior ou igual a 3.
    - Acrescentar `irrigationSystem` e `pivotStatus` (nulo quando ausente) ao `log.info("Balanço hídrico calculado: ...")`.
    - Não usar `Sprinkler_Rate` nem a eficiência da área no pivô.
    - Registrar o sistema do plano no resultado (DD-14, Requisito 12). Em `WaterBalanceResult` (criado na Fase 1 sem o enum do plano): acrescentar o componente anulável `ManagementPlanIrrigationSystem irrigationSystem` depois de `pivotTiming`, o método `withIrrigationSystem`, a cópia de `irrigationSystem` em `withAppliedDepth` e `withPivotTiming`, e ampliar a invariante do construtor (`pivotTiming != null` implica `irrigationSystem == CENTER_PIVOT`); `withPivotTiming` passa a exigir `irrigationSystem == CENTER_PIVOT` (`IllegalStateException` caso contrário). Manter o construtor de 9 argumentos com `irrigationSystem = null`. Ajustar os testes da Fase 1 que chamam `withPivotTiming` (1.7) para definir antes o sistema, sem mudar valores esperados.
    - `applyOperatingTime` começa com `result.withIrrigationSystem(system)` e só então aplica o pivô quando `CENTER_PIVOT` e dia recomendado. Assim todo balanço calculado ou reprocessado carrega o sistema do plano do dia, inclusive dia não recomendado. O `WaterBalanceCalculator` e o `WaterBalanceInputs` não mudam, e o sistema gravado não é entrada de nenhuma fórmula.
    - _Requirements: 4.1, 4.2, 4.3, 4.7, 4.9, 5.4, 8.3, 8.4, 8.5, 8.7, 8.8, 8.10, 12.1, 12.2, 12.6, 12.13_

  - [ ] 3.2 Subir a versão da metodologia para "4.0" e atualizar os testes que afirmam "3.0"
    - Em `WaterBalanceCalculator`, `METHODOLOGY_VERSION = "4.0"` e Javadoc dizendo que, em plano de pivô central, o serviço substitui o `Operating_Time`. Nenhuma fórmula, limiar ou escala muda. `WATER_BALANCE_AFD` continua o identificador.
    - Atualizar o rótulo "3.0" para "4.0" em `WaterBalanceTrIntervalApiIntegrationTest` (`$.control.methodologyVersion` e `methodology_version` do banco) e em qualquer outro teste que afirme a versão vigente, localizado por busca de `"3.0"` e `methodologyVersion` em `src/test`. Não alterar as ocorrências de "1.0" e "2.0" que representam balanços legados nem os valores esperados.
    - _Requirements: 8.6, 8.7, 9.6_

  - [ ] 3.3 Ajustar os dublês dos testes do serviço de balanço
    - Os dublês de plano (`ManagementPlanRepository` em memória ou mocks) nos testes de `WaterBalanceService` passam a construir o `ManagementPlan` com `irrigationSystem` explícito (`SPRINKLER` por padrão). Os dublês de `AreaRepository` continuam com `existsById`, sem mudança.
    - É mudança de dublê, não de valor esperado.
    - _Requirements: 4.9, 9.6, 9.15_

  - [ ] 3.4 Escrever testes de propriedade da política de tempo (Propriedades 7 a 10)
    - `PivotOperatingTimePolicyPropertyTest` (jqwik), reaproveitando `WaterBalanceArbitraries`, com `ManagementPlanIrrigationSystem` gerado e taxas de aspersor distintas. Chama o método estático `applyOperatingTime`, sem Spring nem repositórios.
    - **Property 7: Escopo pelo sistema do plano e tempo de funcionamento**
    - **Validates: Requirements 4.1, 4.2, 4.3, 5.1, 5.2, 5.3**
    - **Property 8: Preservação das fórmulas do balanço**
    - **Validates: Requirements 4.5, 4.6, 4.8**
    - **Property 9: Independência da taxa do aspersor em plano de pivô**
    - **Validates: Requirements 5.4**
    - **Property 10: Distribuição do tempo em horas inteiras e minutos**
    - **Validates: Requirements 5.5**

  - [ ] 3.5 Escrever teste de propriedade da regra do LA gravado (Propriedade 13)
    - `LaAlreadyRecordedPropertyTest` (jqwik): versões `major.minor` com `major` de 1 a 99; verdadeiro se e somente se `major >= 3`, inclusive "4.0".
    - **Property 13: Regra do LA já gravado por versão**
    - **Validates: Requirements 8.5, 8.7**

  - [ ] 3.6 Escrever teste de propriedade da independência do tipo legado da área (Propriedade 16)
    - `LegacyAreaTypeIndependencePropertyTest` (jqwik): `WaterBalanceService` com repositórios em memória; área com qualquer `IrrigationSystemType` ou nulo; mesmo plano e mesmos dados diários; o balanço (ETc, CAD, AFDi, AFDf, DH, recomendação, LA, `operatingTime` e `pivotTiming`) é o mesmo e depende só do `irrigationSystem` do plano do dia.
    - **Property 16: Independência do tipo de sistema da área**
    - **Validates: Requirements 4.9, 11.4, 11.5**

  - [ ] 3.7 Escrever teste de propriedade do reprocessamento por plano (Propriedade 17)
    - `PivotReprocessPerPlanPropertyTest` (jqwik): dois ou três planos sequenciais com sistemas gerados, cadeia de dias já calculados, `reprocess` com repositórios em memória (o `InMemoryDailyWaterBalanceRepository` existente e dublês de plano, solo, cultura e meteorologia); `pivotTiming` presente se e somente se o plano do dia é `CENTER_PIVOT` e o dia é recomendado, `operatingTime` conforme a tabela de verdade, LA gravado preservado.
    - **Property 17: Sistema aplicado por dia no reprocessamento**
    - **Validates: Requirements 8.3, 8.4, 8.10**

  - [ ] 3.8 Escrever teste de propriedade do sistema gravado no balanço (Propriedade 18)
    - `RecordedIrrigationSystemPropertyTest` (jqwik): dois ou três planos sequenciais com sistemas gerados, dias recomendados e não recomendados, `calculate` seguido de `reprocess` com repositórios em memória (o `InMemoryDailyWaterBalanceRepository` existente e dublês de plano, solo, cultura e meteorologia). Cada balanço gravado tem `irrigationSystem` igual ao do plano do dia (inclusive em dia não recomendado), `pivotTiming` presente implica `CENTER_PIVOT`, e a revisão substituída mantém o `irrigationSystem` que já tinha.
    - **Property 18: Sistema gravado no balanço igual ao do plano do dia**
    - **Validates: Requirements 12.1, 12.2, 12.6**

  - [ ] 3.9 Escrever testes de exemplo do serviço
    - Em `WaterBalanceServiceTest` e `WaterBalanceReprocessTest`: o balanço de cada caso abaixo grava `irrigationSystem` igual ao do plano (inclusive dia não recomendado e plano `SPRINKLER`); `withIrrigationSystem` e a invariante ampliada de `WaterBalanceResult` (`withPivotTiming` sem `CENTER_PIVOT` lança `IllegalStateException`); plano `CENTER_PIVOT` com `CONFIGURATION_FOUND`; com `REIRRIGATION_REQUIRED` (DH, AFDf e LA inalterados, `operatingTime` de 74,40 h); com dia não recomendado (tempo 0, `pivotTiming` nulo); plano `SPRINKLER` (`DH ÷ Sprinkler_Rate`); área com `irrigationSystemType` ausente, `CENTER_PIVOT`, `SPRINKLER` ou `DRIP` produzindo o mesmo balanço para o mesmo plano; `verify(areas, never()).findById(any())`; área inexistente (404 na mesma ordem das verificações); versão "4.0" nas novas revisões; reprocessamento atravessando planos de tipos diferentes; LA copiado das revisões "3.0" ou posteriores.
    - _Requirements: 3.2, 4.1, 4.2, 4.3, 4.9, 5.1, 5.2, 5.3, 8.3, 8.4, 8.5, 8.6, 8.10, 9.13, 12.1, 12.2, 12.6_

  - [ ] 3.10 Verificação da Fase 3
    - Rodar `test integrationTest`, conferir os números nos relatórios e informar o que foi feito, as decisões e as pendências (inclusive a divergência entre o LA copiado e a lâmina escolhida no reprocessamento). Aguardar a aprovação do usuário antes da Fase 4.
    - Ensure all tests pass, ask the user if questions arise.

- [ ] 4. Fase 4: Persistência do pivô no balanço (migração V11)
  - [ ] 4.1 Criar a migração `V11__pivot_timing.sql`
    - Aditiva: `ADD COLUMN` de `pivot_timing_status VARCHAR(30)`, `pivot_speed_percent INTEGER`, `pivot_depth_mm NUMERIC(5,1)` e `pivot_lap_time_hours NUMERIC(6,2)`, mais `irrigation_system VARCHAR(20)` (sistema do plano no momento do cálculo, DD-14), todas anuláveis, sem `UPDATE`, sem backfill, sem renomear nem remover colunas.
    - Constraints do design: `chk_daily_water_balance_pivot_all_or_none`, `chk_daily_water_balance_pivot_status`, `chk_daily_water_balance_pivot_values`, `chk_daily_water_balance_pivot_reirrigation`, `chk_daily_water_balance_pivot_operating_time`, `chk_daily_water_balance_irrigation_system` (somente `SPRINKLER`, `CENTER_PIVOT` ou nulo) e `chk_daily_water_balance_pivot_system` (resultado do pivô presente exige `irrigation_system = 'CENTER_PIVOT'`). Nenhum nome contém `manual_irrigation`.
    - Não alterar o trigger de imutabilidade da V6 (a comparação por `to_jsonb` já cobre as colunas novas, inclusive `irrigation_system`).
    - _Requirements: 6.2, 6.3, 6.4, 6.5, 6.7, 8.2, 12.3, 12.4, 12.5, 12.8_

  - [ ] 4.2 Mapear as colunas na entidade e no mapeador de persistência do balanço
    - `DailyWaterBalanceEntity`: campo `irrigationSystem` (`@Enumerated(EnumType.STRING)`, `@Column(name = "irrigation_system", length = 20)`, `updatable = false`, anulável) e quatro campos do pivô `updatable = false`, anuláveis (`pivotTimingStatus` com `length = 30`, `pivotSpeedPercent`, `pivotDepthMm` com `precision = 5, scale = 1`, `pivotLapTimeHours` com `precision = 6, scale = 2`), com getters e setters no estilo da classe.
    - `DailyWaterBalancePersistenceMapper`: `toEntity` grava `irrigationSystem` do resultado (nulo se nulo) e as quatro colunas do pivô quando `pivotTiming != null`, senão deixa as do pivô nulas; `toDomain` devolve `irrigationSystem` como lido, sem inferir valor quando nulo (balanços "1.0", "2.0" e "3.0"), devolve `pivotTiming` nulo quando o status é nulo e, senão, reconstrói o `PivotTimingResult` com os valores lidos, sem consultar a tabela. Atualizar o Javadoc da classe.
    - O repositório JPA e o adaptador não mudam. Gravação na mesma operação atômica do balanço.
    - _Requirements: 6.1, 6.6, 6.7, 8.1, 12.1, 12.10_

  - [ ] 4.3 Escrever testes do mapeamento de persistência do balanço (Propriedade 11)
    - `PivotTimingPersistenceMapperPropertyTest` (jqwik): as 19 linhas com `CONFIGURATION_FOUND`, a configuração máxima com `REIRRIGATION_REQUIRED` e balanços sem `pivotTiming`, com `irrigationSystem` `SPRINKLER`, `CENTER_PIVOT` ou nulo (pivô presente só com `CENTER_PIVOT`); ida e volta com valores e escalas iguais e o mesmo `irrigationSystem`, inclusive nulo.
    - **Property 11: Ida e volta do mapeamento de persistência do pivô**
    - **Validates: Requirements 6.6, 7.2, 12.12**
    - Atualizar `DailyWaterBalancePersistenceMapperTest`: colunas gravadas e lidas, e entidade sem as colunas devolvendo `pivotTiming` e `irrigationSystem` nulos.
    - _Requirements: 6.1, 6.6, 8.1, 12.10, 12.12_

  - [ ] 4.4 Escrever `PivotTimingMigrationIntegrationTest`
    - Testcontainers (PostgreSQL 16, `@Tag("integration")`, base `PostgresIntegrationTest`): V11 aplicada sobre balanços "1.0", "2.0" e "3.0" (cinco colunas nulas, nenhuma revisão nova, leitura com `pivotTiming` e `irrigationSystem` nulos e `operatingTime` como gravado).
    - Inserts válidos; status inválido; colunas parcialmente preenchidas; `REIRRIGATION_REQUIRED` com valores diferentes da configuração máxima; pivô em dia não recomendado; `operating_time_hours` diferente do tempo de volta; `irrigation_system` fora de `SPRINKLER` e `CENTER_PIVOT` recusado; resultado do pivô com `irrigation_system` nulo ou `SPRINKLER` recusado; `UPDATE` de cada coluna do pivô e de `irrigation_system` recusado pelo trigger de imutabilidade.
    - _Requirements: 6.2, 6.3, 6.4, 6.5, 8.1, 8.2, 9.4, 9.16, 12.3, 12.4, 12.5, 12.8, 12.10_

  - [ ] 4.5 Escrever ida e volta de `pivotTiming` pelo banco
    - Em `DailyWaterBalancePersistenceIntegrationTest` (ou teste de integração equivalente já existente para o repositório de balanço): gravar e ler `pivotTiming` com escalas preservadas e `irrigationSystem` (`SPRINKLER`, `CENTER_PIVOT` e nulo), com e sem resultado do pivô.
    - _Requirements: 6.1, 6.6, 6.7, 12.12_

  - [ ] 4.6 Verificação da Fase 4
    - Rodar `test integrationTest`, conferir os números nos relatórios e informar o que foi feito, as decisões e as pendências. Aguardar a aprovação do usuário antes da Fase 5.
    - Ensure all tests pass, ask the user if questions arise.

- [ ] 5. Fase 5: API, OpenAPI e testes de integração do pivô
  - [ ] 5.1 Expor `pivotTiming` na camada de aplicação
    - Em `WaterBalanceOutput`, criar `record PivotTimingOutput(String status, int speedPercent, BigDecimal depthMm, BigDecimal lapTimeHours)` e acrescentar o componente final `pivotTiming` a `WaterBalanceResultsOutput`, nulo quando o resultado é nulo.
    - `depthMm` e `lapTimeHours` saem sem `PresentationRounding`, com a escala da tabela. O `operatingTime` continua passando por `PresentationRounding.operatingTime` (74,40 h vira `hours = 74.4000`, `wholeHours = 74`, `minutes = 24`).
    - Acrescentar `String irrigationSystem` (nome do enum, nulo em balanços anteriores) ao componente de entradas da saída do balanço, preenchido pelo `irrigationSystem` do balanço.
    - Mapear nos pontos que constroem a saída para cálculo, consulta de um dia, listagem e reprocessamento.
    - _Requirements: 7.1, 7.2, 7.3, 7.4, 7.5, 12.9_

  - [ ] 5.2 Expor `pivotTiming` na resposta HTTP e documentar no OpenAPI
    - `DailyWaterBalanceResponse.ResultsResponse` ganha `PivotTimingResponse pivotTiming` (anulável) e o novo `record PivotTimingResponse(String status, Integer speedPercent, BigDecimal depthMm, BigDecimal lapTimeHours)`. `WaterBalanceDtoMapper` (MapStruct, `unmappedTargetPolicy = ERROR`) ganha o método de mapeamento.
    - `@Schema` em pt-br: `pivotTiming` (nulo quando o dia não é recomendado, o plano do dia é de aspersor ou o balanço é anterior à metodologia 4.0); `status` com `CONFIGURATION_FOUND` e `REIRRIGATION_REQUIRED` (o pivô não aplica a lâmina necessária em uma única volta, aplica-se a lâmina máxima de 22,0 mm por volta e é necessário irrigar novamente); `speedPercent`, `depthMm` (mm por volta) e `lapTimeHours` (horas, tempo de uma volta), com exemplos.
    - `DailyWaterBalanceResponse.InputsResponse` ganha o componente final `String irrigationSystem` (anulável) com `@Schema` em pt-br: sistema de irrigação do plano no momento do cálculo (`SPRINKLER` ou `CENTER_PIVOT`), instantâneo que não muda se o plano for alterado depois, nulo em balanços anteriores à metodologia 4.0. Mapear em `WaterBalanceDtoMapper` por nome.
    - Complementar a descrição de `operatingTime` (em plano de pivô com recomendação é o tempo de uma volta; em plano de aspersor, DH ÷ taxa do aspersor) e mudar o exemplo de `methodologyVersion` para "4.0".
    - Não remover nem renomear campos existentes e não alterar requisições, rotas nem controladores de balanço. Terminologia IM, DH e LA.
    - _Requirements: 7.1, 7.2, 7.3, 7.4, 7.6, 7.7, 7.8, 7.9, 12.9, 12.11_

  - [ ] 5.3 Escrever teste de propriedade da saída (Propriedade 12)
    - `PivotTimingOutputPropertyTest` (jqwik): para os 20 `PivotTimingResult` válidos, `PivotTimingOutput` tem `status`, `speedPercent`, `depthMm` e `lapTimeHours` iguais aos da configuração, sem arredondamento adicional, e é nulo quando o resultado é nulo.
    - **Property 12: Exposição exata na saída**
    - **Validates: Requirements 7.3, 7.4**

  - [ ] 5.4 Atualizar `WaterBalanceControllerTest`
    - Verificar presença de `pivotTiming` (com os quatro campos e `operatingTime` de 74,40 h em `REIRRIGATION_REQUIRED`) e nulidade nos demais casos, sem alterar os valores esperados existentes.
    - _Requirements: 7.1, 7.2, 7.3, 7.5_

  - [ ] 5.5 Estender `OpenApiTerminologyIntegrationTest` e ajustar o rótulo de `BackwardCompatibilityApiIntegrationTest`
    - Verificar `deprecated: true` em `irrigationSystemType` de `AreaRequest` e `AreaResponse`; a descrição de `irrigationSystem` e de seus dois valores em `ManagementPlanRequest` (obrigatório) e `ManagementPlanResponse`; a descrição de `pivotTiming`, dos dois valores de `status` e do texto de nova irrigação; a descrição de `irrigationSystem` em `InputsResponse` (instantâneo, nulo em balanços anteriores).
    - Em `BackwardCompatibilityApiIntegrationTest`, trocar o exemplo esperado de `ControlResponse/properties/methodologyVersion` de "2.0" para "4.0" (rótulo) e conferir que nenhum campo existente das respostas de balanço foi removido. O único campo novo de requisição é `irrigationSystem` do plano.
    - _Requirements: 7.6, 7.7, 7.8, 9.6, 9.14, 10.9, 11.3, 12.11_

  - [ ] 5.6 Escrever `PivotTimingApiIntegrationTest`
    - Cálculo (201), consulta de um dia, listagem e reprocessamento em área com plano `CENTER_PIVOT` e com plano `SPRINKLER`, cobrindo `CONFIGURATION_FOUND`, `REIRRIGATION_REQUIRED` (`operatingTime` de 74,40 h e `pivotTiming` com 10, 22,0 e 74,40) e dia não recomendado.
    - TR de 8 a 10, em que todo dia recomendado de plano de pivô é `REIRRIGATION_REQUIRED`; balanços legados "1.0", "2.0" e "3.0" lidos com `pivotTiming` e `inputs.irrigationSystem` nulos e `operatingTime` como gravado.
    - Verificar `inputs.irrigationSystem` (`CENTER_PIVOT` ou `SPRINKLER`, inclusive em dia não recomendado) no cálculo (201), na consulta de um dia, na listagem e no reprocessamento.
    - _Requirements: 3.2, 5.1, 5.2, 5.3, 7.1, 7.2, 7.3, 7.5, 8.1, 8.3, 8.4, 9.5, 9.17, 12.1, 12.9, 12.10_

  - [ ] 5.7 Escrever `PlanIrrigationSystemSwitchApiIntegrationTest`
    - Trocar o `irrigationSystem` de um plano entre dois cálculos da mesma área: o balanço já gravado permanece idêntico (inclusive `inputs.irrigationSystem` com o sistema anterior), o cálculo seguinte usa e grava o novo tipo e só o reprocessamento regrava os dias anteriores, com o novo `inputs.irrigationSystem` na revisão corrente e o antigo na revisão não corrente.
    - _Requirements: 8.8, 10.7, 9.11, 9.17, 12.6, 12.7_

  - [ ] 5.8 Escrever `SequentialPlansIrrigationSystemApiIntegrationTest`
    - Um plano `SPRINKLER` e um `CENTER_PIVOT` sequenciais na mesma área, em períodos diferentes: verificar `operatingTime`, `pivotTiming` e `inputs.irrigationSystem` de cada período e o reprocessamento que atravessa os dois planos.
    - _Requirements: 8.3, 8.4, 8.10, 9.12, 12.1, 12.6_

  - [ ] 5.9 Escrever `LegacyAreaTypeIgnoredApiIntegrationTest`
    - Áreas com `irrigationSystemType` ausente, `CENTER_PIVOT`, `SPRINKLER` e `DRIP` produzem o mesmo balanço para o mesmo plano; a área continua aceitando e devolvendo o campo na criação, atualização e consulta.
    - _Requirements: 4.9, 11.1, 11.2, 11.4, 9.13_

  - [ ] 5.10 Verificação da Fase 5
    - Rodar `test integrationTest`, conferir os números nos relatórios e informar o que foi feito, as decisões e as pendências. Aguardar a aprovação do usuário antes da Fase 6.
    - Ensure all tests pass, ask the user if questions arise.

- [ ] 6. Fase 6: Arquitetura e preservação
  - [ ] 6.1 Adicionar a regra ArchUnit das classes novas do domínio
    - Em `ArchitectureTest`: as classes `Pivot*` do domínio e o enum `ManagementPlanIrrigationSystem` não dependem de Spring, JPA nem de infraestrutura.
    - _Requirements: 1.6, 9.7, 10.12_

  - [ ] 6.2 Revisar a preservação dos testes existentes
    - Conferir (por diff e busca) que nenhum valor esperado de ETc, CAD, AFDi, AFDf, DH, recomendação ou LA mudou nesta spec, que as mudanças em testes existentes são só de rótulo, dado de entrada (`irrigationSystem`) e dublê, que `Recommendation` e o motor registrado não foram alterados (ADR-006), que o `irrigationSystemType` da área não é lido por código de cálculo e que `/api/v1/health` e as rotas de balanço seguem iguais. Corrigir só rótulos e dublês, se algo escapou.
    - _Requirements: 4.4, 4.5, 4.6, 4.9, 7.8, 8.9, 9.6, 9.15, 11.4_

  - [ ] 6.3 Verificação da Fase 6
    - Rodar `test integrationTest`, conferir os números nos relatórios e informar o que foi feito e as pendências. Aguardar a aprovação do usuário antes da Fase 7.
    - Ensure all tests pass, ask the user if questions arise.

- [ ] 7. Fase 7: Documentação
  - [ ] 7.1 Criar o ADR-008 e atualizar o índice dos ADRs
    - `docs/adr/ADR-008-tempo-de-irrigacao-do-pivo-por-tabela.md`, em pt-br: tipo de sistema no plano (e não na área), enum próprio e `String` na requisição, 400 sem valor padrão (PV-12); campo da área legado; tabela fixa e global; seleção por busca; `REIRRIGATION_REQUIRED`; `operatingTime` com o tempo de volta; LA mantido em `IM + DH`; versão "4.0"; migrações V10 (plano) e V11 (balanço), aditivas; troca de tipo sem recálculo (PV-09); divergência do arredondamento a 1 casa (PV-04); divergência entre o LA copiado e a lâmina escolhida no reprocessamento; efeito de TR de 8 a 10; PV-05, PV-06 e PV-11 como padrões adotados pendentes.
    - Acrescentar o ADR-008 ao `docs/adr/README.md`.
    - _Requirements: 8.5, 8.6, 10.11, 11.6_

  - [ ] 7.2 Atualizar o `README.md`
    - Seção curta sobre o tempo de irrigação do pivô (tabela, `pivotTiming`, `REIRRIGATION_REQUIRED`, `operatingTime`) e subseção "Mudança de contrato": `POST /api/v1/areas/{areaId}/management-plans` e `PUT /api/v1/areas/{areaId}/management-plans/{planId}` passam a exigir `irrigationSystem`; cliente antigo recebe 400 com `violations[]`; planos existentes viram `SPRINKLER` pela V10; `irrigationSystemType` da área é obsoleto; `inputs.irrigationSystem` no balanço (instantâneo, nulo nos anteriores). Confirmar as rotas no `ManagementPlanController`.
    - Rollback manual: a V10 é `NOT NULL` sem `DEFAULT`, então reverter só o código exige `DROP COLUMN` ou um `DEFAULT` temporário; as colunas anuláveis da V11 não bloqueiam o código antigo (padrão ADR-007).
    - _Requirements: 6.2, 7.6, 7.7, 10.4, 10.11_

  - [ ] 7.3 Atualizar o `project-handoff.md`
    - Em `.kiro/steering/project-handoff.md`: versão vigente da metodologia ("4.0"; corrigir a menção à "2.0"), migrações V1 a V11, o critério do plano do dia (não a área), a mudança de contrato do plano, o campo legado da área, o novo comportamento do pivô, o ADR-008 e as pendências PV-05, PV-06, PV-10, PV-11, PV-12 e PV-13.
    - _Requirements: 8.6, 10.11_

  - [ ] 7.4 Verificação da Fase 7
    - Compilar e rodar `test` para garantir que a documentação não quebrou nada; informar o que foi feito e as pendências. Aguardar a aprovação do usuário antes da Fase 8.
    - Ensure all tests pass, ask the user if questions arise.

- [ ] 8. Fase 8: Verificação final
  - [ ] 8.1 Rodar a verificação completa e conferir os relatórios
    - Rodar `clean test integrationTest jacocoTestCoverageVerification` (cerca de 4 minutos, Docker Desktop aberto).
    - Conferir em `build/test-results` e no relatório do JaCoCo os totais de testes unitários e de integração, ausência de falhas, erros e testes pulados, e a cobertura de linha da tarefa `test` maior ou igual a 80%. Informar os números ao usuário e aguardar a aprovação para encerrar a spec. A spec só é encerrada com a aprovação do usuário.
    - _Requirements: 9.8_

## Notes

- O Requisito 9 exige os testes de propriedade, de exemplo, de integração e ArchUnit. Por isso os sub-tasks de teste desta spec não foram marcados como opcionais.
- Cada propriedade de correção (1 a 18) é implementada por um único teste de propriedade, com o comentário `Feature: center-pivot-irrigation-timing, Property N: <texto>`.
- Mapa das propriedades: 1 (1.5), 2 a 6 (1.6), 7 a 10 (3.4), 11 (4.3), 12 (5.3), 13 (3.5), 14 (2.7), 15 (2.8), 16 (3.6), 17 (3.7), 18 (3.8).
- O sistema do plano gravado no balanço (Requisito 12, PV-15) tem duas etapas: o componente `irrigationSystem` de `WaterBalanceResult` entra na Fase 3 (tarefa 3.1), porque o enum do plano só existe a partir da Fase 2; a coluna, a entidade e o mapeamento entram na Fase 4 (V11), e a API na Fase 5. Entre as Fases 3 e 4 o valor existe só em memória.
- A Fase 2 (plano de manejo, V10) precisa vir antes da Fase 3, porque o serviço de balanço lê o `irrigationSystem` do plano. A Fase 4 (V11) vem depois, porque o balanço depende do tipo do plano.
- A versão "4.0" entra na Fase 3, junto com a atualização dos testes que afirmam "3.0", para a verificação de cada fase continuar verde.
- Os itens PV-05, PV-06, PV-12 e PV-13 são padrões adotados pendentes de confirmação. Se o usuário mudar algum, ajustar as tarefas 2.3, 2.4, 3.2, 4.1, 4.2 e 5.2 e os testes de rótulo e de 400.
- A constraint `chk_daily_water_balance_pivot_operating_time` é uma salvaguarda além dos requisitos e pode sair sem afetar os demais.
- Não dar uma fase como concluída sem build e testes verificados de fato, e aguardar a aprovação do usuário entre as fases.

## Task Dependency Graph

```json
{
  "waves": [
    { "id": 0, "tasks": ["1.1"] },
    { "id": 1, "tasks": ["1.2"] },
    { "id": 2, "tasks": ["1.3", "1.4"] },
    { "id": 3, "tasks": ["1.5", "1.6", "1.7"] },
    { "id": 4, "tasks": ["1.8"] },
    { "id": 5, "tasks": ["2.1"] },
    { "id": 6, "tasks": ["2.2"] },
    { "id": 7, "tasks": ["2.3"] },
    { "id": 8, "tasks": ["2.4"] },
    { "id": 9, "tasks": ["2.5"] },
    { "id": 10, "tasks": ["2.6", "2.7", "2.8"] },
    { "id": 11, "tasks": ["2.9", "2.10"] },
    { "id": 12, "tasks": ["2.11"] },
    { "id": 13, "tasks": ["3.1"] },
    { "id": 14, "tasks": ["3.2"] },
    { "id": 15, "tasks": ["3.3"] },
    { "id": 16, "tasks": ["3.4", "3.5", "3.6", "3.7", "3.8", "3.9"] },
    { "id": 17, "tasks": ["3.10"] },
    { "id": 18, "tasks": ["4.1"] },
    { "id": 19, "tasks": ["4.2"] },
    { "id": 20, "tasks": ["4.3", "4.4", "4.5"] },
    { "id": 21, "tasks": ["4.6"] },
    { "id": 22, "tasks": ["5.1"] },
    { "id": 23, "tasks": ["5.2"] },
    { "id": 24, "tasks": ["5.3", "5.4", "5.5", "5.6", "5.7", "5.8", "5.9"] },
    { "id": 25, "tasks": ["5.10"] },
    { "id": 26, "tasks": ["6.1", "6.2"] },
    { "id": 27, "tasks": ["6.3"] },
    { "id": 28, "tasks": ["7.1", "7.2", "7.3"] },
    { "id": 29, "tasks": ["7.4"] },
    { "id": 30, "tasks": ["8.1"] }
  ]
}
```
