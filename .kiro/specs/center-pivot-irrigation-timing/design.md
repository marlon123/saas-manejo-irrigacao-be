# Design Document: Tempo de irrigação do pivô central (center-pivot-irrigation-timing)

> Documento de design (conteúdo em pt-br; identificadores de código em inglês; os títulos de seção exigidos pelo validador de formato ficam em inglês).

## Overview

Esta funcionalidade troca somente o **cálculo do tempo de irrigação** de áreas de pivô central. A metodologia `WATER_BALANCE_AFD` (ETc, CAD, AFDi, AFDf, DH, regra de recomendação por TR e LA) **não muda**. Quando há recomendação em uma `Area` com `irrigationSystemType = CENTER_PIVOT`, o sistema consulta uma tabela fixa de 19 configurações do pivô (`PivotDepthTable`), escolhe a primeira cuja lâmina por volta seja maior ou igual ao DH (comparação com ambos arredondados a 1 casa, `HALF_UP`) e devolve velocidade (%), lâmina (mm por volta) e tempo de uma volta (h). Se o DH arredondado passar de 22,0 mm, aplica-se a configuração máxima (10%, 22,0 mm, 74,40 h) com status `REIRRIGATION_REQUIRED`.

### Resumo das decisões de design

| ID | Decisão | Justificativa |
|---|---|---|
| DD-01 | A seleção do pivô é um componente de domínio puro novo (`PivotTimingCalculator`), separado do `WaterBalanceCalculator`. O `WaterBalanceService` o aciona depois do cálculo do balanço. | O calculador do balanço não recebe o tipo de sistema, não é alterado e continua calculando `DH ÷ Sprinkler_Rate`. A preservação das fórmulas (Req 4.4 a 4.8) fica garantida por construção, e o único ponto de contato é um método de cópia em `WaterBalanceResult`. |
| DD-02 | `WaterBalanceResult` ganha o componente anulável `pivotTiming` e o método `withPivotTiming(PivotTimingResult)`, que também substitui `operatingTimeHours` pelo tempo de volta. Um construtor de compatibilidade de 9 argumentos mantém os pontos de chamada atuais. | Segue o padrão do `appliedDepth` e do `withAppliedDepth` (spec afd-final). Um único método impõe a coerência entre `pivotTiming` e `operatingTimeHours`. |
| DD-03 | O serviço lê a `Area` com `AreaRepository.findById` no lugar de `existsById`, mantendo o 404 e a ordem das verificações. | O tipo de sistema é um dado do agregado. É lido uma vez por operação e vale para toda a cadeia de um reprocessamento. |
| DD-04 | A `PivotDepthTable` é construída e validada na criação do `PivotTimingCalculator`, que o `WaterBalanceService` instancia no construtor. | Uma tabela inconsistente derruba a criação do bean e a aplicação falha na inicialização (Req 1.5). |
| DD-05 | Quatro colunas anuláveis em `daily_water_balance` (V10), com CHECKs de tudo ou nada, de status válido, de valores fixos em `REIRRIGATION_REQUIRED` e de coerência com `operating_time_hours`. | Mesmo padrão aditivo da V9. As alternativas (JSONB; referência à linha da tabela) perdem a verificação por constraint e deixam o histórico dependente de uma tabela que pode mudar (Req 6.7). |
| DD-06 | `pivotTiming` é um objeto aninhado em `results`, nulo quando ausente. | Contrato aditivo (Req 7.1, 7.2, 7.8). Casa com PV-05, ainda pendente. |
| DD-07 | A versão da metodologia sobe para "4.0" na constante `WaterBalanceCalculator.METHODOLOGY_VERSION`. O identificador `WATER_BALANCE_AFD` não muda. | Casa com PV-06, ainda pendente. A regra do LA gravado (`laAlreadyRecorded`, versão maior ou igual a 3) já cobre "4.0". |
| DD-08 | Nenhum endpoint novo para a tabela. | PV-10 (fora de escopo). A tabela é documentada no OpenAPI e nesta spec. |

Esta etapa produz somente o design. Nenhum código foi alterado.

## Architecture

O balanço hídrico continua fora do motor registrado (ADR-006). A mudança respeita as camadas existentes: domínio puro, aplicação (orquestração), infraestrutura (persistência) e apresentação (DTOs e OpenAPI).

```mermaid
flowchart LR
    subgraph Presentation
        C[WaterBalanceController] --> M[WaterBalanceDtoMapper]
    end
    subgraph Application
        S[WaterBalanceService] --> O[WaterBalanceOutput]
    end
    subgraph Domain
        WBC[WaterBalanceCalculator<br/>sem alteração de fórmulas]
        PTC[PivotTimingCalculator]
        PDT[PivotDepthTable<br/>19 linhas imutáveis]
        R[WaterBalanceResult<br/>+ pivotTiming]
        PTC --> PDT
    end
    subgraph Infrastructure
        MP[DailyWaterBalancePersistenceMapper] --> E[DailyWaterBalanceEntity]
        E --> DB[(daily_water_balance<br/>+ 4 colunas V10)]
    end
    C --> S
    S --> WBC
    S --> PTC
    S --> R
    S --> MP
    O --> M
```

### Fluxo do cálculo e do reprocessamento

```mermaid
sequenceDiagram
    participant S as WaterBalanceService
    participant A as AreaRepository
    participant W as WaterBalanceCalculator
    participant P as PivotTimingCalculator
    participant R as DailyWaterBalanceRepository
    S->>A: findById(areaId) (404 se ausente)
    S->>W: calculate(inputs)
    W-->>S: WaterBalanceResult (tempo = DH ÷ Sprinkler_Rate)
    alt Area é CENTER_PIVOT e dia recomendado
        S->>P: select(DH)
        P-->>S: PivotTimingResult
        S->>S: result.withPivotTiming(r) (operatingTime = tempo de volta)
    else outro tipo, tipo ausente ou dia não recomendado
        S->>S: result inalterado, pivotTiming nulo
    end
    S->>R: insert / insertAll (mesma transação)
```

A ordem das verificações do cálculo e do reprocessamento não muda: formato (400), área (404), bloqueio (409) e as demais. A única troca é `existsById` por `findById` no passo da área.

### Pesquisa e fontes

A funcionalidade não usa tecnologia nova. A pesquisa foi feita no código do repositório:

- `WaterBalanceCalculator` (`METHODOLOGY_VERSION = "3.0"`, `OPERATING_TIME_SCALE = 10`) e `SprinklerRate` (maior que zero e até 500), que garantem que a divisão existente nunca falha e que o calculador não precisa conhecer o pivô.
- `WaterBalanceService.laAlreadyRecorded`, que já trata toda versão numérica maior ou igual a 3 como "LA gravado".
- V6 (trigger `reject_daily_water_balance_update`), que compara `to_jsonb(OLD)` e `to_jsonb(NEW)` sem `is_current`. Qualquer coluna nova entra nessa comparação sem alterar o trigger, o que atende ao Req 6.5.
- V9 (`applied_depth`), como modelo de migração aditiva, e `PresentationRounding.operatingTime`, que já deriva horas inteiras e minutos.
- ADR-006 e ADR-007, para a regra de migrações separadas e aditivas.

Cálculo de referência dos limites de arredondamento (aritmética exata, sem fórmula agronômica): o DH 22,0499... arredonda para 22,0 e o DH 22,05 arredonda para 22,1 (`HALF_UP`), por isso o status `REIRRIGATION_REQUIRED` começa em 22,05 (Req 3.4 e 3.5).

## Components and Interfaces

### Domínio (`com.irrigation.domain.waterbalance`)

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
2. `roundedDh = dh.setScale(1, RoundingMode.HALF_UP)`, em uma única etapa sobre o valor exato (Req 2.3).
3. Percorre `table.rows()` na ordem. Retorna a primeira linha com `row.depthMm().setScale(1, HALF_UP).compareTo(roundedDh) >= 0` e status `CONFIGURATION_FOUND`.
4. Se nenhuma linha cobre, retorna `table.max()` com status `REIRRIGATION_REQUIRED`. Isso só ocorre quando `roundedDh > max.depthMm` (22,0).

Os valores retornados são os da tabela, sem cálculo, interpolação nem arredondamento (Req 2.5). O arredondamento de comparação existe apenas dentro deste método (Req 4.8).

**`WaterBalanceResult`** (alteração aditiva):

- Novo componente anulável `PivotTimingResult pivotTiming` (último da lista).
- Construtor de 9 argumentos (o canônico atual) mantido, delegando com `pivotTiming = null`.
- `withPivotTiming(PivotTimingResult r)`: devolve cópia com `pivotTiming = r` e `operatingTimeHours = r.lapTimeHours().setScale(10)`. A escala 10 iguala a de `OPERATING_TIME_SCALE` e não perde casas, porque o tempo da tabela tem 2 casas.
- `withAppliedDepth` passa a copiar também `pivotTiming`.
- Invariante nova no construtor: `pivotTiming != null` implica `recommended` e `operatingTimeHours.compareTo(pivotTiming.lapTimeHours()) == 0`.

**`WaterBalanceCalculator`**: apenas `METHODOLOGY_VERSION = "4.0"` e a atualização do Javadoc, que passa a mencionar que, em Pivot_Area, o serviço substitui o `Operating_Time`. Nenhuma fórmula, limiar ou escala muda.

### Aplicação

**`WaterBalanceService`**:

- Novo campo `PivotTimingCalculator pivotCalculator = new PivotTimingCalculator(PivotDepthTable.standard())`, criado no construtor (DD-04). A assinatura do construtor do serviço não muda.
- `calculate` e `reprocess` trocam `areas.existsById(areaId)` por `areas.findById(areaId).orElseThrow(() -> new EntityNotFoundException(AREA, areaId))`.
- Novo método privado:

```java
private WaterBalanceResult applyOperatingTime(Area area, WaterBalanceResult result) {
    if (area.getIrrigationSystemType() == IrrigationSystemType.CENTER_PIVOT && result.recommended()) {
        return result.withPivotTiming(pivotCalculator.select(result.waterDeficit()));
    }
    return result;
}
```

- No `calculate`, é chamado logo depois de `calculator.calculate(inputs)`. No `reprocess`, é chamado dentro do laço, antes ou depois de `withAppliedDepth` (os dois métodos de cópia são independentes). O `Area` é lido uma vez, antes do laço.
- No reprocessamento, o pivô usa o DH recalculado da nova revisão. O LA continua copiado da revisão anterior quando `laAlreadyRecorded(old)` (Req 8.5), de modo que o LA gravado e a lâmina escolhida do pivô podem divergir se o DH mudar. É o mesmo efeito já aceito para o DH recalculado (ADR-006) e fica documentado no ADR-008.
- `log.info("Balanço hídrico calculado: ...")` ganha o campo `pivotStatus` (nulo quando ausente), para o operador achar os dias `REIRRIGATION_REQUIRED` nos logs.

**`WaterBalanceOutput`** (alteração aditiva):

```java
public record PivotTimingOutput(String status, int speedPercent, BigDecimal depthMm, BigDecimal lapTimeHours) { ... }
```

`WaterBalanceResultsOutput` ganha o componente final `PivotTimingOutput pivotTiming`, nulo quando o resultado é nulo. `depthMm` e `lapTimeHours` saem **sem** `PresentationRounding`, com a escala da tabela (1 e 2 casas), conforme o Req 7.4. O `operatingTime` existente continua passando por `PresentationRounding.operatingTime` (74,40 h vira `hours = 74.4000`, `wholeHours = 74`, `minutes = 24`).

### Persistência (`com.irrigation.infrastructure.persistence`)

- **`DailyWaterBalanceEntity`**: quatro campos `updatable = false`, anuláveis: `pivotTimingStatus` (`String`, `length = 30`), `pivotSpeedPercent` (`Integer`), `pivotDepthMm` (`BigDecimal`, `precision = 5, scale = 1`), `pivotLapTimeHours` (`BigDecimal`, `precision = 6, scale = 2`), com getters e setters no estilo da classe.
- **`DailyWaterBalancePersistenceMapper`**:
  - `toEntity`: se `result.pivotTiming() != null`, grava as quatro colunas (`status.name()`, velocidade, lâmina e tempo); senão deixa todas nulas.
  - `toDomain`: se `pivotTimingStatus == null`, `pivotTiming = null` (balanços "1.0", "2.0" e "3.0"). Senão, reconstrói `PivotTimingResult` com os valores lidos, sem consultar a tabela (Req 6.7).
  - O Javadoc da classe ganha um parágrafo sobre as quatro colunas.
- **`DailyWaterBalanceRepositoryAdapter` / `DailyWaterBalanceJpaRepository`**: sem alteração. As consultas de atualização em lote só tocam `is_current`.

### Apresentação (`com.irrigation.presentation`)

- **`DailyWaterBalanceResponse.ResultsResponse`** ganha `PivotTimingResponse pivotTiming` (anulável) e um novo `record PivotTimingResponse(String status, Integer speedPercent, BigDecimal depthMm, BigDecimal lapTimeHours)` com `@Schema` em pt-br.
- **`WaterBalanceDtoMapper`** (MapStruct, `unmappedTargetPolicy = ERROR`) ganha `PivotTimingResponse toResponse(PivotTimingOutput pivotTiming)`. O método de `ResultsResponse` mapeia o novo campo pelo nome.
- **OpenAPI (Req 7.6 e 7.7)**:
  - `pivotTiming`: "Configuração do pivô central aplicada no dia. Nulo quando o dia não é recomendado, quando a área não é de pivô central ou em balanços anteriores à metodologia 4.0".
  - `status`: `CONFIGURATION_FOUND` (existe configuração cuja lâmina cobre o DH, com ambos arredondados a 1 casa) e `REIRRIGATION_REQUIRED` (o pivô não aplica a lâmina necessária em uma única volta; aplica-se a lâmina máxima de 22,0 mm por volta e é necessário irrigar novamente).
  - `speedPercent`, `depthMm` (mm por volta) e `lapTimeHours` (horas, tempo de uma volta), com exemplos.
  - A descrição de `operatingTime` ganha: "Em área de pivô central com recomendação, é o tempo de uma volta da configuração aplicada (`pivotTiming.lapTimeHours`); nas demais áreas, é DH ÷ taxa do aspersor".
  - O exemplo de `methodologyVersion` passa de "2.0" para "4.0".
- Os controladores, as rotas e os pedidos (`CalculateWaterBalanceRequest`, `ReprocessWaterBalanceRequest`) não mudam (Req 7.8).

### Documentação

- **ADR-008** (`docs/adr/ADR-008-tempo-de-irrigacao-do-pivo-por-tabela.md`): tabela fixa e global, seleção por busca, `REIRRIGATION_REQUIRED`, `operatingTime` com o tempo de volta, LA mantido em `IM + DH`, versão "4.0", divergência do arredondamento (PV-04) e do LA no reprocessamento. Atualiza o índice `docs/adr/README.md`.
- **README**: seção curta sobre o tempo do pivô e a migração V10 (aditiva, sem rollback destrutivo; as colunas podem ficar sem uso se o código voltar à versão anterior, porque são anuláveis).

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

### Migração V10 (`V10__pivot_timing.sql`)

Aditiva: só `ADD COLUMN` e `ADD CONSTRAINT`, sem `UPDATE` (o trigger de imutabilidade da V6 o recusaria e o Req 8.2 proíbe recálculo), sem renomear nem remover colunas. Nenhum nome de constraint contém `manual_irrigation` (`ForeignKeyViolationTranslator`, decisão 23 do handoff).

```sql
ALTER TABLE daily_water_balance
    ADD COLUMN pivot_timing_status   VARCHAR(30)   NULL,
    ADD COLUMN pivot_speed_percent   INTEGER       NULL,
    ADD COLUMN pivot_depth_mm        NUMERIC(5, 1) NULL,
    ADD COLUMN pivot_lap_time_hours  NUMERIC(6, 2) NULL;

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

- **Imutabilidade (Req 6.5):** o trigger `trg_daily_water_balance_no_update` compara a linha inteira (menos `is_current`) por `to_jsonb`, então as quatro colunas novas já ficam protegidas sem mudar a função. O teste de integração confirma com `UPDATE` de cada coluna.
- **Comparação numérica:** `operating_time_hours` é `NUMERIC(24,10)` e `pivot_lap_time_hours` é `NUMERIC(6,2)`. O PostgreSQL compara `NUMERIC` pelo valor, então `74.4000000000 = 74.40` é verdadeiro.
- **Sem backfill e sem recriação:** balanços "1.0", "2.0" e "3.0" ficam com as quatro colunas nulas e continuam legíveis (Req 8.1 e 8.2).
- **A constraint de coerência com `operating_time_hours` é uma salvaguarda adicional**, além do exigido nos requisitos. Se o usuário preferir, ela sai sem afetar os demais requisitos.

### Modelo de domínio e API

```mermaid
classDiagram
    class WaterBalanceResult {
        BigDecimal etc, cad, afdInitial, afdFinal, waterDeficit, appliedDepth
        boolean recommended
        NoRecommendationReason noRecommendationReason
        BigDecimal operatingTimeHours
        PivotTimingResult pivotTiming
        withAppliedDepth(BigDecimal)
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
    WaterBalanceResult --> PivotTimingResult
    PivotTimingResult --> PivotConfiguration
    PivotDepthTable o-- PivotConfiguration
    PivotTimingCalculator --> PivotDepthTable
```

Exemplo de resposta (`results`) em `REIRRIGATION_REQUIRED`:

```json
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

| Tipo de sistema da área | Dia recomendado | `operatingTime` | `pivotTiming` |
|---|---|---|---|
| `CENTER_PIVOT` | sim, Rounded_DH até 22,0 | tempo de volta da linha escolhida | `CONFIGURATION_FOUND` |
| `CENTER_PIVOT` | sim, Rounded_DH acima de 22,0 | 74,40 h | `REIRRIGATION_REQUIRED` |
| `CENTER_PIVOT` | não | 0 | nulo |
| outro tipo ou ausente | sim | `DH ÷ Sprinkler_Rate` | nulo |
| outro tipo ou ausente | não | 0 | nulo |

## Correctness Properties

*A property is a characteristic or behavior that should hold true across all valid executions of a system-essentially, a formal statement about what the system should do. Properties serve as the bridge between human-readable specifications and machine-verifiable correctness guarantees.*

A seleção do pivô é uma função pura com entrada numérica contínua, o que torna a abordagem baseada em propriedades adequada. Os critérios de persistência em banco, constraints, OpenAPI e arquitetura ficam em testes de integração, de exemplo e de fumaça (ver Testing Strategy).

### Reflexão sobre redundância

- 2.1, 2.5, 2.7, 2.8 e 2.10 descrevem a mesma função de seleção. Foram consolidados na Propriedade 2, com um oráculo independente.
- 2.2 e 2.3 (arredondamento em uma etapa, igualdade inclusiva) viram a Propriedade 3 (invariância sob o arredondamento a 1 casa), que vale também acima da faixa da tabela.
- 3.1, 3.3, 3.6 e 3.7 viram as Propriedades 5 (partição do status) e a parte "Max" da mesma propriedade.
- 4.1 a 4.3 e 5.1 a 5.3 viram a Propriedade 7 (escopo e tempo de funcionamento). 4.5, 4.6 e 4.8 viram a Propriedade 8 (preservação).
- 1.4 e 1.5 são os dois lados da Propriedade 1 (aceita se e somente se).

### Property 1: Validação da tabela na construção

*For any* lista de configurações (ordenada ou não, com repetições, valores iguais ou menores que zero e lâminas com 1 ou mais casas), `PivotDepthTable.of` aceita a lista se e somente se ela é não vazia, tem velocidade estritamente decrescente, lâmina e tempo estritamente crescentes, todos os valores maiores que zero e lâmina com no máximo 1 casa decimal; caso contrário lança erro de configuração.

**Validates: Requirements 1.4, 1.5**

### Property 2: Seleção da primeira configuração que cobre o DH

*For any* DH positivo cujo Rounded_DH seja menor ou igual a 22,0, `select(DH)` devolve status `CONFIGURATION_FOUND` e a primeira linha da tabela com `depthMm` (arredondada a 1 casa) maior ou igual ao Rounded_DH. A linha devolvida tem exatamente os valores da tabela, a linha imediatamente anterior (quando existe) tem lâmina menor que o Rounded_DH, a velocidade devolvida é a maior entre as linhas que cobrem o DH, e duas chamadas com o mesmo DH devolvem resultados iguais.

**Validates: Requirements 2.1, 2.5, 2.7, 2.8, 2.10**

### Property 3: Invariância sob o arredondamento a 1 casa

*For any* DH positivo, `select(DH)` é igual a `select(DH arredondado a 1 casa, HALF_UP, em uma etapa)`. Em particular, DH de 2,25 devolve a mesma configuração que 2,3 e DH de 2,2499 devolve a mesma que 2,2.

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

### Property 7: Escopo de aplicação e tempo de funcionamento

*For any* resultado do `WaterBalanceCalculator` e *for any* tipo de sistema da área (inclusive ausente), a política de tempo do serviço produz: em `CENTER_PIVOT` com dia recomendado, `pivotTiming` presente e `operatingTimeHours` igual ao tempo de volta dele (74,40 em `REIRRIGATION_REQUIRED`); em `CENTER_PIVOT` com dia não recomendado, `pivotTiming` nulo e tempo zero; em qualquer outro tipo, `pivotTiming` nulo e o tempo original `DH ÷ Sprinkler_Rate` (ou zero se não recomendado).

**Validates: Requirements 4.1, 4.2, 4.3, 5.1, 5.2, 5.3**

### Property 8: Preservação das fórmulas do balanço

*For any* entrada válida do balanço e *for any* tipo de sistema, ETc, CAD, AFDi, AFDf, DH, a recomendação, o motivo de ausência e o LA do resultado depois da política de tempo são iguais aos do resultado do `WaterBalanceCalculator` sem ela, inclusive quando o status é `REIRRIGATION_REQUIRED`; o LA continua `IM + DH` quando recomendado.

**Validates: Requirements 4.5, 4.6, 4.8**

### Property 9: Independência da taxa do aspersor em pivô

*For any* par de taxas de aspersor válidas e *for any* entrada do balanço em área de pivô central, o `pivotTiming` e o `operatingTimeHours` do resultado são iguais para as duas taxas.

**Validates: Requirements 5.4**

### Property 10: Distribuição do tempo em horas inteiras e minutos

*For any* tempo de volta da tabela e para o `operatingTimeHours` de qualquer resultado com `pivotTiming`, `PresentationRounding.operatingTime` devolve `wholeHours × 60 + minutes` igual a `round(horas × 60, HALF_UP)`, com `minutes` de 0 a 59.

**Validates: Requirements 5.5**

### Property 11: Ida e volta do mapeamento de persistência

*For any* resultado de pivô válido (as 19 linhas com `CONFIGURATION_FOUND` e a configuração máxima com `REIRRIGATION_REQUIRED`) e *for any* balanço com ou sem `pivotTiming`, converter o balanço em entidade e de volta ao domínio devolve um `pivotTiming` igual, com os mesmos valores e escalas, e nulo quando o original era nulo.

**Validates: Requirements 6.6, 7.2**

### Property 12: Exposição exata na saída

*For any* `PivotTimingResult` válido, a saída (`PivotTimingOutput`) tem `status`, `speedPercent`, `depthMm` e `lapTimeHours` iguais aos da configuração, sem arredondamento de apresentação adicional, e é nula quando o resultado é nulo.

**Validates: Requirements 7.3, 7.4**

### Property 13: Regra do LA já gravado por versão

*For any* versão de metodologia no formato `major.minor` com `major` de 1 a 99, `laAlreadyRecorded` é verdadeiro se e somente se `major` é maior ou igual a 3; em particular, "4.0" mantém a regra do LA imutável.

**Validates: Requirements 8.5, 8.7**

## Error Handling

Nenhum erro HTTP novo é criado. `REIRRIGATION_REQUIRED` é um resultado de negócio, não uma falha: o cálculo termina com 201 e o balanço é gravado normalmente (Req 3.2).

| Situação | Tratamento |
|---|---|
| Tabela do pivô inconsistente | `IllegalStateException` na criação do `WaterBalanceService`. A aplicação falha na inicialização (Req 1.5). Detectada em teste de unidade. |
| `select` com DH nulo ou menor ou igual a zero | `NullPointerException` ou `IllegalArgumentException`. É erro de programação: o serviço só chama a seleção com `recommended = true`, e a recomendação exige DH maior ou igual a 2 mm. Se chegar ao handler global, sai como 500 genérico (comportamento existente). |
| Área inexistente | 404, como hoje. A leitura passa a ser `findById`; a ordem das verificações não muda. |
| `irrigationSystemType` ausente | Tratado como "não é pivô" (Req 4.3). Sem erro. |
| Violação de CHECK de pivô na gravação | Só ocorre por defeito de código. A exceção de integridade segue o tratamento existente e a transação é desfeita, sem registro parcial. |
| Balanço antigo sem colunas do pivô | Lido com `pivotTiming` nulo e `operatingTime` como gravado (Req 8.1). Sem erro. |
| Alteração do `irrigationSystemType` da área | Balanços gravados não mudam. O novo tipo vale só para cálculos e reprocessamentos posteriores (Req 8.8, PV-09). |
| Cálculo ou reprocessamento simultâneo da mesma área | 409, pelo `AreaOperationLock` existente. |

## Testing Strategy

### Abordagem

- **Propriedades (jqwik 1.9.0, mínimo de 100 tentativas, padrão do projeto, ADR-005):** Propriedades 1 a 13, com `BigDecimal` gerado com até 4 casas decimais. Cada teste referencia a propriedade com o comentário `Feature: center-pivot-irrigation-timing, Property N: <texto>`, e cada propriedade é implementada por **um único** teste de propriedade.
- **Testes de exemplo (JUnit 5):** casos concretos e fronteiras.
- **Integração (Testcontainers, PostgreSQL 16, `@Tag("integration")`):** migração, constraints, leitura de balanços antigos e API.
- **Fumaça e arquitetura:** ArchUnit e OpenAPI.

A abordagem por propriedades se aplica às Propriedades 1 a 13 porque são funções puras ou mapeamentos puros. Não se aplica à persistência em banco, às constraints, à documentação OpenAPI e às rotas, que usam exemplos e integração.

### Testes de propriedade

| Teste (novo) | Propriedade | Geração |
|---|---|---|
| `PivotDepthTableInvariantsPropertyTest` | 1 | Listas de `PivotConfiguration` geradas livremente. Oráculo escrito de forma independente das invariantes. |
| `PivotTimingSelectionPropertyTest` | 2, 3, 4, 5, 6 | DH em `[0,0001; 22,0499]` e em `[22,05; 10000]` (faixas separadas) e DH não positivo. Oráculo: filtro da tabela e `findFirst`. |
| `PivotOperatingTimePolicyPropertyTest` | 7, 8, 9, 10 | Reaproveita `WaterBalanceArbitraries` para gerar entradas do calculador, com tipo de sistema gerado e taxas de aspersor distintas. A política é a mesma do serviço (método extraído em classe de aplicação testável sem Spring, ver abaixo). |
| `PivotTimingPersistenceMapperPropertyTest` | 11 | As 20 combinações de resultado do pivô e balanços com e sem pivô. |
| `PivotTimingOutputPropertyTest` | 12 | Idem. |
| `LaAlreadyRecordedPropertyTest` | 13 | Versões `major.minor`. |

**Extração para testabilidade:** a regra de `applyOperatingTime` fica em um método estático de pacote do `WaterBalanceService` (`static WaterBalanceResult applyOperatingTime(IrrigationSystemType, WaterBalanceResult, PivotTimingCalculator)`), chamado pelo método de instância. Assim as Propriedades 7 a 9 rodam sem Spring nem repositórios. O mesmo vale para `laAlreadyRecorded` (já `static`, passa a ter visibilidade de pacote).

### Testes de unidade (exemplos e fronteiras)

- **`PivotDepthTableTest`:** as 19 linhas exatas (parametrizado, com `compareTo` e escala), lista imutável, `max()` igual à linha 19, `standard()` construída pela mesma validação, e um teste de que o `WaterBalanceService` instancia a tabela padrão.
- **`PivotTimingCalculatorTest`:** uma seleção por linha da tabela (DH igual à lâmina da linha); fronteiras de arredondamento 2,2499 (linha 1), 2,25 (linha 2, 95%) e 2,2501; DH igual a 2,0, 2,2, 22,0, 22,04 (`CONFIGURATION_FOUND`), 22,05, 22,5 e 100,0 (`REIRRIGATION_REQUIRED`); exemplo de que o arredondamento em duas etapas daria resultado diferente (DH 2,2499 não pode virar 2,3); DH de 0,0001.
- **`WaterBalanceServiceTest` e `WaterBalanceReprocessTest`:** pivô com `CONFIGURATION_FOUND`, pivô com `REIRRIGATION_REQUIRED` (LA, AFDf e DH inalterados), pivô com dia não recomendado, área de outro tipo, área sem tipo, versão "4.0" nas novas revisões, e reprocessamento de pivô e de não pivô. Os stubs de `AreaRepository` passam de `existsById` para `findById` (mudança de dublê, não de valor esperado).
- **`DailyWaterBalancePersistenceMapperTest`:** colunas do pivô gravadas e lidas, e leitura de entidade sem as colunas devolvendo `pivotTiming` nulo.
- **`WaterBalanceControllerTest`:** presença e nulidade de `pivotTiming` na resposta.
- **`ArchitectureTest`:** nova regra de que as classes `Pivot*` do domínio não dependem de Spring, JPA nem de infraestrutura (Req 9.7).

### Testes de integração

- **`PivotTimingMigrationIntegrationTest`:** V10 aplicada sobre balanços "1.0", "2.0" e "3.0" (as quatro colunas nulas e nenhuma revisão nova); leitura desses balanços com `pivotTiming` nulo e `operatingTime` como gravado; inserts válidos; status inválido; colunas parcialmente preenchidas; `REIRRIGATION_REQUIRED` com valores diferentes da configuração máxima; pivô em dia não recomendado; `operating_time_hours` diferente do tempo de volta; `UPDATE` de cada coluna do pivô recusado pelo trigger de imutabilidade.
- **`PivotTimingApiIntegrationTest`:** cálculo (201), consulta de um dia, listagem e reprocessamento, em área `CENTER_PIVOT` e em área de outro tipo, cobrindo `CONFIGURATION_FOUND`, `REIRRIGATION_REQUIRED` (`operatingTime` de 74,40 h e `pivotTiming` com 10, 22,0 e 74,40) e dia não recomendado. Inclui TR de 8 a 10, em que todo dia recomendado de pivô é `REIRRIGATION_REQUIRED`, e a mudança do `irrigationSystemType` da área entre dois cálculos (Req 8.8).
- **`OpenApiTerminologyIntegrationTest`:** estendido para verificar a descrição de `pivotTiming`, dos dois valores de `status` e do texto de nova irrigação.
- **`DailyWaterBalancePersistenceIntegrationTest`:** ida e volta de `pivotTiming` pelo banco com escalas preservadas.

### Testes existentes afetados

Nenhum valor esperado de ETc, CAD, AFDi, AFDf, DH, recomendação ou LA muda. Mudam apenas rótulos e dublês:

- Testes que afirmam `methodologyVersion = "3.0"` para balanços calculados agora (por exemplo, `WaterBalanceTrIntervalApiIntegrationTest`) passam a esperar "4.0". É uma mudança de rótulo decorrente de PV-06; se o usuário decidir manter "3.0", esses testes não mudam.
- Dublês de `AreaRepository` que stubam `existsById` passam a stubar `findById`. O `InMemoryDailyWaterBalanceRepository` não muda.
- Testes que constroem `WaterBalanceResult` continuam compilando pelo construtor de compatibilidade de 9 argumentos.

### Verificação final

`clean test integrationTest jacocoTestCoverageVerification` deve passar, com cobertura de linha da tarefa `test` maior ou igual a 80% (Req 9.8). Os números devem ser conferidos nos relatórios (`build/test-results` e JaCoCo), não só no `BUILD SUCCESSFUL`.

## Riscos e pontos a confirmar

- **PV-04 (arredondamento):** o DH arredondado a 1 casa pode ficar até 0,049 mm abaixo do DH real, e o DH exibido com 2 casas pode divergir do critério de seleção (22,04 seleciona 22,0 mm por volta). Está nos requisitos e no ADR-008.
- **PV-05, PV-06 e PV-09 (padrões adotados):** nomes das colunas e de `pivotTiming`, versão "4.0" e regra de mudança do tipo de sistema são os padrões propostos e dependem da confirmação do usuário. Mudá-los afeta a V10, o mapeamento e os testes de rótulo acima.
- **TR de 8 a 10:** todo dia recomendado de pivô é `REIRRIGATION_REQUIRED` (limiar de DH de 24 mm ou mais). É consequência dos requisitos e deve ser comunicada aos clientes pela documentação da API.
- **Divergência entre o LA copiado e a lâmina escolhida no reprocessamento:** o LA gravado pela metodologia 3.0 ou posterior é imutável, mas o DH e a lâmina do pivô usam o DH recalculado. Registrado no ADR-008.
- **Constraint de coerência do tempo (`chk_daily_water_balance_pivot_operating_time`):** salvaguarda além dos requisitos. Pode ser removida sem efeito nos requisitos.
- **Handoff:** o arquivo `project-handoff.md` ainda cita a versão "2.0" da metodologia. O código está em "3.0" e passará a "4.0". Convém atualizar o handoff ao fim da implementação.
