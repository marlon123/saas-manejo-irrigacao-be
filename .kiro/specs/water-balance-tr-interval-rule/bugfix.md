# Bugfix Requirements Document

## Introduction

Esta especificação altera cinco pontos do módulo de balanço hídrico (spec `irrigation-water-balance-module`, que fica como referência histórica até ser atualizada na etapa de design). Hoje o TR é um número que o cliente envia a cada cálculo (`cycleDay`), é gravado e não influencia nenhum resultado. O sistema também calcula a Irrigação Ideal do dia (hoje chamada I) sempre como AFDi menos AFDf e recomenda irrigação em qualquer dia com I positivo, sem respeitar um intervalo mínimo entre irrigações. O resultado é que o balanço pode recomendar irrigação em dias consecutivos, contra o manejo definido para o plano. Além disso, dois termos mudam de nome, sem mudar de conceito.

As mudanças pedidas são:

1. O TR passa a ser um parâmetro do plano de manejo: o intervalo mínimo de rega, em dias, inteiro de 1 a 10.
2. O `cycleDay` passa a ser derivado pelo sistema a partir dos dias do plano de manejo que cobre a data. Não é mais informado pelo cliente.
3. O resultado calculado do dia muda a partir do segundo dia do plano, e a recomendação passa a respeitar o intervalo mínimo do TR.
4. O resultado calculado hoje chamado **I (Irrigação Ideal do dia)** passa a se chamar **DH (Déficit Hídrico)**. O DH é calculado pelo sistema, preservado com sinal e nunca informado pelo usuário. As fórmulas não mudam de conceito (ver 2.5).
5. O valor informado pelo usuário hoje chamado **IR (Irrigação Real)** passa a se chamar **IM (Irrigação Manual)**, com o mesmo comportamento: o usuário informa, por área e data, se houve aplicação manual de lâmina de irrigação no dia. O IM continua entrando em AFDf, sem limitar nem truncar. Mudam só os nomes de tabela, endpoint, campos, classes, códigos e mensagens `[PA-12, confirmado pelo usuário]`.

Os dois nomes novos de conceito (DH para o resultado, IM para a entrada) vêm de correção do usuário. Uma versão anterior desta spec registrou "IR vira DH", o que estava errado e foi desfeito: IR vira IM, e DH substitui I.

Termos usados neste documento:

- **TR**: intervalo mínimo de rega do plano, em dias. Na API, o campo `minIrrigationIntervalDays`.
- **cycleDay**: `data − data de início do plano + 1`. É 1 no primeiro dia do plano.
- **DH (Déficit Hídrico)**: resultado calculado do dia, em mm, com sinal, sem arredondamento no cálculo. Substitui o que hoje se chama I. No primeiro dia do plano (`cycleDay = 1`), DH = AFDi − AFDf. A partir do segundo dia, DH = (CAD × F) − AFDf. Nunca é informado pelo usuário e não tem tabela nem endpoint.
- **IM (Irrigação Manual)**: valor em mm, informado pelo usuário por área e data, que entra em AFDf. Substitui a antiga IR e tem o mesmo comportamento. Os nomes técnicos novos (tabela, endpoint, campo) foram confirmados pelo usuário `[PA-12, confirmado pelo usuário]`.
- **Dia recomendado**: dia cujo balanço corrente tem `irrigationRecommended = true`. Só a recomendação conta como irrigação para a regra do intervalo.
- **Dia de referência**: o último dia recomendado anterior à data, dentro do mesmo plano (balanços correntes). Se não houver, é o primeiro dia do plano (cycleDay = 1). O dia de referência é o dia 0 do intervalo.
- **Dias desde a referência**: `data − dia de referência`, em dias de calendário. Exemplo do usuário, verificável: plano começando no dia 15 com TR = 4 e sem recomendação anterior, a primeira recomendação possível é no dia 19 (15 + 4).
- **Primeiro dia do primeiro plano**: o dia em que AFDi = CAD × F e vale o motivo `FIRST_DAY_OF_FIRST_CYCLE`. Mantém o significado atual (início do plano mais antigo da área).

Regra de síntese, que atravessa todas as cláusulas: **DH > 0 recomenda (se respeitar o intervalo); IM > 0 não conta como irrigação para a referência do intervalo; só a recomendação conta.** A primeira metade (DH > 0 recomenda, respeitado o TR) segue como já especificado. A segunda (IM > 0 sem servir de referência) foi dada pelo usuário para o antigo IR e confirmada por ele agora que o IM é a aplicação manual do usuário `[PA-19, confirmado pelo usuário]`.

Os exemplos numéricos, a lista de impactos e os pontos em aberto estão no anexo `anexo-exemplos-impactos-e-pontos-em-aberto.md`. Os pontos PA-01 a PA-09 e PA-11 e as decisões DD-01 a DD-08 continuam confirmados pelo usuário. O PA-10 passa a registrar apenas o mapeamento corrigido (confirmado pela correção do usuário). Os pontos PA-12 a PA-19 e as decisões DD-09 e DD-10 foram **confirmados pelo usuário**, com os nomes do mapeamento corrigido.

## Bug Analysis

### Current Behavior (Defect)

1.1 WHEN um plano de manejo é criado ou atualizado THEN the system não tem campo de intervalo mínimo de rega, e o TR só existe como `cycleDay` na requisição de cálculo

1.2 WHEN `POST /api/v1/areas/{areaId}/water-balance/calculate` é recebido THEN the system exige `cycleDay` no corpo, valida apenas inteiro maior ou igual a 1 (sem limite superior), grava o valor em `daily_water_balance.cycle_day_tr` e o devolve na resposta, sem usá-lo em nenhum cálculo

1.3 WHEN o `cycleDay` informado não corresponde aos dias do plano (por exemplo, data no 3º dia do plano com `cycleDay = 1`) THEN the system aceita e grava o valor sem verificar

1.4 WHEN um balanço é calculado em qualquer dia do plano THEN the system calcula I = AFDi − AFDf, inclusive a partir do segundo dia

1.5 WHEN I é maior que zero e o dia não é o primeiro dia do primeiro plano THEN the system marca a recomendação sem considerar intervalo mínimo entre irrigações, de modo que, num plano com intervalo mínimo de 4 dias, I > 0 no 3º dia gera recomendação

1.6 WHEN a data é o primeiro dia de um plano posterior ao primeiro da área THEN the system não tem noção de início de plano para o `cycleDay`, que continua dependendo do valor enviado pelo cliente

1.7 WHEN uma cadeia é reprocessada THEN the system reaproveita o `cycleDay` da revisão anterior, aplica a fórmula antiga de I, não aplica nenhum intervalo mínimo e grava a revisão com `methodologyVersion` "1.0"

1.8 WHEN o valor informado pelo usuário que entra em AFDf é informado, consultado ou usado no cálculo THEN the system o trata como IR (Irrigação Real), com tabela `applied_irrigation`, coluna de data `irrigation_date`, endpoint `/api/v1/areas/{areaId}/applied-irrigation`, campo `appliedIrrigationMm`, pré-condição "Irrigação Real ausente" (código `APPLIED_IRRIGATION_MISSING`) e `inputs.appliedIrrigationMm` na resposta do balanço, nome que não corresponde mais ao domínio, no qual o valor é a Irrigação Manual (IM)

1.9 WHEN o resultado calculado do dia (AFDi − AFDf) é gravado, devolvido ou usado no cálculo THEN the system o trata como I (Irrigação Ideal), com coluna `ideal_irrigation_mm` em `daily_water_balance`, campo `results.idealIrrigationMm` na resposta, `WaterBalanceResult.idealIrrigation` no domínio e textos de documentação equivalentes, nome que não corresponde mais ao domínio, no qual o resultado é o Déficit Hídrico (DH)

### Expected Behavior (Correct)

2.1 WHEN um plano de manejo é criado ou atualizado THEN the system SHALL exigir `minIrrigationIntervalDays` (TR) como inteiro de 1 a 10, rejeitar valor ausente, não inteiro ou fora da faixa com HTTP 400 e `violations[]` no campo `minIrrigationIntervalDays`, sem criar nem alterar o plano, devolver o campo nas respostas do plano, e garantir a faixa também no banco com CHECK de 1 a 10

2.2 WHEN existem planos criados antes desta mudança THEN the system SHALL migrá-los com TR = 1, valor que não impõe restrição entre dias, mantê-los legíveis e editáveis, e não alterar nenhum balanço já gravado

2.3 WHEN `POST .../water-balance/calculate` é recebido THEN the system SHALL aceitar apenas `date` no corpo, derivar o `cycleDay` como `data − início do plano que cobre a data + 1`, gravá-lo na nova coluna `cycle_day` e devolvê-lo na resposta; WHEN o corpo trouxer `cycleDay` THEN the system SHALL rejeitar a requisição com HTTP 400 e uma violação no campo `cycleDay` informando que o valor é derivado do plano

2.4 WHEN a data é o primeiro dia de qualquer plano THEN the system SHALL atribuir `cycleDay = 1`, e nos dias seguintes do mesmo plano SHALL atribuir `cycleDay` crescente de 1 em 1 conforme a data; WHEN a área troca de plano THEN the system SHALL reiniciar o `cycleDay` em 1 no primeiro dia do novo plano e manter AFDi igual à AFDf do dia anterior, sem reaplicar CAD × F; a referência do intervalo também reinicia no primeiro dia do novo plano, e recomendações do plano anterior não contam

2.5 WHEN `cycleDay = 1` THEN the system SHALL calcular DH = AFDi − AFDf, e WHEN `cycleDay >= 2` THEN the system SHALL calcular DH = (CAD × F) − AFDf, com F decimal (por exemplo 0,50, nunca dividido por 100), com sinal, sem arredondamento, sem limitar nem truncar, mantendo AFDi do dia seguinte igual à AFDf do dia anterior e AFDf = AFDi + (P + IM − ETc); o DH é sempre resultado calculado e SHALL NOT ser informado pelo usuário

2.6 WHEN DH é maior que zero, o dia não é o primeiro dia do primeiro plano e os dias desde a referência são maiores ou iguais ao TR do plano THEN the system SHALL marcar a recomendação e calcular Operating_Time = DH ÷ Sprinkler_Rate com escala 10 e HALF_EVEN; o dia limite já pode recomendar, e o dia de referência é o último dia recomendado do plano (ou o primeiro dia do plano), conforme a Introdução; depois de uma recomendação em um dia D, a próxima só pode ocorrer a partir de D + TR; critério verificável: plano começando no dia 15, TR = 4 e DH > 0 em todos os dias, os dias 16, 17 e 18 não recomendam e o dia 19 recomenda

2.7 WHEN DH é maior que zero, o dia não é o primeiro dia do primeiro plano e os dias desde a referência são menores que o TR THEN the system SHALL marcar o dia como não recomendado, registrar o motivo novo `MIN_IRRIGATION_INTERVAL_NOT_REACHED`, preservar DH com sinal e definir Operating_Time igual a zero; num plano com TR = 4, DH > 0 no 3º dia sem recomendação anterior SHALL gerar `irrigationRecommended = false` com esse motivo; o primeiro dia de um plano posterior ao primeiro (dias desde a referência igual a 0) SHALL ser tratado pela mesma regra, ou seja, não recomenda e registra esse motivo quando DH > 0

2.8 WHEN a data é o primeiro dia do primeiro plano THEN the system SHALL marcar o dia como não recomendado com o motivo `FIRST_DAY_OF_FIRST_CYCLE`, independentemente do sinal de DH e do TR, e esse motivo SHALL ter precedência sobre `MIN_IRRIGATION_INTERVAL_NOT_REACHED`; WHEN DH é menor ou igual a zero THEN the system SHALL marcar o dia como não recomendado sem motivo (exceto no primeiro dia do primeiro plano)

2.9 WHEN um balanço é gravado THEN the system SHALL gravar junto o TR usado no dia (`min_irrigation_interval_days`) e devolvê-lo no grupo `inputs` da resposta; WHEN o TR de um plano é atualizado THEN the system SHALL aplicar o novo valor somente a cálculos e reprocessamentos feitos depois da atualização, sem alterar balanços gravados

2.10 WHEN uma cadeia é reprocessada THEN the system SHALL reconstruir os dias estritamente em ordem cronológica, porque uma recomendação nova ou removida em um dia muda a referência e, por consequência, o resultado dos dias seguintes; derivar o `cycleDay` de cada dia, usar o TR atual do plano de cada dia, obter o dia de referência (último dia recomendado do mesmo plano) das revisões criadas na mesma operação para os dias reprocessados e das revisões correntes para os dias anteriores à data inicial, aplicar a nova fórmula de DH e a nova regra de recomendação, tudo-ou-nada como hoje

2.11 WHEN um cálculo ou reprocessamento é concluído THEN the system SHALL gravar `methodologyVersion` "2.0" (antes "1.0"), mantendo o `methodologyId` `WATER_BALANCE_AFD`

2.12 WHEN um balanço anterior a esta mudança é consultado THEN the system SHALL devolvê-lo com os valores gravados, `methodologyVersion` "1.0", `cycleDay` nulo e TR nulo, sem recalcular; os valores antes gravados como I e IR SHALL ser devolvidos como DH e IM, sem alteração de valor

2.13 WHEN o dia de referência é determinado THEN the system SHALL usar somente `irrigationRecommended = true` dos balanços correntes do mesmo plano, sem consultar o IM (tabela `manual_irrigation`, endpoint `manual-irrigation`) nem usar o valor de DH como referência, e WHEN IM > 0 THEN the system SHALL CONTINUE TO somar IM em AFDf = AFDi + (P + IM − ETc) sem que IM conte como irrigação para o intervalo; a regra "IM > 0 não serve de referência" foi confirmada pelo usuário `[PA-19, confirmado pelo usuário]`; WHEN DH > 0 THEN the system SHALL recomendar se o intervalo do TR for respeitado

2.14 WHEN o valor informado pelo usuário que entra em AFDf é informado, consultado ou usado no cálculo THEN the system SHALL tratá-lo como IM (Irrigação Manual), em mm, por área e data, com tabela `manual_irrigation` (uma linha por área e data), coluna do valor `manual_irrigation_mm`, coluna da data `manual_irrigation_date`, endpoint `/api/v1/areas/{areaId}/manual-irrigation` (POST com upsert e data no corpo, GET com `from` e `to`), campo `manualIrrigationMm` na API (inclusive em `inputs` da resposta do balanço, onde a coluna do snapshot em `daily_water_balance` também passa a `manual_irrigation_mm`), `ManualIrrigationDepth`, `ManualIrrigation`, `ManualIrrigationService`, pré-condição "Irrigação Manual ausente" com código `MANUAL_IRRIGATION_MISSING` e mensagem "Não há Irrigação Manual da área na data ..." (zero continua contando como valor presente); os nomes técnicos foram confirmados pelo usuário `[PA-12, DD-09, confirmados pelo usuário]`, e a manutenção da faixa (0 a 1.000 mm) e da escala (até 2 casas decimais) atuais também `[PA-16, PA-17, confirmados pelo usuário]`

2.15 WHEN o resultado calculado do dia (DH) é gravado, devolvido ou usado no cálculo THEN the system SHALL tratá-lo como DH (Déficit Hídrico), com coluna `water_deficit_mm` em `daily_water_balance` (antes `ideal_irrigation_mm`), campo `results.waterDeficitMm` na resposta e no OpenAPI (antes `results.idealIrrigationMm`) e `WaterBalanceResult.waterDeficit` no domínio (antes `idealIrrigation`), com os equivalentes em DTOs, entidade e mapeador; o sistema SHALL NOT criar tabela nem endpoint de DH, porque DH é calculado `[PA-12, PA-15, confirmados pelo usuário]`

### Unchanged Behavior (Regression Prevention)

3.1 WHEN ETc, CAD, AFDi e AFDf são calculados THEN the system SHALL CONTINUE TO usar ETc = KC × ETP, CAD = 0,01 × (CC − PMP) × D × Z, AFDi = CAD × F no primeiro dia do primeiro plano e AFDf do dia anterior nos demais, e AFDf = AFDi + (P + IM − ETc), sem arredondamento, limite ou truncamento

3.2 WHEN o dia é recomendado THEN the system SHALL CONTINUE TO calcular Operating_Time = DH ÷ Sprinkler_Rate com escala 10 e HALF_EVEN, e a apresentação em horas decimais, horas inteiras e minutos

3.3 WHEN o dia é o primeiro dia do primeiro plano THEN the system SHALL CONTINUE TO usar AFDi = CAD × F, não recomendar e registrar `FIRST_DAY_OF_FIRST_CYCLE`, preservando o valor calculado de DH

3.4 WHEN um balanço já gravado é lido, listado ou consultado por revisões THEN the system SHALL CONTINUE TO devolver os valores gravados, sem alterá-los, e o banco SHALL CONTINUE TO recusar `UPDATE` (exceto `is_current` de true para false) e `DELETE` em `daily_water_balance`

3.5 WHEN um reprocessamento é feito THEN the system SHALL CONTINUE TO criar uma revisão `n + 1` corrente por dia, marcar a anterior como não corrente, executar em uma transação única, abortar sem gravar nada se um dia violar pré-condição (422 com a data) e usar bloqueio por área (409)

3.6 WHEN um cálculo é solicitado THEN the system SHALL CONTINUE TO verificar nesta ordem formato (400), área (404), bloqueio por área (409), data fora de plano (422; a data anterior ao primeiro plano da área continua sendo recusada com 400 em `date`), balanço corrente já existente para a data (422), pré-condições de dados (422) e lacuna de histórico, isto é, dias anteriores sem balanço calculado em ordem (422)

3.7 WHEN um plano é criado ou atualizado com F, taxa do aspersor, datas, cultura ou solo THEN the system SHALL CONTINUE TO aplicar as validações atuais, a regra de um único plano ativo, a ausência de sobreposição, a recusa de trocar cultura ou solo com balanços e a recusa de `endDate` anterior ao último dia calculado

3.8 WHEN meteorologia diária, áreas, culturas, solos e recomendações do motor são usados THEN the system SHALL CONTINUE TO se comportar como hoje, sem alteração de contrato; o IM segue como entrada manual por área e data, e sua alteração se limita ao nome, à tabela, ao endpoint, aos campos, às classes, aos códigos e às mensagens descritos em 2.14 `[PA-16, confirmado pelo usuário]`

3.9 WHEN o TR é igual a 1 THEN the system SHALL CONTINUE TO recomendar sempre que DH > 0 a partir do segundo dia de cada plano (cycleDay >= 2), de modo que a única diferença em relação ao comportamento atual seja a fórmula de DH a partir do segundo dia do plano

3.10 WHEN o IM é informado THEN the system SHALL CONTINUE TO aplicar a faixa de 0 a 1.000 mm e a escala de até 2 casas decimais, aceitar um registro por área e data com upsert, e tratar o valor zero como valor presente na pré-condição de cálculo `[PA-16, PA-17, confirmados pelo usuário]`

3.11 WHEN um registro já existente de IR (tabela antiga) ou um balanço já gravado com `applied_irrigation_mm` e `ideal_irrigation_mm` é lido depois da migração THEN the system SHALL CONTINUE TO devolver os mesmos valores, agora sob os nomes IM e DH, sem alterar nenhuma linha `[PA-14, PA-15, confirmados pelo usuário]`
