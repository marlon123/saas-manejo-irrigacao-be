# Implementation Plan

## Regras de execução (valem para todas as fases)

- Cada tarefa de nível 1 ou 2 abaixo é uma fase. Ao fim de cada fase, execute o **portão de fase**: compilar, rodar os testes, conferir os números nos relatórios, informar o que foi feito, as decisões e as pendências, e **aguardar a aprovação do usuário** antes de iniciar a fase seguinte.
- **Comando de build** (PowerShell, na raiz `C:\dev\saas-manejo-irrigacao`):
  ```powershell
  $env:JAVA_HOME = "C:\Program Files\Java\jdk-21.0.13.0.3"; $env:GRADLE_EXIT_CONSOLE = "1"; .\gradlew.bat clean test integrationTest jacocoTestCoverageVerification --no-daemon --console=plain
  ```
  Fases sem alteração de persistência ou de API podem rodar só `clean test jacocoTestCoverageVerification`. Fases que tocam migração, persistência ou API **exigem** `integrationTest`, com o Docker Desktop aberto (`docker version` deve mostrar a linha do servidor).
- **Conferência dos números** (não basta `BUILD SUCCESSFUL`): ler `build/test-results/test` e `build/test-results/integrationTest` (total, falhas, erros e pulados) e o relatório do JaCoCo (cobertura de linha da tarefa `test`, meta de 80%). Informar os números ao usuário. Linha de base antes desta spec: 219 testes unitários e 41 de integração, cobertura de 88,7%.
- **Não marcar fase como concluída** sem build e testes verificados de fato.
- **Não inventar fórmulas agronômicas.** Todas as regras vêm do `bugfix.md`, do anexo e do `design.md` desta spec. A `FakeCalculationMethod` não é metodologia.
- Documentação nova em pt-br; identificadores de código em inglês. Trabalhar só em `C:\dev\saas-manejo-irrigacao`.
- Se um teste falhar fora do esperado, parar e reportar. Não ajustar o teste para passar.

## Tarefas

- [ ] 1. Fase 0: confirmar suposições e decisões com o usuário (sem código)
  - **Nenhum código, teste ou migração pode ser criado antes desta confirmação.**
  - Apresentar ao usuário a tabela PA-01 a PA-11 (anexo, seção 6, e `design.md`, Overview) e DD-01 a DD-07 (`design.md`, "Decisões de design adicionais"), cada uma com a suposição adotada e a alternativa.
  - Destacar primeiro **PA-01** (contagem do intervalo; maior efeito no resultado), depois PA-02, PA-03, PA-05 e DD-01 (terceira coluna `days_since_reference`), que mudam esquema de banco ou fórmula.
  - Registrar a resposta de cada item (confirmado, alterado ou adiado). Itens alterados: atualizar `bugfix.md`, anexo e `design.md` antes de seguir, e remover as marcas `[PENDENTE: ...]` e `[SUPOSIÇÃO: ...]` dos itens confirmados.
  - Se PA-01 mudar, rever os exemplos numéricos do anexo (seção 3) e as propriedades de recomendação antes das tarefas 2 e 3.
  - Se PA-03, PA-05, PA-07, PA-09, PA-10 ou DD-01 mudarem, reajustar as tarefas 4.1 a 4.6 correspondentes e informar o usuário.
  - **Portão de fase:** sem build. Concluir somente com a confirmação explícita do usuário.
  - _Requirements: 2.1, 2.2, 2.3, 2.4, 2.5, 2.6, 2.7, 2.11, 2.12_

- [ ] 2. Fase 1: escrever o teste exploratório da condição do defeito (código NÃO corrigido)
  - **Property 1: Bug Condition** - fórmula de I, `cycleDay` derivado e bloqueio por intervalo mínimo
  - **CRITICAL**: este teste DEVE FALHAR no código atual. A falha confirma o defeito.
  - **NÃO corrigir o teste nem o código quando falhar.**
  - **GOAL**: obter contraexemplos que confirmem ou refutem as seis causas de "Hypothesized Root Cause" no `design.md`.
  - **Scoped PBT Approach**: defeito determinístico. Escopar a propriedade aos casos concretos do anexo (CAD = 40 mm, F = 0,50, ETc = 8 mm, P = 0, taxa 5 mm/h, plano em 01/04/2026) e variar IR e a data dentro deles.
  - Criar a classe `src/test/java/com/irrigation/application/service/WaterBalanceTrIntervalBugConditionTest.java`, usando o `WaterBalanceServiceHarness` e a API **antiga** (enviando `cycleDay = 1, 2, 3...`), e afirmando os valores **esperados** do anexo:
    - Caso 1 (cenário 3.1, TR = 4): no 3º dia, `irrigationRecommended = false`, motivo `MIN_IRRIGATION_INTERVAL_NOT_REACHED`, Operating_Time = 0 (falha esperada: recomenda com I = 8, 1,6 h).
    - Caso 2: no 2º dia, I = 16 (falha esperada: I = 8).
    - Caso 3 (cenário 3.3): `cycleDay = 1` no início do plano B, AFDi = AFDf anterior e referência reiniciada (falha esperada: depende do valor enviado).
    - Caso 4: `cycleDay = 1` enviado no 3º dia deve gerar 400 (falha esperada: aceita e grava).
    - Caso 5 (cenário 3.4): reprocessar com IR alterada e esperar que o dia seguinte bloqueie (falha esperada: reaproveita `old.cycleDay()`).
  - Caso 6 (TR = 1 e TR = 10 no plano): não compila no código atual porque `ManagementPlan` não tem o campo. Não forçar. Documentar como evidência da causa 1 por inspeção de `ManagementPlan.java`.
  - Rodar só esta classe: `.\gradlew.bat test --tests "*WaterBalanceTrIntervalBugConditionTest" --no-daemon --console=plain`.
  - **EXPECTED OUTCOME**: os casos 1 a 5 FALHAM. Registrar os contraexemplos (valores obtidos contra esperados) no relatório da fase.
  - Se o caso 1 já vier sem recomendação, a causa 3 está refutada: parar e reanalisar o design com o usuário.
  - Para o build seguir verde até a correção, marcar a classe com `@Disabled("Exploração do defeito; reativada na tarefa 4.7")` depois de documentar a falha.
  - **Portão de fase:** rodar `clean test jacocoTestCoverageVerification`. Informar a falha dos casos 1 a 5 (rodados antes do `@Disabled`), os números do build com a classe desabilitada e a cobertura. Aguardar aprovação.
  - _Requirements: 1.2, 1.3, 1.4, 1.5, 1.6, 1.7_

- [ ] 3. Fase 2: escrever os testes de preservação (código NÃO corrigido)
  - **Property 2: Preservation** - cálculo, apresentação, imutabilidade e fluxo inalterados
  - **IMPORTANT**: seguir a metodologia observation-first.
  - Observar no código atual, com entradas em que `isBugCondition` é falsa, e fixar em testes:
    - Primeiro dia do primeiro plano: AFDi = CAD × F, sem recomendação, motivo `FIRST_DAY_OF_FIRST_CYCLE`, I preservado (qualquer valor).
    - `cycleDay = 1` de qualquer plano: I = AFDi − AFDf.
    - Dias com I ≤ 0: sem recomendação e sem motivo (fora do primeiro dia do primeiro plano).
    - ETc = KC × ETP, CAD = 0,01 × (CC − PMP) × D × Z, AFDf = AFDi + (P + IR − ETc), AFDi do dia seguinte = AFDf do dia anterior, sem arredondamento.
    - Operating_Time = I ÷ taxa, escala 10, `HALF_EVEN`, e a apresentação em horas decimais, inteiras e minutos.
    - Leitura de balanços gravados (valores e revisões).
    - Imutabilidade: `UPDATE` (exceto `is_current` true → false) e `DELETE` recusados em `daily_water_balance`.
    - Ordem das verificações do cálculo: 400, 404, 409, 422.
    - Reprocessamento tudo-ou-nada, revisão `n + 1`, anterior marcada como não corrente.
  - Escrever como testes de propriedade (jqwik) sempre que houver domínio de entrada (calculador, apresentação, continuidade da AFD). O oráculo é um calculador de referência escrito **no teste** com as fórmulas antigas de ETc, CAD, AFDi, AFDf e Operating_Time. Reaproveitar os testes já existentes que cobrem esses itens e só acrescentar o que faltar (lista em "Testes existentes que mudam" do `design.md`).
  - Novos arquivos: `src/test/java/com/irrigation/domain/waterbalance/TrIntervalPreservationPropertyTest.java` (oráculo antigo) e, se faltar cobertura, um caso de integração para a ordem 400 → 404 → 409 → 422 e a imutabilidade em `src/test/java/com/irrigation/presentation/`.
  - Rodar no código **não corrigido**.
  - **EXPECTED OUTCOME**: todos PASSAM (baseline a preservar). Se algum falhar, o oráculo está errado: corrigir o teste, nunca o código.
  - Anotar quais testes de preservação usam a API antiga e precisarão ser adaptados na tarefa 4 (TR no plano, sem `cycleDay` no corpo).
  - **Portão de fase:** `clean test integrationTest jacocoTestCoverageVerification`. Informar totais de `test` e `integrationTest` (linha de base: 219 e 41 mais os novos), pulados (só a classe da tarefa 2) e cobertura. Aguardar aprovação.
  - _Requirements: 3.1, 3.2, 3.3, 3.4, 3.5, 3.6, 3.7, 3.8, 3.9_

- [ ] 4. Correção da regra do intervalo mínimo de rega (TR), do `cycleDay` derivado e da fórmula de I

  - [ ] 4.1 Fase 3: migração V7 e TR no plano de manejo (ponta a ponta)
    - Criar `src/main/resources/db/migration/V7__management_plan_min_irrigation_interval.sql` conforme o `design.md` (seção Persistência): coluna `min_irrigation_interval_days` com `DEFAULT 1` seguido de `DROP DEFAULT`, CHECK de 1 a 10, `cycle_day_tr DROP NOT NULL`, colunas `cycle_day`, `min_irrigation_interval_days` e `days_since_reference` em `daily_water_balance`, as CHECKs (faixa, todas-ou-nenhuma, origem única) e o índice parcial de irrigação. **Só DDL: nenhum `UPDATE` em `daily_water_balance`** (o trigger da V6 recusaria). Não recriar função nem triggers.
    - Criar `MinIrrigationInterval` (`domain/model/valueobjects`) com `fromDecimal(BigDecimal)`: compara com 1 e 10 antes de converter, rejeita parte fracionária e aceita `4.0` `[DD-04]`.
    - `ManagementPlan`: campo, getter, `validateMinIrrigationInterval` e `updateParameters(factor, rate, interval)`.
    - `ManagementPlanEntity` (coluna nova), `ManagementPlanPersistenceMapper`, `ManagementPlanInput`/`Output`, `ManagementPlanService` (`create` e `update`, violação em `minIrrigationIntervalDays` acumulada com as demais), `ManagementPlanRequest`/`Response` e `@Schema` (1 a 10, obrigatório), `ManagementPlanDtoMapper`.
    - `DailyWaterBalanceEntity`: mapear as três colunas novas como `nullable = true, updatable = false`. `cycleDayTr` vira `Integer` anulável, ainda escrito pelo código antigo neste ponto (a constraint de origem única continua satisfeita).
    - `CycleDay`: só o Javadoc muda (remove "TR", "A-04" e "DP-03").
    - Atualizar `TestData`, os testes que montam plano sem TR e adicionar: `MinIrrigationIntervalTest`, TR em `ManagementPlanTest`, `ManagementPlanServiceTest`, propriedade de validação em `RangeLimitsPropertyTest`, `ManagementPlanControllerTest`.
    - Teste de integração da V7 (`@Tag("integration")`, em `MigrationIntegrationTest` ou classe nova): migrar até a V6 com plano e balanços (inclusive revisão não corrente), aplicar a V7 e verificar plano com TR = 1, balanço legado intacto (`cycle_day_tr` mantido, colunas novas nulas), `DEFAULT` removido (insert sem TR falha), CHECKs do plano e do balanço, `UPDATE` de coluna nova e de `cycle_day_tr` recusado, `is_current` true → false aceito, `DELETE` recusado, falha de migração desfeita.
    - `ApiLifecycleIntegrationTest` e os testes de plano passam a enviar `minIrrigationIntervalDays`; adicionar casos `0`, `11`, `2.5`, `"abc"` e ausente, com 400 em `minIrrigationIntervalDays` e plano inalterado.
    - **Portão de fase:** `clean test integrationTest jacocoTestCoverageVerification` com Docker. Informar totais, cobertura e a evidência de que a V7 passou sobre dados da V6. Aguardar aprovação.
    - _Bug_Condition: isBugCondition(input) where plano não tem TR (causa 1)_
    - _Expected_Behavior: Property 2 do design (TR validado de 1 a 10, migração com TR = 1)_
    - _Preservation: 3.4 (imutabilidade após V7), 3.7 (validações de plano)_
    - _Requirements: 2.1, 2.2, 2.9, 3.4, 3.7_

  - [ ] 4.2 Fase 4: domínio do balanço (calculador, contexto do ciclo e entradas)
    - Criar `CycleContext` (`domain/waterbalance`) com as invariantes `0 <= daysSinceReference <= cycleDay − 1` e nenhum nulo `[DD-02]`.
    - `WaterBalanceInputs`: renomear `firstDayOfPlan` para `firstDayOfFirstPlan` `[DD-03]`, adicionar `cycleContext` (nulo só em legado) e a invariante `firstDayOfFirstPlan` ⇒ `cycleDay = 1`.
    - `NoRecommendationReason`: novo `MIN_IRRIGATION_INTERVAL_NOT_REACHED`.
    - `WaterBalanceCalculator`: `METHODOLOGY_VERSION = "2.0"`; exigir `cycleContext != null`; I = `AFDi − AFDf` se `cycleDay = 1`, senão `(CAD × F) − AFDf`; `recommended = I > 0 E não é o primeiro dia do primeiro plano E daysSinceReference >= TR`; precedência de motivos (primeiro dia do primeiro plano, depois intervalo); Operating_Time = 0 quando não recomendado. Sem arredondamento de I.
    - `DailyWaterBalance`: remover o componente `cycleDay` (vem de `inputs.cycleContext()`). `DailyWaterBalanceRepository`: novo `findLastIrrigationDate(UUID managementPlanId, LocalDate before)`.
    - Adaptar o que for necessário para o projeto **compilar**: `WaterBalanceArbitraries` (com `CycleContext`, TR de 1 a 10, `cycleDay` de 1 a 60), `InMemoryDailyWaterBalanceRepository` (implementa `findLastIrrigationDate`), `TestData`, e os testes de domínio da lista "Testes existentes que mudam" do `design.md` (`RecommendationRulePropertyTest`, `AfdContinuityPropertyTest`, `FirstDayAfdInitialPropertyTest`, `OperatingTimePropertyTest`, `EtcCadExactnessPropertyTest`, `WaterBalanceConservationPropertyTest`, `CalculatorDeterminismPropertyTest`, `WaterBalanceScenariosTest`, `WaterBalanceEdgeCasesTest`, `PresentationPolicyPropertyTest`, `OperatingTimeConversionPropertyTest`, `ManagementPlanTest`, `WaterBalanceValueObjectsTest`).
    - Novos testes: `CycleContextTest`; cenários 3.1 e 3.2 do anexo no calculador (3º dia bloqueado, dia limite, I = 0, I < 0, primeiro dia do primeiro plano com TR alto, `cycleDay = 1` de plano posterior); propriedades de fórmula de I, regra de recomendação, monotonia em TR e preservação com TR = 1 contra o oráculo antigo.
    - Como o calculador não é usado sozinho, esta fase só fecha se as camadas de persistência e serviço compilarem. Fazer na 4.3 o que for estritamente necessário para compilar e marcar a 4.2 e a 4.3 como um único portão se não houver como compilar separadamente (informar ao usuário).
    - **Portão de fase:** `clean test jacocoTestCoverageVerification`. Informar totais e cobertura. Aguardar aprovação.
    - _Bug_Condition: isBugCondition(input) where cycleDay >= 2 OR (I_novo > 0 AND diasDesde < TR) (causas 2 e 3)_
    - _Expected_Behavior: Property 1 do design (fórmula de I, recomendação, motivo, Operating_Time = 0, versão "2.0")_
    - _Preservation: 3.1, 3.2, 3.3, 3.9 (Property 5 do design)_
    - _Requirements: 2.5, 2.6, 2.7, 2.8, 2.11, 3.1, 3.2, 3.3, 3.9_

  - [ ] 4.3 Fase 5: persistência do balanço e serviço (`cycleDay` derivado, referência e reprocessamento)
    - `DailyWaterBalancePersistenceMapper`: `toEntity` grava `cycleDay`, `minIrrigationIntervalDays` e `daysSinceReference` a partir de `inputs.cycleContext()`, não grava `cycleDayTr`, e lança `IllegalStateException` se o contexto for nulo. `toDomain` monta o `CycleContext` quando `cycleDay != null`, senão deixa `null` e ignora `cycle_day_tr` `[PA-07]`. Atualizar o Javadoc.
    - `DailyWaterBalanceJpaRepository`: consulta JPQL `MAX(balanceDate)` das revisões correntes do plano com IR > 0 e data anterior. `DailyWaterBalanceRepositoryAdapter`: implementar `findLastIrrigationDate`.
    - `WaterBalanceService.calculate`: deixar de exigir `cycleDay`; recusar `cycleDay` informado com violação no campo `cycleDay`, acumulada com a de `date` no mesmo 400 `[PA-04, DD-05]`; derivar `cycleDay` e `daysSinceReference` em `buildCycleContext(plan, date, referenceDate)`; sem consulta quando a data é o início do plano; manter a ordem de verificações; não passar `cycleDay` ao `DailyWaterBalance`.
    - `WaterBalanceService.reprocess`: remover `old.cycleDay()`; manter o `ReferenceTracker` local (consulta por plano limitada às revisões anteriores à data inicial; IR da **revisão nova** atualiza a referência depois de cada dia); usar o TR atual do plano; manter bloqueio, `markNotCurrent`, `insertAll` e o abort com 422.
    - `CalculateWaterBalanceInput(LocalDate date, Object cycleDay)`. `WaterBalanceOutput` com `cycleDay` anulável e `WaterBalanceInputsOutput` com `minIrrigationIntervalDays` e `daysSinceReference` anuláveis.
    - Atualizar: `WaterBalanceServiceHarness`, `WaterBalanceServiceTest`, `WaterBalanceReprocessTest`, `WaterBalanceQueryServiceTest`, `CompleteViolationCollectionPropertyTest`, `ReprocessChainEquivalencePropertyTest`, `DailyWaterBalancePersistenceMapperTest`, `BalancePersistenceRoundTripPropertyTest`, `WaterBalanceInputsPersistenceMappersTest`.
    - Novos testes unitários e de propriedade: `cycleDay` derivado; violação de `cycleDay` junto com `date` ausente; referência por irrigação; início de plano sem consulta; troca de plano (cenário 3.3); referência derivada contra oráculo simples sobre a sequência de IR; reprocessamento com referência da cadeia nova, IR alterada (cenário 3.4), TR atualizado e abort tudo-ou-nada; equivalência entre reprocessar sem mudança e calcular em sequência; round-trip com balanço novo e legado.
    - Integração: `DailyWaterBalancePersistenceIntegrationTest`, `DailyWaterBalanceMigrationIntegrationTest`, `WaterBalanceMigrationIntegrationTest`, `WaterBalanceInputsPersistenceIntegrationTest`, `ManagementPlanMigrationIntegrationTest` e um caso novo para `findLastIrrigationDate` (revisão não corrente ignorada, outro plano ignorado, IR = 0 ignorada, data limite exclusiva).
    - **Portão de fase:** `clean test integrationTest jacocoTestCoverageVerification` com Docker. Informar totais, cobertura e a confirmação de que nenhum `UPDATE` em `daily_water_balance` foi emitido pela aplicação além de `is_current`. Aguardar aprovação.
    - _Bug_Condition: isBugCondition(input) where cycleDay vem do cliente OR reprocessamento reaproveita old.cycleDay() (causas 4, 5 e 6)_
    - _Expected_Behavior: Properties 1, 3 e 4 do design_
    - _Preservation: 3.4, 3.5, 3.6 (ordem 400, 404, 409, 422; reprocessamento tudo-ou-nada)_
    - _Requirements: 2.3, 2.4, 2.9, 2.10, 2.11, 2.12, 3.4, 3.5, 3.6_

  - [ ] 4.4 Fase 6: API do balanço, OpenAPI e testes de API existentes
    - `CalculateWaterBalanceRequest`: manter `Object cycleDay` com `@Schema(hidden = true)` só para detectar o envio. Atualizar a descrição de `date` e o `@Operation` de `/calculate` (o `cycleDay` é derivado; enviá-lo gera 400).
    - `DailyWaterBalanceResponse`: `cycleDay` como `Integer` anulável com descrição; `InputsResponse` com `minIrrigationIntervalDays` e `daysSinceReference` anuláveis; texto de `noRecommendationReason` com os dois motivos; `methodologyVersion` com exemplo "2.0". Ajustar `WaterBalanceDtoMapper` (`unmappedTargetPolicy = ERROR`). `GlobalExceptionHandler` sem mudança.
    - Atualizar: `WaterBalanceControllerTest`, `GlobalExceptionHandlerWaterBalanceErrorsTest`, `WaterBalanceCycleApiIntegrationTest` (Cenário A sem `cycleDay`, plano com TR, esperados da fórmula nova, coluna `cycle_day`), `WaterBalanceReprocessApiIntegrationTest` (corpo de `calculate`, `cycle_day` no lugar de `cycle_day_tr`, ordem das revisões), `WaterBalanceErrorsApiIntegrationTest` (corpo com `cycleDay` gera 400; TR inválido no plano) e `WaterBalanceConcurrencyIntegrationTest`.
    - **Portão de fase:** `clean test integrationTest jacocoTestCoverageVerification` com Docker. Informar totais, cobertura e a verificação do OpenAPI (`/v3/api-docs` sem `cycleDay` como campo do contrato). Aguardar aprovação.
    - _Bug_Condition: isBugCondition(input) where o corpo da requisição contém cycleDay_
    - _Expected_Behavior: 400 com violação em `cycleDay`; resposta com `cycleDay`, TR e `daysSinceReference` (Property 1 do design)_
    - _Preservation: 3.6, 3.8 (demais endpoints sem mudança de contrato)_
    - _Requirements: 2.3, 2.9, 2.12, 3.6, 3.8_

  - [ ] 4.5 Fase 7: testes de integração de ponta a ponta da regra nova
    - Cenários 3.1 e 3.2 do anexo pela API, com plano de TR = 4: `cycleDay`, `inputs.minIrrigationIntervalDays`, `inputs.daysSinceReference`, motivo, Operating_Time e versão "2.0" (inclusive 8,0 h no 5º dia e 6,4 h em 09/04).
    - Troca de plano (cenário 3.3): dois planos em sequência com TRs diferentes; `cycleDay` reinicia, AFDi continua e a referência reinicia.
    - Reprocessamento: IR alterada e TR do plano alterado entre o cálculo e o reprocessamento; dias anteriores à data inicial inalterados; revisões `n + 1`; resultado igual ao do cálculo em sequência.
    - Legado pela API: inserir balanço no formato V6 (via SQL de teste sobre o esquema pré-V7 ou inserção direta com `cycle_day_tr` e colunas novas nulas), devolvido com `cycleDay` e TR nulos e versão "1.0"; reprocessá-lo gera revisão "2.0" `[PA-07]`.
    - TR = 1 e TR = 10 pela API; edição do TR com balanços gravados permitida e sem alterar balanços gravados `[PA-09]`.
    - Ordem 400, 404, 409, 422 inalterada; `UPDATE` e `DELETE` ainda recusados depois da V7.
    - **Portão de fase:** `clean test integrationTest jacocoTestCoverageVerification` com Docker. Informar totais e cobertura. Aguardar aprovação.
    - _Bug_Condition: isBugCondition(input) (todas as causas, ponta a ponta)_
    - _Expected_Behavior: Properties 1, 2, 3 e 4 do design_
    - _Preservation: Property 6 do design_
    - _Requirements: 2.1, 2.2, 2.3, 2.4, 2.5, 2.6, 2.7, 2.8, 2.9, 2.10, 2.11, 2.12, 3.4, 3.5, 3.6_

  - [ ] 4.6 Verificar que o teste exploratório da condição do defeito agora passa
    - **Property 1: Expected Behavior** - fórmula de I, `cycleDay` derivado e bloqueio por intervalo mínimo
    - **IMPORTANT**: reexecutar o MESMO teste da tarefa 2. Não escrever teste novo.
    - Remover o `@Disabled` de `WaterBalanceTrIntervalBugConditionTest` e adaptá-lo apenas na forma (API nova: TR no plano, sem `cycleDay` no corpo), mantendo os valores esperados do anexo. O caso 6 (TR = 1 e TR = 10) passa a ser possível e entra agora.
    - O teste passa a ser teste de regressão permanente.
    - **EXPECTED OUTCOME**: os casos 1 a 6 PASSAM (confirma a correção).
    - **Portão de fase:** `clean test integrationTest jacocoTestCoverageVerification`. Informar totais e cobertura. Aguardar aprovação.
    - _Requirements: 2.3, 2.4, 2.5, 2.6, 2.7, 2.8, 2.9, 2.11_

  - [ ] 4.7 Verificar que os testes de preservação continuam passando
    - **Property 2: Preservation** - cálculo, apresentação, imutabilidade e fluxo inalterados
    - **IMPORTANT**: reexecutar os MESMOS testes da tarefa 3. Não escrever testes novos. Só as adaptações de forma já feitas nas tarefas 4.1 a 4.5 são aceitas (TR no plano, sem `cycleDay` no corpo), sem mudar o que é afirmado.
    - **EXPECTED OUTCOME**: todos PASSAM (sem regressão).
    - Conferir que nenhum teste existente foi removido ou enfraquecido: comparar a contagem com a linha de base (219 unitários e 41 de integração) e justificar cada diferença.
    - **Portão de fase:** `clean test integrationTest jacocoTestCoverageVerification`. Informar totais, pulados (deve ser zero) e cobertura de linha (meta de 80%). Aguardar aprovação.
    - _Requirements: 3.1, 3.2, 3.3, 3.4, 3.5, 3.6, 3.7, 3.8, 3.9_

- [ ] 5. Fase 8: atualizar a documentação (spec anterior, README e ADR-006)
  - Documentação em pt-br. Não alterar código.
  - **Spec anterior** `.kiro/specs/irrigation-water-balance-module/` (`requirements.md`, `design.md`, `tasks.md`): atualizar o Glossário (TR), Requisitos 4, 7 (itens 1 e 4), 8.3, 9 (itens 1, 2 e 6), 12.1 e 13, o fluxo Mermaid, DP-03 (resolvido: TR é parâmetro do plano, de 1 a 10), A-04 (substituída por esta spec), o design (`CycleDay`, DTOs, diagrama de sequência, enum) e o `tasks.md` (nota de que a regra foi alterada por esta spec, sem desmarcar fases já concluídas). Chamar `validate_spec_format` nos três arquivos alterados.
  - **README.md**: passo 4 (sem `cycleDay` no corpo), exemplos de `cycleDay`, plano com `minIrrigationIntervalDays`, resposta com versão "2.0" e os campos novos de `inputs`.
  - **ADR-006** (`docs/adr/ADR-006-balanco-hidrico-fora-do-motor-registrado.md`): registrar a mudança da versão da metodologia para "2.0" e o motivo. Atualizar `docs/adr/README.md` se necessário.
  - Se o usuário quiser (perguntar), criar `docs/adr/ADR-007-intervalo-minimo-de-rega.md` com a regra do intervalo, a alternativa de PA-01 e as decisões DD-01 a DD-07, e listar no índice.
  - Verificar que os exemplos do README conferem com a API de fato (executar as chamadas contra a aplicação via `docker compose up --build`, no processo gerenciado, removendo contêineres no fim, ou justificar a omissão).
  - **Portão de fase:** `clean test jacocoTestCoverageVerification` (a documentação não muda código, mas confirma que o build segue verde). Informar os números. Aguardar aprovação.
  - _Requirements: 2.1, 2.3, 2.4, 2.5, 2.6, 2.7, 2.11, 2.12_

- [ ] 6. Checkpoint final - garantir que todos os testes passam
  - Rodar a verificação completa: `clean test integrationTest jacocoTestCoverageVerification` com Docker aberto.
  - Conferir em `build/test-results` os totais, falhas, erros e pulados, e no JaCoCo a cobertura de linha da tarefa `test` (meta de 80%). Informar os números ao usuário.
  - Confirmar que as pendências abertas estão listadas: itens em aberto da spec histórica ainda não confirmados, validação explícita das credenciais e cobertura combinada de integração.
  - Perguntar ao usuário se há dúvidas ou ajustes antes de encerrar. Não marcar a spec como concluída sem a aprovação dele.
  - _Requirements: 2.1, 2.2, 2.3, 2.4, 2.5, 2.6, 2.7, 2.8, 2.9, 2.10, 2.11, 2.12, 3.1, 3.2, 3.3, 3.4, 3.5, 3.6, 3.7, 3.8, 3.9_
