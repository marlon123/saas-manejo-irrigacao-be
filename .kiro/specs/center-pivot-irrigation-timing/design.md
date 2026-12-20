# Design Document: Tempo de irrigação do pivô central (center-pivot-irrigation-timing)

> Documento de design (conteúdo em pt-br; identificadores de código em inglês; os títulos de seção exigidos pelo validador de formato ficam em inglês).

## Overview

Esta funcionalidade troca somente o **cálculo do tempo de irrigação** de dias cujo plano de manejo é de pivô central. A metodologia `WATER_BALANCE_AFD` (ETc, CAD, AFDi, AFDf, DH, regra de recomendação por TR e LA) **não muda**.

O tipo de sistema de irrigação passa a ser um campo obrigatório do **plano de manejo** (`ManagementPlan`): o enum próprio `ManagementPlanIrrigationSystem` (`SPRINKLER`, `CENTER_PIVOT`), exposto na API como `irrigationSystem` e gravado na coluna `management_plans.irrigation_system`. O critério de aplicação é o plano do dia, o mesmo que `WaterBalanceService.resolvePlan(areaId, date)` já devolve. O campo `irrigationSystemType` da `Area` (enum `IrrigationSystemType`) fica como legado: continua aceito e exposto, é marcado como obsoleto no OpenAPI e não entra em nenhum cálculo.

Quando há recomendação em um dia cujo plano é `CENTER_PIVOT`, o sistema consulta uma tabela fixa de 19 configurações (`PivotDepthTable`), escolhe a primeira cuja lâmina por volta seja maior ou igual ao DH (comparação com ambos arredondados a 1 casa, `HALF_UP`) e devolve velocidade (%), lâmina (mm por volta) e tempo de uma volta (h). Se o DH arredondado passar de 22,0 mm, aplica-se a configuração máxima (10%, 22,0 mm, 74,40 h) com status `REIRRIGATION_REQUIRED`. Planos `SPRINKLER` mantêm `DH ÷ Sprinkler_Rate`.

### Resumo das decisões de design

| ID | Decisão | Justificativa |
|---|---|---|
| DD-01 | A seleção do pivô é um componente de domínio puro novo (`PivotTimingCalculator`), separado do `WaterBalanceCalculator`. O `WaterBalanceService` o aciona depois do cálculo do balanço. | O calculador do balanço não recebe o tipo de sistema, não é alterado e continua calculando `DH ÷ Sprinkler_Rate`. A preservação das fórmulas (Req 4.4 a 4.8) fica garantida por construção, e o único ponto de contato é um método de cópia em `WaterBalanceResult`. |
| DD-02 | `WaterBalanceResult` ganha o componente anulável `pivotTiming` e o método `withPivotTiming(PivotTimingResult)`, que também substitui `operatingTimeHours` pelo tempo de volta. Um construtor de compatibilidade de 9 argumentos mantém os pontos de chamada atuais. | Segue o padrão do `appliedDepth` e do `withAppliedDepth` (spec afd-final). Um único método impõe a coerência entre `pivotTiming` e `operatingTimeHours`. |
| DD-03 | **O tipo de sistema vem do plano do dia, sem ler a `Area`.** `WaterBalanceService` continua usando `areas.existsById` (404) e passa `plan.getIrrigationSystem()` à política de tempo. Não há `findById` de `Area` para obter o tipo. | O plano já é resolvido por `resolvePlan` em `calculate` e, a cada dia, em `reprocess`. Um reprocessamento que atravessa dois planos usa o sistema de cada plano (Req 8.10) sem nenhum código extra. O tipo legado da área deixa de ser lido (Req 4.9 e 11.4). |
| DD-04 | A `PivotDepthTable` é construída e validada na criação do `PivotTimingCalculator`, que o `WaterBalanceService` instancia no construtor. | Uma tabela inconsistente derruba a criação do bean e a aplicação falha na inicialização (Req 1.5). |
| DD-05 | Quatro colunas anuláveis em `daily_water_balance` (**V11**), com CHECKs de tudo ou nada, de status válido, de valores fixos em `REIRRIGATION_REQUIRED` e de coerência com `operating_time_hours`. | Mesmo padrão aditivo da V9. As alternativas (JSONB; referência à linha da tabela) perdem a verificação por constraint e deixam o histórico dependente de uma tabela que pode mudar (Req 6.7). |
| DD-06 | `pivotTiming` é um objeto aninhado em `results`, nulo quando ausente. | Contrato aditivo (Req 7.1, 7.2, 7.8). Casa com PV-05, ainda pendente. |
| DD-07 | A versão da metodologia sobe para "4.0" na constante `WaterBalanceCalculator.METHODOLOGY_VERSION`. O identificador `WATER_BALANCE_AFD` não muda. | Casa com PV-06, ainda pendente. A regra do LA gravado (`laAlreadyRecorded`, versão maior ou igual a 3) já cobre "4.0". |
| DD-08 | Nenhum endpoint novo para a tabela. | PV-10 (fora de escopo). A tabela é documentada no OpenAPI e nesta spec. |
| DD-09 | O plano usa um **enum próprio**, `ManagementPlanIrrigationSystem` (`com.irrigation.domain.model.enums`), com só `SPRINKLER` e `CENTER_PIVOT`. O `IrrigationSystemType` da área não é alterado. | Evita importação errada e deixa claro que o conjunto de valores é do plano (PV-13). O campo se chama `irrigationSystem` para não colidir com `irrigationSystemType` da área em clientes e na documentação. |
| DD-10 | `ManagementPlanRequest` e `ManagementPlanInput` carregam `irrigationSystem` como **`String`**, e o serviço converte com `ManagementPlanIrrigationSystem.parse` dentro do `ViolationCollector`. | `AreaRequest` usa o enum direto, mas lá um valor inválido cai no `handleHttpMessageNotReadable` do `GlobalExceptionHandler`, que devolve só uma violação genérica e impede acumular as demais. Com `String`, valor ausente e valor inválido (inclusive `DRIP`) viram violações no campo `irrigationSystem`, acumuladas com as outras em `violations[]` (Req 10.5 e 10.6), no mesmo estilo de `minIrrigationIntervalDays` (`BigDecimal` bruto). |
| DD-11 | Duas migrações: **V10** (plano, `irrigation_system`) e **V11** (colunas do pivô e `irrigation_system` no balanço). | Cada uma é aditiva e testável sozinha, no padrão V7/V8 (ADR-007). A V11 não pode vir antes: o balanço depende do tipo do plano. |
| DD-14 | **O balanço grava o sistema de irrigação do plano do dia** (`Recorded_Irrigation_System`): coluna `daily_water_balance.irrigation_system VARCHAR(20) NULL` na V11, componente anulável `irrigationSystem` em `WaterBalanceResult`, campo `inputs.irrigationSystem` na API. Fica nulo em balanços anteriores (sem backfill). | Decisão do usuário (PV-15, Req 12). Resolve a ambiguidade de um dia sem `pivotTiming` (aspersor ou pivô não recomendado) e preserva o histórico quando o plano muda (PV-09). Fica no snapshot de parâmetros do plano, junto da taxa do aspersor e do TR. É coluna na mesma V11, sem migração nova. O valor não é entrada de nenhuma fórmula (Req 12.13). |
| DD-12 | `irrigationSystemType` da área continua nos DTOs e na coluna, com `@Schema(deprecated = true)` em `AreaRequest` e `AreaResponse`. Nenhum código de cálculo o lê, e a V10 não o copia para o plano. | Req 11. A remoção fica para uma migração futura (PV-14). |
| DD-13 | Sem valor padrão na API para `irrigationSystem`: requisição sem o campo recebe 400. | Padrão recomendado de PV-12 (ainda pendente). Um padrão silencioso faria um plano de pivô de um cliente antigo calcular o tempo como aspersor. Mesmo tratamento do TR na V7. |

Esta etapa produz somente o design. Nenhum código foi alterado.

## Architecture

O balanço hídrico continua fora do motor registrado (ADR-006). A mudança respeita as camadas existentes: domínio puro, aplicação (orquestração), infraestrutura (persistência) e apresentação (DTOs e OpenAPI).

```mermaid
flowchart LR
    subgraph Presentation
        PC[ManagementPlanController] --> PM[ManagementPlanDtoMapper]
        C[WaterBalanceController] --> M[WaterBalanceDtoMapper]
    end
    subgraph Application
        MPS[ManagementPlanService]
        S[WaterBalanceService] --> O[WaterBalanceOutput]
    end
    subgraph Domain
        MP[ManagementPlan<br/>+ irrigationSystem]
        ENUM[ManagementPlanIrrigationSystem]
        WBC[WaterBalanceCalculator<br/>sem alteração de fórmulas]
        PTC[PivotTimingCalculator]
        PDT[PivotDepthTable<br/>19 linhas imutáveis]
        R[WaterBalanceResult<br/>+ pivotTiming]
        MP --> ENUM
        PTC --> PDT
    end
    subgraph Infrastructure
        MPM[ManagementPlanPersistenceMapper] --> MPE[ManagementPlanEntity]
        MPE --> DB1[(management_plans<br/>+ irrigation_system V10)]
        BM[DailyWaterBalancePersistenceMapper] --> E[DailyWaterBalanceEntity]
        E --> DB2[(daily_water_balance<br/>+ 4 colunas V11)]
    end
    PC --> MPS
    MPS --> MP
    MPS --> MPM
    C --> S
    S --> WBC
    S --> PTC
    S --> MP
    S --> R
    S --> BM
    O --> M
```

### Fluxo do cálculo e do reprocessamento

```mermaid
sequenceDiagram
    participant S as WaterBalanceService
    participant A as AreaRepository
    participant P0 as ManagementPlanRepository
    participant W as WaterBalanceCalculator
    participant P as PivotTimingCalculator
    participant R as DailyWaterBalanceRepository
    S->>A: existsById(areaId) (404 se ausente)
    S->>P0: resolvePlan(areaId, date) → plano do dia
    S->>W: calculate(inputs)
    W-->>S: WaterBalanceResult (tempo = DH ÷ Sprinkler_Rate)
    alt plano do dia é CENTER_PIVOT e dia recomendado
        S->>P: select(DH)
        P-->>S: PivotTimingResult
        S->>S: result.withPivotTiming(r) (operatingTime = tempo de volta)
    else plano SPRINKLER ou dia não recomendado
        S->>S: result inalterado, pivotTiming nulo
    end
    S->>R: insert / insertAll (mesma transação)
```

A ordem das verificações do cálculo e do reprocessamento **não muda**: formato (400), área (404), bloqueio (409), plano da data, duplicidade, pré-condições, histórico. Nenhuma leitura nova é acrescentada. No `reprocess`, o plano é resolvido dentro do laço, dia a dia, e o sistema de irrigação vem de cada um deles.

### Pesquisa e fontes

A funcionalidade não usa tecnologia nova. A pesquisa foi feita no código do repositório:

- `WaterBalanceCalculator` (`METHODOLOGY_VERSION = "3.0"`, `OPERATING_TIME_SCALE = 10`) e `SprinklerRate` (maior que zero e até 500), que garantem que a divisão existente nunca falha e que o calculador não precisa conhecer o pivô.
- `WaterBalanceService`: `resolvePlan` (usado em `calculate` e dentro do laço de `reprocess`), `buildInputs` (copia `plan.getSprinklerRate()`), `laAlreadyRecorded` (versão numérica maior ou igual a 3 vale como "LA gravado") e `areas.existsById` (404).
- `ManagementPlanService` (`create` e `update`): usam `ViolationCollector` com `v.build(...)` para campos brutos e `v.throwIfAny()` antes das verificações 404 e 422. `update` hoje reconstrói o `ManagementPlan` com F, taxa, TR e data final.
- `ManagementPlan` (construtores com `AvailabilityFactor`, `SprinklerRate` e `MinIrrigationInterval`, métodos `validateX` estáticos e `updateParameters`), `ManagementPlanEntity` (`min_irrigation_interval_days`), `ManagementPlanPersistenceMapper`, `ManagementPlanInput`/`ManagementPlanOutput`, `ManagementPlanRequest`/`ManagementPlanResponse` e `ManagementPlanDtoMapper` (MapStruct).
- V7 (`min_irrigation_interval_days INTEGER NOT NULL DEFAULT 1`, `DROP DEFAULT` e `CHECK`), como modelo da V10. V9 (`applied_depth`), como modelo da V11.
- V6 (trigger `reject_daily_water_balance_update`), que compara `to_jsonb(OLD)` e `to_jsonb(NEW)` sem `is_current`. Qualquer coluna nova entra nessa comparação sem alterar o trigger (Req 6.5). A V6 já tem a constraint `chk_daily_water_balance_operating_time` (`>= 0`), por isso a constraint nova da V11 tem outro nome.
- `GlobalExceptionHandler.handleHttpMessageNotReadable` (violação genérica para enum inválido, origem de DD-10) e `AreaRequest`, que já usa `IrrigationSystemType` direto.
- `PresentationRounding.operatingTime`, que já deriva horas inteiras e minutos.
- ADR-006 e ADR-007 (migrações separadas e aditivas). `docs/adr` termina no ADR-007, então o próximo é o ADR-008.

Cálculo de referência dos limites de arredondamento (aritmética exata, sem fórmula agronômica): o DH 22,0499... arredonda para 22,0 e o DH 22,05 arredonda para 22,1 (`HALF_UP`), por isso o status `REIRRIGATION_REQUIRED` começa em 22,05 (Req 3.4 e 3.5).

## Components and Interfaces

### Domínio: plano de manejo (`com.irrigation.domain.model`)

**`ManagementPlanIrrigationSystem`** (enum em `domain.model.enums`, sem dependência de Spring, JPA ou Jackson):

```java
public enum ManagementPlanIrrigationSystem {
    SPRINKLER,      // aspersor: tempo = DH ÷ Sprinkler_Rate
    CENTER_PIVOT;   // pivô central: tempo pela PivotDepthTable

    /** Converte o texto exato do nome; IllegalArgumentException se nulo, vazio ou diferente dos dois valores. */
    public static ManagementPlanIrrigationSystem parse(String raw);
}
```

`parse` é sensível a maiúsculas e minúsculas e não faz `trim`, como o `valueOf` usado nos demais enums persistidos. A mensagem de erro cita os dois valores aceitos (por exemplo, "valor inválido; use SPRINKLER ou CENTER_PIVOT"), e é a que vira o `message` da violação.

**`ManagementPlan`** (alteração):

- Novo campo `private ManagementPlanIrrigationSystem irrigationSystem`, o último parâmetro dos dois construtores (o de plano ativo e o de plano com `endDate`) e do `updateParameters`.
- Novo método estático `validateIrrigationSystem(ManagementPlanIrrigationSystem)`, no mesmo estilo de `validateMinIrrigationInterval`: `IllegalArgumentException("sistema de irrigação do plano é obrigatório")` se nulo. A construção chama o método, de modo que o invariante vale para qualquer origem do agregado.
- `updateParameters(factor, rate, interval, irrigationSystem)` valida os quatro antes de alterar qualquer um (nada muda se alguma validação falhar).
- Novo getter `getIrrigationSystem()`.
- O Javadoc da classe passa a citar o tipo de sistema.

### Domínio: tempo do pivô (`com.irrigation.domain.waterbalance`)

**`PivotTimingStatus`** (enum): `CONFIGURATION_FOUND`, `REIRRIGATION_REQUIRED`.

**`PivotConfiguration`** (record): `int speedPercent`, `BigDecimal depthMm`, `BigDecimal lapTimeHours`. O construtor exige valores positivos e `depthMm` com no máximo 1 casa decimal (usa `DecimalPlaces.exceeds`, já existente em `valueobjects`). Os valores não são normalizados nem arredondados.

**`PivotDepthTable`** (classe final, a única que contém os 19 valores):

```java
public final class PivotDepthTable {
    public static PivotDepthTable standard();                 // as 19 linhas do Req 1.2
    public static PivotDepthTable of(List<PivotConfiguration> rows); // valida invariantes; usada por testes
    public List<PivotConfiguration> rows();                   // lista imutável
    public PivotConfiguration max();                          // última linha (10%, 22,0, 74,40)
}
```

`of` lança `IllegalStateException` (erro de configuração) quando uma invariante do Req 1.4 falha: lista vazia, velocidade não estritamente decrescente, lâmina não estritamente crescente, tempo não estritamente crescente, valor menor ou igual a zero ou lâmina com mais de 1 casa. `standard()` chama `of`, de modo que a tabela padrão passa pela mesma validação.

**`PivotTimingResult`** (record): `PivotTimingStatus status`, `PivotConfiguration configuration`. Expõe `speedPercent()`, `depthMm()` e `lapTimeHours()` por delegação. Invariante: se o status é `REIRRIGATION_REQUIRED`, a configuração é a máxima da tabela padrão (verificada por quem constrói o resultado e pela constraint de banco).

**`PivotTimingCalculator`** (classe final, sem Spring, JPA ou relógio):

```java
public final class PivotTimingCalculator {
    public static final int COMPARISON_SCALE = 1;
    public PivotTimingCalculator(PivotDepthTable table);
    public PivotTimingResult select(BigDecimal waterDeficit);
}
```

Algoritmo de `select(dh)`:

1. Se `dh == null`, `NullPointerException`. Se `dh.signum() <= 0`, `IllegalArgumentException` (Req 2.6).
2. `roundedDh = dh.setScale(1, RoundingMode.HALF_UP)`, em uma etapa sobre o valor exato (Req 2.3).
3. Percorre `table.rows()` na ordem. Retorna a primeira linha com `row.depthMm().setScale(1, HALF_UP).compareTo(roundedDh) >= 0` e status `CONFIGURATION_FOUND`.
4. Se nenhuma linha cobre, retorna `table.max()` com status `REIRRIGATION_REQUIRED`. Isso só ocorre quando `roundedDh > max.depthMm` (22,0).

Os valores retornados são os da tabela, sem cálculo, interpolação nem arredondamento (Req 2.5). O arredondamento de comparação existe apenas dentro deste método (Req 4.8).

**`WaterBalanceResult`** (alteração aditiva):

- Novos componentes anuláveis, nesta ordem no fim da lista: `PivotTimingResult pivotTiming` e `ManagementPlanIrrigationSystem irrigationSystem` (Recorded_Irrigation_System, DD-14).
- Construtor de 9 argumentos (o canônico atual) mantido, delegando com `pivotTiming = null` e `irrigationSystem = null`. O construtor de 8 argumentos sem LA continua delegando ao de 9.
- `withIrrigationSystem(ManagementPlanIrrigationSystem s)`: devolve cópia com o sistema gravado, sem tocar em nenhum outro valor.
- `withPivotTiming(PivotTimingResult r)`: exige `irrigationSystem == CENTER_PIVOT` (`IllegalStateException` caso contrário) e devolve cópia com `pivotTiming = r` e `operatingTimeHours = r.lapTimeHours().setScale(10)`. A escala 10 iguala a de `OPERATING_TIME_SCALE` e não perde casas, porque o tempo da tabela tem 2 casas.
- `withAppliedDepth` passa a copiar também `pivotTiming` e `irrigationSystem`.
- Invariantes novas no construtor: `pivotTiming != null` implica `recommended`, `irrigationSystem == CENTER_PIVOT` e `operatingTimeHours.compareTo(pivotTiming.lapTimeHours()) == 0`.

**`WaterBalanceCalculator`**: apenas `METHODOLOGY_VERSION = "4.0"` e a atualização do Javadoc, que passa a mencionar que, em plano `CENTER_PIVOT`, o serviço substitui o `Operating_Time`. Nenhuma fórmula, limiar ou escala muda. `WaterBalanceInputs` **não** recebe o tipo de sistema: o `WaterBalanceCalculator` não o conhece, e o valor gravado entra no resultado pelo serviço (`withIrrigationSystem`).

### Aplicação

**`ManagementPlanInput`** (alteração): novo componente `String irrigationSystem`, último da lista. O Javadoc passa a listar `irrigationSystem` entre os campos que mudam na atualização.

**`ManagementPlanOutput`** (alteração): novo componente `ManagementPlanIrrigationSystem irrigationSystem`, preenchido em `from(plan)` por `plan.getIrrigationSystem()`. O padrão é o de `AreaOutput`, que expõe o enum de domínio.

**`ManagementPlanService`** (alteração; Req 10.5 a 10.7):

- `create` e `update` acrescentam ao bloco de formato (400), junto de `fFactor`, `sprinklerRateMmPerHour` e `minIrrigationIntervalDays`:

```java
ManagementPlanIrrigationSystem irrigationSystem = v.build("irrigationSystem", input.irrigationSystem(),
        ManagementPlanIrrigationSystem::parse);
```

  Valor nulo gera "é obrigatório"; valor inválido (inclusive `DRIP` e `sprinkler`) gera a mensagem de `parse`. As duas violações saem acumuladas com as demais em `violations[]`, com o campo `irrigationSystem`. Nada de `findById` ou 404 muda de lugar.
- `create` passa o sistema ao construtor do `ManagementPlan`.
- `update` passa o sistema ao `new ManagementPlan(...)`. **A troca do sistema é permitida a qualquer momento**, inclusive com balanços já gravados (PV-09): não há verificação 422 nova, e `plans.hasBalances` continua restrito à troca de cultura e solo. A Javadoc da classe e o comentário do método `update` passam a citar o campo ("Atualiza F, taxa, TR, sistema de irrigação e data final").
- O log `Plano de manejo criado/atualizado` ganha `irrigationSystem`.

**`WaterBalanceService`** (alteração):

- Novo campo `PivotTimingCalculator pivotCalculator = new PivotTimingCalculator(PivotDepthTable.standard())`, criado no construtor (DD-04). A assinatura do construtor do serviço não muda.
- **`areas.existsById` permanece em `calculate` e `reprocess`** (DD-03). O serviço não lê a `Area` nem `IrrigationSystemType`.
- Novo método estático de pacote, testável sem Spring:

```java
static WaterBalanceResult applyOperatingTime(ManagementPlanIrrigationSystem system,
                                             WaterBalanceResult result,
                                             PivotTimingCalculator pivotCalculator) {
    WaterBalanceResult recorded = result.withIrrigationSystem(system);   // Req 12.1: sempre grava o sistema
    if (system == ManagementPlanIrrigationSystem.CENTER_PIVOT && recorded.recommended()) {
        return recorded.withPivotTiming(pivotCalculator.select(recorded.waterDeficit()));
    }
    return recorded;
}
```

- `system` nunca é nulo no cálculo, porque o plano exige o campo (Req 10.1). Só balanços lidos de versões anteriores têm `irrigationSystem` nulo.
- No `calculate`, é chamado logo depois de `calculator.calculate(inputs)`, com `plan.getIrrigationSystem()` (o `plan` já vem do passo 4, `resolvePlan`). No `reprocess`, é chamado dentro do laço, depois de `calculator.calculate(inputs)` e antes do `if (laAlreadyRecorded(old))`, com o `plan` resolvido para a data do dia. Os dois métodos de cópia (`withPivotTiming` e `withAppliedDepth`) são independentes.
- No reprocessamento, o pivô usa o DH recalculado da nova revisão. O LA continua copiado da revisão anterior quando `laAlreadyRecorded(old)` (Req 8.5), de modo que o LA gravado e a lâmina escolhida do pivô podem divergir se o DH mudar. É o mesmo efeito já aceito para o DH recalculado (ADR-006) e fica documentado no ADR-008.
- `laAlreadyRecorded` passa a ter visibilidade de pacote, para teste.
- `log.info("Balanço hídrico calculado: ...")` ganha `irrigationSystem` e `pivotStatus` (nulo quando ausente), para o operador achar os dias `REIRRIGATION_REQUIRED` nos logs.

**`WaterBalanceOutput`** (alteração aditiva):

```java
public record PivotTimingOutput(String status, int speedPercent, BigDecimal depthMm, BigDecimal lapTimeHours) { ... }
```

O componente de entradas (`inputs`) da saída ganha `String irrigationSystem` (nome do enum, nulo em balanços anteriores; Req 12.9), preenchido a partir do `irrigationSystem` do balanço. `WaterBalanceResultsOutput` ganha o componente final `PivotTimingOutput pivotTiming`, nulo quando o resultado é nulo. `depthMm` e `lapTimeHours` saem **sem** `PresentationRounding`, com a escala da tabela (1 e 2 casas), conforme o Req 7.4. O `operatingTime` existente continua passando por `PresentationRounding.operatingTime` (74,40 h vira `hours = 74.4000`, `wholeHours = 74`, `minutes = 24`).

**`AreaService`, `AreaInput`, `AreaOutput`, `Area`**: sem alteração (Req 11.1, 11.2). O campo legado segue como hoje.

### Persistência (`com.irrigation.infrastructure.persistence`)

- **`ManagementPlanEntity`**: novo campo
  ```java
  @Enumerated(EnumType.STRING)
  @Column(name = "irrigation_system", nullable = false, length = 20)
  private ManagementPlanIrrigationSystem irrigationSystem;
  ```
  com getter e setter. `EnumType.STRING` atende ao Req 10.12 e é o mesmo padrão de `AreaEntity.irrigationSystemType`. O Hibernate usa `ddl-auto: validate`, então a V10 e a entidade precisam ir no mesmo release.
- **`ManagementPlanPersistenceMapper`**: `toDomain` passa `entity.getIrrigationSystem()` ao construtor; `toEntity` grava `plan.getIrrigationSystem()`. O mapeador continua manual.
- **`DailyWaterBalanceEntity`**: cinco campos `updatable = false`, anuláveis: `irrigationSystem` (`@Enumerated(EnumType.STRING)`, `@Column(name = "irrigation_system", length = 20)`, tipo `ManagementPlanIrrigationSystem`), `pivotTimingStatus` (`String`, `length = 30`), `pivotSpeedPercent` (`Integer`), `pivotDepthMm` (`BigDecimal`, `precision = 5, scale = 1`), `pivotLapTimeHours` (`BigDecimal`, `precision = 6, scale = 2`), com getters e setters no estilo da classe.
- **`DailyWaterBalancePersistenceMapper`**:
  - `toEntity`: grava `irrigationSystem` do resultado (nulo se nulo). Se `result.pivotTiming() != null`, grava as quatro colunas do pivô (`status.name()`, velocidade, lâmina e tempo); senão deixa todas nulas.
  - `toDomain`: devolve `irrigationSystem` como lido, sem inferir nada quando nulo (Req 12.10). Se `pivotTimingStatus == null`, `pivotTiming = null` (balanços "1.0", "2.0" e "3.0"). Senão, reconstrói `PivotTimingResult` com os valores lidos, sem consultar a tabela (Req 6.7).
  - O Javadoc da classe ganha um parágrafo sobre as quatro colunas.
- **`DailyWaterBalanceRepositoryAdapter` / `DailyWaterBalanceJpaRepository`** e o adaptador de planos: sem alteração de consulta. As consultas de atualização em lote só tocam `is_current`.

### Apresentação (`com.irrigation.presentation`)

**Plano de manejo (Req 10.8, 10.9):**

- **`ManagementPlanRequest`** ganha o último componente:
  ```java
  @Schema(description = "Sistema de irrigação do plano (obrigatório). SPRINKLER: aspersor, tempo de funcionamento = DH ÷ taxa do aspersor. "
          + "CENTER_PIVOT: pivô central, tempo de funcionamento = tempo de uma volta da configuração da tabela do pivô que cobre o DH",
          requiredMode = Schema.RequiredMode.REQUIRED, allowableValues = {"SPRINKLER", "CENTER_PIVOT"}, example = "SPRINKLER")
  String irrigationSystem
  ```
  É `String` por DD-10. O Javadoc da classe passa a listar o campo entre os que mudam na atualização.
- **`ManagementPlanResponse`** ganha `ManagementPlanIrrigationSystem irrigationSystem` com `@Schema` equivalente (valores `SPRINKLER` e `CENTER_PIVOT` e o efeito sobre o tempo).
- **`ManagementPlanDtoMapper`** (MapStruct, `unmappedTargetPolicy = ERROR`): `toInput` mapeia `String` para `String` e `toResponse` mapeia enum para enum, ambos por nome. Nenhum método novo.
- `ManagementPlanController`: sem alteração de rota. O `@Valid` não tem efeito no campo (sem anotações de Bean Validation), porque a validação é do serviço (`violations[]` único).

**Área legado (Req 11.3):**

- `AreaRequest.irrigationSystemType` e `AreaResponse.irrigationSystemType` recebem `@Schema(deprecated = true, description = "Obsoleto. Não é usado em nenhum cálculo. Informe o sistema de irrigação no plano de manejo (campo irrigationSystem de ManagementPlanRequest)", nullable = true)`. Os tipos, a opcionalidade, as validações e o mapeamento continuam iguais. Não se usa `@Deprecated` do Java nos componentes dos records, para não gerar avisos de compilação nos mapeadores nem no `AreaService`. O Springdoc 2.6.0 emite `deprecated: true` no schema da propriedade.

**Balanço (Req 7):**

- **`DailyWaterBalanceResponse.ResultsResponse`** ganha `PivotTimingResponse pivotTiming` (anulável) e um novo `record PivotTimingResponse(String status, Integer speedPercent, BigDecimal depthMm, BigDecimal lapTimeHours)` com `@Schema` em pt-br.
- **`DailyWaterBalanceResponse.InputsResponse`** ganha o componente final `String irrigationSystem` (anulável), com `@Schema` em pt-br (Req 12.11): "Sistema de irrigação do plano de manejo no momento do cálculo (`SPRINKLER` ou `CENTER_PIVOT`). É um instantâneo: não muda se o plano for alterado depois. Nulo em balanços anteriores à metodologia 4.0".
- **`WaterBalanceDtoMapper`** (MapStruct) ganha `PivotTimingResponse toResponse(PivotTimingOutput pivotTiming)`. O método de `ResultsResponse` mapeia o novo campo pelo nome.
- **OpenAPI (Req 7.6 e 7.7)**:
  - `pivotTiming`: "Configuração do pivô central aplicada no dia. Nulo quando o dia não é recomendado, quando o plano do dia é de aspersor ou em balanços anteriores à metodologia 4.0".
  - `status`: `CONFIGURATION_FOUND` (existe configuração cuja lâmina cobre o DH, com ambos arredondados a 1 casa) e `REIRRIGATION_REQUIRED` (o pivô não aplica a lâmina necessária em uma única volta; aplica-se a lâmina máxima de 22,0 mm por volta e é necessário irrigar novamente).
  - `speedPercent`, `depthMm` (mm por volta) e `lapTimeHours` (horas, tempo de uma volta), com exemplos.
  - A descrição de `operatingTime` ganha: "Em plano de pivô central com recomendação, é o tempo de uma volta da configuração aplicada (`pivotTiming.lapTimeHours`); em plano de aspersor, é DH ÷ taxa do aspersor".
  - O exemplo de `methodologyVersion` passa de "2.0" para "4.0".
- Os controladores de balanço, as rotas e os pedidos (`CalculateWaterBalanceRequest`, `ReprocessWaterBalanceRequest`) não mudam (Req 7.8). A única mudança de requisição é o campo novo do plano.

### Documentação (Req 10.11)

- **ADR-008** (`docs/adr/ADR-008-tempo-de-irrigacao-do-pivo-por-tabela.md`) e atualização do índice `docs/adr/README.md`. Conteúdo: tipo de sistema no plano (e não na área), enum próprio, `String` na requisição e 400 sem valor padrão (PV-12), tabela fixa e global, seleção por busca, `REIRRIGATION_REQUIRED`, `operatingTime` com o tempo de volta, LA mantido em `IM + DH`, versão "4.0", troca de tipo sem recálculo (PV-09), sistema do plano gravado no balanço e nulo nos anteriores (PV-15), divergência do arredondamento (PV-04) e do LA no reprocessamento, e a ordem V10 e V11.
- **README**: seção curta sobre o tempo do pivô e uma subseção **"Mudança de contrato"**: `POST /api/v1/areas/{areaId}/management-plans` e `PUT /api/v1/areas/{areaId}/management-plans/{planId}` passam a exigir `irrigationSystem`; cliente antigo recebe 400 com `violations[]`; planos existentes viram `SPRINKLER` pela V10; `irrigationSystemType` da área é obsoleto. Rollback manual das migrações V10 e V11 (colunas novas ignoradas pelo código antigo só se forem anuláveis: a `irrigation_system` é `NOT NULL` sem `DEFAULT`, então o rollback de código exige `DROP COLUMN` ou um `DEFAULT` temporário; descrito no README, como na V7/ADR-007).
- **Handoff** (`.kiro/steering/project-handoff.md`): nova decisão sobre o critério (plano do dia, não a área), a mudança de contrato, as migrações V10 e V11, e a correção da versão da metodologia ("3.0" hoje, "4.0" depois desta funcionalidade).

## Data Models

### Tabela do pivô (`PivotDepthTable.standard()`)

As 19 linhas do Requisito 1.2, nesta ordem, em `BigDecimal` criado a partir de `String` (`new BigDecimal("2.2")`). Velocidade em `int`.

| # | Velocidade (%) | Lâmina (mm/volta) | Tempo de 1 volta (h) |
|---|---|---|---|
| 1 | 100 | 2.2 | 7.44 |
| 2 | 95 | 2.3 | 7.83 |
| 3 | 90 | 2.4 | 8.27 |
| 4 | 85 | 2.6 | 8.75 |
| 5 | 80 | 2.8 | 9.30 |
| 6 | 75 | 2.9 | 9.92 |
| 7 | 70 | 3.1 | 10.63 |
| 8 | 65 | 3.4 | 11.45 |
| 9 | 60 | 3.7 | 12.40 |
| 10 | 55 | 4.0 | 13.53 |
| 11 | 50 | 4.4 | 14.88 |
| 12 | 45 | 4.9 | 16.53 |
| 13 | 40 | 5.5 | 18.60 |
| 14 | 35 | 6.3 | 21.26 |
| 15 | 30 | 7.3 | 24.80 |
| 16 | 25 | 8.8 | 29.76 |
| 17 | 20 | 11.0 | 37.20 |
| 18 | 15 | 14.7 | 49.60 |
| 19 | 10 | 22.0 | 74.40 |

As escalas `2.2`, `9.30`, `4.0` e `22.0` são mantidas como escritas, porque a API devolve os valores exatos (Req 7.4).

### Migração V10 (`V10__management_plan_irrigation_system.sql`)

Só DDL, no padrão da V7. Nenhum `UPDATE`: linhas existentes recebem `SPRINKLER` pelo `DEFAULT` temporário, que é removido em seguida para a API ser obrigada a informar o valor. Nada é copiado de `areas.irrigation_system_type` (Req 11.5). Nenhuma tabela de balanço é tocada, então nenhum balanço é alterado ou recriado (Req 10.4 e 9.9).

```sql
ALTER TABLE management_plans
    ADD COLUMN irrigation_system VARCHAR(20) NOT NULL DEFAULT 'SPRINKLER';
ALTER TABLE management_plans
    ALTER COLUMN irrigation_system DROP DEFAULT;
ALTER TABLE management_plans
    ADD CONSTRAINT chk_management_plans_irrigation_system
    CHECK (irrigation_system IN ('SPRINKLER', 'CENTER_PIVOT'));
```

O nome da constraint não contém `manual_irrigation` (`ForeignKeyViolationTranslator`, decisão 23 do handoff).

### Migração V11 (`V11__pivot_timing.sql`)

Aditiva: só `ADD COLUMN` e `ADD CONSTRAINT`, sem `UPDATE` (o trigger de imutabilidade da V6 o recusaria e o Req 8.2 proíbe recálculo), sem renomear nem remover colunas. Nenhum nome de constraint contém `manual_irrigation`.

```sql
ALTER TABLE daily_water_balance
    ADD COLUMN pivot_timing_status   VARCHAR(30)   NULL,
    ADD COLUMN pivot_speed_percent   INTEGER       NULL,
    ADD COLUMN pivot_depth_mm        NUMERIC(5, 1) NULL,
    ADD COLUMN pivot_lap_time_hours  NUMERIC(6, 2) NULL,
    ADD COLUMN irrigation_system     VARCHAR(20)   NULL;

-- Sistema de irrigação do plano no momento do cálculo (Req 12.4)
ALTER TABLE daily_water_balance
    ADD CONSTRAINT chk_daily_water_balance_irrigation_system CHECK (
        irrigation_system IS NULL OR irrigation_system IN ('SPRINKLER', 'CENTER_PIVOT'));

-- Resultado do pivô presente exige sistema CENTER_PIVOT na própria linha (Req 12.5).
-- O PostgreSQL aceita um CHECK cujo resultado é NULL. Com irrigation_system nulo, a
-- comparação direta "= 'CENTER_PIVOT'" resultaria em NULL e deixaria passar um resultado do
-- pivô sem sistema gravado; IS NOT DISTINCT FROM devolve falso nesse caso e recusa a linha.
ALTER TABLE daily_water_balance
    ADD CONSTRAINT chk_daily_water_balance_pivot_system CHECK (
        pivot_timing_status IS NULL OR irrigation_system IS NOT DISTINCT FROM 'CENTER_PIVOT');

-- Tudo ou nada (Req 6.3)
ALTER TABLE daily_water_balance
    ADD CONSTRAINT chk_daily_water_balance_pivot_all_or_none CHECK (
        (pivot_timing_status IS NULL) = (pivot_speed_percent IS NULL)
        AND (pivot_timing_status IS NULL) = (pivot_depth_mm IS NULL)
        AND (pivot_timing_status IS NULL) = (pivot_lap_time_hours IS NULL));

-- Status válido (Req 6.3)
ALTER TABLE daily_water_balance
    ADD CONSTRAINT chk_daily_water_balance_pivot_status CHECK (
        pivot_timing_status IS NULL
        OR pivot_timing_status IN ('CONFIGURATION_FOUND', 'REIRRIGATION_REQUIRED'));

-- Valores plausíveis e somente em dia recomendado
ALTER TABLE daily_water_balance
    ADD CONSTRAINT chk_daily_water_balance_pivot_values CHECK (
        pivot_timing_status IS NULL
        OR (irrigation_recommended
            AND pivot_speed_percent BETWEEN 10 AND 100
            AND pivot_depth_mm > 0
            AND pivot_lap_time_hours > 0));

-- REIRRIGATION_REQUIRED só com a configuração máxima (Req 6.4)
ALTER TABLE daily_water_balance
    ADD CONSTRAINT chk_daily_water_balance_pivot_reirrigation CHECK (
        pivot_timing_status IS DISTINCT FROM 'REIRRIGATION_REQUIRED'
        OR (pivot_speed_percent = 10 AND pivot_depth_mm = 22.0 AND pivot_lap_time_hours = 74.40));

-- Tempo de funcionamento igual ao tempo de volta quando há resultado do pivô (Req 5.1 e 5.2)
ALTER TABLE daily_water_balance
    ADD CONSTRAINT chk_daily_water_balance_pivot_operating_time CHECK (
        pivot_timing_status IS NULL OR operating_time_hours = pivot_lap_time_hours);
```

Pontos de atenção:

- **Imutabilidade (Req 6.5):** o trigger `trg_daily_water_balance_no_update` compara a linha inteira (menos `is_current`) por `to_jsonb`, então as cinco colunas novas (as quatro do pivô e `irrigation_system`) já ficam protegidas sem mudar a função (Req 6.5 e 12.8). O teste de integração confirma com `UPDATE` de cada coluna.
- **Comparação numérica:** `operating_time_hours` é `NUMERIC(24,10)` e `pivot_lap_time_hours` é `NUMERIC(6,2)`. O PostgreSQL compara `NUMERIC` pelo valor, então `74.4000000000 = 74.40` é verdadeiro.
- **Sem backfill e sem recriação:** balanços "1.0", "2.0" e "3.0" ficam com as quatro colunas nulas e continuam legíveis (Req 8.1 e 8.2).
- **Vínculo com o tipo do plano:** um `CHECK` não pode consultar `management_plans`. Por isso o balanço grava o próprio `irrigation_system` (DD-14), e as constraints `chk_daily_water_balance_irrigation_system` (valores `SPRINKLER`, `CENTER_PIVOT` ou nulo) e `chk_daily_water_balance_pivot_system` (resultado do pivô presente exige `irrigation_system IS NOT DISTINCT FROM 'CENTER_PIVOT'`, de modo que o sistema nulo é recusado) verificam a coerência dentro da própria linha. Que o valor gravado seja o do plano do dia é garantido pelo serviço (propriedades 7, 17 e 18).
- **NULL nas demais constraints do pivô:** `chk_daily_water_balance_pivot_values`, `chk_daily_water_balance_pivot_reirrigation` e `chk_daily_water_balance_pivot_operating_time` não aceitam NULL indevidamente. A `chk_daily_water_balance_pivot_all_or_none` exige as quatro colunas do pivô preenchidas quando o status está presente, e `irrigation_recommended` e `operating_time_hours` são `NOT NULL` desde a V6. Assim, nenhuma comparação dessas constraints resulta em NULL para uma linha com resultado do pivô.
- **Balanços anteriores:** `irrigation_system` fica nulo em balanços "1.0", "2.0" e "3.0", sem backfill. Não se infere o valor pelo `operating_time_hours` nem pelo plano atual (Req 12.10). A coluna é anulável de propósito: não existe valor correto para esses dias.
- **A constraint de coerência com `operating_time_hours` é uma salvaguarda adicional**, além do exigido nos requisitos. Se o usuário preferir, ela sai sem afetar os demais requisitos. A V6 já tem `chk_daily_water_balance_operating_time` (`>= 0`), por isso o nome novo leva `pivot_`.
- **Ordem:** a V11 é aplicada depois da V10. Como o Flyway é linear, não há dependência funcional entre as duas, mas o código novo precisa das duas no mesmo release (`ddl-auto: validate`).

### Modelo de domínio e API

```mermaid
classDiagram
    class ManagementPlan {
        UUID id, areaId, cropId, soilProfileId
        LocalDate startDate, endDate
        AvailabilityFactor availabilityFactor
        SprinklerRate sprinklerRate
        MinIrrigationInterval minIrrigationInterval
        ManagementPlanIrrigationSystem irrigationSystem
        updateParameters(factor, rate, interval, system)
        validateIrrigationSystem(system)$
    }
    class ManagementPlanIrrigationSystem {
        <<enumeration>>
        SPRINKLER
        CENTER_PIVOT
        parse(String)$
    }
    class WaterBalanceResult {
        BigDecimal etc, cad, afdInitial, afdFinal, waterDeficit, appliedDepth
        boolean recommended
        NoRecommendationReason noRecommendationReason
        BigDecimal operatingTimeHours
        PivotTimingResult pivotTiming
        ManagementPlanIrrigationSystem irrigationSystem
        withAppliedDepth(BigDecimal)
        withIrrigationSystem(ManagementPlanIrrigationSystem)
        withPivotTiming(PivotTimingResult)
    }
    class PivotTimingResult {
        PivotTimingStatus status
        PivotConfiguration configuration
    }
    class PivotConfiguration {
        int speedPercent
        BigDecimal depthMm
        BigDecimal lapTimeHours
    }
    class PivotDepthTable {
        rows() List
        max() PivotConfiguration
        standard()$ PivotDepthTable
        of(List)$ PivotDepthTable
    }
    class PivotTimingCalculator {
        select(BigDecimal waterDeficit) PivotTimingResult
    }
    ManagementPlan --> ManagementPlanIrrigationSystem
    WaterBalanceResult --> ManagementPlanIrrigationSystem
    WaterBalanceResult --> PivotTimingResult
    PivotTimingResult --> PivotConfiguration
    PivotDepthTable o-- PivotConfiguration
    PivotTimingCalculator --> PivotDepthTable
```

Exemplo de corpo de `POST /api/v1/areas/{areaId}/management-plans`:

```json
{
  "cropId": "…", "soilProfileId": "…", "startDate": "2026-03-01",
  "fFactor": 0.50, "sprinklerRateMmPerHour": 5.00, "minIrrigationIntervalDays": 4,
  "irrigationSystem": "CENTER_PIVOT"
}
```

Exemplo de `400` para campo ausente e valor inválido ao mesmo tempo (`violations[]` acumulado):

```json
{ "violations": [
  { "field": "minIrrigationIntervalDays", "message": "é obrigatório" },
  { "field": "irrigationSystem", "message": "valor inválido; use SPRINKLER ou CENTER_PIVOT" } ] }
```

Exemplo de resposta (`inputs` e `results`) em `REIRRIGATION_REQUIRED`:

```json
"inputs": {
  "sprinklerRateMmPerHour": 5.00, "minIrrigationIntervalDays": 8,
  "irrigationSystem": "CENTER_PIVOT"
},
"results": {
  "waterDeficitMm": 24.30,
  "appliedDepthMm": 24.30,
  "irrigationRecommended": true,
  "noRecommendationReason": null,
  "operatingTime": { "hours": 74.4000, "wholeHours": 74, "minutes": 24 },
  "pivotTiming": { "status": "REIRRIGATION_REQUIRED", "speedPercent": 10, "depthMm": 22.0, "lapTimeHours": 74.40 }
}
```

### Tabela de verdade do tempo de funcionamento

O critério é `irrigationSystem` do plano do dia. O `irrigationSystemType` da área não aparece, porque não influencia (Req 4.9). Em todas as linhas, o balanço grava `irrigationSystem` igual ao do plano do dia (Req 12.1), e é isso que distingue "aspersor" de "pivô sem recomendação" nas linhas com `pivotTiming` nulo.

| `irrigationSystem` do plano do dia | Dia recomendado | `operatingTime` | `pivotTiming` |
|---|---|---|---|
| `CENTER_PIVOT` | sim, Rounded_DH até 22,0 | tempo de volta da linha escolhida | `CONFIGURATION_FOUND` |
| `CENTER_PIVOT` | sim, Rounded_DH acima de 22,0 | 74,40 h | `REIRRIGATION_REQUIRED` |
| `CENTER_PIVOT` | não | 0 | nulo |
| `SPRINKLER` | sim | `DH ÷ Sprinkler_Rate` | nulo |
| `SPRINKLER` | não | 0 | nulo |

## Correctness Properties

*A property is a characteristic or behavior that should hold true across all valid executions of a system-essentially, a formal statement about what the system should do. Properties serve as the bridge between human-readable specifications and machine-verifiable correctness guarantees.*

A seleção do pivô e a conversão do tipo de sistema são funções puras com entrada ampla, o que torna a abordagem baseada em propriedades adequada. Os critérios de persistência em banco, constraints, OpenAPI, rotas e arquitetura ficam em testes de integração, de exemplo e de fumaça (ver Testing Strategy).

### Reflexão sobre redundância

- 2.1, 2.5, 2.7, 2.8 e 2.10 descrevem a mesma função de seleção. Foram consolidados na Propriedade 2, com um oráculo independente.
- 2.2 e 2.3 (arredondamento em uma etapa, igualdade inclusiva) viram a Propriedade 3, que vale também acima da faixa da tabela.
- 3.1, 3.3, 3.6 e 3.7 viram a Propriedade 5 (partição do status, com a parte "Max").
- 4.1 a 4.3 e 5.1 a 5.3 viram a Propriedade 7 (escopo pelo sistema do plano e tempo). 4.5, 4.6 e 4.8 viram a Propriedade 8 (preservação).
- 1.4 e 1.5 são os dois lados da Propriedade 1 (aceita se e somente se).
- 10.5 e 10.6 (obrigatoriedade e valor inválido) são os dois lados da Propriedade 14. 10.13 é a Propriedade 15.
- 4.9, 11.4 e 11.5 (independência do tipo legado da área) viram a Propriedade 16. 8.3, 8.4 e 8.10 (reprocessamento por plano) viram a Propriedade 17.
- 12.1, 12.2 e 12.6 (sistema gravado no balanço igual ao do plano do dia, no cálculo e no reprocessamento) viram a Propriedade 18. 12.12 (ida e volta do sistema gravado, inclusive nulo) entra na Propriedade 11, que já cobre o mapeamento do balanço. 12.4, 12.5 e 12.8 são constraints e trigger: teste de integração.
- 8.8 e 12.7 (troca do tipo do plano entre dois cálculos) dependem de estado em banco e de ordem de operações, então fica em teste de integração e não vira propriedade.

### Property 1: Validação da tabela na construção

*For any* lista de configurações (ordenada ou não, com repetições, valores iguais ou menores que zero e lâminas com 1 ou mais casas), `PivotDepthTable.of` aceita a lista se e somente se ela é não vazia, tem velocidade estritamente decrescente, lâmina e tempo estritamente crescentes, todos os valores maiores que zero e lâmina com no máximo 1 casa decimal; caso contrário lança erro de configuração.

**Validates: Requirements 1.4, 1.5**

### Property 2: Seleção da primeira configuração que cobre o DH

*For any* DH positivo cujo Rounded_DH seja menor ou igual a 22,0, `select(DH)` devolve status `CONFIGURATION_FOUND` e a primeira linha da tabela com `depthMm` (arredondada a 1 casa) maior ou igual ao Rounded_DH. A linha devolvida tem exatamente os valores da tabela, a linha imediatamente anterior (quando existe) tem lâmina menor que o Rounded_DH, a velocidade devolvida é a maior entre as linhas que cobrem o DH, e duas chamadas com o mesmo DH devolvem resultados iguais.

**Validates: Requirements 2.1, 2.5, 2.7, 2.8, 2.10**

### Property 3: Invariância sob o arredondamento a 1 casa

*For any* DH positivo, `select(DH)` é igual a `select(DH arredondado a 1 casa, HALF_UP, em uma etapa)`. Em particular, DH de 2,25 devolve a mesma configuração que 2,3 e DH de 2,2499 devolve a mesma que 2,2. Ressalva: a igualdade vale apenas quando o DH arredondado é positivo. Para 0 < DH < 0,05 o DH arredondado é 0,0 e `select(0,0)` seria rejeitado (Propriedade 6); nesse intervalo o resultado é a primeira linha da tabela (100%, 2,2 mm, 7,44 h). O teste `PivotTimingSelectionPropertyTest` trata o intervalo separadamente.

**Validates: Requirements 2.2, 2.3**

### Property 4: Monotonicidade da seleção

*For any* par de valores positivos DH1 menor ou igual a DH2 (inclusive com DH2 acima de 22,0), a velocidade devolvida para DH1 é maior ou igual à de DH2 e o tempo de volta devolvido para DH1 é menor ou igual ao de DH2.

**Validates: Requirements 2.9**

### Property 5: Partição do status e configuração máxima

*For any* DH positivo, o status é `CONFIGURATION_FOUND` se e somente se o Rounded_DH é menor ou igual a 22,0, e `REIRRIGATION_REQUIRED` caso contrário. Quando o status é `REIRRIGATION_REQUIRED`, o resultado é igual à configuração máxima (10%, 22,0 mm por volta, 74,40 h), qualquer que seja o DH.

**Validates: Requirements 3.1, 3.3, 3.6, 3.7**

### Property 6: DH não positivo é rejeitado

*For any* DH menor ou igual a zero, `select(DH)` lança `IllegalArgumentException`.

**Validates: Requirements 2.6**

### Property 7: Escopo pelo sistema do plano e tempo de funcionamento

*For any* resultado do `WaterBalanceCalculator` e *for any* `ManagementPlanIrrigationSystem` do plano do dia, `applyOperatingTime` produz: em `CENTER_PIVOT` com dia recomendado, `pivotTiming` presente e `operatingTimeHours` igual ao tempo de volta dele (74,40 em `REIRRIGATION_REQUIRED`); em `CENTER_PIVOT` com dia não recomendado, `pivotTiming` nulo e tempo zero; em `SPRINKLER`, `pivotTiming` nulo e o tempo original `DH ÷ Sprinkler_Rate` (ou zero se não recomendado).

**Validates: Requirements 4.1, 4.2, 4.3, 5.1, 5.2, 5.3**

### Property 8: Preservação das fórmulas do balanço

*For any* entrada válida do balanço e *for any* sistema do plano, ETc, CAD, AFDi, AFDf, DH, a recomendação, o motivo de ausência e o LA do resultado depois de `applyOperatingTime` são iguais aos do resultado do `WaterBalanceCalculator` sem ela, inclusive quando o status é `REIRRIGATION_REQUIRED`; o LA continua `IM + DH` quando recomendado.

**Validates: Requirements 4.5, 4.6, 4.8**

### Property 9: Independência da taxa do aspersor em plano de pivô

*For any* par de taxas de aspersor válidas e *for any* entrada do balanço com plano `CENTER_PIVOT`, o `pivotTiming` e o `operatingTimeHours` do resultado são iguais para as duas taxas.

**Validates: Requirements 5.4**

### Property 10: Distribuição do tempo em horas inteiras e minutos

*For any* tempo de volta da tabela e para o `operatingTimeHours` de qualquer resultado com `pivotTiming`, `PresentationRounding.operatingTime` devolve `wholeHours × 60 + minutes` igual a `round(horas × 60, HALF_UP)`, com `minutes` de 0 a 59.

**Validates: Requirements 5.5**

### Property 11: Ida e volta do mapeamento de persistência do pivô

*For any* resultado de pivô válido (as 19 linhas com `CONFIGURATION_FOUND` e a configuração máxima com `REIRRIGATION_REQUIRED`), *for any* balanço com ou sem `pivotTiming` e *for any* `irrigationSystem` (`SPRINKLER`, `CENTER_PIVOT` ou nulo, respeitando que `pivotTiming` presente exige `CENTER_PIVOT`), converter o balanço em entidade e de volta ao domínio devolve um `pivotTiming` igual, com os mesmos valores e escalas, nulo quando o original era nulo, e o mesmo `irrigationSystem`, inclusive nulo.

**Validates: Requirements 6.6, 7.2, 12.12**

### Property 12: Exposição exata na saída

*For any* `PivotTimingResult` válido, a saída (`PivotTimingOutput`) tem `status`, `speedPercent`, `depthMm` e `lapTimeHours` iguais aos da configuração, sem arredondamento de apresentação adicional, e é nula quando o resultado é nulo.

**Validates: Requirements 7.3, 7.4**

### Property 13: Regra do LA já gravado por versão

*For any* versão de metodologia no formato `major.minor` com `major` de 1 a 99, `laAlreadyRecorded` é verdadeiro se e somente se `major` é maior ou igual a 3; em particular, "4.0" mantém a regra do LA imutável.

**Validates: Requirements 8.5, 8.7**

### Property 14: Conversão e validação do sistema de irrigação do plano

*For any* texto (inclusive nulo, vazio, minúsculas, com espaços e nomes de `IrrigationSystemType` como `DRIP` e `FURROW`), `ManagementPlanIrrigationSystem.parse` aceita o texto se e somente se ele for exatamente `SPRINKLER` ou `CENTER_PIVOT`. *For any* requisição de plano com esse texto no campo `irrigationSystem` e *for any* combinação de outras violações, `ManagementPlanService` rejeita a requisição com `ValidationFailedException` que contém uma violação no campo `irrigationSystem` se e somente se o texto não for um dos dois valores, mantendo as demais violações na mesma resposta.

**Validates: Requirements 10.1, 10.5, 10.6, 10.10**

### Property 15: Ida e volta do plano com o sistema de irrigação

*For any* `ManagementPlan` válido com qualquer `ManagementPlanIrrigationSystem`, converter em `ManagementPlanEntity` e de volta ao domínio devolve o mesmo `irrigationSystem`, e `ManagementPlanOutput.from` devolve o mesmo valor do plano.

**Validates: Requirements 10.8, 10.12, 10.13**

### Property 16: Independência do tipo de sistema da área

*For any* tipo de sistema de área (todos os valores de `IrrigationSystemType` e ausente) e *for any* plano e entradas do dia, o balanço calculado por `WaterBalanceService.calculate` (ETc, CAD, AFDi, AFDf, DH, recomendação, LA, `operatingTime` e `pivotTiming`) é o mesmo, e depende apenas do `irrigationSystem` do plano do dia.

**Validates: Requirements 4.9, 11.4, 11.5**

### Property 17: Sistema aplicado por dia no reprocessamento

*For any* cadeia de dias calculados que atravessa um ou mais planos da mesma área, cada um com `irrigationSystem` qualquer, `WaterBalanceService.reprocess` gera, para cada dia, `pivotTiming` presente se e somente se o plano daquele dia é `CENTER_PIVOT` e o dia é recomendado, e o `operatingTime` correspondente à tabela de verdade do plano daquele dia, preservando o LA já gravado.

**Validates: Requirements 8.3, 8.4, 8.10**

### Property 18: Sistema gravado no balanço igual ao do plano do dia

*For any* área, *for any* cadeia de planos sequenciais com `irrigationSystem` qualquer e *for any* dia calculado por `WaterBalanceService.calculate` ou por `reprocess`, o balanço gravado tem `irrigationSystem` igual ao do plano daquele dia, inclusive em dia não recomendado; `pivotTiming` presente implica `irrigationSystem` igual a `CENTER_PIVOT`; e a revisão anterior substituída mantém o `irrigationSystem` que já tinha.

**Validates: Requirements 12.1, 12.2, 12.6**

## Error Handling

`REIRRIGATION_REQUIRED` é um resultado de negócio, não uma falha: o cálculo termina com 201 e o balanço é gravado normalmente (Req 3.2). O único erro HTTP novo é o 400 do campo `irrigationSystem` do plano, que usa o formato existente.

| Situação | Tratamento |
|---|---|
| `irrigationSystem` ausente, nulo, vazio ou com valor diferente de `SPRINKLER` e `CENTER_PIVOT` (inclusive `DRIP`, minúsculas e espaços) em `POST` ou `PUT` de plano | 400 (`ValidationFailedException`) com `violations[]`, campo `irrigationSystem`, acumulado com as demais violações do plano. Sem valor padrão (DD-13, PV-12). A validação ocorre antes das verificações 404 e 422. |
| Cliente antigo sem o campo | 400 como acima. Documentado como mudança de contrato no README, no ADR-008 e no handoff. |
| JSON do plano com `irrigationSystem` de tipo não textual (por exemplo, número ou objeto) | `handleHttpMessageNotReadable` existente: 400 com violação genérica "valor inválido ou de tipo incorreto" no campo. Texto inválido, ao contrário, passa pelo serviço. |
| Troca de `irrigationSystem` de um plano com balanços gravados | Permitida. Os balanços gravados não mudam, e o novo valor vale só para cálculos e reprocessamentos posteriores (Req 8.8, PV-09). Sem erro. |
| Tabela do pivô inconsistente | `IllegalStateException` na criação do `WaterBalanceService`. A aplicação falha na inicialização (Req 1.5). Detectada em teste de unidade. |
| `select` com DH nulo ou menor ou igual a zero | `NullPointerException` ou `IllegalArgumentException`. É erro de programação: o serviço só chama a seleção com `recommended = true`, e a recomendação exige DH maior ou igual a 2 mm. Se chegar ao handler global, sai como 500 genérico (comportamento existente). |
| Área inexistente | 404, como hoje (`areas.existsById`). Nenhuma leitura nova de `Area`. |
| `irrigationSystemType` da área ausente ou com qualquer valor | Sem efeito. Não é lido (Req 4.9 e 11.4). |
| Violação de CHECK de pivô ou de `irrigation_system` na gravação | Só ocorre por defeito de código (a API valida antes). A exceção de integridade segue o tratamento existente e a transação é desfeita, sem registro parcial. |
| Balanço antigo sem colunas do pivô | Lido com `pivotTiming` nulo e `operatingTime` como gravado (Req 8.1). Sem erro. |
| Cálculo ou reprocessamento simultâneo da mesma área | 409, pelo `AreaOperationLock` existente. |

## Testing Strategy

### Abordagem

- **Propriedades (jqwik 1.9.0, mínimo de 100 tentativas, padrão do projeto, ADR-005):** Propriedades 1 a 18, com `BigDecimal` gerado com até 4 casas decimais. Cada teste referencia a propriedade com o comentário `Feature: center-pivot-irrigation-timing, Property N: <texto>`, e cada propriedade é implementada por **um único** teste de propriedade.
- **Testes de exemplo (JUnit 5):** casos concretos e fronteiras.
- **Integração (Testcontainers, PostgreSQL 16, `@Tag("integration")`):** migrações, constraints, leitura de balanços antigos e API.
- **Fumaça e arquitetura:** ArchUnit e OpenAPI.

A abordagem por propriedades se aplica às Propriedades 1 a 18 porque são funções puras, mapeamentos puros ou serviços exercitados com repositórios em memória. Não se aplica à persistência em banco, às constraints, à documentação OpenAPI e às rotas, que usam exemplos e integração.

### Testes de propriedade

| Teste (novo) | Propriedade | Geração |
|---|---|---|
| `PivotDepthTableInvariantsPropertyTest` | 1 | Listas de `PivotConfiguration` geradas livremente. Oráculo escrito de forma independente das invariantes. |
| `PivotTimingSelectionPropertyTest` | 2, 3, 4, 5, 6 | DH em `[0,0001; 22,0499]` e em `[22,05; 10000]` (faixas separadas) e DH não positivo. Oráculo: filtro da tabela e `findFirst`. |
| `PivotOperatingTimePolicyPropertyTest` | 7, 8, 9, 10 | Reaproveita `WaterBalanceArbitraries` para gerar entradas do calculador, com `ManagementPlanIrrigationSystem` gerado e taxas de aspersor distintas. Chama `WaterBalanceService.applyOperatingTime` (estático, sem Spring). |
| `PivotTimingPersistenceMapperPropertyTest` | 11 | As 20 combinações de resultado do pivô e balanços com e sem pivô. |
| `PivotTimingOutputPropertyTest` | 12 | Idem. |
| `LaAlreadyRecordedPropertyTest` | 13 | Versões `major.minor`. |
| `ManagementPlanIrrigationSystemPropertyTest` | 14 | Strings arbitrárias, com os dois nomes válidos, minúsculas, espaços, nomes de `IrrigationSystemType` e nulo; combinações de outras violações (F, taxa, TR) no `ManagementPlanInput`; `ManagementPlanService` com repositórios dublê. |
| `ManagementPlanIrrigationSystemPersistencePropertyTest` | 15 | `ManagementPlan` gerados com os dois sistemas; `ManagementPlanPersistenceMapper` e `ManagementPlanOutput.from`. |
| `LegacyAreaTypeIndependencePropertyTest` | 16 | `WaterBalanceService` com repositórios em memória; área com qualquer `IrrigationSystemType` ou nulo; mesmo plano e mesmos dados diários. |
| `RecordedIrrigationSystemPropertyTest` | 18 | Cadeia de dois ou três planos sequenciais com sistemas gerados, dias recomendados e não recomendados, `calculate` seguido de `reprocess` com repositórios em memória; verifica o `irrigationSystem` de cada revisão e o da revisão substituída. |
| `PivotReprocessPerPlanPropertyTest` | 17 | Dois ou três planos sequenciais com sistemas gerados, cadeia de dias já calculados, `reprocess` com repositórios em memória (o `InMemoryDailyWaterBalanceRepository` existente e dublês de plano, solo, cultura e meteorologia). |

**Cobertura dos geradores:** as Propriedades 17 e 18 verificam a distribuição dos casos com o jqwik (`Statistics`), exigindo no mínimo 10% para cada caso: dia recomendado em `CENTER_PIVOT`, dia recomendado em `SPRINKLER` e dia não recomendado. Assim as propriedades não passam de forma vazia. A Propriedade 10 gera sempre um resultado de pivô (DH recomendado entre 0,1 e 120 mm), em vez de descartar entradas sem recomendação.

**Extração para testabilidade:** `applyOperatingTime` e `laAlreadyRecorded` ficam como métodos estáticos de pacote em `WaterBalanceService`. As propriedades 7 a 9 e 13 rodam sem Spring nem repositórios; as 16, 17 e 18 usam o serviço completo com repositórios em memória (sem Spring e sem banco).

### Testes de unidade (exemplos e fronteiras)

- **`PivotDepthTableTest`:** as 19 linhas exatas (parametrizado, com `compareTo` e escala), lista imutável, `max()` igual à linha 19, `standard()` construída pela mesma validação, e um teste de que o `WaterBalanceService` instancia a tabela padrão.
- **`PivotTimingCalculatorTest`:** uma seleção por linha da tabela (DH igual à lâmina da linha); fronteiras de arredondamento 2,2499 (linha 1), 2,25 (linha 2, 95%) e 2,2501; DH igual a 2,0, 2,2, 22,0, 22,04 (`CONFIGURATION_FOUND`), 22,05, 22,5 e 100,0 (`REIRRIGATION_REQUIRED`); exemplo de que o arredondamento em duas etapas daria resultado diferente (DH 2,2499 não pode virar 2,3); DH de 0,0001.
- **`ManagementPlanIrrigationSystemTest`:** `parse` dos dois valores, de `null`, `""`, `"sprinkler"`, `" SPRINKLER"` e `"DRIP"`; `values()` com exatamente dois elementos e os dois nomes (Req 10.1 e 10.2); o enum não é o `IrrigationSystemType`.
- **`ManagementPlanTest` (existente, estendido):** construção e `updateParameters` com sistema nulo lançam `IllegalArgumentException` e nada muda; troca de `SPRINKLER` para `CENTER_PIVOT` e vice-versa.
- **`ManagementPlanServiceTest` (existente, estendido):** `create` e `update` com `irrigationSystem` ausente, inválido (`DRIP`) e válido; violação acumulada com outras (ex.: TR ausente); `violations[]` com o campo `irrigationSystem`; a troca do sistema com `hasBalances` verdadeiro **não** é recusada; cultura e solo continuam recusados.
- **`WaterBalanceServiceTest` e `WaterBalanceReprocessTest`:** plano `CENTER_PIVOT` com `CONFIGURATION_FOUND`, com `REIRRIGATION_REQUIRED` (LA, AFDf e DH inalterados) e com dia não recomendado; plano `SPRINKLER`; versão "4.0" nas novas revisões; reprocessamento de pivô e de aspersor. O dublê de `AreaRepository` continua stubando `existsById` (nenhuma mudança de dublê), e a `Area` **não** é consultada (verificar com `verify(areas, never()).findById(any())`). Os dublês de plano passam a construir o `ManagementPlan` com o sistema.
- **Área com `irrigationSystemType` ausente, `CENTER_PIVOT`, `SPRINKLER` ou `DRIP`:** exemplo de unidade do serviço, com o mesmo plano, produzindo o mesmo balanço (Req 9.13). A propriedade 16 generaliza.
- **`DailyWaterBalancePersistenceMapperTest`:** colunas do pivô gravadas e lidas, e leitura de entidade sem as colunas devolvendo `pivotTiming` nulo.
- **`ManagementPlanPersistenceMapperTest` (existente, estendido):** `irrigationSystem` nas duas direções.
- **`WaterBalanceControllerTest` e `ManagementPlanControllerTest`:** presença e nulidade de `pivotTiming`; `irrigationSystem` no corpo da resposta de plano e de erro 400.
- **`ArchitectureTest`:** nova regra de que as classes `Pivot*` do domínio e `ManagementPlanIrrigationSystem` não dependem de Spring, JPA nem de infraestrutura (Req 9.7 e 10.12). A regra `waterBalanceDomainIsIndependent` já cobre o pacote `domain.waterbalance`, e a `domainIsIndependentOfFrameworksAndOuterLayers` cobre o enum do plano.

### Testes de integração

- **`ManagementPlanIrrigationSystemMigrationIntegrationTest`** (Req 9.9): insere planos antes da V10 (Flyway com destino V9), aplica a V10 e verifica que todos ficaram com `SPRINKLER`, que a coluna é `NOT NULL` sem `DEFAULT` (consulta a `information_schema.columns`), que a constraint recusa valor fora de `SPRINKLER` e `CENTER_PIVOT`, que a V10 não copiou o `irrigation_system_type` da área (área `CENTER_PIVOT` com plano `SPRINKLER`) e que nenhum balanço foi alterado ou recriado (contagem e `revision`).
- **`PivotTimingMigrationIntegrationTest`** (Req 9.4 e 9.16): V11 aplicada sobre balanços "1.0", "2.0" e "3.0" (as cinco colunas nulas e nenhuma revisão nova); leitura desses balanços com `pivotTiming` e `irrigationSystem` nulos e `operatingTime` como gravado; `irrigation_system` fora de `SPRINKLER` e `CENTER_PIVOT` recusado; resultado do pivô com `irrigation_system` nulo ou `SPRINKLER` recusado; `UPDATE` de `irrigation_system` recusado pelo trigger; inserts válidos; status inválido; colunas parcialmente preenchidas; `REIRRIGATION_REQUIRED` com valores diferentes da configuração máxima; pivô em dia não recomendado; `operating_time_hours` diferente do tempo de volta; `UPDATE` de cada coluna do pivô recusado pelo trigger de imutabilidade.
- **`ManagementPlanIrrigationSystemApiIntegrationTest`** (Req 9.10): criação, atualização, consulta e listagem com `irrigationSystem`; 400 com `violations[]` para campo ausente, valor inválido (`DRIP`, minúsculas) e para a combinação com outra violação; ida e volta pelo banco.
- **`PivotTimingApiIntegrationTest`** (Req 9.5): cálculo (201), consulta de um dia, listagem e reprocessamento, em plano `CENTER_PIVOT` e em plano `SPRINKLER`, cobrindo `CONFIGURATION_FOUND`, `REIRRIGATION_REQUIRED` (`operatingTime` de 74,40 horas e `pivotTiming` com 10, 22,0 e 74,40) e dia não recomendado. Inclui TR de 8 a 10, em que todo dia recomendado de pivô é `REIRRIGATION_REQUIRED`.
- **`PlanIrrigationSystemSwitchApiIntegrationTest`** (Req 9.11): troca o `irrigationSystem` de um plano entre dois cálculos da mesma área; verifica que o balanço já gravado permanece idêntico (inclusive `inputs.irrigationSystem` com o sistema anterior), que o cálculo seguinte usa e grava o novo tipo e que só o reprocessamento regrava os dias anteriores, com o novo `inputs.irrigationSystem` na nova revisão e o antigo na revisão não corrente (Req 9.11, 9.17, 12.6 e 12.7).
- **`SequentialPlansIrrigationSystemApiIntegrationTest`** (Req 9.12): um plano `SPRINKLER` e um `CENTER_PIVOT` sequenciais na mesma área, em períodos diferentes; verifica `operatingTime` e `pivotTiming` de cada período e o reprocessamento que atravessa os dois.
- **`LegacyAreaTypeIgnoredApiIntegrationTest`** (Req 9.13): áreas com `irrigationSystemType` ausente, `CENTER_PIVOT`, `SPRINKLER` e `DRIP` produzem o mesmo balanço para o mesmo plano; a área continua aceitando e devolvendo o campo (Req 11.1 e 11.2).
- **`OpenApiTerminologyIntegrationTest`** (existente, estendido; Req 9.14): `deprecated: true` em `irrigationSystemType` de `AreaRequest` e `AreaResponse`; a descrição de `irrigationSystem` e de seus dois valores em `ManagementPlanRequest` (obrigatório) e `ManagementPlanResponse`; a descrição de `pivotTiming`, dos dois valores de `status` e do texto de nova irrigação.
- **`DailyWaterBalancePersistenceIntegrationTest`:** ida e volta de `pivotTiming` pelo banco com escalas preservadas.

### Testes existentes afetados

Nenhum valor esperado de ETc, CAD, AFDi, AFDf, DH, recomendação ou LA muda. Mudam apenas rótulos e dados de entrada (Req 9.6 e 9.15):

- Testes que criam `ManagementPlan`, `ManagementPlanInput` ou `ManagementPlanRequest`, e testes que inserem em `management_plans` por SQL, recebem o `irrigationSystem` (`SPRINKLER` por padrão nos dados de teste, para preservar o `DH ÷ Sprinkler_Rate` esperado). Os testes a ajustar são localizados por busca por `new ManagementPlan(`, `ManagementPlanInput(`, `ManagementPlanRequest(` e `INSERT INTO management_plans` (por exemplo, `ManagementPlanTrMigrationIntegrationTest`, `WaterBalanceTrIntervalApiIntegrationTest` e `LegacyBalanceBeforeV8ApiIntegrationTest`, citados no handoff, e os de balanço e de plano nos testes unitários). Os testes de migração que rodam com destino anterior à V10 não mudam.
- Testes que afirmam `methodologyVersion = "3.0"` para balanços calculados agora (por exemplo, `WaterBalanceTrIntervalApiIntegrationTest`) passam a esperar "4.0". É uma mudança de rótulo decorrente de PV-06; se o usuário decidir manter "3.0", esses testes não mudam.
- Testes que constroem `WaterBalanceResult` continuam compilando pelo construtor de compatibilidade de 9 argumentos.
- O `InMemoryDailyWaterBalanceRepository` e os dublês de `AreaRepository` (`existsById`) não mudam.

### Verificação final

`clean test integrationTest jacocoTestCoverageVerification` deve passar, com cobertura de linha da tarefa `test` maior ou igual a 80% (Req 9.8). Os números devem ser conferidos nos relatórios (`build/test-results` e JaCoCo), não só no `BUILD SUCCESSFUL`.

## Riscos e pontos a confirmar

- **Mudança de contrato (PV-12):** `POST` e `PUT` de planos passam a exigir `irrigationSystem`. Clientes e testes antigos recebem 400. É a opção recomendada (sem padrão silencioso), mas só vale depois da confirmação. A alternativa (padrão `SPRINKLER` quando o campo é omitido) evita a quebra ao custo de um plano de pivô calculado como aspersor sem aviso. A mudança de DD-13 afeta `ManagementPlanService`, a documentação e os testes de 400.
- **Enum de plano com `String` na requisição (DD-10):** foge do padrão de `AreaRequest` (enum direto). Em troca, valor inválido e valor ausente aparecem no mesmo `violations[]`. Se o usuário preferir o enum direto, o 400 de valor inválido passa a ser a violação genérica do `handleHttpMessageNotReadable` e a propriedade 14 perde a parte de acúmulo.
- **PV-04 (arredondamento):** o DH arredondado a 1 casa pode ficar até 0,049 mm abaixo do DH real, e o DH exibido com 2 casas pode divergir do critério de seleção (22,04 seleciona 22,0 mm por volta). Está nos requisitos e no ADR-008.
- **PV-05, PV-06 e PV-09 (padrões adotados):** nomes das colunas e de `pivotTiming`, versão "4.0" e regra de mudança do tipo de sistema são os padrões propostos e dependem da confirmação do usuário. Mudá-los afeta a V11, o mapeamento e os testes de rótulo acima.
- **Troca do tipo do plano sem recálculo (PV-09):** depois de trocar o `irrigationSystem`, a cadeia fica com dias calculados pelos dois critérios até o reprocessamento. O balanço grava o sistema do plano do dia (DD-14, PV-15), então o histórico mostra qual critério cada dia usou, e a troca do tipo não perde rastreio.
- **Balanços anteriores sem o sistema gravado:** os balanços "1.0", "2.0" e "3.0" ficam com `irrigationSystem` nulo, sem backfill. O cliente não deve inferir o sistema desses dias pelo plano atual, porque ele pode ter mudado. Está documentado no OpenAPI e no ADR-008.
- **Sem vínculo no banco entre o balanço e o tipo do plano:** o `CHECK` da V11 não consulta `management_plans`, só verifica a coerência dentro da linha (`pivot_timing_status` presente exige `irrigation_system = 'CENTER_PIVOT'`). Que o valor gravado seja o do plano do dia é garantido pelo serviço e coberto pelas propriedades 7, 17 e 18.
- **TR de 8 a 10:** todo dia recomendado de plano de pivô é `REIRRIGATION_REQUIRED` (limiar de DH de 24 mm ou mais). É consequência dos requisitos e deve ser comunicada aos clientes pela documentação da API.
- **Divergência entre o LA copiado e a lâmina escolhida no reprocessamento:** o LA gravado pela metodologia 3.0 ou posterior é imutável, mas o DH e a lâmina do pivô usam o DH recalculado. Registrado no ADR-008.
- **Rollback das migrações:** `irrigation_system` é `NOT NULL` sem `DEFAULT`. Reverter só o código (sem desfazer a V10) faz o `INSERT` do código antigo falhar. O README descreve o rollback manual (`DROP COLUMN` da V10 e das colunas da V11), como no ADR-007. As colunas do pivô, por serem anuláveis, não bloqueiam o código antigo.
- **Constraint de coerência do tempo (`chk_daily_water_balance_pivot_operating_time`):** salvaguarda além dos requisitos. Pode ser removida sem efeito nos requisitos.
- **Handoff:** o `project-handoff.md` ainda cita a versão "2.0" da metodologia e não registra o critério do plano. O código está em "3.0" e passará a "4.0". Atualizar ao fim da implementação, junto da mudança de contrato.
