# Implementation Plan: Tempo de irrigação do pivô central (center-pivot-irrigation-timing)

## Overview

Plano de implementação em fases, no ritmo do projeto: ao fim de cada fase, compilar, rodar os testes, informar o que foi feito, as decisões e as pendências, e aguardar a aprovação do usuário antes da fase seguinte. Uma fase só é dada como concluída depois de verificar build e testes de fato, conferindo os números nos relatórios (`build/test-results` e JaCoCo), não só o `BUILD SUCCESSFUL`.

A linguagem de implementação é Java 21 (Spring Boot 3.3.5, Gradle Kotlin DSL), a mesma do restante do projeto. Documentação nova em pt-br; identificadores de código em inglês.

Comando de verificação de cada fase (PowerShell, a partir de `C:\dev\saas-manejo-irrigacao`):

```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-21.0.13.0.3"; $env:GRADLE_EXIT_CONSOLE = "1"; .\gradlew.bat test integrationTest --no-daemon --console=plain
```

As fases 1 usam só `test` (não precisa de Docker). Da fase 2 em diante, a verificação inclui `integrationTest` (Docker Desktop aberto; confirmar com `docker version`). A fase 7 roda `clean test integrationTest jacocoTestCoverageVerification`.

Regras que valem para todas as fases:

- Não alterar `requirements.md` nem `design.md` desta spec.
- Não alterar nenhuma fórmula do `WaterBalanceCalculator` (ETc, CAD, AFDi, AFDf, DH, recomendação, LA). Só a constante `METHODOLOGY_VERSION` e o Javadoc mudam.
- Nos testes existentes mudam só nomes, rótulos e dublês, nunca valores esperados de ETc, CAD, AFDi, AFDf, DH, recomendação ou LA.
- Nenhum nome de constraint de `daily_water_balance` pode conter `manual_irrigation` (`ForeignKeyViolationTranslator`).
- Trabalhar somente em `C:\dev\saas-manejo-irrigacao`.

## Tasks

- [ ] 1. Fase 1: Domínio da seleção do pivô
  - [ ] 1.1 Criar `PivotTimingStatus`, `PivotConfiguration` e `PivotTimingResult`
    - Em `com.irrigation.domain.waterbalance`: enum com `CONFIGURATION_FOUND` e `REIRRIGATION_REQUIRED`.
    - `PivotConfiguration` (record): `int speedPercent`, `BigDecimal depthMm`, `BigDecimal lapTimeHours`. Exigir valores positivos e `depthMm` com no máximo 1 casa (`DecimalPlaces.exceeds`), sem normalizar nem arredondar.
    - `PivotTimingResult` (record): `status` e `configuration`, com `speedPercent()`, `depthMm()` e `lapTimeHours()` por delegação.
    - Sem dependência de Spring, JPA ou relógio.
    - _Requirements: 1.3, 1.6_

  - [ ] 1.2 Criar `PivotDepthTable` com as 19 configurações
    - `standard()` com as 19 linhas do Requisito 1.2, nesta ordem, em `BigDecimal` criado de `String` (preservar escalas `2.2`, `9.30`, `4.0` e `22.0`).
    - `of(List<PivotConfiguration>)` valida as invariantes (lista não vazia, velocidade estritamente decrescente, lâmina e tempo estritamente crescentes, valores maiores que zero, lâmina com no máximo 1 casa) e lança `IllegalStateException` em caso de violação. `standard()` chama `of`.
    - `rows()` devolve lista imutável e `max()` devolve a última linha (10%, 22,0, 74,40).
    - _Requirements: 1.1, 1.2, 1.3, 1.4, 1.5, 1.6_

  - [ ] 1.3 Criar `PivotTimingCalculator`
    - Construtor recebe a `PivotDepthTable`. `select(BigDecimal waterDeficit)`: `NullPointerException` para nulo e `IllegalArgumentException` para DH menor ou igual a zero.
    - Calcular `roundedDh = dh.setScale(1, HALF_UP)` em uma única etapa sobre o valor exato. Percorrer a tabela e devolver a primeira linha com `depthMm.setScale(1, HALF_UP).compareTo(roundedDh) >= 0` como `CONFIGURATION_FOUND`. Se nenhuma cobrir, devolver `table.max()` como `REIRRIGATION_REQUIRED`.
    - Devolver os valores da tabela sem cálculo, interpolação nem arredondamento. O arredondamento existe só dentro do método.
    - _Requirements: 2.1, 2.2, 2.3, 2.4, 2.5, 2.6, 2.10, 3.1, 3.3, 3.4, 3.5, 4.8_

  - [ ] 1.4 Estender `WaterBalanceResult` com `pivotTiming`
    - Novo componente anulável `PivotTimingResult pivotTiming` (último da lista). Manter o construtor de 9 argumentos delegando com `pivotTiming = null`.
    - `withPivotTiming(PivotTimingResult)` devolve cópia com `pivotTiming` e `operatingTimeHours = lapTimeHours.setScale(10)`. `withAppliedDepth` passa a copiar `pivotTiming`.
    - Invariante no construtor: `pivotTiming != null` implica `recommended` e `operatingTimeHours.compareTo(pivotTiming.lapTimeHours()) == 0`.
    - Não alterar `WaterBalanceCalculator` nesta fase (a versão "4.0" entra na Fase 2).
    - _Requirements: 4.2, 5.1, 5.2, 5.3, 5.5_

  - [ ] 1.5 Escrever testes da tabela (Propriedade 1 e exemplos)
    - `PivotDepthTableInvariantsPropertyTest` (jqwik, mínimo de 100 tentativas): listas livres de `PivotConfiguration`, oráculo escrito de forma independente das invariantes.
    - **Property 1: Validação da tabela na construção**
    - **Validates: Requirements 1.4, 1.5**
    - `PivotDepthTableTest` (JUnit 5): as 19 linhas exatas (parametrizado, com `compareTo` e escala), lista imutável, `max()` igual à linha 19 e `standard()` construída pela mesma validação.
    - _Requirements: 1.2, 1.3, 1.4, 1.5, 9.1_

  - [ ] 1.6 Escrever testes de propriedade da seleção (Propriedades 2 a 6)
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

  - [ ] 1.7 Escrever testes de exemplo do `PivotTimingCalculator` e do `WaterBalanceResult`
    - `PivotTimingCalculatorTest`: uma seleção por linha da tabela (DH igual à lâmina); fronteiras 2,2499 (linha 1), 2,25 (linha 2, 95%) e 2,2501; DH 0,0001, 2,0, 2,2, 22,0 e 22,04 (`CONFIGURATION_FOUND`); DH 22,05, 22,5 e 100,0 (`REIRRIGATION_REQUIRED`); exemplo de que o arredondamento em duas etapas daria resultado diferente (2,2499 não pode virar 2,3).
    - Testes de `WaterBalanceResult`: `withPivotTiming` (tempo igual ao de volta, escala 10), `withAppliedDepth` preservando `pivotTiming`, invariante do construtor e construtor de 9 argumentos com `pivotTiming` nulo.
    - _Requirements: 2.2, 2.3, 2.4, 3.4, 3.5, 5.1, 5.2, 9.2, 9.3_

  - [ ] 1.8 Verificação da Fase 1
    - Rodar `test` (comando do Overview, só `test`), conferir os números em `build/test-results` e informar o que foi feito, as decisões e as pendências. Aguardar a aprovação do usuário antes da Fase 2.
    - Ensure all tests pass, ask the user if questions arise.

- [ ] 2. Fase 2: Aplicação, versão "4.0" e orquestração
  - [ ] 2.1 Ajustar `WaterBalanceService` para acionar o pivô
    - Campo `PivotTimingCalculator` criado no construtor com `PivotDepthTable.standard()` (a tabela inconsistente derruba a criação do bean). A assinatura do construtor do serviço não muda.
    - Em `calculate` e `reprocess`, trocar `areas.existsById` por `areas.findById(...).orElseThrow(EntityNotFoundException)`, mantendo o 404 e a ordem das verificações. No reprocessamento, ler a `Area` uma vez, antes do laço.
    - Método estático de pacote `applyOperatingTime(IrrigationSystemType, WaterBalanceResult, PivotTimingCalculator)`: só em `CENTER_PIVOT` com dia recomendado chama `withPivotTiming(select(DH))`; demais casos (outro tipo, tipo ausente, dia não recomendado) devolvem o resultado inalterado. Chamar depois de `calculator.calculate` e, no reprocessamento, dentro do laço.
    - Tornar `laAlreadyRecorded` visível no pacote para teste e manter a regra de versão maior ou igual a 3.
    - Acrescentar o campo `pivotStatus` (nulo quando ausente) ao `log.info("Balanço hídrico calculado: ...")`.
    - Não usar `Sprinkler_Rate` nem a eficiência da área no pivô.
    - _Requirements: 4.1, 4.2, 4.3, 4.7, 5.4, 8.3, 8.4, 8.5, 8.7, 8.8_

  - [ ] 2.2 Subir a versão da metodologia para "4.0" e atualizar os testes que afirmam "3.0"
    - Em `WaterBalanceCalculator`, `METHODOLOGY_VERSION = "4.0"` e Javadoc dizendo que, em área de pivô central, o serviço substitui o `Operating_Time`. Nenhuma fórmula, limiar ou escala muda. `WATER_BALANCE_AFD` continua o identificador.
    - Atualizar o rótulo "3.0" para "4.0" em `WaterBalanceTrIntervalApiIntegrationTest` (`$.control.methodologyVersion` e `methodology_version` do banco, hoje nas linhas 291 e 298) e em qualquer outro teste que afirme a versão vigente, localizado com busca por `"3.0"` e `methodologyVersion` em `src/test`. Não alterar as ocorrências de "1.0" e "2.0" que representam balanços legados nem os valores esperados.
    - _Requirements: 8.6, 8.7, 9.6_

  - [ ] 2.3 Atualizar os dublês de `AreaRepository` nos testes
    - Trocar o stub de `existsById` por `findById` nos testes do serviço de balanço (`WaterBalanceServiceTest`, testes de reprocessamento e demais que usam `AreaRepository` com o `WaterBalanceService`). É mudança de dublê, não de valor esperado.
    - _Requirements: 4.1, 9.6_

  - [ ] 2.4 Escrever testes de propriedade da política de tempo (Propriedades 7 a 10)
    - `PivotOperatingTimePolicyPropertyTest` (jqwik), reaproveitando `WaterBalanceArbitraries`, com tipo de sistema gerado (inclusive ausente) e taxas de aspersor distintas. Chama o método estático `applyOperatingTime`, sem Spring nem repositórios.
    - **Property 7: Escopo de aplicação e tempo de funcionamento**
    - **Validates: Requirements 4.1, 4.2, 4.3, 5.1, 5.2, 5.3**
    - **Property 8: Preservação das fórmulas do balanço**
    - **Validates: Requirements 4.5, 4.6, 4.8**
    - **Property 9: Independência da taxa do aspersor em pivô**
    - **Validates: Requirements 5.4**
    - **Property 10: Distribuição do tempo em horas inteiras e minutos**
    - **Validates: Requirements 5.5**

  - [ ] 2.5 Escrever teste de propriedade da regra do LA gravado (Propriedade 13)
    - `LaAlreadyRecordedPropertyTest` (jqwik): versões `major.minor` com `major` de 1 a 99; verdadeiro se e somente se `major >= 3`, inclusive "4.0".
    - **Property 13: Regra do LA já gravado por versão**
    - **Validates: Requirements 8.5, 8.7**

  - [ ] 2.6 Escrever testes de exemplo do serviço
    - Em `WaterBalanceServiceTest` e `WaterBalanceReprocessTest`: pivô com `CONFIGURATION_FOUND`; pivô com `REIRRIGATION_REQUIRED` (DH, AFDf e LA inalterados, `operatingTime` de 74,40 h); pivô com dia não recomendado (tempo 0, `pivotTiming` nulo); área de outro tipo; área sem tipo; área inexistente (404 na mesma ordem das verificações); versão "4.0" nas novas revisões; reprocessamento de pivô e de não pivô; LA copiado das revisões "3.0" ou posteriores.
    - _Requirements: 3.2, 4.1, 4.2, 4.3, 5.1, 5.2, 5.3, 8.3, 8.4, 8.5, 8.6_

  - [ ] 2.7 Verificação da Fase 2
    - Rodar `test integrationTest`, conferir os números nos relatórios e informar o que foi feito, as decisões e as pendências (inclusive o uso de `findById` e a divergência LA × lâmina no reprocessamento). Aguardar a aprovação do usuário antes da Fase 3.
    - Ensure all tests pass, ask the user if questions arise.

- [ ] 3. Fase 3: Persistência e migração V10
  - [ ] 3.1 Criar a migração `V10__pivot_timing.sql`
    - Aditiva: `ADD COLUMN` de `pivot_timing_status VARCHAR(30)`, `pivot_speed_percent INTEGER`, `pivot_depth_mm NUMERIC(5,1)` e `pivot_lap_time_hours NUMERIC(6,2)`, todas anuláveis, sem `UPDATE`, sem backfill, sem renomear nem remover colunas.
    - Constraints do design: `chk_daily_water_balance_pivot_all_or_none`, `chk_daily_water_balance_pivot_status`, `chk_daily_water_balance_pivot_values`, `chk_daily_water_balance_pivot_reirrigation` e `chk_daily_water_balance_pivot_operating_time`. Nenhum nome contém `manual_irrigation`.
    - Não alterar o trigger de imutabilidade da V6 (a comparação por `to_jsonb` já cobre as colunas novas).
    - _Requirements: 6.2, 6.3, 6.4, 6.5, 6.7, 8.2_

  - [ ] 3.2 Mapear as colunas na entidade e no mapeador de persistência
    - `DailyWaterBalanceEntity`: quatro campos `updatable = false`, anuláveis (`pivotTimingStatus` com `length = 30`, `pivotSpeedPercent`, `pivotDepthMm` com `precision = 5, scale = 1`, `pivotLapTimeHours` com `precision = 6, scale = 2`), com getters e setters no estilo da classe.
    - `DailyWaterBalancePersistenceMapper`: `toEntity` grava as quatro colunas quando `pivotTiming != null`, senão deixa todas nulas; `toDomain` devolve `pivotTiming` nulo quando o status é nulo e, senão, reconstrói o `PivotTimingResult` com os valores lidos, sem consultar a tabela. Atualizar o Javadoc da classe.
    - O repositório JPA e o adaptador não mudam. Gravação na mesma operação atômica do balanço.
    - _Requirements: 6.1, 6.6, 6.7, 8.1_

  - [ ] 3.3 Escrever testes do mapeamento de persistência (Propriedade 11)
    - `PivotTimingPersistenceMapperPropertyTest` (jqwik): as 19 linhas com `CONFIGURATION_FOUND`, a configuração máxima com `REIRRIGATION_REQUIRED` e balanços sem `pivotTiming`; ida e volta com valores e escalas iguais.
    - **Property 11: Ida e volta do mapeamento de persistência**
    - **Validates: Requirements 6.6, 7.2**
    - Atualizar `DailyWaterBalancePersistenceMapperTest`: colunas gravadas e lidas, e entidade sem as colunas devolvendo `pivotTiming` nulo.
    - _Requirements: 6.1, 6.6, 8.1_

  - [ ] 3.4 Escrever `PivotTimingMigrationIntegrationTest`
    - Testcontainers (PostgreSQL 16, `@Tag("integration")`, base `PostgresIntegrationTest`): V10 aplicada sobre balanços "1.0", "2.0" e "3.0" (quatro colunas nulas, nenhuma revisão nova, leitura com `pivotTiming` nulo e `operatingTime` como gravado).
    - Inserts válidos; status inválido; colunas parcialmente preenchidas; `REIRRIGATION_REQUIRED` com valores diferentes da configuração máxima; pivô em dia não recomendado; `operating_time_hours` diferente do tempo de volta; `UPDATE` de cada coluna do pivô recusado pelo trigger de imutabilidade.
    - _Requirements: 6.2, 6.3, 6.4, 6.5, 8.1, 8.2, 9.4_

  - [ ] 3.5 Escrever ida e volta de `pivotTiming` pelo banco
    - Em `DailyWaterBalancePersistenceIntegrationTest` (ou teste de integração equivalente já existente para o repositório de balanço): gravar e ler `pivotTiming` com escalas preservadas, com e sem resultado do pivô.
    - _Requirements: 6.1, 6.6, 6.7_

  - [ ] 3.6 Verificação da Fase 3
    - Rodar `test integrationTest`, conferir os números nos relatórios e informar o que foi feito, as decisões e as pendências. Aguardar a aprovação do usuário antes da Fase 4.
    - Ensure all tests pass, ask the user if questions arise.

- [ ] 4. Fase 4: API e OpenAPI
  - [ ] 4.1 Expor `pivotTiming` na camada de aplicação
    - Em `WaterBalanceOutput`, criar `record PivotTimingOutput(String status, int speedPercent, BigDecimal depthMm, BigDecimal lapTimeHours)` e acrescentar o componente final `pivotTiming` a `WaterBalanceResultsOutput`, nulo quando o resultado é nulo.
    - `depthMm` e `lapTimeHours` saem sem `PresentationRounding`, com a escala da tabela. O `operatingTime` continua passando por `PresentationRounding.operatingTime` (74,40 h vira `hours = 74.4000`, `wholeHours = 74`, `minutes = 24`).
    - Mapear nos pontos que constroem a saída para cálculo, consulta de um dia, listagem e reprocessamento.
    - _Requirements: 7.1, 7.2, 7.3, 7.4, 7.5_

  - [ ] 4.2 Expor `pivotTiming` na resposta HTTP e documentar no OpenAPI
    - `DailyWaterBalanceResponse.ResultsResponse` ganha `PivotTimingResponse pivotTiming` (anulável) e o novo `record PivotTimingResponse(String status, Integer speedPercent, BigDecimal depthMm, BigDecimal lapTimeHours)`. `WaterBalanceDtoMapper` (MapStruct, `unmappedTargetPolicy = ERROR`) ganha o método de mapeamento.
    - `@Schema` em pt-br: `pivotTiming` (nulo quando o dia não é recomendado, a área não é de pivô central ou o balanço é anterior à metodologia 4.0); `status` com `CONFIGURATION_FOUND` e `REIRRIGATION_REQUIRED` (o pivô não aplica a lâmina necessária em uma única volta, aplica-se a lâmina máxima de 22,0 mm por volta e é necessário irrigar novamente); `speedPercent`, `depthMm` (mm por volta) e `lapTimeHours` (horas, tempo de uma volta), com exemplos.
    - Complementar a descrição de `operatingTime` (em pivô com recomendação é o tempo de uma volta; nas demais áreas, DH ÷ taxa do aspersor) e mudar o exemplo de `methodologyVersion` para "4.0".
    - Não remover nem renomear campos existentes e não alterar requisições, rotas nem controladores. Terminologia IM, DH e LA.
    - _Requirements: 7.1, 7.2, 7.3, 7.4, 7.6, 7.7, 7.8, 7.9_

  - [ ] 4.3 Escrever teste de propriedade da saída (Propriedade 12)
    - `PivotTimingOutputPropertyTest` (jqwik): para os 20 `PivotTimingResult` válidos, `PivotTimingOutput` tem `status`, `speedPercent`, `depthMm` e `lapTimeHours` iguais aos da configuração, sem arredondamento adicional, e é nulo quando o resultado é nulo.
    - **Property 12: Exposição exata na saída**
    - **Validates: Requirements 7.3, 7.4**

  - [ ] 4.4 Atualizar `WaterBalanceControllerTest`
    - Verificar presença de `pivotTiming` (com os quatro campos e `operatingTime` de 74,40 h em `REIRRIGATION_REQUIRED`) e nulidade nos demais casos, sem alterar os valores esperados existentes.
    - _Requirements: 7.1, 7.2, 7.3, 7.5_

  - [ ] 4.5 Estender `OpenApiTerminologyIntegrationTest` e ajustar o rótulo de `BackwardCompatibilityApiIntegrationTest`
    - Verificar a descrição de `pivotTiming`, dos dois valores de `status` e do texto de nova irrigação.
    - Em `BackwardCompatibilityApiIntegrationTest`, trocar o exemplo esperado de `ControlResponse/properties/methodologyVersion` de "2.0" para "4.0" (mudança de rótulo) e conferir que nenhum campo existente do contrato foi removido.
    - _Requirements: 7.6, 7.7, 7.8, 9.6_

  - [ ] 4.6 Escrever `PivotTimingApiIntegrationTest`
    - Cálculo (201), consulta de um dia, listagem e reprocessamento em área `CENTER_PIVOT` e em área de outro tipo, cobrindo `CONFIGURATION_FOUND`, `REIRRIGATION_REQUIRED` (`operatingTime` de 74,40 h e `pivotTiming` com 10, 22,0 e 74,40) e dia não recomendado.
    - TR de 8 a 10, em que todo dia recomendado de pivô é `REIRRIGATION_REQUIRED`; mudança do `irrigationSystemType` da área entre dois cálculos (balanços gravados não mudam); balanços legados "1.0", "2.0" e "3.0" lidos com `pivotTiming` nulo e `operatingTime` como gravado.
    - _Requirements: 3.2, 5.1, 5.2, 5.3, 7.1, 7.2, 7.3, 7.5, 8.1, 8.3, 8.4, 8.8, 9.5_

  - [ ] 4.7 Verificação da Fase 4
    - Rodar `test integrationTest`, conferir os números nos relatórios e informar o que foi feito, as decisões e as pendências. Aguardar a aprovação do usuário antes da Fase 5.
    - Ensure all tests pass, ask the user if questions arise.

- [ ] 5. Fase 5: Arquitetura e preservação
  - [ ] 5.1 Adicionar a regra ArchUnit das classes `Pivot*`
    - Em `ArchitectureTest`: as classes `Pivot*` do domínio não dependem de Spring, JPA nem de infraestrutura.
    - _Requirements: 1.6, 9.7_

  - [ ] 5.2 Revisar a preservação dos testes existentes
    - Conferir (por diff e busca) que nenhum valor esperado de ETc, CAD, AFDi, AFDf, DH, recomendação ou LA mudou nesta spec, que `Recommendation` e o motor registrado não foram alterados (ADR-006) e que `/api/v1/health`, rotas e requisições seguem iguais. Corrigir só rótulos e dublês, se algo escapou.
    - _Requirements: 4.4, 4.5, 4.6, 7.8, 8.9, 9.6_

  - [ ] 5.3 Verificação da Fase 5
    - Rodar `test integrationTest`, conferir os números nos relatórios e informar o que foi feito e as pendências. Aguardar a aprovação do usuário antes da Fase 6.
    - Ensure all tests pass, ask the user if questions arise.

- [ ] 6. Fase 6: Documentação
  - [ ] 6.1 Criar o ADR-008 e atualizar o índice dos ADRs
    - `docs/adr/ADR-008-tempo-de-irrigacao-do-pivo-por-tabela.md`, em pt-br: tabela fixa e global; seleção por busca; `REIRRIGATION_REQUIRED`; `operatingTime` com o tempo de volta; LA mantido em `IM + DH`; versão "4.0"; migração V10 aditiva; divergência do arredondamento a 1 casa (PV-04); divergência entre o LA copiado e a lâmina escolhida no reprocessamento; efeito de TR de 8 a 10; itens PV-05, PV-06 e PV-09 como padrões adotados pendentes.
    - Acrescentar o ADR-008 ao `docs/adr/README.md`.
    - _Requirements: 8.5, 8.6, 9.1_

  - [ ] 6.2 Atualizar o `README.md`
    - Seção curta sobre o tempo de irrigação do pivô (tabela, `pivotTiming`, `REIRRIGATION_REQUIRED`, `operatingTime`) e sobre a migração V10 (aditiva, sem rollback destrutivo; as colunas anuláveis podem ficar sem uso se o código voltar à versão anterior).
    - _Requirements: 6.2, 7.6, 7.7_

  - [ ] 6.3 Atualizar o `project-handoff.md`
    - Em `.kiro/steering/project-handoff.md`: versão vigente da metodologia ("4.0"), migrações V1 a V10, novo comportamento do pivô, ADR-008 e as pendências PV-05, PV-06, PV-09, PV-10 e PV-11. Corrigir a menção à versão "2.0".
    - _Requirements: 8.6_

  - [ ] 6.4 Verificação da Fase 6
    - Compilar e rodar `test` para garantir que a documentação não quebrou nada; informar o que foi feito e as pendências. Aguardar a aprovação do usuário antes da Fase 7.
    - Ensure all tests pass, ask the user if questions arise.

- [ ] 7. Fase 7: Verificação final
  - [ ] 7.1 Rodar a verificação completa e conferir os relatórios
    - Rodar `clean test integrationTest jacocoTestCoverageVerification` (cerca de 4 minutos, Docker Desktop aberto).
    - Conferir em `build/test-results` e no relatório do JaCoCo os totais de testes unitários e de integração, ausência de falhas, erros e testes pulados, e a cobertura de linha da tarefa `test` maior ou igual a 80%. Informar os números ao usuário e aguardar a aprovação para encerrar a spec. A spec só é encerrada com a aprovação do usuário.
    - _Requirements: 9.8_

## Notes

- O Requisito 9 exige os testes de propriedade, de exemplo, de integração e ArchUnit. Por isso os sub-tasks de teste desta spec não foram marcados como opcionais.
- Cada propriedade de correção (1 a 13) é implementada por um único teste de propriedade, com o comentário `Feature: center-pivot-irrigation-timing, Property N: <texto>`.
- A versão "4.0" entra na Fase 2, junto com a atualização dos testes que afirmam "3.0", para a verificação de cada fase continuar verde.
- Os itens PV-05, PV-06 e PV-09 são padrões adotados pendentes de confirmação. Se o usuário mudar algum, ajustar as tarefas 2.2, 3.1, 3.2 e 4.2 e os testes de rótulo.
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
    { "id": 8, "tasks": ["2.4", "2.5", "2.6"] },
    { "id": 9, "tasks": ["2.7"] },
    { "id": 10, "tasks": ["3.1"] },
    { "id": 11, "tasks": ["3.2"] },
    { "id": 12, "tasks": ["3.3", "3.4", "3.5"] },
    { "id": 13, "tasks": ["3.6"] },
    { "id": 14, "tasks": ["4.1"] },
    { "id": 15, "tasks": ["4.2"] },
    { "id": 16, "tasks": ["4.3", "4.4", "4.5", "4.6"] },
    { "id": 17, "tasks": ["4.7"] },
    { "id": 18, "tasks": ["5.1", "5.2"] },
    { "id": 19, "tasks": ["5.3"] },
    { "id": 20, "tasks": ["6.1", "6.2", "6.3"] },
    { "id": 21, "tasks": ["6.4"] },
    { "id": 22, "tasks": ["7.1"] }
  ]
}
```
