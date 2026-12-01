# Anexo: exemplos, impactos e pontos em aberto

Complementa o `bugfix.md` desta spec. Nenhum código foi alterado.

**Mapeamento de termos (corrigido pelo usuário).** DH (Déficit Hídrico) substitui o que hoje se chama I (Irrigação Ideal do dia), o resultado calculado. IR (Irrigação Real) passa a ser IM (Irrigação Manual), a entrada do usuário, com o mesmo comportamento. A versão anterior deste anexo dizia "IR vira DH", o que estava errado (ver seção 7).

## 1. Condição do defeito e propriedades

```pascal
FUNCTION isBugCondition(X)
  INPUT: X = (dia calculado, plano, histórico do plano)
  OUTPUT: boolean
  // F e F' divergem quando o dia está no plano e vale ao menos uma das condições abaixo
  RETURN X.cycleDay >= 2                                   // fórmula de DH muda (antes I)
      OR (X.DH_novo > 0 AND X.diasDesdeReferencia < X.TR)  // recomendação passa a ser bloqueada
      OR X.cycleDayInformadoPeloCliente                    // campo deixa de existir
      OR X.usaContratoIR                                   // tabela, endpoint, campo e pré-condição de IR passam a IM
      OR X.usaContratoI                                    // coluna, campo e classe de I passam a DH
END FUNCTION

// Fix Checking
FOR ALL X WHERE isBugCondition(X) DO
  r ← calculate'(X)
  ASSERT r.cycleDay = data − plano.início + 1
  ASSERT (r.cycleDay = 1 AND r.DH = AFDi − AFDf) OR (r.cycleDay >= 2 AND r.DH = CAD×F − AFDf)
  // referência = último dia RECOMENDADO do plano; sem ele, o primeiro dia do plano
  ASSERT r.recommended = (r.DH > 0 AND NOT primeiroDiaDoPrimeiroPlano AND diasDesdeReferencia >= TR)
  ASSERT NOT r.recommended AND r.DH > 0 AND NOT primeiroDiaDoPrimeiroPlano
         IMPLIES r.reason = MIN_IRRIGATION_INTERVAL_NOT_REACHED AND r.operatingTime = 0
  // AFDf = AFDi + (P + IM − ETc), com IM lido de manual_irrigation; IM não define a referência
  ASSERT r.AFDf = r.AFDi + (P + r.IM − r.ETc)
  // DH é sempre calculado: não há entrada de DH na API nem no banco
  // depois de uma recomendação em D, nenhuma recomendação antes de D + TR dentro do plano
END FOR

// Preservation Checking
FOR ALL X WHERE NOT isBugCondition(X) DO   // primeiro dia do plano com TR = 1, balanços já gravados
  ASSERT F(X) = F'(X)  // ETc, CAD, AFDi, AFDf, Operating_Time e ordem das validações
END FOR
```

## 2. Definições operacionais

| Termo | Definição adotada |
|---|---|
| Primeiro dia de rega | `cycleDay = 1`. A fórmula `DH = AFDi − AFDf` vale só nele. (confirmado) |
| Segundo dia de rega em diante | `cycleDay >= 2`. Vale `DH = CAD × F − AFDf`. (confirmado) |
| Dia recomendado | Dia cujo balanço corrente tem `irrigationRecommended = true`. |
| Dia de referência | Último dia recomendado anterior à data, no mesmo plano. Sem ele, o primeiro dia do plano. Conta como dia 0 do intervalo. |
| Dias desde a referência | `data − dia de referência`. |
| Bloqueio por frequência | `DH > 0` e `dias desde a referência < TR`, fora do primeiro dia do primeiro plano. |
| Dia limite | Dia em que `dias desde a referência = TR`. Já pode recomendar. |
| DH (Déficit Hídrico) | Resultado calculado do dia, com sinal. Nunca informado. Não tem tabela nem endpoint. |
| IM (Irrigação Manual) | Entrada do usuário, por área e data, de 0 a 1.000 mm com até 2 casas. Entra em AFDf. Zero conta como valor presente. |

**Regra de síntese:** DH > 0 recomenda (se respeitar o intervalo); IM > 0 não conta como irrigação para a referência do intervalo; só a recomendação conta. A recomendação do próprio dia não conta como referência para esse dia. Ela passa a ser referência para os dias seguintes. A segunda metade da regra (IM sem servir de referência) foi confirmada pelo usuário (PA-19).

### Tabela de termos antigo → novo (nomes confirmados pelo usuário, PA-12)

| Conceito | Termo antigo | Termo novo |
|---|---|---|
| Entrada do usuário | IR, Irrigação Real | IM, Irrigação Manual |
| Resultado calculado do dia | I, Irrigação Ideal | DH, Déficit Hídrico |
| Tabela da entrada | `applied_irrigation` | `manual_irrigation` |
| Coluna do valor da entrada (tabela e snapshot de `daily_water_balance`) | `applied_irrigation_mm` | `manual_irrigation_mm` |
| Coluna da data da entrada (DD-09, confirmada pelo usuário) | `irrigation_date` | `manual_irrigation_date` |
| Rota da entrada | `/api/v1/areas/{areaId}/applied-irrigation` | `/api/v1/areas/{areaId}/manual-irrigation` (POST upsert com data no corpo, GET `?from&to`) |
| Campo da API da entrada (inclusive em `inputs`) | `appliedIrrigationMm` | `manualIrrigationMm` |
| Classes da entrada | `AppliedIrrigationDepth`, `AppliedIrrigation`, `AppliedIrrigationService` | `ManualIrrigationDepth`, `ManualIrrigation`, `ManualIrrigationService` |
| Pré-condição de ausência da entrada | `APPLIED_IRRIGATION_MISSING`, "Irrigação Real ausente" | `MANUAL_IRRIGATION_MISSING`, "Não há Irrigação Manual da área na data ..." |
| Coluna do resultado em `daily_water_balance` | `ideal_irrigation_mm` | `water_deficit_mm` |
| Campo da API do resultado | `results.idealIrrigationMm` | `results.waterDeficitMm` |
| Campo do domínio do resultado | `WaterBalanceResult.idealIrrigation` | `WaterBalanceResult.waterDeficit` (e equivalentes em DTOs, entidade, mapeador e OpenAPI) |
| Tabela e endpoint de DH | (não existiam) | Não existem. DH é calculado. |

**Nomes retirados.** Os nomes da interpretação errada foram removidos das suposições: `daily_water_deficit`, `/water-deficit`, `WaterDeficitDepth`, `WaterDeficit`, `WaterDeficitService` e `WATER_DEFICIT_MISSING`. Nenhum deles designa a entrada do usuário.

**Colisões.** Nenhum nome de IM reutiliza `water_deficit`, e nenhum nome de DH reutiliza `manual_irrigation`. As duas colunas do snapshot em `daily_water_balance` (`manual_irrigation_mm` e `water_deficit_mm`) são distintas. O tradutor de violação de FK testa o trecho `manual_irrigation` no nome da constraint antes de `water_balance` (hoje faz isso com `applied_irrigation`). Por isso nenhuma constraint de `daily_water_balance` pode conter `manual_irrigation` no nome. As constraints atuais dessa tabela (V6) não contêm, e o teste do tradutor deve provar isso.

## 3. Exemplos numéricos

Dados comuns: CC = 30 %, PMP = 20 %, D = 1,00 g/cm³, Z = 400 mm, logo CAD = 0,01 × 10 × 1,00 × 400 = 40 mm. F = 0,50, logo CAD × F = 20 mm. KC = 1,0 e ETP = 8 mm por dia, logo ETc = 8 mm. P = 0. Sprinkler_Rate = 5 mm/h. O plano começa em 15/04/2026 e é o primeiro da área. Valores em mm. Os valores e resultados não mudaram em relação à versão anterior. Só os rótulos mudaram: a coluna do resultado agora é DH (antes I) e a entrada é IM (antes IR).

### 3.0 Critério verificável do usuário

Plano começando no dia 15, TR = 4, sem recomendação anterior: a primeira recomendação é a partir do dia 15 + 4 = 19. Regra: recomenda quando `data − referência >= TR`, com a referência contada como dia 0. O cenário 3.1 reproduz esse critério com datas reais.

### 3.1 Cenário com TR = 4 e IM = 0

| Dia | cycleDay | AFDi | AFDf | DH (nova fórmula) | Referência | Dias desde a referência | Recomendado | Motivo | Operating_Time |
|---|---|---|---|---|---|---|---|---|---|
| 15/04 | 1 | 20 | 12 | 8 (AFDi − AFDf) | 15/04 | 0 | não | `FIRST_DAY_OF_FIRST_CYCLE` | 0 |
| 16/04 | 2 | 12 | 4 | 16 (20 − 4) | 15/04 | 1 | não | `MIN_IRRIGATION_INTERVAL_NOT_REACHED` | 0 |
| 17/04 | 3 | 4 | −4 | 24 (20 − (−4)) | 15/04 | 2 | não | `MIN_IRRIGATION_INTERVAL_NOT_REACHED` | 0 |
| 18/04 | 4 | −4 | −12 | 32 | 15/04 | 3 | não | `MIN_IRRIGATION_INTERVAL_NOT_REACHED` | 0 |
| 19/04 | 5 | −12 | −20 | 40 | 15/04 | 4 | sim | nulo | 8,0000000000 h |
| 20/04 | 6 | −20 | −28 | 48 | 19/04 | 1 | não | `MIN_IRRIGATION_INTERVAL_NOT_REACHED` | 0 |
| 21/04 | 7 | −28 | −36 | 56 | 19/04 | 2 | não | `MIN_IRRIGATION_INTERVAL_NOT_REACHED` | 0 |
| 22/04 | 8 | −36 | −44 | 64 | 19/04 | 3 | não | `MIN_IRRIGATION_INTERVAL_NOT_REACHED` | 0 |
| 23/04 | 9 | −44 | −52 | 72 | 19/04 | 4 | sim | nulo | 14,4000000000 h |

A primeira recomendação cai em 19/04 (15 + 4), como pede o critério 3.0. Depois da recomendação de 19/04, a próxima só pode ocorrer a partir de 19 + 4 = 23/04. Na regra anterior (referência = último dia com irrigação informada > 0, a antiga IR, hoje IM), 20/04 recomendaria, porque o valor zero não criava referência. Pela fórmula antiga, o resultado de 16/04 (então chamado I, agora DH) seria 8 (AFDi − AFDf), e não 16.

### 3.2 Cenário com TR = 4 e IM = 40 em 19/04

Este cenário mostra que IM > 0 não conta como irrigação nem como referência: só a recomendação conta (regra de síntese, PA-19 confirmado pelo usuário). O IM continua entrando em AFDf = AFDi + (P + IM − ETc). Os valores são os mesmos do cenário anterior à renomeação.

| Dia | cycleDay | AFDi | AFDf | DH | Referência | Dias desde a referência | Recomendado | Motivo | Operating_Time |
|---|---|---|---|---|---|---|---|---|---|
| 19/04 | 5 | −12 | 20 (−12 + 40 − 8) | 0 (20 − 20) | 15/04 | 4 | não | nulo (DH ≤ 0) | 0 |
| 20/04 | 6 | 20 | 12 | 8 | 15/04 | 5 | sim | nulo | 1,6000000000 h |
| 21/04 | 7 | 12 | 4 | 16 | 20/04 | 1 | não | `MIN_IRRIGATION_INTERVAL_NOT_REACHED` | 0 |
| 22/04 | 8 | 4 | −4 | 24 | 20/04 | 2 | não | `MIN_IRRIGATION_INTERVAL_NOT_REACHED` | 0 |
| 23/04 | 9 | −4 | −12 | 32 | 20/04 | 3 | não | `MIN_IRRIGATION_INTERVAL_NOT_REACHED` | 0 |
| 24/04 | 10 | −12 | −20 | 40 | 20/04 | 4 | sim | nulo | 8,0000000000 h |

O IM de 19/04 não vira referência. A referência de 20/04 continua sendo 15/04 (dias = 5), e a recomendação de 20/04 passa a ser a referência dos dias seguintes.

### 3.3 Troca de plano

O plano A termina em 25/04 e o plano B começa em 26/04, com TR = 2. Em 26/04, `cycleDay = 1`, AFDi = AFDf de 25/04 (sem reaplicar CAD × F), `DH = AFDi − AFDf`, referência = 26/04, dias desde a referência = 0, logo não recomenda (motivo de intervalo se DH > 0). Em 27/04, `cycleDay = 2`, `DH = CAD × F − AFDf` (com CAD e F do plano B) e dias = 1, ainda bloqueado. Em 28/04 (dias = 2) já pode recomendar. Recomendações feitas no plano A não contam como referência (PA-05).

### 3.4 Reprocessamento em cascata

Parta do cenário 3.1 gravado e suponha que o IM de 19/04 seja corrigido de 0 para 40, como no cenário 3.2. Reprocessar a partir de 19/04:

1. 19/04 deixa de ser recomendado (DH = 0). A referência de 20/04 volta a ser 15/04.
2. 20/04 passa a recomendar (dias = 5). A referência de 21/04 a 24/04 passa a ser 20/04.
3. 23/04, que era recomendado na cadeia antiga, passa a ser bloqueado, e 24/04 passa a recomendar.

Cada dia depende da recomendação do dia anterior na nova cadeia, por isso o reprocessamento calcula os dias em ordem e usa as revisões novas, criadas na mesma operação, como fonte da referência. Os dias anteriores à data inicial (15/04 a 18/04) não mudam e fornecem a referência a partir das revisões correntes.

## 4. Decisões de contrato

### Confirmadas (DD-01 a DD-08)

| Id | Tema | Decisão |
|---|---|---|
| DD-01 | Campo no plano | `minIrrigationIntervalDays` (inteiro 1 a 10), obrigatório em `POST` e `PUT` (o PUT substitui o recurso), presente na resposta. Tipo de domínio novo para o TR, substituindo `CycleDay`. |
| DD-02 | Coluna no plano | `management_plans.min_irrigation_interval_days INTEGER NOT NULL`, `CHECK (... BETWEEN 1 AND 10)`. A migração V7 adiciona a coluna com valor 1 para linhas existentes e remove o `DEFAULT` em seguida, para a API ser quem informa o valor. |
| DD-03 | `cycleDay` no `/calculate` | Removido do contrato e do OpenAPI. Se vier no corpo, responde 400 (PA-04). |
| DD-04 | Coluna `cycle_day_tr` | A V7 passa a aceitar nulo (`DROP NOT NULL`) e deixa de ser escrita. Não se faz `UPDATE` nas linhas antigas, porque o trigger de imutabilidade da V6 o recusaria. |
| DD-05 | Colunas novas em `daily_water_balance` | `cycle_day INTEGER NULL CHECK (cycle_day >= 1)` e `min_irrigation_interval_days INTEGER NULL CHECK (... BETWEEN 1 AND 10)`. Linhas antigas ficam com nulo. Linhas novas e novas revisões sempre preenchem as duas. Resposta: `cycleDay` (nulo em balanços antigos) e `inputs.minIrrigationIntervalDays` (nulo em balanços antigos). Enum `NoRecommendationReason` ganha `MIN_IRRIGATION_INTERVAL_NOT_REACHED` (35 caracteres, cabe no VARCHAR(50) da V6). `METHODOLOGY_VERSION` passa de "1.0" para "2.0" (PA-06). |
| DD-06 | Origem do dia de referência | Balanços correntes do mesmo plano com `irrigation_recommended = true` (último antes da data), mais os recém-criados em memória durante o reprocessamento. Não usa a tabela do IM (`manual_irrigation`) nem o valor de DH. Exige uma consulta nova no repositório de balanços (ver seção 5). |
| DD-07 | Origem única de `cycle_day` | Constraint: `cycle_day` e `cycle_day_tr` não podem estar ambos nulos nem ambos preenchidos. Linhas V6 satisfazem a constraint sem `UPDATE`. |
| DD-08 | Migração da renomeação | A renomeação entra numa migração própria, V8, separada da V7. A V7 fica só com a regra do intervalo. Confirmada pelo usuário. O nome do arquivo e o conteúdo mudam com o mapeamento corrigido (ver a nota abaixo). |

**Efeito do mapeamento corrigido sobre a DD-08.** A decisão de separar a V8 da V7 não depende de nomes e continua. O que muda é o conteúdo da V8 e o nome sugerido do arquivo, de `V8__rename_applied_irrigation_to_water_deficit.sql` para `V8__rename_applied_irrigation_to_manual_irrigation_and_ideal_irrigation_to_water_deficit.sql` (ou outro, a decidir no design). A V8 passa a ter duas frentes de `RENAME`: (a) a tabela da entrada e as colunas da entrada, e (b) a coluna do resultado `ideal_irrigation_mm` → `water_deficit_mm` em `daily_water_balance`. Essa segunda frente é nova em relação à V8 anterior.

### Entradas do calculador (derivadas de DD-01 a DD-07)

`WaterBalanceInputs` troca `firstDayOfPlan` por: indicador de primeiro dia do primeiro plano, `cycleDay`, TR e dias desde a referência. O cálculo do dia de referência fica no serviço, e o calculador continua puro.

### Confirmadas pelo usuário (DD-09 e DD-10)

| Id | Decisão adotada (confirmada pelo usuário) | Efeito da alternativa |
|---|---|---|
| DD-09 | Na tabela `manual_irrigation`, a coluna `irrigation_date` vira `manual_irrigation_date` (campo JPA `manualIrrigationDate`). A API continua usando `date`. | Se `irrigation_date` for mantida: uma linha de `RENAME COLUMN` a menos e o nome atual segue, sem risco de colisão (a tabela se chama `manual_irrigation`, então `irrigation_date` já indica a irrigação manual). Perde-se só a simetria com `manual_irrigation_mm`. Se outro nome for escolhido (por exemplo `application_date`): afeta a restrição única `uq_..._area_date` e as consultas derivadas do Spring Data. |
| DD-10 | O `ForeignKeyViolationTranslator` troca o ramo `applied_irrigation` → "irrigações reais" por `manual_irrigation` → "irrigações manuais". A constraint `fk_applied_irrigation_area` vira `fk_manual_irrigation_area` na V8. | Se o tradutor não for ajustado: a exclusão de área com IM cairia no texto genérico "registros", e `ForeignKeyViolationTranslatorTest` perderia o caso. Se as constraints não forem renomeadas na V8: o ramo do tradutor teria de continuar testando `applied_irrigation`, mantendo o nome antigo no banco. |

## 5. Lista de impactos

**Domínio**
- `ManagementPlan`: campo TR, validação 1 a 10, `updateParameters` com TR.
- Novo value object do TR (`MinIrrigationInterval`) e remoção do uso de `CycleDay`.
- `WaterBalanceCalculator`: fórmula do resultado (agora DH), regra de bloqueio, precedência dos motivos, `METHODOLOGY_VERSION`, e a variável local `idealIrrigation` (hoje nas linhas 60 a 72) vira `waterDeficit`. O Javadoc e a mensagem de `requireNonNull` ("I não pode ser nula") passam a "DH não pode ser nulo".
- `WaterBalanceResult`: o componente `idealIrrigation` vira `waterDeficit` (record, com Javadoc "I = AFDi − AFDf" atualizado para a fórmula nova de DH).
- `WaterBalanceInputs`, `DailyWaterBalance`, `NoRecommendationReason` (o Javadoc do `FIRST_DAY_OF_FIRST_CYCLE` diz "independentemente do sinal de I" e passa a "de DH"; nenhum nome de constante muda, além da constante nova).
- `DailyWaterBalanceRepository`: consulta nova do último dia com `irrigationRecommended = true` entre os balanços correntes do plano, antes da data. Substitui a consulta de referência prevista sobre a tabela da entrada (`findLastIrrigationDate`), que deixa de ser usada pela regra.
- Renomeação IR para IM: `AppliedIrrigation` vira `ManualIrrigation`, `AppliedIrrigationDepth` vira `ManualIrrigationDepth`, e o repositório e a pré-condição acompanham (PA-12, confirmado pelo usuário). O vínculo entre balanço e plano (pelo intervalo de datas do plano ou por coluna) é decisão de design.
- `PreconditionsNotMetException.Code`: `APPLIED_IRRIGATION_MISSING` vira `MANUAL_IRRIGATION_MISSING`.

**Serviço**
- `WaterBalanceService.calculate`: deixa de validar `cycleDay`, deriva o `cycleDay` do plano, obtém a referência pela consulta de balanços e calcula dias desde a referência. A mensagem "Não há Irrigação Real da área na data ..." passa a "Não há Irrigação Manual da área na data ...".
- `WaterBalanceService.reprocess`: deixa de usar `old.cycleDay()`. Precisa recalcular a cadeia em ordem cronológica e manter em memória a referência corrente, porque uma recomendação nova ou removida muda a referência dos dias seguintes (cenário 3.4). Para o primeiro dia reprocessado, a referência vem das revisões correntes anteriores. Para os demais, vem das revisões novas da mesma operação.
- `ManagementPlanService.create` e `update`, `ManagementPlanInput` e `ManagementPlanOutput`.
- `CalculateWaterBalanceInput` e `WaterBalanceOutput`. Este último troca `idealIrrigationMm` por `waterDeficitMm` (DH) e `appliedIrrigationMm` por `manualIrrigationMm` (IM).
- `AppliedIrrigationService` vira `ManualIrrigationService` (só renomeação e ajuste de nomes; a regra de negócio não muda), junto com `AppliedIrrigationInput` e `AppliedIrrigationOutput` (DTOs de aplicação), que viram `ManualIrrigationInput` e `ManualIrrigationOutput`.

**Persistência**
- Migração `V7__management_plan_min_irrigation_interval.sql` (colunas, CHECKs, relaxamento de `cycle_day_tr`). Avaliar índice parcial em `daily_water_balance` (`is_current` e `irrigation_recommended`) para a consulta nova.
- `ManagementPlanEntity`, `DailyWaterBalanceEntity`, `DailyWaterBalancePersistenceMapper` e o mapeador do plano.
- Migração da renomeação (V8, DD-08), com duas frentes (PA-14 e PA-15, confirmados pelo usuário):
  - Entrada IM: `ALTER TABLE applied_irrigation RENAME TO manual_irrigation`, `RENAME COLUMN applied_irrigation_mm TO manual_irrigation_mm`, `RENAME COLUMN irrigation_date TO manual_irrigation_date` (DD-09), e renomeação das constraints, do índice e do trigger que levem o nome antigo (`applied_irrigation_pkey`, `fk_applied_irrigation_area`, `uq_applied_irrigation_area_date`, `chk_applied_irrigation_mm`, `trg_applied_irrigation_updated_at`).
  - Snapshot em `daily_water_balance`: `RENAME COLUMN applied_irrigation_mm TO manual_irrigation_mm` e `RENAME COLUMN ideal_irrigation_mm TO water_deficit_mm`.
  - Nenhum `UPDATE` de linha.
- **Colunas de DH que já existem no código atual:** `ideal_irrigation_mm` (V6, `NUMERIC NOT NULL`, sem CHECK de sinal) é a coluna do resultado. Está mapeada em `DailyWaterBalanceEntity` (campo `idealIrrigationMm`, `@Column(name = "ideal_irrigation_mm", updatable = false)`, getter e setter) e no `DailyWaterBalancePersistenceMapper`. Na V8 vira `water_deficit_mm`, e entidade e mapeador acompanham. Como o `ddl-auto = validate` falha a partida se o nome da coluna da entidade não existir no banco, a V8 e o código precisam entrar no mesmo release.
- Entidade e repositório JPA da tabela renomeada, e o mapeador de persistência (`AppliedIrrigationJpaRepository` com o `upsert` nativo `INSERT INTO applied_irrigation (id, area_id, irrigation_date, applied_irrigation_mm) ... ON CONFLICT (area_id, irrigation_date)`, que precisa citar os nomes novos).
- `ForeignKeyViolationTranslator.referenceType`: ramo `applied_irrigation` → "irrigações reais" vira `manual_irrigation` → "irrigações manuais" (DD-10).
- Teste de migração (`MigrationIntegrationTest`) para V7 e V8 sobre dados da V6, incluindo plano e balanço antigos, registros da entrada preservados após o rename e valores de `ideal_irrigation_mm` preservados em `water_deficit_mm`, e o trigger de imutabilidade da V6 ainda recusando `UPDATE` e `DELETE` em `daily_water_balance`.

**API e OpenAPI**
- `ManagementPlanRequest` e `ManagementPlanResponse`, `ManagementPlanDtoMapper`.
- `CalculateWaterBalanceRequest` (sem `cycleDay`), `DailyWaterBalanceResponse` e os exemplos do OpenAPI. A resposta troca `results.idealIrrigationMm` por `results.waterDeficitMm` e `inputs.appliedIrrigationMm` por `inputs.manualIrrigationMm`. O `@Schema(description = "Irrigação ideal I (resultado) em mm")` passa a "Déficit hídrico DH (resultado) em mm".
- `GlobalExceptionHandler` só se a rejeição de `cycleDay` exigir tratamento próprio.
- Controlador, request e response do endpoint da entrada, que viram `/manual-irrigation` com `manualIrrigationMm`; mapeador MapStruct e exemplos do OpenAPI. O endpoint antigo sai ou fica depreciado conforme o PA-13.
- Quebra de contrato dos campos de resposta: clientes que leem `results.idealIrrigationMm` e `inputs.appliedIrrigationMm` passam a receber `results.waterDeficitMm` e `inputs.manualIrrigationMm` (PA-13, confirmado pelo usuário).

**Testes existentes que mudam**
- `WaterBalanceCycleApiIntegrationTest`: o Cenário A usa `cycleDay` no corpo e esperados da fórmula antiga. Precisa de plano com TR, novos esperados, coluna `cycle_day`, e leitura de `ideal_irrigation_mm` (linhas 87, 173, 178), `results.idealIrrigationMm` (linhas 192 e 205) trocadas por `water_deficit_mm` e `results.waterDeficitMm`.
- `WaterBalanceReprocessApiIntegrationTest`: o corpo de `calculate`, a comparação de `cycle_day_tr`, a ordem das revisões e a cascata do cenário 3.4; leituras de `results.idealIrrigationMm` (linhas 77, 83, 87) e `ideal_irrigation_mm` (linhas 92 e 162) trocadas por `waterDeficitMm` e `water_deficit_mm`.
- `WaterBalanceErrorsApiIntegrationTest`: corpo com `cycleDay`, que agora gera 400; código `APPLIED_IRRIGATION_MISSING` e tabela `applied_irrigation` trocados por `MANUAL_IRRIGATION_MISSING` e `manual_irrigation`.
- `WaterBalanceControllerTest` (`calculateKeepsIdealIrrigationAndAppliedIrrigationDistinct` e `$.results.idealIrrigationMm`), `DailyWaterBalanceResponse` Javadoc, `GlobalExceptionHandlerWaterBalanceErrorsTest`, `WaterBalanceServiceTest`, `PreconditionsAggregationPropertyTest` e `WaterBalanceInputsPersistenceIntegrationTest`: nomes e códigos trocados, sem mudar valores.
- `TestData`: a constante `SCENARIO_A_IDEAL_IRRIGATION` (e o uso de `CycleDay` e da versão "1.0") passa a `SCENARIO_A_WATER_DEFICIT` com os valores recalculados da nova fórmula.
- Testes de propriedade do calculador: `RecommendationRulePropertyTest`, `AfdContinuityPropertyTest` (o `tr` ignorado deixa de existir), `FirstDayAfdInitialPropertyTest`, `OperatingTimePropertyTest`, `EtcCadExactnessPropertyTest`, `WaterBalanceConservationPropertyTest`, `CalculatorDeterminismPropertyTest`, `PresentationPolicyPropertyTest`, `WaterBalanceScenariosTest`, `WaterBalanceEdgeCasesTest`.
- `DailyWaterBalancePersistenceMapperTest` e `DailyWaterBalancePersistenceIntegrationTest` (uso de `CycleDay` e da versão "1.0", e a verificação de nomes de FK que hoje exclui `applied_irrigation`).
- `ManagementPlanServiceTest`, `RangeLimitsPropertyTest` (cenários de plano) e os testes de API de plano que montam JSON sem TR.
- Testes que mencionam a entrada (serviço, controlador, repositório, mapeadores, propriedades da fórmula de AFDf, pré-condições e a API da entrada) mudam de nome e de rota, sem mudar valores esperados. As buscas `AppliedIrrigation`, `applied_irrigation`, `applied-irrigation`, `appliedIrrigationMm`, `idealIrrigation`, `ideal_irrigation` e `idealIrrigationMm` definem a lista exata no design.
- Novos: propriedade para a regra de bloqueio (TR de 1 a 10) com a referência no último dia recomendado, cenários 3.0, 3.1 e 3.2, troca de plano, reprocessamento em cascata, legado (balanço V6 legível com `cycleDay` nulo e valores de I e IR devolvidos como DH e IM).

**Documentação**
- Spec `irrigation-water-balance-module`: Glossário (TR; IR vira IM; I vira DH), Requisitos 4, 7 (itens 1 e 4), 8.3, 9 (itens 1, 2 e 6), 12.1 e 13, a tabela de colunas (`ideal_irrigation_mm`, `applied_irrigation_mm`), DTOs (`idealIrrigationMm`, `appliedIrrigationMm`), fluxo Mermaid, DP-03 (resolvido: TR é parâmetro do plano, de 1 a 10), A-04 (substituída por esta spec), design (`CycleDay`, DTOs, diagrama de sequência, enum) e `tasks.md` (por exemplo a tarefa 19.1, que cita `idealIrrigationMm` e `appliedIrrigationMm`).
- `README.md`: passo 4, exemplos de `cycleDay`, resposta com versão "1.0", plano com `minIrrigationIntervalDays`, a descrição do módulo ("irrigação ideal I", linha 129), o exemplo de resposta com `results.idealIrrigationMm` (linha 219) e o texto "I = 5,00 mm" do exemplo de 02/04 (linha 230), e a troca do endpoint e do campo da entrada por `manual-irrigation` e `manualIrrigationMm`. A seção de primeiro dia também menciona "mesmo que I seja positivo" (linha 146).
- ADR-006 (versão da metodologia, e menções a Irrigação Real e a I) e, se o usuário quiser, um ADR novo para a regra de intervalo mínimo e para a renomeação IR para IM e I para DH.
- **`design.md` e `tasks.md` desta spec estão desatualizados.** Foram escritos com o mapeamento errado (IR vira DH, `daily_water_deficit`, `/water-deficit`, `WaterDeficit*`, `WATER_DEFICIT_MISSING`, `deficit_date`) e antes da correção. Precisam ser reescritos na etapa de design e de tarefas, em particular a V8, o grupo de tarefas da renomeação (Fase 9) e os testes que citam esses nomes. Esta atualização cobriu só `bugfix.md` e este anexo.

**Rastreamento próprio:** a renomeação (IR para IM e I para DH) atravessa domínio, serviço, persistência, API, testes, README, ADRs e a spec do módulo. Fica nesta mesma spec, mas deve ter um grupo de tarefas separado no `tasks.md` (renomeação mecânica, sem mudança de valores), para poder ser revisada e testada isoladamente da regra de intervalo.

## 6. Pontos em aberto e suposições

### Confirmados

| Id | Ponto | Decisão | Status |
|---|---|---|---|
| PA-01 | Referência da contagem do intervalo. | Último dia recomendado do plano; sem ele, o primeiro dia do plano (dia 0). Recomenda quando `data − referência >= TR`. Exemplo do usuário: plano em 15, TR = 4, primeira recomendação em 19. | Confirmado |
| PA-02 | Significado de "primeiro dia de rega" e "segundo dia". | Primeiro = `cycleDay = 1`; a fórmula nova vale de `cycleDay >= 2`. | Confirmado |
| PA-03 | Planos existentes sem TR. | Migrar com TR = 1. | Confirmado |
| PA-04 | `cycleDay` no corpo de `/calculate`. | Rejeitar com 400. | Confirmado |
| PA-05 | Troca de plano. | `cycleDay` reinicia em 1. AFDi = AFDf do dia anterior. A referência reinicia no primeiro dia do novo plano, com o TR do novo plano. O primeiro dia de qualquer plano não recomenda. | Confirmado |
| PA-06 | Versão da metodologia. | "2.0". | Confirmado |
| PA-07 | Leitura de balanços antigos. | `cycleDay` e TR nulos; o valor antigo de `cycle_day_tr` não é exposto. | Confirmado |
| PA-08 | Nome do campo na API. | `minIrrigationIntervalDays`. | Confirmado |
| PA-09 | Edição do TR com balanços gravados. | Permitida; vale só para cálculos e reprocessamentos futuros. | Confirmado |
| PA-10 | Mapeamento dos termos. | Corrigido pelo usuário: DH substitui I (resultado calculado, fórmulas inalteradas em conceito); IR passa a ser IM (entrada manual, mesmo comportamento). Esta linha substitui a versão errada "IR vira DH". A parte sobre IM como referência do intervalo está no PA-19. | Confirmado (instrução direta do usuário) |
| PA-11 | Lacuna de dias entre planos. | Sem mudança: o cálculo continua exigindo todos os dias anteriores calculados a partir do primeiro plano. | Confirmado |

### Confirmados pelo usuário com os nomes corrigidos (PA-12 a PA-19)

Cada ponto abaixo perdeu a confirmação anterior, dada sobre nomes da interpretação errada, e foi confirmado de novo pelo usuário com os nomes corrigidos. Para cada um está a decisão adotada e o efeito da alternativa.

| Id | Ponto | Decisão adotada (confirmada pelo usuário) | Efeito da alternativa | Status |
|---|---|---|---|---|
| PA-12 | Nomes novos (substituem o PA-12 anterior). | IM: tabela `manual_irrigation`; coluna `manual_irrigation_mm` (na tabela e no snapshot de `daily_water_balance`); rota `/api/v1/areas/{areaId}/manual-irrigation` (POST upsert com data no corpo, GET `?from&to`); campo `manualIrrigationMm`; `ManualIrrigationDepth`, `ManualIrrigation`, `ManualIrrigationService`; código `MANUAL_IRRIGATION_MISSING`; mensagem "Não há Irrigação Manual da área na data ...". DH: coluna `water_deficit_mm` em `daily_water_balance`; campo `results.waterDeficitMm`; `WaterBalanceResult.waterDeficit`. Sem tabela nem endpoint de DH. | Outros nomes mudam só rótulos e rotas, sem efeito de regra. O único risco é colisão: nenhum nome de IM pode conter `water_deficit`, e nenhum de DH pode conter `manual_irrigation` (por causa do tradutor de FK e da leitura do código). | Confirmado pelo usuário |
| PA-13 | Destino do endpoint antigo `/applied-irrigation` (e do contrato antigo de resposta). | Removido junto com a mudança, sem período de convivência. O mesmo vale para `results.idealIrrigationMm` e `inputs.appliedIrrigationMm`, que somem da resposta. | Alternativa descartada pelo usuário (depreciar por um tempo): o controlador antigo continua e delega a `ManualIrrigationService`, com cabeçalho de depreciação no OpenAPI e remoção em versão posterior, e a resposta do balanço poderia devolver os dois nomes por um tempo; aumenta o código mantido e exige decidir se o campo antigo `appliedIrrigationMm` também continua aceito. Se for removido: clientes atuais recebem 404 na rota antiga e deixam de encontrar os campos antigos, o que é uma quebra de contrato. | Confirmado pelo usuário |
| PA-14 | Migração dos dados da tabela antiga. | A V8 renomeia a tabela e as colunas com `RENAME`, sem `UPDATE`, e preserva os registros. | Alternativa descartada pelo usuário (criar tabela nova e descartar a antiga): os valores já informados deixam de existir, e balanços recalculados passariam a exigir que o IM seja informado de novo (pré-condição `MANUAL_IRRIGATION_MISSING`, 422). | Confirmado pelo usuário |
| PA-15 | Renome das duas colunas de snapshot de `daily_water_balance` (`applied_irrigation_mm` → `manual_irrigation_mm` e `ideal_irrigation_mm` → `water_deficit_mm`). | As duas colunas são renomeadas com `RENAME COLUMN`, que não altera linhas. O trigger de imutabilidade da V6 compara `to_jsonb(OLD)` e `to_jsonb(NEW)`; um `RENAME` não é `UPDATE` e não o dispara, e depois dele OLD e NEW usam a chave nova. A função do trigger não cita colunas pelo nome (a verificar no código da V6, no design). | Se os históricos preservarem os nomes antigos: `daily_water_balance` mantém `applied_irrigation_mm` e `ideal_irrigation_mm`, o mapeamento JPA liga `manualIrrigationMm` e `waterDeficitMm` a essas colunas, e a API devolve os campos novos para todos; evita tocar na tabela imutável, mas deixa o nome do banco defasado em relação ao domínio. A escolha pode ser diferente para cada coluna. | Confirmado pelo usuário |
| PA-16 | Origem e semântica do IM. | Continua entrada manual por área e data, com o mesmo comportamento da IR; entra em `AFDf = AFDi + (P + IM − ETc)` sem limitar nem truncar. | Se o sistema passar a calcular o IM ou a limitá-lo (por exemplo à CAD): exige uma regra agronômica não informada (Item em Aberto 1 do projeto), o que não será inventado. | Confirmado pelo usuário |
| PA-17 | Faixa e pré-condição do IM. | Faixa de 0 a 1.000 mm, escala de até 2 casas, zero conta como valor presente, upsert por área e data; código `MANUAL_IRRIGATION_MISSING` para ausência. | Se outra faixa: exige CHECK novo no banco e nova validação. Se zero passasse a valer como ausente: dias sem IM exigiriam registro explícito de outro modo, e os exemplos 3.1 e 3.2 (IM = 0) deixariam de calcular. Não é adotado. | Confirmado pelo usuário |
| PA-18 | Impactos e escopo da renomeação. | Respostas, OpenAPI, testes, README, ADRs e a spec `irrigation-water-balance-module` mudam de nome conforme a seção 5. A renomeação tem grupo de tarefas próprio, na mesma spec. | Separar em outra spec isolaria a renomeação, mas duplicaria a migração e obrigaria a coordenar a ordem de entrega. Não adotado. | Confirmado pelo usuário |
| PA-19 | **IM como referência do intervalo (novo).** | A referência continua sendo **só o último dia recomendado do plano** (ou o primeiro dia do plano). **IM > 0 não conta como irrigação para a referência do intervalo.** Regra de síntese: DH > 0 recomenda (se respeitar o intervalo); IM > 0 não conta; só a recomendação conta. O PA-10 anterior foi dado para a IR, quando ela tinha outro nome e outro papel; como o IM é a aplicação manual do usuário, pede-se confirmação explícita. | Se IM > 0 passasse a valer como referência: um dia com aplicação manual reiniciaria a contagem do intervalo. No cenário 3.2, IM = 40 em 19/04 tornaria 19/04 a referência, e a primeira recomendação cairia em 23/04 (19 + 4), e não em 20/04. A consulta de referência teria de unir `manual_irrigation` com `daily_water_balance`, e o reprocessamento teria de tratar a mudança de IM como mudança de referência. | Confirmado pelo usuário |

DD-09 e DD-10 (seção 4) também foram confirmadas pelo usuário.

### Observação sobre balanços legados

Balanços gravados antes desta mudança mantêm o `irrigationRecommended` calculado pela regra antiga e os valores de I e IR gravados nas colunas antigas (renomeadas conforme o PA-15, confirmado pelo usuário). Se um reprocessamento começar depois deles dentro do mesmo plano, o `irrigationRecommended` gravado serve de referência para a nova cadeia. Não é um novo ponto em aberto, mas o design deve registrar o comportamento e testá-lo.

Nenhuma fórmula agronômica além das informadas foi criada. A renomeação não mudou fórmula nem valores dos exemplos.

## 7. O que mudou em relação à versão anterior e onde a interpretação errada foi desfeita

**Mudou no `bugfix.md`:**
- Introdução: item 4 antes dizia "IR passa a ser DH". Agora são dois itens: "I passa a DH" (4) e "IR passa a IM" (5). Termos reescritos (DH e IM separados), com a regra de síntese e a frase que registra a correção. A lista de pontos confirmados e pendentes foi refeita.
- 1.8 (antes dizia que o valor informado era tratado como IR e devia ser DH): agora diz que o valor é tratado como IR e deve ser IM. Cláusula 1.9 nova: o resultado tratado como I deve ser DH.
- 1.4, 1.5 e 1.7: I vira DH quando se refere ao resultado.
- 2.5 (fórmulas): DH no lugar de I; AFDf usa IM (antes DH). DH nunca é informado.
- 2.6, 2.7 e 2.8: I vira DH.
- 2.12: balanços antigos devolvem I e IR como DH e IM.
- 2.13 (referência): IM não é consultado e não conta; antes dizia que DH não contava. A regra depende do PA-19.
- 2.14 (antes definia tabela `daily_water_deficit`, `/water-deficit`, `waterDeficitMm`, `WATER_DEFICIT_MISSING` para a entrada): agora define `manual_irrigation`, `/manual-irrigation`, `manualIrrigationMm` e `MANUAL_IRRIGATION_MISSING`. Cláusula 2.15 nova: DH como resultado (`water_deficit_mm`, `results.waterDeficitMm`, `WaterBalanceResult.waterDeficit`), sem tabela nem endpoint.
- 3.1, 3.2 e 3.9: fórmulas com IM e DH. 3.8 e 3.10 (antes confirmavam DH como entrada manual): agora tratam do IM e ficam pendentes. 3.11 nova: valores antigos preservados sob os nomes novos.

**Mudou neste anexo:**
- Condição do defeito: variáveis `DH` e `IM`; novo ramo `usaContratoI`; asserção "AFDf usa IM".
- Definições e glossário: linhas de DH e IM; regra de síntese; tabela antigo → novo refeita (antes `IR → DH`).
- Exemplos: rótulos trocados (coluna I → DH; IR/DH = 0 ou 40 → IM = 0 ou 40). Valores e resultados iguais.
- Impactos: acrescentados `ideal_irrigation_mm`, `idealIrrigationMm`, `WaterBalanceResult.idealIrrigation`, `NoRecommendationReason`, testes e README (seção 5).
- Pontos em aberto: PA-12 a PA-18 reabertos como pendentes, PA-19 novo, DD-09 e DD-10 reabertos; PA-10 reescrito; DD-08 mantido e ajustado.

**Trechos em que a interpretação errada (IR → DH) foi desfeita:**
1. `bugfix.md`, Introdução, itens 4 e 5 e glossário de termos.
2. `bugfix.md`, cláusulas 1.8, 2.13, 2.14, 3.1, 3.8 e 3.10.
3. Anexo, seção 1 (condição do defeito: `usaContratoIR` passa a IM, `usaContratoI` novo).
4. Anexo, seção 2: tabela antigo → novo, texto sobre PA-10 e nomes retirados.
5. Anexo, seção 3: cenários 3.2 e 3.4 (rótulos).
6. Anexo, seção 4: antiga linha "Renomeação IR para DH" e "Origem do dia de referência" (que citava `daily_water_deficit`).
7. Anexo, seção 5: itens "Renomeação IR para DH", `WaterDeficitService`, `WATER_DEFICIT_MISSING`, `inputs.waterDeficitMm`, `/water-deficit`.
8. Anexo, seção 6: PA-10 e PA-12 a PA-18.
9. `design.md` e `tasks.md` desta spec continuam com a interpretação errada e precisam ser reescritos (seção 5, Documentação).

Em 01/12/2026, todos os pontos estão confirmados e a spec foi encerrada com a aprovação do usuário.
