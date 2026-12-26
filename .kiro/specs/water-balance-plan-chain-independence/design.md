# Design: cadeia independente por plano e plano ativo por flag

## Visão geral

A mudança toca quatro pontos: o serviço de balanço (`WaterBalanceService`), as entradas do calculador, o plano de manejo (domínio, serviço, persistência e API) e o banco (V12). Nenhuma fórmula do `WaterBalanceCalculator` muda.

## 1. Cadeia por plano

### Entradas do calculador

WaterBalanceInputs.firstDayOfFirstPlan foi renomeado para irstDayOfPlan (Fase 1): data = startDate do plano, AFDi = CAD × F, previousAfdFinal nulo e cycleDay = 1. Não há irstPlanOfArea nem motivo de bloqueio: o calculador não emite 
oRecommendationReason (Requisito 2 removido). A coluna irst_day_of_first_plan mantém o nome e passa a guardar o primeiro dia de qualquer plano.

### Serviço

Em `calculate` e `reprocess`, o trecho "histórico" passa a ser:

```
firstDayOfPlan = date.equals(plan.startDate)
if (!firstDayOfPlan):
    gap = balances.firstMissingDate(areaId, plan.startDate, date - 1)   // antes: firstPlanStart
    previous = balances.findCurrent(areaId, date - 1)
    previousAfdFinal = previous.afdFinal
    LA anterior = previous.appliedDepth  (cycleDay > 1 sempre, aqui)
```

Pontos de atenção:
- `firstMissingDate` e `findCurrent` já filtram por área. O dia anterior ao `startDate` nunca é lido, porque o primeiro dia do plano não procura o dia anterior.
- Se um balanço do dia anterior existir sob outro plano (sobreposição) e `date > startDate`, a cadeia do plano atual exige balanços de `startDate` a `date − 1`. Como só o plano ativo calcula e há uma linha corrente por (área, data), balanços dessas datas podem ter vindo de outro plano ativo no passado. Decisão: a verificação de lacunas e a leitura do dia anterior consideram **balanços do plano** (`plan_id`), não só da área. Ver "Sobreposição" abaixo.
- Mensagem de lacuna: "Calcule os dias anteriores em ordem a partir do início do plano (data)".

### Sobreposição e unicidade de balanço

Há uma linha corrente por (área, data). Com períodos sobrepostos, dois planos poderiam disputar a mesma data em momentos diferentes (A ativo, depois B ativo). Regras:
- A duplicidade (Req 11.7) continua por (área, data): se a data já tem balanço corrente, de qualquer plano, o cálculo é recusado e o usuário usa o reprocessamento.
- Para a cadeia do plano atual, a leitura do dia anterior e a verificação de lacuna usam apenas balanços com `plan_id` = plano atual. Se o dia anterior pertence a outro plano, o cálculo é recusado como lacuna do plano atual.
- Consequência: não há mistura de cadeias de planos, mesmo com períodos sobrepostos.

Novos métodos de repositório: `findCurrentByPlan(areaId, planId, date)` e `firstMissingDateForPlan(areaId, planId, from, to)`. O segundo é um `generate_series` com `NOT EXISTS` filtrando `plan_id` e `is_current`.

### Reprocessamento

Para cada balanço da cadeia, o plano vem de `plans.findById(old.planId())`, e não de `resolvePlan`. A cadeia de reprocessamento é por plano: ao trocar de `plan_id` entre dois balanços consecutivos, o primeiro balanço do novo plano é `firstDayOfPlan` (se `date = startDate`) e, caso contrário, é recusado como lacuna do plano. O anterior (`previousNew`) só é usado se pertencer ao mesmo plano.

## 2. Plano ativo

### Domínio

`ManagementPlan` ganha `boolean active`. O método `isActive()` atual (baseado em `endDate == null`) é removido e todos os usos passam a ler a flag. `endDate` deixa de ser anulável. `validateEndDate(start, end)` exige não nulo e `end >= start`.

### Serviço (`ManagementPlanService`)

- POST e PUT: `active` e `endDate` obrigatórios; erros acumulados no `ViolationCollector`.
- `checkNoOverlap` é removido.
- Regra de unicidade: se `active = true`, `plans.findActiveByArea(areaId)` (excluindo o próprio plano no PUT) deve ser vazio, senão `BusinessRuleException` (422) "A área já possui o plano ativo X. Desative-o antes de ativar outro".
- Mantida: `endDate` não pode ser anterior ao último dia calculado do plano.
- A violação do índice parcial (corrida entre duas requisições) é traduzida no tradutor de violações de integridade para o mesmo 422. O nome do índice não pode conter `manual_irrigation`.

### Persistência e API

- `ManagementPlanEntity.active` (`boolean`, coluna `active`), `end_date NOT NULL`.
- `ManagementPlanRequest`: `endDate` e `active` com `@NotNull`. `ManagementPlanResponse`: `active`.
- `ManagementPlanRepository`: `findActiveByArea(areaId)`. `findCoveringDate` é substituído por `findActiveCoveringDate(areaId, date)` (flag e período).

### Resolução do plano no cálculo

`resolvePlan` deixa de usar `firstPlanStart`. Passa a ser:
1. Sem plano ativo na área: 422 "A área não possui plano de manejo ativo".
2. Data fora de `[startDate, endDate]` do plano ativo: 422 "A data X está fora do período do plano ativo (início a fim)".

`firstPlanStart` deixa de ser usado no cálculo.

## 3. Migração V12

```sql
ALTER TABLE management_plans ADD COLUMN active BOOLEAN NOT NULL DEFAULT FALSE;

UPDATE management_plans p
   SET end_date = COALESCE(
         (SELECT MAX(b.date) FROM daily_water_balance b
           WHERE b.management_plan_id = p.id AND b.is_current),
         p.start_date)
 WHERE p.end_date IS NULL;

ALTER TABLE management_plans ALTER COLUMN end_date SET NOT NULL;

CREATE UNIQUE INDEX uq_management_plan_one_active_per_area
    ON management_plans (area_id) WHERE active;
```

Os nomes reais das colunas de `daily_water_balance` (por exemplo `date`, `management_plan_id`, `is_current`) são conferidos nas migrações V5 a V11 na Fase 2. Se a coluna do plano tiver outro nome, a migração usa o nome real. A V12 vai no mesmo release do código (`ddl-auto: validate`).

Rollback manual (README): remover o índice e a coluna `active`, e reabrir `end_date` com `DROP NOT NULL`. Os `end_date` preenchidos não são desfeitos.

## 4. Metodologia "5.0"

`WaterBalanceCalculator.METHODOLOGY_VERSION = "5.0"`. `laAlreadyRecorded` (3.0 ou posterior) continua válido. Sem backfill. O Javadoc do calculador e do serviço é atualizado.

## 6. Taxa do aspersor opcional no pivô (Requisito 9)

- **Domínio:** `ManagementPlan.validateSprinklerRate(rate, system)` exige a taxa, exceto com `CENTER_PIVOT`. O construtor e `updateParameters` validam o sistema antes da taxa.
- **Serviço:** a taxa usa `buildOptional`, e `requireSprinklerRateUnlessPivot` registra "é obrigatório" quando a taxa falta e o sistema não é `CENTER_PIVOT` (inclusive com sistema inválido).
- **Calculador:** `WaterBalanceInputs.sprinklerRate` pode ser nulo. Sem taxa, o `Operating_Time` do calculador fica zero, e o serviço o substitui pelo tempo de volta do pivô. Nenhuma fórmula muda.
- **Persistência e API:** as colunas, a entidade e os mapeadores aceitam nulo. `ManagementPlanResponse.sprinklerRateMmPerHour` e `inputs.sprinklerRateMmPerHour` ficam anuláveis no OpenAPI.
- **V13:** `DROP NOT NULL` nas duas colunas e CHECK `sprinkler_rate_mm_h IS NOT NULL OR irrigation_system = 'CENTER_PIVOT'` em cada tabela. Os balanços anteriores têm taxa e passam no CHECK.

## 5. Estratégia de testes

- **Unitários do calculador:** `firstDayOfPlan`; validações do record; primeiro dia de plano segue a regra de recomendação vigente.
- **Unitários do serviço:** cadeia por plano, lacuna dentro do plano, plano novo sem balanços do anterior, reprocessamento por `plan_id`, resolução pelo plano ativo.
- **Unitários do plano:** `active` e `endDate` obrigatórios, um ativo por área, sobreposição permitida.
- **Integração:** V12 (planos antigos com `end_date` preenchida e `active = false`), índice parcial, API de planos (400 e 422), cálculo com plano ativo, 422 fora do período, plano novo sem dias intermediários, reprocessamento de plano inativo.
- **Propriedade (jqwik):** a cadeia de um plano não depende dos balanços do plano anterior.
- Testes de preservação: só mudam dados de entrada e nomes, nunca valores esperados.
