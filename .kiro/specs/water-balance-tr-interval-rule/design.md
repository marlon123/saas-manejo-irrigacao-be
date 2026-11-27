# Regra do intervalo mínimo de rega (TR) no balanço hídrico: Bugfix Design

## Overview

Hoje o TR é um inteiro (`cycleDay`) que o cliente envia a cada cálculo. O sistema o grava e o devolve, mas nenhum resultado depende dele. A Irrigação Ideal (I) é sempre `AFDi − AFDf`, e qualquer dia com I positivo recebe recomendação, mesmo em dias consecutivos. Isso contraria o manejo do plano.

A correção tem quatro partes:

1. O TR vira o parâmetro `minIrrigationIntervalDays` do plano de manejo (inteiro de 1 a 10), validado no domínio e no banco.
2. O `cycleDay` deixa de vir do cliente. O serviço o deriva como `data − início do plano que cobre a data + 1`.
3. O calculador passa a usar `I = AFDi − AFDf` só quando `cycleDay = 1`, e `I = (CAD × F) − AFDf` quando `cycleDay >= 2`.
4. O calculador só recomenda se `diasDesdeReferencia >= TR`. Caso contrário registra o novo motivo `MIN_IRRIGATION_INTERVAL_NOT_REACHED`.

O calculador continua puro. O serviço calcula `cycleDay` e `diasDesdeReferencia` e os entrega ao calculador dentro de um objeto de contexto. O dia de referência vem de uma consulta nova ao repositório de balanços (e, no reprocessamento, da cadeia recém-calculada em memória). A migração V7 só adiciona colunas e constraints e nunca faz `UPDATE` em `daily_water_balance`, para não esbarrar no trigger de imutabilidade da V6. O balanço novo grava `methodologyVersion` "2.0". Balanços gravados continuam como estão e só o reprocessamento aplica a regra nova.

Nenhuma fórmula agronômica foi criada. Todas as regras vêm do `bugfix.md` e do anexo desta spec. Este documento não altera código.

### Suposições pendentes de confirmação do usuário

As suposições abaixo vêm do anexo (`anexo-exemplos-impactos-e-pontos-em-aberto.md`, seção 6). O design as adota, mas **nenhuma foi confirmada**. Cada uma está marcada no texto como `[PENDENTE: PA-n]`.

| Id | Suposição adotada neste design | Efeito se a resposta for outra |
|---|---|---|
| **PA-01** | **Contagem do intervalo.** Dia de referência = último dia com IR > 0 no mesmo plano, senão o primeiro dia do plano. Recomenda quando `data − referência >= TR`. Com TR = 4 e sem irrigação, a primeira recomendação é no 5º dia. | Muda uma comparação no calculador (`>=` contra `>= TR − 1`, ou referência = última recomendação) e a origem da referência no serviço. Os exemplos numéricos e as propriedades de recomendação mudam. Não muda esquema de banco, exceto se a referência passar a ser a última recomendação (consulta diferente). |
| PA-02 | `cycleDay = 1` usa `AFDi − AFDf`; `cycleDay >= 2` usa `CAD × F − AFDf`. | Muda só o critério do ramo da fórmula no calculador. |
| PA-03 | Planos existentes migram com TR = 1. | Com a alternativa (TR nulo e 422 no cálculo), a coluna e a CHECK do plano mudam. |
| PA-04 | `cycleDay` no corpo de `/calculate` gera 400. | Só muda o tratamento no serviço e no DTO de entrada. |
| PA-05 | Troca de plano: `cycleDay` reinicia em 1, AFDi continua igual à AFDf anterior, a referência reinicia no novo plano. | Herdar a irrigação do plano anterior muda a consulta de referência (sem filtro por plano). |
| PA-06 | Versão "2.0". | Só a constante `METHODOLOGY_VERSION` e os testes que a afirmam. |
| PA-07 | Balanço antigo é devolvido com `cycleDay` e TR nulos. | Calcular `cycleDay` na leitura exige acesso à data de início do plano na consulta. |
| PA-08 | Nome do campo `minIrrigationIntervalDays`. | Renomeação de DTOs, OpenAPI e testes. |
| PA-09 | Editar o TR é permitido mesmo com balanços gravados. | A alternativa adiciona uma regra 422 em `ManagementPlanService.update`. |
| PA-10 | Qualquer IR > 0 conta como irrigação. | A alternativa adiciona um limiar (parâmetro novo) à consulta de referência. |
| PA-11 | Sem mudança na lacuna entre planos (todos os dias desde o primeiro plano precisam estar calculados). | Nenhuma mudança neste design. |

### Decisões de design adicionais (propostas, também pendentes de aprovação)

| Id | Decisão | Motivo e alternativa |
|---|---|---|
| **DD-01** | Gravar uma terceira coluna, `days_since_reference`, além de `cycle_day` e `min_irrigation_interval_days`. | O mapeador reconstrói `WaterBalanceInputs` a partir da linha. Sem essa coluna o snapshot não reproduziria a decisão de bloqueio. Alternativa: gravar `reference_date` (informa qual irrigação bloqueou, mas o calculador precisaria da data do dia). O anexo previa só duas colunas. |
| DD-02 | Agrupar `cycleDay`, TR e `daysSinceReference` em um record `CycleContext`, campo `cycleContext` de `WaterBalanceInputs`. Nulo só em balanço legado. | Concentra as invariantes em um lugar e evita três campos anuláveis soltos. Alternativa: três campos diretos em `WaterBalanceInputs`. |
| DD-03 | Renomear `firstDayOfPlan` para `firstDayOfFirstPlan` em `WaterBalanceInputs`. | O nome atual passa a enganar, porque o primeiro dia de um plano posterior tem `cycleDay = 1` mas não é "primeiro dia do primeiro plano". Custo: renomear em vários testes. Alternativa: manter o nome e documentar. |
| DD-04 | O TR chega ao domínio como `BigDecimal` e o `MinIrrigationInterval` exige valor inteiro. Valor como `4.0` é aceito. | Com `Integer` no DTO, o Jackson trunca `2.5` para `2` por padrão (`ACCEPT_FLOAT_AS_INT`), o que viola o requisito 2.1. É o mesmo padrão de `fFactor`. |
| DD-05 | `cycleDay` no corpo de `/calculate` é capturado por um campo `Object cycleDay` oculto no OpenAPI. Valor não nulo gera a violação `cycleDay`. | Só esse campo é recusado. Rejeitar qualquer propriedade desconhecida mudaria o comportamento do restante da API. |
| DD-06 | A referência de irrigação usa só o valor IR > 0 das revisões correntes. Não depende de ter havido recomendação. | Evita dependência circular e deixa a regra independente de a recomendação ter sido seguida (consistente com PA-01). |
| DD-07 | Constraint de origem única: `cycle_day` e `cycle_day_tr` não podem estar ambos nulos nem ambos preenchidos. | O banco impede linha nova sem `cycle_day` e linha legada alterada. Linhas V6 satisfazem a constraint sem `UPDATE`. |

## Glossary

- **Bug_Condition (C)**: condição que faz o comportamento atual divergir do esperado. Vale quando o dia tem `cycleDay >= 2`, quando I positivo ocorre antes de `TR` dias desde a referência, ou quando o cliente informa `cycleDay`.
- **Property (P)**: comportamento correto para essas entradas, descrito em "Correctness Properties".
- **Preservation**: comportamento que não pode mudar: ETc, CAD, AFDi, AFDf, Operating_Time, ordem das validações, imutabilidade, reprocessamento tudo-ou-nada e leitura de balanços gravados.
- **F / F'**: código original e código corrigido.
- **TR**: intervalo mínimo de rega do plano, em dias, inteiro de 1 a 10. Na API, `minIrrigationIntervalDays`. No domínio, `MinIrrigationInterval`.
- **cycleDay**: `data − início do plano que cobre a data + 1`. É 1 no primeiro dia de cada plano.
- **Dia de irrigação**: dia cujo balanço corrente tem IR > 0.
- **Dia de referência**: dia de irrigação mais recente anterior à data, no mesmo plano. Sem ele, o primeiro dia do plano.
- **daysSinceReference**: `data − dia de referência`, em dias de calendário. Vale de 0 a `cycleDay − 1`.
- **Dia limite**: dia em que `daysSinceReference = TR`. Já pode recomendar.
- **Primeiro dia do primeiro plano**: dia com `AFDi = CAD × F` e motivo `FIRST_DAY_OF_FIRST_CYCLE`. Mantém o significado atual.
- **CycleContext**: record de domínio com `cycleDay`, `minIrrigationInterval` e `daysSinceReference`, entregue ao calculador.
- **Balanço legado**: linha de `daily_water_balance` gravada antes da V7 (`methodologyVersion` "1.0").
- **WaterBalanceCalculator** (`src/main/java/com/irrigation/domain/waterbalance/WaterBalanceCalculator.java`): calculador puro de um dia.
- **WaterBalanceService** (`src/main/java/com/irrigation/application/service/WaterBalanceService.java`): casos de uso `calculate` e `reprocess`.

## Bug Details

### Bug Condition

O defeito aparece em três pontos. O plano não tem TR e o cálculo não usa o valor recebido. A fórmula de I ignora o dia do plano. A recomendação ignora o intervalo mínimo. Em `WaterBalanceCalculator.calculate`, `I` é sempre `afdInitial.subtract(afdFinal)` e `recommended` é `!firstDayOfPlan && I > 0`. Em `WaterBalanceService.calculate`, o `cycleDay` vem de `CalculateWaterBalanceInput` e é só gravado. No `reprocess`, vem de `old.cycleDay()`.

**Formal Specification:**
```
FUNCTION isBugCondition(X)
  INPUT: X de tipo (data, plano, historicoDoPlano, corpoDaRequisicao)
  OUTPUT: boolean

  cycleDay    ← X.data − X.plano.inicio + 1
  referencia  ← ultimoDiaComIrrigacaoNoPlanoAntesDe(X.data, X.historicoDoPlano) OU X.plano.inicio
  diasDesde   ← X.data − referencia

  RETURN cycleDay >= 2                                           // a formula de I muda
      OR (X.I_novo > 0
          AND NOT primeiroDiaDoPrimeiroPlano(X.data)
          AND diasDesde < X.plano.TR)                            // a recomendacao passa a ser bloqueada
      OR X.corpoDaRequisicao CONTEM cycleDay                     // o campo deixa de ser aceito
END FUNCTION
```

### Examples

Dados do anexo (seção 3): CAD = 40 mm, F = 0,50, CAD × F = 20 mm, ETc = 8 mm, P = 0, Sprinkler_Rate = 5 mm/h, plano em 01/04/2026 e primeiro da área, TR = 4, IR = 0.

- **3º dia (03/04), sem irrigação.** AFDi = 4, AFDf = −4. Atual: I = 8, `irrigationRecommended = true`, Operating_Time = 1,6 h. Esperado: I = 20 − (−4) = 24, `irrigationRecommended = false`, motivo `MIN_IRRIGATION_INTERVAL_NOT_REACHED`, Operating_Time = 0.
- **2º dia (02/04).** Atual: I = 8 e recomenda. Esperado: I = 20 − 4 = 16, não recomenda, `daysSinceReference = 1`, motivo de intervalo.
- **5º dia (05/04).** `daysSinceReference = 4 >= TR`. Esperado: I = 40, recomenda, Operating_Time = 8,0000000000 h `[PENDENTE: PA-01]`.
- **Com irrigação no 5º dia (IR = 40).** Em 06/04, `daysSinceReference = 1` (referência 05/04). Esperado: I = 8, não recomenda, motivo de intervalo. Em 09/04, `daysSinceReference = 4`, recomenda com I = 32 e Operating_Time = 6,4 h.
- **Troca de plano.** O plano B (TR = 2) começa em 11/04. Esperado em 11/04: `cycleDay = 1`, AFDi = AFDf de 10/04, I = AFDi − AFDf, `daysSinceReference = 0`, não recomenda (motivo de intervalo se I > 0). Em 13/04, `daysSinceReference = 2`, já pode recomendar `[PENDENTE: PA-05]`.
- **Primeiro dia do primeiro plano.** `FIRST_DAY_OF_FIRST_CYCLE` com I preservado, mesmo se I > 0. Tem precedência sobre o motivo de intervalo.
- **TR = 1.** A partir do 2º dia, `daysSinceReference >= 1` sempre vale: recomenda sempre que I > 0 (a única diferença para hoje é a fórmula de I).
- **`cycleDay` no corpo.** `{"date":"2026-04-03","cycleDay":3}` recebe 400 com violação no campo `cycleDay` `[PENDENTE: PA-04]`.
- **TR inválido no plano.** `0`, `11`, `2.5`, `"abc"` e ausente recebem 400 em `minIrrigationIntervalDays`, e o plano não é criado nem alterado.

## Expected Behavior

### Preservation Requirements

**Unchanged Behaviors:**
- `ETc = KC × ETP`, `CAD = 0,01 × (CC − PMP) × D × Z`, `AFDi = CAD × F` no primeiro dia do primeiro plano e AFDf do dia anterior nos demais, `AFDf = AFDi + (P + IR − ETc)`, sem arredondamento, limite ou truncamento.
- `Operating_Time = I ÷ Sprinkler_Rate`, escala 10, `HALF_EVEN`, quando recomendado. A apresentação em horas decimais, horas inteiras e minutos não muda.
- Primeiro dia do primeiro plano: AFDi = CAD × F, sem recomendação, `FIRST_DAY_OF_FIRST_CYCLE`, I preservado.
- Balanços gravados são lidos, listados e consultados por revisão com os valores gravados. O banco recusa `UPDATE` (exceto `is_current` de true para false) e `DELETE`.
- Reprocessamento: revisão `n + 1` corrente por dia, anterior marcada como não corrente, transação única, 422 com a data se um dia violar pré-condição, bloqueio por área (409).
- Ordem das verificações do cálculo: formato (400), área (404), bloqueio (409), plano da data, duplicidade (422), pré-condições (422), lacuna de histórico (422).
- Validações de plano (F, taxa do aspersor, datas, cultura, solo), plano ativo único, não sobreposição, recusa de trocar cultura ou solo com balanços e recusa de `endDate` anterior ao último dia calculado.
- Meteorologia, Irrigação Real, áreas, culturas, solos e recomendações do motor: sem mudança de contrato.

**Scope:**
Não são afetados por esta correção:
- Qualquer consulta de balanço já gravado (`GET`), inclusive revisões.
- O primeiro dia do primeiro plano (continua sem recomendação e sem consulta de referência).
- Dias com `cycleDay = 1` de qualquer plano quanto à fórmula de I (continua `AFDi − AFDf`).
- Dias com I ≤ 0 (continuam sem recomendação e sem motivo, exceto no primeiro dia do primeiro plano).
- Os endpoints de áreas, culturas, solos, meteorologia, irrigação real e o motor de recomendação.

O comportamento correto para os dias afetados está na Property 1 de "Correctness Properties".

## Hypothesized Root Cause

Este é um defeito de regra ausente, não de lógica errada. As causas identificadas no código atual:

1. **TR sem dono no domínio.** `ManagementPlan` não tem o campo. `CycleDay` (`domain/model/valueobjects/CycleDay.java`) aceita qualquer inteiro maior ou igual a 1 e é só registrado (A-04 da spec histórica).
2. **Fórmula de I única.** `WaterBalanceCalculator.calculate` calcula `I = afdInitial − afdFinal` em todos os dias. A spec histórica não distinguia o primeiro dia de rega dos seguintes.
3. **Recomendação sem memória.** `recommended = !firstDayOfPlan && I > 0`. O calculador recebe apenas o AFDf anterior e não sabe quando foi a última irrigação. `WaterBalanceInputs` não tem onde carregar essa informação.
4. **`cycleDay` informado pelo cliente.** `WaterBalanceService.calculate` lê `input.cycleDay()` e o `reprocess` copia `old.cycleDay()`. Nada o confere com o plano.
5. **`firstDayOfPlan` com significado estreito.** O valor é calculado como `date.equals(firstPlanStart(areaId))`. O início de um plano posterior não é reconhecido como início de ciclo, por isso não há `cycleDay` derivável.
6. **Repositório sem consulta de irrigação anterior.** `DailyWaterBalanceRepository` não oferece "último dia com IR > 0 no plano antes da data".

**Hipótese a confirmar nos testes exploratórios:** as seis causas acima. Se o cenário 3.1 falhar em outro ponto (por exemplo, o 3º dia já vier sem recomendação), refazer a análise.

## Correctness Properties

Property 1: Bug Condition - fórmula de I, cycleDay derivado e bloqueio por intervalo mínimo

_For any_ cálculo ou reprocessamento de um dia em que a condição do defeito vale (isBugCondition retorna true), o sistema corrigido SHALL derivar `cycleDay = data − início do plano + 1` sem aceitar valor do cliente, calcular `I = AFDi − AFDf` quando `cycleDay = 1` e `I = (CAD × F) − AFDf` quando `cycleDay >= 2`, e definir `irrigationRecommended = (I > 0) E (não é o primeiro dia do primeiro plano) E (daysSinceReference >= TR)`. Quando `I > 0`, o dia não é o primeiro do primeiro plano e `daysSinceReference < TR`, o resultado SHALL ter `irrigationRecommended = false`, motivo `MIN_IRRIGATION_INTERVAL_NOT_REACHED`, I preservado com sinal e Operating_Time igual a zero. No primeiro dia do primeiro plano o motivo SHALL ser `FIRST_DAY_OF_FIRST_CYCLE`, com precedência sobre o de intervalo. O balanço SHALL ser gravado com `cycle_day`, `min_irrigation_interval_days`, `days_since_reference` e `methodologyVersion` "2.0".

**Validates: Requirements 2.3, 2.4, 2.5, 2.6, 2.7, 2.8, 2.9, 2.11**

Property 2: Bug Condition - TR como parâmetro validado do plano

_For any_ criação ou atualização de plano de manejo, o sistema corrigido SHALL aceitar `minIrrigationIntervalDays` somente quando for um inteiro de 1 a 10, devolvê-lo nas respostas do plano e rejeitar valor ausente, não inteiro ou fora da faixa com HTTP 400 e violação no campo `minIrrigationIntervalDays`, sem criar nem alterar o plano. O banco SHALL recusar valores fora de 1 a 10. Planos criados antes da mudança SHALL ser migrados com TR = 1 `[PENDENTE: PA-03]`, e a atualização do TR SHALL valer só para cálculos e reprocessamentos posteriores.

**Validates: Requirements 2.1, 2.2, 2.9**

Property 3: Bug Condition - reprocessamento reconstrói cycleDay e referência da cadeia nova

_For any_ cadeia reprocessada a partir de uma data inicial, o sistema corrigido SHALL reconstruir os dias em ordem cronológica, derivar o `cycleDay` de cada dia, usar o TR atual do plano de cada dia, obter o dia de referência das revisões novas criadas na mesma operação para os dias reprocessados e das revisões correntes anteriores à data inicial para os dias anteriores, aplicar a fórmula de I e a regra de recomendação novas, e gravar tudo-ou-nada. O resultado do reprocessamento SHALL ser igual ao de calcular os mesmos dias em sequência com os mesmos dados.

**Validates: Requirements 2.10, 2.11**

Property 4: Bug Condition - leitura de balanço legado sem recálculo

_For any_ balanço gravado antes da V7, o sistema corrigido SHALL devolvê-lo com os valores gravados, `methodologyVersion` "1.0", `cycleDay` nulo e TR nulo, sem recalcular `[PENDENTE: PA-07]`.

**Validates: Requirements 2.12, 3.4**

Property 5: Preservation - cálculo, apresentação e fluxo inalterados

_For any_ entrada em que a condição do defeito não vale, ou para as grandezas que a correção não altera, o sistema corrigido SHALL produzir os mesmos valores de ETc, CAD, AFDi, AFDf, Operating_Time (escala 10, `HALF_EVEN`) e apresentação que o original, SHALL manter AFDi do dia seguinte igual à AFDf do dia anterior, e SHALL manter o primeiro dia do primeiro plano sem recomendação com I preservado. Com TR = 1, SHALL recomendar sempre que I > 0 a partir do `cycleDay = 2`.

**Validates: Requirements 3.1, 3.2, 3.3, 3.9**

Property 6: Preservation - imutabilidade, ordem de verificações e demais regras

_For any_ operação que não envolve a regra do intervalo (leitura de balanços gravados, ordem das verificações do cálculo, validações e regras de plano, meteorologia, Irrigação Real, áreas, culturas, solos e recomendações do motor, mecânica do reprocessamento), o sistema corrigido SHALL se comportar como o original, e o banco SHALL continuar recusando `UPDATE` (exceto `is_current` de true para false) e `DELETE` em `daily_water_balance`, inclusive depois da V7.

**Validates: Requirements 3.4, 3.5, 3.6, 3.7, 3.8**

## Fix Implementation

### Changes Required

Assumindo que a análise de causa está correta.

#### 1. Domínio

**Arquivo novo**: `src/main/java/com/irrigation/domain/model/valueobjects/MinIrrigationInterval.java`

- `record MinIrrigationInterval(int value)` com `MIN = 1` e `MAX = 10`. O construtor lança `IllegalArgumentException` fora da faixa, com mensagem em pt-br.
- Método estático `fromDecimal(BigDecimal)`: compara com 1 e 10 antes de converter (evita `ArithmeticException` em valores enormes), rejeita parte fracionária diferente de zero e aceita `4.0` `[DD-04]`.
- Substitui o uso de `CycleDay` como TR. `CycleDay` continua existindo, agora com o significado de dia derivado do plano. Só o Javadoc muda (remove "TR", "A-04" e "DP-03").

**Arquivo**: `src/main/java/com/irrigation/domain/model/ManagementPlan.java`

- Novo campo `MinIrrigationInterval minIrrigationInterval` e getter `getMinIrrigationInterval()`.
- Os dois construtores recebem o TR. Novo `validateMinIrrigationInterval(MinIrrigationInterval)` estático (nulo → "intervalo mínimo de rega (TR) é obrigatório"), no padrão de `validateSprinklerRate`.
- `updateParameters(factor, rate, interval)` recebe o TR e valida os três antes de atribuir.

**Arquivo novo**: `src/main/java/com/irrigation/domain/waterbalance/CycleContext.java`

```
record CycleContext(CycleDay cycleDay, MinIrrigationInterval minIrrigationInterval, int daysSinceReference)
  invariantes: nenhum nulo; 0 <= daysSinceReference <= cycleDay.value() − 1
```

**Arquivo**: `src/main/java/com/irrigation/domain/waterbalance/WaterBalanceInputs.java`

- `firstDayOfPlan` → `firstDayOfFirstPlan` `[DD-03]`; novo componente `CycleContext cycleContext` `[DD-02]`, nulo somente em balanço legado.
- Mantém a regra de `previousAfdFinal` (nulo se e somente se for o primeiro dia do primeiro plano).
- Nova invariante: se `firstDayOfFirstPlan` e `cycleContext != null`, então `cycleDay = 1`.

**Arquivo**: `src/main/java/com/irrigation/domain/waterbalance/NoRecommendationReason.java`

- Novo valor `MIN_IRRIGATION_INTERVAL_NOT_REACHED` (35 caracteres, cabe no `VARCHAR(50)` da V6).

**Arquivo**: `src/main/java/com/irrigation/domain/waterbalance/WaterBalanceCalculator.java`

- `METHODOLOGY_VERSION = "2.0"` `[PENDENTE: PA-06]`; `METHODOLOGY_ID` não muda.
- `calculate` exige `cycleContext != null` (`IllegalArgumentException` caso contrário, para o chamador nunca recalcular com entrada legada).

```
cad         ← 0,01 × (CC − PMP) × D × Z
afdInitial  ← firstDayOfFirstPlan ? cad × F : previousAfdFinal
afdFinal    ← afdInitial + (P + IR − ETc)
ideal       ← cycleDay = 1 ? afdInitial − afdFinal : (cad × F) − afdFinal     // sem arredondamento [PENDENTE: PA-02]
positive    ← ideal > 0
blocked     ← positive AND NOT firstDayOfFirstPlan AND daysSinceReference < TR   // [PENDENTE: PA-01]
recommended ← positive AND NOT firstDayOfFirstPlan AND NOT blocked
reason      ← firstDayOfFirstPlan ? FIRST_DAY_OF_FIRST_CYCLE
            : blocked             ? MIN_IRRIGATION_INTERVAL_NOT_REACHED
            : null
operatingTime ← recommended ? ideal ÷ sprinklerRate (escala 10, HALF_EVEN) : 0 (escala 10)
```

- `WaterBalanceResult`: sem mudança de assinatura. Opcionalmente ganha a invariante "motivo de intervalo implica `recommended = false`".

**Arquivo**: `src/main/java/com/irrigation/domain/model/DailyWaterBalance.java`

- Remove o componente `CycleDay cycleDay`. O `cycleDay` passa a vir de `inputs.cycleContext()` (nulo em legado). Os construtores e `markNotCurrent` perdem o argumento. Alternativa mais conservadora: manter o componente como anulável. Escolhi remover para não haver duas fontes para o mesmo valor.

**Arquivo**: `src/main/java/com/irrigation/domain/repository/DailyWaterBalanceRepository.java`

- Novo método:
  ```
  Optional<LocalDate> findLastIrrigationDate(UUID managementPlanId, LocalDate before)
  // maior balance_date < before, entre as revisões correntes do plano, com IR > 0
  ```
  O filtro por plano já isola a área e implementa PA-05. Dispensar `areaId` evita parâmetro redundante `[PENDENTE: PA-05, PA-10]`.

#### 2. Serviço

**Arquivo**: `src/main/java/com/irrigation/application/service/WaterBalanceService.java`

**Derivação (comum a `calculate` e `reprocess`)**, em um método privado `buildCycleContext(plan, date, referenceDate)`:

```
cycleDay      ← ChronoUnit.DAYS.between(plan.startDate, date) + 1
reference     ← referenceDate OU plan.startDate
daysSince     ← ChronoUnit.DAYS.between(reference, date)
RETURN new CycleContext(new CycleDay(cycleDay), plan.getMinIrrigationInterval(), daysSince)
```

`resolvePlan` já garante que a data está dentro de um plano, então `cycleDay >= 1`.

**`calculate`:**
- Passo 1 (formato): coleta `date` (obrigatório) e, se `input.cycleDay() != null`, registra a violação `cycleDay`: "é derivado do plano de manejo e não deve ser informado" `[PENDENTE: PA-04]`. As violações continuam acumuladas em um único 400. Remove a exigência de `cycleDay` e o `input == null → cycleDay obrigatório`.
- Passos 2 a 7 sem mudança de ordem.
- Passo 7b, novo, logo antes do cálculo: se `date.equals(plan.getStartDate())`, a referência é o início do plano e não há consulta; senão `balances.findLastIrrigationDate(plan.getId(), date)`. A lacuna de histórico já foi verificada, então todos os dias anteriores do plano existem.
- `buildInputs` recebe o `CycleContext` e o indicador `firstDayOfFirstPlan` (mesmo cálculo de hoje: `date.equals(firstPlanStart(areaId))`).
- A gravação deixa de passar `cycleDay` ao construtor de `DailyWaterBalance`.

**`reprocess`:**
- Remove `old.cycleDay()`. Mantém um `ReferenceTracker` local (classe privada do serviço, `Map<UUID planId, LocalDate lastIrrigation>` mais o conjunto de planos já consultados):
  1. Ao entrar em um plano pela primeira vez na cadeia: se `date.equals(plan.startDate)`, nada a consultar; senão consulta `balances.findLastIrrigationDate(plan.getId(), startDate)`, onde `startDate` é a **data inicial do reprocessamento**. Assim só entram as revisões correntes anteriores à cadeia, que não são alteradas.
  2. Para cada dia, a referência é `lastIrrigation[plan]` (nula → início do plano).
  3. Depois de calcular o dia, se `inputs.appliedIrrigation() > 0`, registra `lastIrrigation[plan] = date`. Isso usa a IR **da revisão nova**, nunca a antiga.
- O TR vem de `plan` (plano atual de `resolvePlan`), conforme 2.10.
- A mecânica restante (bloqueio, `markNotCurrent`, `insertAll`, abortar com 422) fica como está.

**`ManagementPlanService`:** `create` e `update` validam o TR com `v.build("minIrrigationIntervalDays", input.minIrrigationIntervalDays(), MinIrrigationInterval::fromDecimal)` junto das demais violações, antes de qualquer consulta ao banco, e passam o TR ao `ManagementPlan`. Nenhuma checagem nova com balanços gravados `[PENDENTE: PA-09]`.

**DTOs de aplicação:**
- `ManagementPlanInput`: novo `BigDecimal minIrrigationIntervalDays`. `ManagementPlanOutput`: novo `int minIrrigationIntervalDays`.
- `CalculateWaterBalanceInput(LocalDate date, Object cycleDay)`. O campo existe só para recusar o valor `[DD-05]`.
- `WaterBalanceOutput`: `cycleDay` vira `Integer` (nulo em legado). `WaterBalanceInputsOutput` ganha `Integer minIrrigationIntervalDays` e `Integer daysSinceReference` (nulos em legado).

#### 3. Persistência

**Migração nova**: `src/main/resources/db/migration/V7__management_plan_min_irrigation_interval.sql`

```sql
-- Plano: TR obrigatório; linhas existentes recebem 1 pelo DEFAULT (sem UPDATE) [PA-03]
ALTER TABLE management_plans
    ADD COLUMN min_irrigation_interval_days INTEGER NOT NULL DEFAULT 1;
ALTER TABLE management_plans
    ALTER COLUMN min_irrigation_interval_days DROP DEFAULT;
ALTER TABLE management_plans
    ADD CONSTRAINT chk_management_plans_min_irrigation_interval
    CHECK (min_irrigation_interval_days BETWEEN 1 AND 10);

-- Balanço: colunas novas anuláveis; cycle_day_tr deixa de ser obrigatória
ALTER TABLE daily_water_balance ALTER COLUMN cycle_day_tr DROP NOT NULL;
ALTER TABLE daily_water_balance
    ADD COLUMN cycle_day                   INTEGER NULL,
    ADD COLUMN min_irrigation_interval_days INTEGER NULL,
    ADD COLUMN days_since_reference         INTEGER NULL;

ALTER TABLE daily_water_balance
    ADD CONSTRAINT chk_daily_water_balance_cycle_day_derived
        CHECK (cycle_day IS NULL OR cycle_day >= 1),
    ADD CONSTRAINT chk_daily_water_balance_min_interval
        CHECK (min_irrigation_interval_days IS NULL OR min_irrigation_interval_days BETWEEN 1 AND 10),
    ADD CONSTRAINT chk_daily_water_balance_days_since_reference
        CHECK (days_since_reference IS NULL OR (days_since_reference >= 0 AND days_since_reference < cycle_day)),
    ADD CONSTRAINT chk_daily_water_balance_interval_all_or_none
        CHECK ((cycle_day IS NULL) = (min_irrigation_interval_days IS NULL)
           AND (cycle_day IS NULL) = (days_since_reference IS NULL)),
    ADD CONSTRAINT chk_daily_water_balance_single_cycle_day_origin
        CHECK ((cycle_day IS NULL) <> (cycle_day_tr IS NULL));          -- [DD-07]

-- Consulta do dia de referência
CREATE INDEX idx_daily_water_balance_plan_irrigation
    ON daily_water_balance (management_plan_id, balance_date)
    WHERE is_current AND applied_irrigation_mm > 0;
```

**Compatibilidade com o trigger de imutabilidade (V6):**
- A V7 só usa DDL (`ADD COLUMN`, `DROP NOT NULL`, `ADD CONSTRAINT`, `CREATE INDEX`). Triggers de linha não disparam em DDL, e nenhuma linha de `daily_water_balance` é atualizada.
- `ADD CONSTRAINT ... CHECK` valida as linhas existentes sem reescrevê-las. As linhas V6 têm `cycle_day`, TR e `days_since_reference` nulos e `cycle_day_tr` preenchido, então satisfazem todas as constraints.
- A função `reject_daily_water_balance_update()` compara `to_jsonb(OLD) − 'is_current'` com `to_jsonb(NEW) − 'is_current'`. As colunas novas entram nessa comparação sozinhas. Logo, `UPDATE` de qualquer coluna nova continua recusado, e a troca de `is_current` de true para false continua aceita. A V7 não recria a função nem os triggers.
- `cycle_day_tr` fica na tabela só como dado histórico de linhas legadas, com a CHECK `cycle_day_tr >= 1` da V6 (que aceita nulo). Não se faz backfill.
- No plano, o `DEFAULT 1` torna o `ADD COLUMN NOT NULL` possível sem `UPDATE`. O `DROP DEFAULT` em seguida obriga a API a informar o valor. A trigger `set_updated_at` de `management_plans` não dispara em DDL, então `updated_at` das linhas existentes não muda.
- Flyway roda a V7 em uma transação, então uma falha em qualquer comando desfaz todos.

**Entidades:**
- `ManagementPlanEntity`: novo `@Column(name = "min_irrigation_interval_days", nullable = false) int minIrrigationIntervalDays`, com getter e setter.
- `DailyWaterBalanceEntity`: `cycleDayTr` vira `Integer` com `nullable = true` e `updatable = false`, e deixa de ser escrito. Novos `Integer cycleDay`, `Integer minIrrigationIntervalDays`, `Integer daysSinceReference`, todos `nullable = true, updatable = false`.

**Repositório JPA e adaptador:**
- `DailyWaterBalanceJpaRepository`: nova consulta JPQL
  ```
  SELECT MAX(b.balanceDate) FROM DailyWaterBalanceEntity b
   WHERE b.managementPlanId = :planId AND b.current = true
     AND b.appliedIrrigationMm > 0 AND b.balanceDate < :before
  ```
- `DailyWaterBalanceRepositoryAdapter`: implementa `findLastIrrigationDate` sobre ela.

**Mapeadores:**
- `ManagementPlanPersistenceMapper`: converte o TR nos dois sentidos (`new MinIrrigationInterval(entity.getMinIrrigationIntervalDays())`).
- `DailyWaterBalancePersistenceMapper.toEntity`: grava `cycleDay`, `minIrrigationIntervalDays` e `daysSinceReference` a partir de `inputs.cycleContext()`. Não grava `cycleDayTr`. Se o contexto for nulo, lança `IllegalStateException` (balanço legado nunca é reinserido).
- `DailyWaterBalancePersistenceMapper.toDomain`: se `entity.getCycleDay() != null`, monta o `CycleContext`; senão deixa `cycleContext = null` e ignora `cycle_day_tr` `[PENDENTE: PA-07]`. O indicador `firstDayOfFirstPlan` continua reconstruído pelo motivo `FIRST_DAY_OF_FIRST_CYCLE`, e `previousAfdFinal` continua sendo a AFDi. Ambos seguem válidos porque o motivo novo só existe fora do primeiro dia do primeiro plano. Atualizar o Javadoc da classe.

#### 4. API, DTOs e OpenAPI

- `ManagementPlanRequest`: novo `BigDecimal minIrrigationIntervalDays`, `@Schema(description = "Intervalo mínimo de rega (TR) em dias, inteiro de 1 a 10 (obrigatório)", example = "4", minimum = "1", maximum = "10")`. Atualizar o Javadoc ("na atualização, mudam F, taxa, TR e `endDate`"). Sem anotações Bean Validation, no padrão atual.
- `ManagementPlanResponse`: novo `int minIrrigationIntervalDays`. O `ManagementPlanDtoMapper` (MapStruct, `unmappedTargetPolicy = ERROR`) mapeia por nome, desde que o `ManagementPlanOutput` use o mesmo nome `minIrrigationIntervalDays`.
- `CalculateWaterBalanceRequest`: remove a documentação de `cycleDay` como campo do contrato. Mantém `Object cycleDay` com `@Schema(hidden = true)` apenas para detectar o envio `[DD-05]`. A descrição de `date` e a do `@Operation` de `/calculate` passam a dizer que o `cycleDay` é derivado do plano e que enviá-lo gera 400.
- `DailyWaterBalanceResponse`: `cycleDay` vira `Integer`, com descrição "Dia do ciclo derivado do plano (data − início do plano + 1); nulo em balanços anteriores à regra do intervalo", `nullable = true`. `InputsResponse` ganha `Integer minIrrigationIntervalDays` e `Integer daysSinceReference`, ambos `nullable = true` `[DD-01]`. O texto de `noRecommendationReason` lista os dois motivos. `methodologyVersion` ganha exemplo "2.0".
- `WaterBalanceDtoMapper`: ajuste do `toInput` (campo `cycleDay`) e do mapeamento da resposta.
- `GlobalExceptionHandler`: sem mudança. A violação de `cycleDay` sai do serviço como `ValidationFailedException`, que já vira 400 com `violations[]`.

#### 5. Documentação (fora do código)

Atualizar, depois da aprovação deste design: spec `irrigation-water-balance-module` (glossário, Requisitos 4, 7, 8.3, 9, 12.1 e 13, fluxo, DP-03, A-04, design e `tasks.md`), `README.md` (passo 4, exemplos de `cycleDay`, plano com `minIrrigationIntervalDays`, resposta com versão "2.0"), ADR-006 (versão da metodologia) e, se o usuário quiser, um ADR novo para a regra do intervalo.

## Testing Strategy

### Validation Approach

Duas fases: primeiro obter contraexemplos no código **não corrigido**, depois verificar a correção e a preservação. Os testes de propriedade usam jqwik 1.9.0, os de integração usam `@Tag("integration")` com Testcontainers, e a meta de cobertura de linha de 80% do JaCoCo continua valendo só para a tarefa `test`.

### Exploratory Bug Condition Checking

**Goal**: mostrar o defeito antes da correção e confirmar ou refutar as seis causas da seção "Hypothesized Root Cause".

**Test Plan**: como o código antigo não tem TR, os testes exploratórios usam a API antiga (enviando `cycleDay = 1, 2, 3...` no `WaterBalanceServiceHarness`) e afirmam os valores **esperados** do anexo. Rodam sobre o código atual e devem falhar. Depois de corrigidos, são reescritos na API nova e passam a ser os testes de regressão. Um teste no calculador atual (`WaterBalanceCalculator`), com as entradas do cenário 3.1, bastaria para as causas 2 e 3.

**Test Cases**:
1. **3º dia com TR = 4** (cenário 3.1): afirma `irrigationRecommended = false` e motivo de intervalo (falha: recomenda com I = 8).
2. **2º dia do plano**: afirma I = 16 (falha: I = 8).
3. **Troca de plano** (cenário 3.3): afirma `cycleDay = 1` no início do plano B e referência reiniciada (falha: depende do valor enviado).
4. **`cycleDay` incompatível**: envia `cycleDay = 1` no 3º dia e afirma 400 (falha: aceita e grava).
5. **Reprocessamento com IR alterada** (cenário 3.4): afirma que o dia seguinte passa a bloquear (falha: reaproveita `old.cycleDay()` e recomenda).
6. **Valor limite de TR** (edge): TR = 1 e TR = 10 no plano (não compila ou falha no código atual, o que confirma a causa 1).

**Expected Counterexamples**:
- Recomendação em dias consecutivos, I igual a `AFDi − AFDf` no 2º dia, `cycleDay` aceito sem conferência.
- Possíveis causas: as seis hipóteses. Se o 3º dia já vier sem recomendação, a causa 3 está refutada e é preciso reanalisar.

### Fix Checking

**Goal**: para toda entrada em que a condição do defeito vale, o código corrigido produz o comportamento esperado.

**Pseudocode:**
```
FOR ALL X WHERE isBugCondition(X) DO
  r ← calculate'(X)
  ASSERT r.cycleDay = X.data − X.plano.inicio + 1
  ASSERT (r.cycleDay = 1 AND r.I = AFDi − AFDf) OR (r.cycleDay >= 2 AND r.I = CAD×F − AFDf)
  ASSERT r.recommended = (r.I > 0 AND NOT primeiroDiaDoPrimeiroPlano AND r.daysSinceReference >= TR)
  ASSERT (r.I > 0 AND NOT primeiroDiaDoPrimeiroPlano AND r.daysSinceReference < TR)
         IMPLIES (r.reason = MIN_IRRIGATION_INTERVAL_NOT_REACHED AND r.operatingTime = 0)
  ASSERT primeiroDiaDoPrimeiroPlano IMPLIES r.reason = FIRST_DAY_OF_FIRST_CYCLE
  ASSERT r.methodologyVersion = "2.0"
END FOR
```

### Preservation Checking

**Goal**: para toda entrada em que a condição do defeito não vale, o resultado é o mesmo.

**Pseudocode:**
```
FOR ALL X WHERE NOT isBugCondition(X) DO
  ASSERT F(X) = F'(X)    // ETc, CAD, AFDi, AFDf, I do 1º dia, Operating_Time, ordem das validações
END FOR
```

**Testing Approach**: testes de propriedade, porque geram muitas combinações e pegam bordas (I zero, IR zero, planos de 1 dia). Como `F` deixa de existir depois da correção, o oráculo é um calculador de referência escrito no teste com as fórmulas antigas de ETc, CAD, AFDi, AFDf e Operating_Time (ver Property 5 e Property 6).

**Test Plan**: observar o comportamento no código atual e fixar em testes: primeiro dia do primeiro plano, `cycleDay = 1`, I ≤ 0, leitura de balanços, ordem de verificações, reprocessamento tudo-ou-nada.

**Test Cases**:
1. **Primeiro dia do primeiro plano**: AFDi = CAD × F, sem recomendação, motivo `FIRST_DAY_OF_FIRST_CYCLE`, I preservado, para qualquer TR.
2. **TR = 1**: recomenda sempre que I > 0 a partir do `cycleDay = 2`.
3. **Leitura de balanço legado** (V6): valores gravados, versão "1.0", `cycleDay` e TR nulos.
4. **Imutabilidade**: `UPDATE` e `DELETE` recusados depois da V7, e `is_current` true → false aceito.
5. **Ordem das verificações do cálculo**: 400, 404, 409, 422 na sequência atual.

### Unit Tests

- `MinIrrigationInterval`: aceita 1 a 10, rejeita 0, 11, negativos, fracionário (`2.5`) e valores enormes sem `ArithmeticException`; aceita `4.0`.
- `ManagementPlan`: TR obrigatório; `updateParameters` com TR; nada muda se alguma validação falhar.
- `CycleContext`: invariantes (`0 <= daysSinceReference <= cycleDay − 1`, nenhum nulo).
- `WaterBalanceInputs`: combinações de `firstDayOfFirstPlan`, `previousAfdFinal` e `cycleContext`.
- `WaterBalanceCalculator`: cenários 3.1 e 3.2 do anexo, dia limite, I = 0, I < 0, primeiro dia do primeiro plano com TR alto, `cycleDay = 1` de plano posterior.
- `WaterBalanceService.calculate`: `cycleDay` derivado; violação de `cycleDay` junto com `date` ausente; referência por irrigação; início de plano sem consulta; troca de plano.
- `WaterBalanceService.reprocess`: referência vinda da cadeia nova; IR alterada; TR atualizado do plano; abort tudo-ou-nada.
- `ManagementPlanService`: criar e atualizar com TR válido e inválido (violações acumuladas com as demais); atualização do TR com balanços gravados.
- Mapeadores: `ManagementPlanPersistenceMapper` e `DailyWaterBalancePersistenceMapper`, balanço novo e legado.

### Property-Based Tests

Novos testes de propriedade (jqwik), um por regra:

- **Fórmula de I** (Property 1): para qualquer entrada válida, `I` obedece ao ramo de `cycleDay`. Estende `WaterBalanceArbitraries` com `CycleContext` (TR de 1 a 10, `cycleDay` de 1 a 60, `daysSinceReference` de 0 a `cycleDay − 1`).
- **Regra de recomendação** (Property 1): `recommended = (I > 0) E (não é primeiro dia do primeiro plano) E (daysSinceReference >= TR)`, motivo e Operating_Time coerentes com a tabela de precedência.
- **Monotonia em TR** (Property 1): para as mesmas entradas, se TR1 < TR2 e o dia é recomendado com TR2, também é com TR1.
- **Derivação do `cycleDay` e da referência** (Properties 1 e 3): para qualquer sequência de IR diária e datas de início de plano, o `daysSinceReference` calculado pelo serviço é igual ao de um oráculo simples sobre a sequência de IR, e o `cycleDay` é `data − início + 1`.
- **Equivalência do reprocessamento** (Property 3): reprocessar sem mudar dados reproduz os mesmos valores do cálculo sequencial (adapta `ReprocessChainEquivalencePropertyTest`); reprocessar com IR alterada em um dia equivale a recalcular a cadeia do zero com a IR nova.
- **Validação do TR** (Property 2): aceito se e somente se for inteiro de 1 a 10 (inclui `RangeLimitsPropertyTest` do plano).
- **Continuidade e conservação** (Property 5): `AFDi(d+1) = AFDf(d)` e `AFDf = AFDi + (P + IR − ETc)` em cadeias com troca de plano (adapta `AfdContinuityPropertyTest` e `WaterBalanceConservationPropertyTest`).
- **Preservação com TR = 1** (Property 5): contra o oráculo com as fórmulas antigas, ETc, CAD, AFDi, AFDf e Operating_Time coincidem; `I` coincide em `cycleDay = 1`; a recomendação coincide nas entradas com I > 0 a partir do `cycleDay = 2`.
- **Round-trip de persistência** (Properties 1 e 4): `BalancePersistenceRoundTripPropertyTest` com `CycleContext`; balanço legado vira `cycleContext = null` e volta igual.

### Integration Tests

- **Migração V7** (`@Tag("integration")`): migrar até a V6 com um plano e balanços (inclusive uma revisão não corrente), aplicar a V7 e verificar: plano com TR = 1; balanço legado intacto (`cycle_day_tr` mantido, colunas novas nulas); `DEFAULT` removido (inserir plano sem TR falha); CHECK de 1 a 10 do plano e as CHECK novas do balanço (inclusive todas-ou-nenhuma e origem única); `UPDATE` de coluna nova e de `cycle_day_tr` recusado pelo trigger; `is_current` true → false aceito; `DELETE` recusado.
- **Ciclo da API** (`WaterBalanceCycleApiIntegrationTest`): cenários 3.1 e 3.2 ponta a ponta com plano de TR = 4, verificando `cycleDay`, `inputs.minIrrigationIntervalDays`, `inputs.daysSinceReference`, motivo e versão "2.0".
- **Troca de plano**: dois planos em sequência com TRs diferentes (cenário 3.3).
- **Reprocessamento**: IR alterada e TR do plano alterado entre o cálculo e o reprocessamento; dias anteriores à data inicial não mudam; revisões `n + 1`.
- **Legado pela API**: balanço V6 devolvido com `cycleDay` e TR nulos e versão "1.0"; reprocessá-lo gera revisão "2.0".
- **Erros** (`WaterBalanceErrorsApiIntegrationTest`): `cycleDay` no corpo gera 400 com violação no campo; TR inválido no plano gera 400 e o plano não muda; a ordem 400, 404, 409 e 422 não muda.
- **Concorrência** (`WaterBalanceConcurrencyIntegrationTest`): continua passando sem o `cycleDay` no corpo.

### Testes existentes que mudam

| Arquivo (em `src/test/java/com/irrigation/`) | Mudança |
|---|---|
| `presentation/WaterBalanceCycleApiIntegrationTest` | Cenário A sem `cycleDay` no corpo, plano com TR, esperados com a fórmula nova, coluna `cycle_day`. |
| `presentation/WaterBalanceReprocessApiIntegrationTest` | Corpo de `calculate`, comparação de `cycle_day_tr` por `cycle_day`, ordem das revisões. |
| `presentation/WaterBalanceErrorsApiIntegrationTest` | O corpo com `cycleDay` agora gera 400; ajustar esperados e adicionar o caso de TR inválido no plano. |
| `presentation/controller/WaterBalanceControllerTest`, `ManagementPlanControllerTest`, `presentation/advice/GlobalExceptionHandlerWaterBalanceErrorsTest` | JSON de plano com TR; resposta com `cycleDay` anulável e campos novos em `inputs`. |
| `application/service/WaterBalanceServiceTest`, `WaterBalanceReprocessTest`, `WaterBalanceQueryServiceTest`, `WaterBalanceServiceHarness`, `WaterBalanceConcurrencyIntegrationTest`, `CompleteViolationCollectionPropertyTest`, `ReprocessChainEquivalencePropertyTest` | Sem `cycleDay` no input, plano com TR, esperados novos, `CycleDay` e `firstDayOfPlan` removidos ou renomeados. |
| `application/service/ManagementPlanServiceTest` | TR em criar e atualizar; violações acumuladas. |
| `application/waterbalance/PresentationPolicyPropertyTest`, `OperatingTimeConversionPropertyTest` | Construção de `WaterBalanceInputs` com `CycleContext`. |
| `domain/waterbalance/RecommendationRulePropertyTest`, `AfdContinuityPropertyTest`, `FirstDayAfdInitialPropertyTest`, `OperatingTimePropertyTest`, `EtcCadExactnessPropertyTest`, `WaterBalanceConservationPropertyTest`, `CalculatorDeterminismPropertyTest`, `WaterBalanceArbitraries`, `WaterBalanceScenariosTest`, `WaterBalanceEdgeCasesTest` | Novo construtor de `WaterBalanceInputs`; `RecommendationRulePropertyTest` e os cenários trocam a regra de recomendação e a fórmula de I; o `tr` ignorado em `AfdContinuityPropertyTest` deixa de existir. |
| `domain/model/ManagementPlanTest`, `WaterBalanceValueObjectsTest` | TR no plano; `CycleDay` sem o sentido de TR; `MinIrrigationInterval`. |
| `infrastructure/persistence/mapper/DailyWaterBalancePersistenceMapperTest`, `BalancePersistenceRoundTripPropertyTest`, `WaterBalanceInputsPersistenceMappersTest` | Colunas novas, balanço legado, ausência de escrita em `cycle_day_tr`. |
| `infrastructure/persistence/repository/DailyWaterBalancePersistenceIntegrationTest`, `infrastructure/persistence/DailyWaterBalanceMigrationIntegrationTest`, `ManagementPlanMigrationIntegrationTest`, `WaterBalanceMigrationIntegrationTest`, `WaterBalanceInputsPersistenceIntegrationTest` | Esquema após a V7, `TestData`, novo teste da migração V7 e da consulta `findLastIrrigationDate`. |
| `support/TestData`, `support/InMemoryDailyWaterBalanceRepository`, `support/InMemoryManagementPlanRepository` | `TestData` com TR e versão "2.0"; o repositório em memória implementa `findLastIrrigationDate`. |
