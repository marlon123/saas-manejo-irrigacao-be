# Bugfix Requirements Document

## Introduction

Esta especificação altera três regras do módulo de balanço hídrico (spec `irrigation-water-balance-module`, que fica como referência histórica até ser atualizada na etapa de design). Hoje o TR é um número que o cliente envia a cada cálculo (`cycleDay`), é gravado e não influencia nenhum resultado. O sistema também calcula a Irrigação Ideal (I) sempre como AFDi menos AFDf e recomenda irrigação em qualquer dia com I positivo, sem respeitar um intervalo mínimo entre irrigações. O resultado é que o balanço pode recomendar irrigação em dias consecutivos, contra o manejo definido para o plano.

As mudanças pedidas são:

1. O TR passa a ser um parâmetro do plano de manejo: o intervalo mínimo de rega, em dias, inteiro de 1 a 10.
2. O `cycleDay` passa a ser derivado pelo sistema a partir dos dias do plano de manejo que cobre a data. Não é mais informado pelo cliente.
3. A Irrigação Ideal muda a partir do segundo dia do plano, e a recomendação passa a respeitar o intervalo mínimo do TR.

Termos usados neste documento:

- **TR**: intervalo mínimo de rega do plano, em dias. Na API, o campo `minIrrigationIntervalDays`.
- **cycleDay**: `data − data de início do plano + 1`. É 1 no primeiro dia do plano.
- **Dia de irrigação**: dia cujo balanço corrente tem Irrigação Real (IR) maior que zero.
- **Dia de referência**: o dia de irrigação mais recente anterior à data, dentro do mesmo plano. Se não houver, é o primeiro dia do plano (cycleDay = 1).
- **Dias desde a referência**: `data − dia de referência`, em dias de calendário.
- **Primeiro dia do primeiro plano**: o dia em que AFDi = CAD × F e vale o motivo `FIRST_DAY_OF_FIRST_CYCLE`. Mantém o significado atual (início do plano mais antigo da área).

Os exemplos numéricos, a lista de impactos e os pontos em aberto estão no anexo `anexo-exemplos-impactos-e-pontos-em-aberto.md`. As suposições marcadas como `[SUPOSIÇÃO: PA-n]` apontam para os pontos em aberto desse anexo.

## Bug Analysis

### Current Behavior (Defect)

1.1 WHEN um plano de manejo é criado ou atualizado THEN the system não tem campo de intervalo mínimo de rega, e o TR só existe como `cycleDay` na requisição de cálculo

1.2 WHEN `POST /api/v1/areas/{areaId}/water-balance/calculate` é recebido THEN the system exige `cycleDay` no corpo, valida apenas inteiro maior ou igual a 1 (sem limite superior), grava o valor em `daily_water_balance.cycle_day_tr` e o devolve na resposta, sem usá-lo em nenhum cálculo

1.3 WHEN o `cycleDay` informado não corresponde aos dias do plano (por exemplo, data no 3º dia do plano com `cycleDay = 1`) THEN the system aceita e grava o valor sem verificar

1.4 WHEN um balanço é calculado em qualquer dia do plano THEN the system calcula I = AFDi − AFDf, inclusive a partir do segundo dia

1.5 WHEN I é maior que zero e o dia não é o primeiro dia do primeiro plano THEN the system marca a recomendação sem considerar intervalo mínimo entre irrigações, de modo que, num plano com intervalo mínimo de 4 dias, I > 0 no 3º dia gera recomendação

1.6 WHEN a data é o primeiro dia de um plano posterior ao primeiro da área THEN the system não tem noção de início de plano para o `cycleDay`, que continua dependendo do valor enviado pelo cliente

1.7 WHEN uma cadeia é reprocessada THEN the system reaproveita o `cycleDay` da revisão anterior, aplica a fórmula antiga de I, não aplica nenhum intervalo mínimo e grava a revisão com `methodologyVersion` "1.0"

### Expected Behavior (Correct)

2.1 WHEN um plano de manejo é criado ou atualizado THEN the system SHALL exigir `minIrrigationIntervalDays` (TR) como inteiro de 1 a 10, rejeitar valor ausente, não inteiro ou fora da faixa com HTTP 400 e `violations[]` no campo `minIrrigationIntervalDays`, sem criar nem alterar o plano, devolver o campo nas respostas do plano, e garantir a faixa também no banco com CHECK de 1 a 10

2.2 WHEN existem planos criados antes desta mudança THEN the system SHALL migrá-los com TR = 1, valor que não impõe restrição entre dias, mantê-los legíveis e editáveis, e não alterar nenhum balanço já gravado `[SUPOSIÇÃO: PA-03]`

2.3 WHEN `POST .../water-balance/calculate` é recebido THEN the system SHALL aceitar apenas `date` no corpo, derivar o `cycleDay` como `data − início do plano que cobre a data + 1`, gravá-lo na nova coluna `cycle_day` e devolvê-lo na resposta; WHEN o corpo trouxer `cycleDay` THEN the system SHALL rejeitar a requisição com HTTP 400 e uma violação no campo `cycleDay` informando que o valor é derivado do plano `[SUPOSIÇÃO: PA-04]`

2.4 WHEN a data é o primeiro dia de qualquer plano THEN the system SHALL atribuir `cycleDay = 1`, e nos dias seguintes do mesmo plano SHALL atribuir `cycleDay` crescente de 1 em 1 conforme a data; WHEN a área troca de plano THEN the system SHALL reiniciar o `cycleDay` em 1 no primeiro dia do novo plano e manter AFDi igual à AFDf do dia anterior, sem reaplicar CAD × F `[SUPOSIÇÃO: PA-05]`

2.5 WHEN `cycleDay = 1` THEN the system SHALL calcular I = AFDi − AFDf, e WHEN `cycleDay >= 2` THEN the system SHALL calcular I = (CAD × F) − AFDf, com F decimal (por exemplo 0,50, nunca dividido por 100), com sinal, sem arredondamento, sem limitar nem truncar, mantendo AFDi do dia seguinte igual à AFDf do dia anterior e AFDf = AFDi + (P + IR − ETc) `[SUPOSIÇÃO: PA-02]`

2.6 WHEN I é maior que zero, o dia não é o primeiro dia do primeiro plano e os dias desde a referência são maiores ou iguais ao TR do plano THEN the system SHALL marcar a recomendação e calcular Operating_Time = I ÷ Sprinkler_Rate com escala 10 e HALF_EVEN; o dia limite já pode recomendar, e o dia de referência é o definido na Introdução `[SUPOSIÇÃO: PA-01]`

2.7 WHEN I é maior que zero, o dia não é o primeiro dia do primeiro plano e os dias desde a referência são menores que o TR THEN the system SHALL marcar o dia como não recomendado, registrar o motivo novo `MIN_IRRIGATION_INTERVAL_NOT_REACHED`, preservar I com sinal e definir Operating_Time igual a zero; num plano com TR = 4, I > 0 no 3º dia sem irrigação anterior SHALL gerar `irrigationRecommended = false` com esse motivo; o primeiro dia de um plano posterior ao primeiro (dias desde a referência igual a 0) SHALL ser tratado pela mesma regra, ou seja, não recomenda e registra esse motivo quando I > 0

2.8 WHEN a data é o primeiro dia do primeiro plano THEN the system SHALL marcar o dia como não recomendado com o motivo `FIRST_DAY_OF_FIRST_CYCLE`, independentemente do sinal de I e do TR, e esse motivo SHALL ter precedência sobre `MIN_IRRIGATION_INTERVAL_NOT_REACHED`; WHEN I é menor ou igual a zero THEN the system SHALL marcar o dia como não recomendado sem motivo (exceto no primeiro dia do primeiro plano)

2.9 WHEN um balanço é gravado THEN the system SHALL gravar junto o TR usado no dia (`min_irrigation_interval_days`) e devolvê-lo no grupo `inputs` da resposta; WHEN o TR de um plano é atualizado THEN the system SHALL aplicar o novo valor somente a cálculos e reprocessamentos feitos depois da atualização, sem alterar balanços gravados

2.10 WHEN uma cadeia é reprocessada THEN the system SHALL reconstruir os dias em ordem cronológica, derivando o `cycleDay` de cada dia, usando o TR atual do plano de cada dia e obtendo o dia de referência da nova cadeia (revisões criadas na mesma operação) para os dias reprocessados e das revisões correntes para os dias anteriores à data inicial, aplicando a nova fórmula de I e a nova regra de recomendação, tudo-ou-nada como hoje

2.11 WHEN um cálculo ou reprocessamento é concluído THEN the system SHALL gravar `methodologyVersion` "2.0" (antes "1.0"), mantendo o `methodologyId` `WATER_BALANCE_AFD` `[SUPOSIÇÃO: PA-06]`

2.12 WHEN um balanço anterior a esta mudança é consultado THEN the system SHALL devolvê-lo com os valores gravados, `methodologyVersion` "1.0", `cycleDay` nulo e TR nulo, sem recalcular `[SUPOSIÇÃO: PA-07]`

### Unchanged Behavior (Regression Prevention)

3.1 WHEN ETc, CAD, AFDi e AFDf são calculados THEN the system SHALL CONTINUE TO usar ETc = KC × ETP, CAD = 0,01 × (CC − PMP) × D × Z, AFDi = CAD × F no primeiro dia do primeiro plano e AFDf do dia anterior nos demais, e AFDf = AFDi + (P + IR − ETc), sem arredondamento, limite ou truncamento

3.2 WHEN o dia é recomendado THEN the system SHALL CONTINUE TO calcular Operating_Time = I ÷ Sprinkler_Rate com escala 10 e HALF_EVEN, e a apresentação em horas decimais, horas inteiras e minutos

3.3 WHEN o dia é o primeiro dia do primeiro plano THEN the system SHALL CONTINUE TO usar AFDi = CAD × F, não recomendar e registrar `FIRST_DAY_OF_FIRST_CYCLE`, preservando o valor calculado de I

3.4 WHEN um balanço já gravado é lido, listado ou consultado por revisões THEN the system SHALL CONTINUE TO devolver os valores gravados, sem alterá-los, e o banco SHALL CONTINUE TO recusar `UPDATE` (exceto `is_current` de true para false) e `DELETE` em `daily_water_balance`

3.5 WHEN um reprocessamento é feito THEN the system SHALL CONTINUE TO criar uma revisão `n + 1` corrente por dia, marcar a anterior como não corrente, executar em uma transação única, abortar sem gravar nada se um dia violar pré-condição (422 com a data) e usar bloqueio por área (409)

3.6 WHEN um cálculo é solicitado THEN the system SHALL CONTINUE TO verificar nesta ordem formato (400), área (404), pré-condições (422), recusar data já calculada (422), exigir os dias anteriores calculados em ordem (422) e recusar datas fora de plano ou antes do primeiro plano

3.7 WHEN um plano é criado ou atualizado com F, taxa do aspersor, datas, cultura ou solo THEN the system SHALL CONTINUE TO aplicar as validações atuais, a regra de um único plano ativo, a ausência de sobreposição, a recusa de trocar cultura ou solo com balanços e a recusa de `endDate` anterior ao último dia calculado

3.8 WHEN meteorologia diária, Irrigação Real, áreas, culturas, solos e recomendações do motor são usados THEN the system SHALL CONTINUE TO se comportar como hoje, sem alteração de contrato

3.9 WHEN o TR é igual a 1 THEN the system SHALL CONTINUE TO recomendar sempre que I > 0 a partir do segundo dia de cada plano (cycleDay >= 2), de modo que a única diferença em relação ao comportamento atual seja a fórmula de I a partir do segundo dia do plano
