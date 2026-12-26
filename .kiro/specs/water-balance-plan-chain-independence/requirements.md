# Requisitos: cadeia independente por plano e plano ativo por flag (water-balance-plan-chain-independence)

## Introdução

Duas mudanças no módulo de balanço hídrico e no plano de manejo.

1. **Cadeia independente por plano.** Hoje o primeiro dia de um plano novo herda a AFDf do dia anterior (do plano anterior), e o cálculo exige balanços sem lacuna desde o início do **primeiro plano da área**. Na prática, criar um plano novo obriga a calcular todos os dias intermediários. A regra nova torna cada plano uma cadeia isolada. Isso muda a metodologia (versão "5.0").
2. **Plano ativo por flag.** Hoje o plano ativo é o que tem `endDate` nula, e os períodos não podem se sobrepor. Na regra nova, o plano tem `startDate`, `endDate` (ambas obrigatórias) e a flag `active`. Só a flag define se o plano está ativo, e a área tem no máximo um plano ativo.

### Evidência do comportamento atual (verificada no código em 2026)

- `WaterBalanceService.firstPlanStart` devolve o início do plano mais antigo da área. Só esse dia recebe `firstDayOfFirstPlan = true` (AFDi = CAD × F).
- Nos demais dias, inclusive o primeiro de um plano novo, AFDi = AFDf do dia anterior.
- `balances.firstMissingDate(areaId, firstPlanStart, previousDay)` recusa o cálculo (422) se faltar balanço em qualquer dia desde o início do primeiro plano.
- `reprocess` usa a mesma lógica e resolve o plano pela data.
- `ManagementPlanService` exige períodos sem sobreposição e define "ativo" como `endDate == null`.

## Glossário

- **Cadeia do plano:** sequência de balanços de um plano, do `startDate` do plano até o dia calculado.
- **Plano ativo:** plano com `active = true`. No máximo um por área.

## Requisitos

### Requisito 1: Cada plano é uma cadeia independente

**História de usuário:** como agrônomo, quero criar um plano novo sem calcular os dias do plano anterior, para que o plano novo comece do zero.

1. No primeiro dia de qualquer plano (`data = startDate` do plano), AFDi = CAD × F do plano, sem usar nenhum balanço do plano anterior.
2. Nos demais dias do plano, AFDi = AFDf corrente do dia anterior, como hoje, sem arredondamento.
3. A verificação de lacunas vai do `startDate` do plano ao dia anterior à data calculada. Balanços de datas anteriores ao `startDate` do plano não são lidos nem exigidos.
4. A mensagem 422 de lacuna cita o início do **plano** (e não o início do primeiro plano).
5. `cycleDay = data − startDate do plano + 1`, `LA` do dia anterior zerado no `cycleDay = 1` e e `cycleDay = 1` no primeiro dia do plano. Esses itens já valem hoje e ficam como estão. (A "referência do TR" e o bloqueio de primeiro dia não existem no cálculo vigente.)
6. O primeiro dia de qualquer plano usa a fórmula do `cycleDay = 1`: `DH = AFDi − AFDf`.
7. Os valores continuam gravados sem arredondamento.

### Requisito 2: (removido)

O bloqueio de primeiro dia (FIRST_DAY_OF_FIRST_CYCLE) não existe no cálculo vigente: a recomendação usa só TR e DH, e 
oRecommendationReason é sempre nulo. Removido por decisão do usuário. O primeiro dia de qualquer plano segue a regra de recomendação de hoje (DH contra os limiares do TR). A numeração dos demais requisitos foi mantida.

### Requisito 3: Reprocessamento

1. O reprocessamento usa o plano gravado em cada balanço (`plan_id`), e não o plano ativo da data, para que o histórico de planos inativos continue reprocessável.
2. O reprocessamento aplica as regras 1.1 a 1.7. Em cada dia, o plano de referência é o do balanço substituído.
3. Nenhuma outra regra do reprocessamento muda (tudo-ou-nada, revisão n+1, bloqueio da área, LA já gravado).

### Requisito 4: Plano ativo por flag

1. O plano passa a ter o campo booleano `active`, obrigatório no `POST /api/v1/areas/{areaId}/management-plans` e no `PUT .../{planId}`. Sem ele, 400 com `violations[]`, sem valor padrão.
2. `endDate` passa a ser **obrigatória** no POST e no PUT. Sem ela, 400.
3. A validação de período é só `endDate >= startDate`. Períodos de planos da mesma área podem se sobrepor. O 422 de sobreposição (A-02) é removido.
4. Uma área tem no máximo um plano ativo. Criar ou atualizar um plano com `active = true` quando outro plano da área já está ativo é recusado com 422, sem desativar o outro automaticamente.
5. Atualizar o próprio plano ativo mantendo `active = true` é permitido.
6. `active` é independente das datas: um plano ativo pode ter `endDate` no passado, e um plano inativo pode cobrir a data de hoje.
7. O banco garante a unicidade com um índice único parcial por área (`WHERE active`). Uma violação desse índice é traduzida para o mesmo 422 (concorrência).
8. A resposta do plano inclui `active`.
9. A regra atual "`endDate` não pode ser anterior ao último dia calculado do plano" continua valendo.

### Requisito 5: Plano usado no cálculo

1. O cálculo do balanço usa o plano ativo da área. A data precisa estar entre `startDate` e `endDate` desse plano, inclusive.
2. Área sem plano ativo: 422. Data fora do período do plano ativo: 422. Planos inativos são ignorados, mesmo que cubram a data.
3. O 400 "data anterior ao início do primeiro plano" deixa de existir. Esse caso vira o 422 do item 2.
4. A ordem das verificações do `calculate` continua: formato (400), área (404), bloqueio (409), plano (422), duplicidade (422), pré-condições de dados (422), lacuna (422), cálculo.

### Requisito 6: Migração e dados existentes

1. A migração **V12** adiciona `management_plans.active BOOLEAN NOT NULL DEFAULT FALSE` e o índice único parcial `uq_management_plan_one_active_per_area ON management_plans (area_id) WHERE active`.
2. Planos com `end_date` nula recebem `end_date` = último dia com balanço corrente do plano ou, se não houver balanço, o próprio `start_date`. Depois disso, `end_date` passa a `NOT NULL`.
3. Todos os planos existentes ficam com `active = false`. Até que alguém ative um plano, o cálculo de balanços da área responde 422 (aceito pelo usuário).
4. A migração é aditiva no que diz respeito a balanços: nenhum balanço gravado é alterado. Sem undo. O rollback manual é descrito no README.
5. Nenhum nome de constraint pode conter `manual_irrigation`.

### Requisito 7: Metodologia e histórico

1. A versão vigente da metodologia `WATER_BALANCE_AFD` passa de "4.0" para "5.0".
2. Balanços gravados com versões anteriores continuam legíveis. Só o reprocessamento aplica a regra nova (ADR-006).
3. Nenhuma fórmula do `WaterBalanceCalculator` muda. Mudam a origem da AFDi no primeiro dia de cada plano, a janela de lacunas e a resolução do plano.
4. Uma ADR nova (ADR-009) registra as decisões. O handoff é corrigido (decisões 16 a 18 e a descrição de "plano ativo").

### Requisito 8: Compatibilidade e qualidade

1. Contratos de plano e de balanço mudam só como descrito. O OpenAPI reflete `active` e `endDate` obrigatórios.
2. Nos testes existentes, mudam só nomes, dados de entrada (`active`, `endDate`) e dublês, nunca valores esperados de fórmulas.
3. Cobertura de linha mínima de 80% (JaCoCo) mantida.

### Requisito 9: Taxa do aspersor opcional no pivô central (acrescentado em 25/12/2026)

**História de usuário:** como agrônomo, quero cadastrar um plano de pivô central sem informar a taxa do aspersor, porque o tempo do pivô vem da tabela do pivô.

1. Em `POST` e `PUT` do plano, `sprinklerRateMmPerHour` é obrigatório só quando `irrigationSystem = SPRINKLER`. Com `CENTER_PIVOT`, pode ser omitido.
2. Com sistema ausente ou inválido, a taxa continua exigida, e as duas violações saem juntas no 400.
3. No pivô, a taxa informada é aceita e gravada, só como informação. Fora da faixa, continua dando 400.
4. Trocar um plano para `SPRINKLER` sem informar a taxa dá 400, e o plano não muda.
5. O PUT substitui o recurso: um PUT de pivô sem a taxa grava a taxa nula.
6. O cálculo e o reprocessamento de pivô sem taxa usam o tempo de volta da tabela. O balanço grava a taxa nula (`inputs.sprinklerRateMmPerHour` nulo), e nenhum outro resultado muda. A versão da metodologia continua "5.0".
7. A migração **V13** torna `management_plans.sprinkler_rate_mm_h` e `daily_water_balance.sprinkler_rate_mm_h` anuláveis. Ela cria os CHECKs `chk_management_plans_sprinkler_rate_required` e `chk_daily_water_balance_sprinkler_rate_required`, que só aceitam nulo com `irrigation_system = 'CENTER_PIVOT'`. Só DDL, sem alterar linhas. Rollback manual no README.

## Premissas e itens para confirmação

- **RQ-A1.** (Removida junto com o Requisito 2.)
- **RQ-A2.** "Validada apenas contra a data inicial" foi interpretado como `endDate >= startDate`.
- **RQ-A3.** Desativar um plano com balanços gravados é permitido e não apaga nem altera balanços.
- **RQ-A4.** A exclusão de plano e as demais regras de integridade existentes não mudam.
