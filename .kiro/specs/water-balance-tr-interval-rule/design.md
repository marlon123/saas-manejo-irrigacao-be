# Regra do intervalo mínimo de rega (TR) no balanço hídrico: Bugfix Design

## Overview

Hoje o TR é um inteiro (`cycleDay`) que o cliente envia a cada cálculo. O sistema o grava e o devolve, mas nenhum resultado depende dele. O resultado calculado do dia (hoje chamado I, Irrigação Ideal) é sempre `AFDi − AFDf`, e qualquer dia com I positivo recebe recomendação, mesmo em dias consecutivos. Isso contraria o manejo do plano.

A correção tem cinco partes:

1. O TR vira o parâmetro `minIrrigationIntervalDays` do plano de manejo (inteiro de 1 a 10), validado no domínio e no banco.
2. O `cycleDay` deixa de vir do cliente. O serviço o deriva como `data − início do plano que cobre a data + 1`.
3. O calculador passa a usar `DH = AFDi − AFDf` só quando `cycleDay = 1`, e `DH = (CAD × F) − AFDf` quando `cycleDay >= 2`. DH (Déficit Hídrico) é o novo nome do resultado que hoje se chama I.
4. O calculador só recomenda se `diasDesdeReferencia >= TR`. Caso contrário registra o novo motivo `MIN_IRRIGATION_INTERVAL_NOT_REACHED`. O dia de referência é o último dia **recomendado** do mesmo plano (balanço corrente com `irrigationRecommended = true`) ou, se não houver, o primeiro dia do plano. A Irrigação Manual (IM) não é referência: IM > 0 não conta como irrigação para o intervalo `[PA-19, confirmado pelo usuário]`.
5. Dois nomes mudam, sem mudar de conceito nem de valor `[PA-10, mapeamento corrigido e confirmado; nomes técnicos em PA-12, confirmados pelo usuário]`:
   - **DH (Déficit Hídrico) substitui I (Irrigação Ideal do dia)**, o resultado calculado. Coluna `daily_water_balance.ideal_irrigation_mm` → `water_deficit_mm`; campo `results.idealIrrigationMm` → `results.waterDeficitMm`; `WaterBalanceResult.idealIrrigation` → `waterDeficit`. DH é sempre calculado. Não existe tabela nem endpoint de DH.
   - **IM (Irrigação Manual) substitui IR (Irrigação Real)**, a entrada do usuário, com o mesmo comportamento: valor em mm por área e data, que entra em `AFDf = AFDi + (P + IM − ETc)` sem limitar. Tabela `applied_irrigation` → `manual_irrigation`; colunas `applied_irrigation_mm` → `manual_irrigation_mm` (na tabela e no snapshot de `daily_water_balance`) e `irrigation_date` → `manual_irrigation_date`; endpoint `/applied-irrigation` → `/manual-irrigation`; campo `manualIrrigationMm`; `ManualIrrigationDepth`, `ManualIrrigation`, `ManualIrrigationService`; código `MANUAL_IRRIGATION_MISSING`. A faixa (0 a 1.000 mm), a escala (até 2 casas) e a regra de que zero conta como presente não mudam.

A renomeação é mecânica, sem mudança de valores, e fica numa migração própria (V8) e num grupo de tarefas próprio, separada da regra do intervalo (V7).

O calculador continua puro. O serviço calcula `cycleDay` e `diasDesdeReferencia` e os entrega ao calculador dentro de um objeto de contexto. O dia de referência vem de uma consulta nova ao repositório de balanços (último dia corrente do plano com `irrigation_recommended = true`) e, no reprocessamento, da cadeia recém-calculada em memória. Não há consulta à tabela `manual_irrigation` para definir a referência. A migração V7 só adiciona colunas e constraints e nunca faz `UPDATE` em `daily_water_balance`, para não esbarrar no trigger de imutabilidade da V6. A migração V8 só renomeia objetos (`RENAME`), também sem `UPDATE`, e preserva todas as linhas. O balanço novo grava `methodologyVersion` "2.0". Balanços gravados continuam como estão e só o reprocessamento aplica a regra nova.

Nenhuma fórmula agronômica foi criada. Todas as regras vêm do `bugfix.md` e do anexo desta spec. Este documento não altera código.

### Correção do mapeamento nesta revisão

A versão anterior deste design usava o mapeamento errado "IR vira DH": tratava o DH como a entrada do usuário (tabela `daily_water_deficit`, rota `/water-deficit`, campo `waterDeficitMm`, `WaterDeficit`, `WaterDeficitDepth`, `WaterDeficitService`, `deficit_date`, `WATER_DEFICIT_MISSING`) e mantinha I como resultado (`ideal_irrigation_mm`, `idealIrrigationMm`, `idealIrrigation`). O mapeamento correto, já refletido no `bugfix.md` e no anexo, é: DH substitui I (resultado), e IR passa a ser IM (entrada). Os nomes `daily_water_deficit`, `/water-deficit`, `WaterDeficit*`, `deficit_date` e `WATER_DEFICIT_MISSING` **não existem mais** neste design. O termo `water_deficit` só aparece como nome do **resultado** (`water_deficit_mm`, `waterDeficitMm`, `waterDeficit`). Os nomes antigos (`applied_irrigation`, `ideal_irrigation_mm` etc.) só aparecem onde o texto descreve o estado atual ou a tabela antigo → novo.

### Pontos do anexo e status

Os pontos abaixo vêm do anexo (`anexo-exemplos-impactos-e-pontos-em-aberto.md`, seção 6). PA-01 a PA-09 e PA-11 continuam **confirmados pelo usuário**, e o PA-10 registra só o mapeamento corrigido (confirmado por instrução direta do usuário). PA-12 a PA-19, DD-09 e DD-10 foram **aprovados pelo usuário**. Eles tratam dos nomes que mudaram com a correção. A coluna de alternativas das tabelas registra o que foi descartado.

| Id | Decisão adotada neste design | Status |
|---|---|---|
| PA-01 | **Contagem do intervalo.** Dia de referência = último dia com `irrigationRecommended = true` (balanço corrente, mesmo plano), senão o primeiro dia do plano. Recomenda quando `data − referência >= TR`. Com plano em 15 e TR = 4, a primeira recomendação é em 19; depois de uma recomendação em D, a próxima só a partir de D + TR. | Confirmado |
| PA-02 | `cycleDay = 1` usa `DH = AFDi − AFDf`; `cycleDay >= 2` usa `DH = CAD × F − AFDf`. | Confirmado |
| PA-03 | Planos existentes migram com TR = 1. | Confirmado |
| PA-04 | `cycleDay` no corpo de `/calculate` gera 400. | Confirmado |
| PA-05 | Troca de plano: `cycleDay` reinicia em 1, AFDi continua igual à AFDf anterior, a referência reinicia no primeiro dia do novo plano. Recomendações do plano anterior não contam. | Confirmado |
| PA-06 | Versão "2.0". | Confirmado |
| PA-07 | Balanço antigo é devolvido com `cycleDay` e TR nulos. | Confirmado |
| PA-08 | Nome do campo `minIrrigationIntervalDays`. | Confirmado |
| PA-09 | Editar o TR é permitido mesmo com balanços gravados; vale só para cálculos e reprocessamentos futuros. | Confirmado |
| PA-10 | **Mapeamento dos termos (corrigido):** DH substitui I (resultado calculado, nunca informado) e IR passa a ser IM (entrada manual, mesmo comportamento). Substitui a versão errada "IR vira DH". A parte sobre IM como referência do intervalo está no PA-19. | Confirmado (instrução direta do usuário) |
| PA-11 | Sem mudança na lacuna entre planos (todos os dias desde o primeiro plano precisam estar calculados). | Confirmado |

#### Suposições aprovadas pelo usuário (PA-12 a PA-19)

| Id | Suposição adotada neste design | Efeito se o usuário escolher outra coisa | Status |
|---|---|---|---|
| **PA-12** | Nomes. **IM:** tabela `manual_irrigation` (uma linha por área e data); coluna do valor `manual_irrigation_mm` (na tabela e no snapshot de `daily_water_balance`); coluna da data `manual_irrigation_date` (DD-09); endpoint `/api/v1/areas/{areaId}/manual-irrigation` (POST com upsert e data no corpo, GET com `?from&to`); campo `manualIrrigationMm`; `ManualIrrigationDepth`, `ManualIrrigation`, `ManualIrrigationService`; código `MANUAL_IRRIGATION_MISSING`; mensagem "Não há Irrigação Manual da área na data ...". **DH:** coluna `water_deficit_mm` em `daily_water_balance`; campo `results.waterDeficitMm`; `WaterBalanceResult.waterDeficit`. Sem tabela nem endpoint de DH. | Outros nomes mudam só rótulos e rotas, sem efeito de regra. O único risco é colisão: nenhum nome de IM pode conter `water_deficit`, e nenhum de DH pode conter `manual_irrigation` (tradutor de FK e leitura do código; ver "Colisões de nomes"). | Confirmado pelo usuário |
| **PA-13** | O endpoint antigo `/applied-irrigation` e os campos antigos de resposta (`inputs.appliedIrrigationMm`, `results.idealIrrigationMm`) são **removidos** junto com a mudança, sem período de convivência. A rota antiga responde 404 (ver risco sobre o método POST na seção de API). | Depreciação: manter o controlador antigo delegando a `ManualIrrigationService`, com `deprecated = true` e cabeçalho de depreciação no OpenAPI, e decidir se `appliedIrrigationMm` continua aceito no corpo e se a resposta do balanço devolve os dois nomes por um tempo. Custa código mantido e uma regra de conversão de campo. Remoção: clientes atuais recebem 404 na rota e deixam de encontrar os campos antigos, uma quebra de contrato. | Confirmado pelo usuário |
| **PA-14** | A migração **renomeia** a tabela e as colunas (`RENAME`), sem `UPDATE`, e preserva os registros. | Tabela nova com descarte da antiga: os valores já informados se perdem e os dias precisariam de novo registro (422 `MANUAL_IRRIGATION_MISSING`) para serem reprocessados. | Confirmado pelo usuário |
| **PA-15** | As duas colunas de snapshot de `daily_water_balance` são renomeadas com `RENAME COLUMN` (`applied_irrigation_mm` → `manual_irrigation_mm` e `ideal_irrigation_mm` → `water_deficit_mm`). O snapshot continua imutável: nenhuma linha é alterada. **Verificado na V6 real:** as funções do trigger não citam nenhuma dessas colunas pelo nome (ver "Migração V8"), então não precisam ser recriadas. | Manter os nomes antigos nas colunas e ligar `manualIrrigationMm` e `waterDeficitMm` a elas no JPA: evita tocar a tabela imutável, mas deixa o banco defasado do domínio. A escolha pode ser diferente para cada coluna. | Confirmado pelo usuário |
| **PA-16** | O IM continua **entrada manual** por área e data, com o mesmo comportamento da IR. | Calcular ou limitar o IM (por exemplo à CAD) exigiria fórmula agronômica não informada (Item em Aberto 1), que não será inventada. | Confirmado pelo usuário |
| **PA-17** | Faixa de 0 a 1.000 mm, escala de até 2 casas, zero conta como valor presente, upsert por área e data; código `MANUAL_IRRIGATION_MISSING` para ausência. Hoje o banco só tem `CHECK (>= 0)`; o teto e a escala são validados na aplicação. | Outra faixa exigiria CHECK novo e validação nova. Zero como ausente quebraria os cenários 3.1 e 3.2 do anexo (IM = 0). Não adotado. | Confirmado pelo usuário |
| **PA-18** | Respostas (`inputs.manualIrrigationMm`, `results.waterDeficitMm`), OpenAPI, testes, README, ADRs e a spec `irrigation-water-balance-module` acompanham a renomeação. Grupo de tarefas próprio nesta mesma spec. | Spec separada duplicaria a migração e exigiria coordenar a ordem de entrega. Não adotado. | Confirmado pelo usuário |
| **PA-19** | **IM como referência do intervalo.** A referência continua sendo só o último dia recomendado do plano (ou o primeiro dia do plano). **IM > 0 não conta como irrigação para a referência.** Regra de síntese: DH > 0 recomenda (se respeitar o intervalo); só a recomendação conta. | **Decisão do usuário:** IM > 0 não serve de referência do intervalo. Nota histórica: a alternativa descartada (IM > 0 como referência) levaria a primeira recomendação do cenário 3.2 a 23/04, em vez de 20/04. | Confirmado pelo usuário |

### Decisões de design adicionais (DD-01 a DD-10)

Nota de numeração: os DD-01 a DD-08 deste design **não coincidem um a um** com os DD-01 a DD-08 da seção 4 do anexo. O anexo trata de contratos (campo do plano, coluna do plano, `cycleDay` no `/calculate`, colunas do balanço, origem da referência, constraint de origem única, migração da renomeação); este design acrescenta decisões de implementação (terceira coluna, `CycleContext`, renome de campo). DD-08 (V8 separada) e DD-09 e DD-10 têm o mesmo sentido nos dois documentos.

| Id | Decisão | Motivo e alternativa | Status |
|---|---|---|---|
| DD-01 | Gravar uma terceira coluna, `days_since_reference`, além de `cycle_day` e `min_irrigation_interval_days`. | O mapeador reconstrói `WaterBalanceInputs` a partir da linha. A referência agora depende de outras linhas (a última recomendação), que podem mudar por reprocessamento, então sem essa coluna o snapshot não reproduziria a decisão de bloqueio sem nova consulta. Alternativa: gravar `reference_date` (informa qual recomendação bloqueou, mas o calculador precisaria da data do dia). O anexo previa só duas colunas. | Confirmada |
| DD-02 | Agrupar `cycleDay`, TR e `daysSinceReference` em um record `CycleContext`, campo `cycleContext` de `WaterBalanceInputs`. Nulo só em balanço legado. | Concentra as invariantes em um lugar e evita três campos anuláveis soltos. Alternativa: três campos diretos em `WaterBalanceInputs`. | Confirmada |
| DD-03 | Renomear `firstDayOfPlan` para `firstDayOfFirstPlan` em `WaterBalanceInputs`. | O nome atual passa a enganar, porque o primeiro dia de um plano posterior tem `cycleDay = 1` mas não é "primeiro dia do primeiro plano". Custo: renomear em vários testes. Alternativa: manter o nome e documentar. | Confirmada |
| DD-04 | O TR chega ao domínio como `BigDecimal` e o `MinIrrigationInterval` exige valor inteiro. Valor como `4.0` é aceito. | Com `Integer` no DTO, o Jackson trunca `2.5` para `2` por padrão (`ACCEPT_FLOAT_AS_INT`), o que viola o requisito 2.1. É o mesmo padrão de `fFactor`. | Confirmada |
| DD-05 | `cycleDay` no corpo de `/calculate` é capturado por um campo `Object cycleDay` oculto no OpenAPI. Valor não nulo gera a violação `cycleDay`. | Só esse campo é recusado. Rejeitar qualquer propriedade desconhecida mudaria o comportamento do restante da API. | Confirmada |
| DD-06 | A referência usa só `irrigation_recommended = true` das revisões correntes do mesmo plano. O IM (tabela `manual_irrigation`, coluna `manual_irrigation_mm`) e o DH (`water_deficit_mm`) não entram. | Segue PA-01 e PA-19. Não há dependência circular: o dia só consulta dias anteriores, e a recomendação do próprio dia passa a valer como referência só para os seguintes. Em reprocessamento, a cadeia nova fornece a referência (ver Fix Implementation). | Confirmada |
| DD-07 | Constraint de origem única: `cycle_day` e `cycle_day_tr` não podem estar ambos nulos nem ambos preenchidos. | O banco impede linha nova sem `cycle_day` e linha legada alterada. Linhas V6 satisfazem a constraint sem `UPDATE`. | Confirmada |
| **DD-08** | **A renomeação entra numa migração própria, a `V8__rename_applied_irrigation_to_manual_irrigation_and_ideal_irrigation_to_water_deficit.sql`, e não na V7.** A V7 fica só com a regra do intervalo (TR no plano, colunas novas do balanço, índice parcial). A V8 tem duas frentes de `RENAME`: (a) a entrada (tabela, colunas e constraints) e (b) as duas colunas do snapshot de `daily_water_balance`. | (1) Cada migração tem um motivo só: a V7 muda comportamento (regra), a V8 muda só nomes. (2) Revisão: o diff da V8 é um conjunto de `RENAME` verificável linha a linha. (3) Rollback: o Flyway Community não tem `undo`; reverter uma renomeação é um script de `RENAME` inverso, e reverter a regra é remover colunas. Separadas, uma pode ser revertida sem a outra. (4) Os grupos de tarefas ficam independentes. (5) A V7 não depende dos nomes novos: nenhum objeto da V7 cita `applied_irrigation_mm` nem `ideal_irrigation_mm` (verificado, ver "Migração V8"). Custo: uma versão a mais no histórico e a obrigação de entregar V7, V8 e o código juntos. Alternativa: tudo na V7, uma versão só, mas a falha de qualquer parte desfaz as duas e o rollback não é separável. O nome do arquivo é a sugestão do anexo. | Confirmada |
| **DD-09** | Na tabela renomeada, a coluna `irrigation_date` vira `manual_irrigation_date` (campo JPA `manualIrrigationDate`). A API continua usando `date`. | Simetria com `manual_irrigation_mm`. Custo: uma linha de `RENAME COLUMN` e o campo da entidade. Alternativa: manter `irrigation_date` (uma linha a menos; a tabela já se chama `manual_irrigation`, então o nome continua claro; sem risco de colisão). Outro nome (por exemplo `application_date`) afetaria a restrição única `uq_..._area_date` e as consultas derivadas do Spring Data. | **Aprovada pelo usuário** |
| **DD-10** | O `ForeignKeyViolationTranslator` troca o ramo `applied_irrigation` → "irrigações reais" por `manual_irrigation` → "irrigações manuais". A constraint `fk_applied_irrigation_area` vira `fk_manual_irrigation_area` na V8. | Sem o ajuste, a exclusão de área com IM cairia no texto genérico "registros" e o `ForeignKeyViolationTranslatorTest` perderia o caso. Se as constraints não forem renomeadas na V8, o ramo do tradutor teria de continuar testando `applied_irrigation`, mantendo o nome antigo no banco. A ordem dos testes do tradutor continua correta (ver "Colisões de nomes"). | **Aprovada pelo usuário** |

## Glossary

- **Bug_Condition (C)**: condição que faz o comportamento atual divergir do esperado. Vale quando o dia tem `cycleDay >= 2`, quando DH positivo ocorre antes de `TR` dias desde a referência (última recomendação do plano ou primeiro dia do plano), quando o cliente informa `cycleDay`, ou quando o contrato antigo (nomes de IR e de I) é usado.
- **Property (P)**: comportamento correto para essas entradas, descrito em "Correctness Properties".
- **Preservation**: comportamento que não pode mudar: ETc, CAD, AFDi, AFDf, Operating_Time, ordem das validações, imutabilidade, reprocessamento tudo-ou-nada e leitura de balanços gravados.
- **F / F'**: código original e código corrigido.
- **TR**: intervalo mínimo de rega do plano, em dias, inteiro de 1 a 10. Na API, `minIrrigationIntervalDays`. No domínio, `MinIrrigationInterval`.
- **cycleDay**: `data − início do plano que cobre a data + 1`. É 1 no primeiro dia de cada plano.
- **Dia recomendado**: dia cujo balanço corrente tem `irrigationRecommended = true`. Só ele conta para o intervalo. O IM, mesmo positivo, não conta `[PA-19]`.
- **DH (Déficit Hídrico)**: resultado calculado do dia, em mm, com sinal, sem arredondamento no cálculo. Substitui o antigo I (Irrigação Ideal do dia). `DH = AFDi − AFDf` quando `cycleDay = 1` e `DH = (CAD × F) − AFDf` quando `cycleDay >= 2`. Nunca é informado e não tem tabela nem endpoint. No código: `WaterBalanceResult.waterDeficit`, coluna `daily_water_balance.water_deficit_mm`, campo `results.waterDeficitMm` `[PA-12]`.
- **IM (Irrigação Manual)**: valor em mm, informado manualmente por área e data, que entra em `AFDf = AFDi + (P + IM − ETc)`. Substitui a antiga IR (Irrigação Real). Faixa de 0 a 1.000 mm, até 2 casas, zero é valor presente. No código: `ManualIrrigation` (agregado), `ManualIrrigationDepth` (value object), `ManualIrrigationService`, tabela `manual_irrigation`, campo `manualIrrigationMm` na API e `manual_irrigation_mm` no banco `[PA-12]`.
- **IR e I (termos antigos)**: só aparecem neste documento para descrever o estado atual do código e nas tabelas de mapeamento antigo → novo. Nada novo usa "IR" nem "I".
- **WaterBalanceInputs.manualIrrigation**: componente do snapshot de entradas do calculador, antes `appliedIrrigation`.
- **WaterBalanceResult.waterDeficit**: componente do resultado do calculador, antes `idealIrrigation`.
- **Dia de referência**: dia recomendado mais recente anterior à data, no mesmo plano. Sem ele, o primeiro dia do plano. É o dia 0 do intervalo. A recomendação do próprio dia não é referência para ele.
- **daysSinceReference**: `data − dia de referência`, em dias de calendário. Vale de 0 a `cycleDay − 1`.
- **Dia limite**: dia em que `daysSinceReference = TR`. Já pode recomendar.
- **Primeiro dia do primeiro plano**: dia com `AFDi = CAD × F` e motivo `FIRST_DAY_OF_FIRST_CYCLE`. Mantém o significado atual.
- **CycleContext**: record de domínio com `cycleDay`, `minIrrigationInterval` e `daysSinceReference`, entregue ao calculador.
- **Balanço legado**: linha de `daily_water_balance` gravada antes da V7 (`methodologyVersion` "1.0").
- **WaterBalanceCalculator** (`src/main/java/com/irrigation/domain/waterbalance/WaterBalanceCalculator.java`): calculador puro de um dia.
- **WaterBalanceService** (`src/main/java/com/irrigation/application/service/WaterBalanceService.java`): casos de uso `calculate` e `reprocess`.


## Bug Details

### Bug Condition

O defeito aparece em cinco pontos. O plano não tem TR e o cálculo não usa o valor recebido. A fórmula do resultado do dia ignora o dia do plano. A recomendação ignora o intervalo mínimo. A entrada do usuário que entra em AFDf é exposta como IR (Irrigação Real), nome que passa a IM. O resultado do dia é exposto como I (Irrigação Ideal), nome que passa a DH. Em `WaterBalanceCalculator.calculate`, `idealIrrigation` é sempre `afdInitial.subtract(afdFinal)` e `recommended` é `!firstDayOfPlan && idealIrrigation > 0`. Em `WaterBalanceService.calculate`, o `cycleDay` vem de `CalculateWaterBalanceInput` e é só gravado. No `reprocess`, vem de `old.cycleDay()`. Em paralelo, a entrada que alimenta AFDf é tratada como IR em todo o código (`AppliedIrrigation`, `AppliedIrrigationDepth`, `AppliedIrrigationService`, tabela `applied_irrigation`, coluna `irrigation_date`, rota `/applied-irrigation`, campo `appliedIrrigationMm` e código `APPLIED_IRRIGATION_MISSING`), e o resultado é tratado como I (`WaterBalanceResult.idealIrrigation`, coluna `ideal_irrigation_mm`, campo `results.idealIrrigationMm`).

**Formal Specification:**
```
FUNCTION isBugCondition(X)
  INPUT: X de tipo (data, plano, historicoDoPlano, corpoDaRequisicao)
  OUTPUT: boolean

  cycleDay    ← X.data − X.plano.inicio + 1
  referencia  ← ultimoDiaRecomendadoNoPlanoAntesDe(X.data, X.historicoDoPlano) OU X.plano.inicio
  diasDesde   ← X.data − referencia

  RETURN cycleDay >= 2                                           // a formula do DH (antes I) muda
      OR (X.DH_novo > 0
          AND NOT primeiroDiaDoPrimeiroPlano(X.data)
          AND diasDesde < X.plano.TR)                            // a recomendacao passa a ser bloqueada
      OR X.corpoDaRequisicao CONTEM cycleDay                     // o campo deixa de ser aceito
      OR X.usaContratoIR                                         // tabela, rota, campo, classe ou codigo de pre-condicao da antiga IR (passam a IM)
      OR X.usaContratoI                                          // coluna, campo ou componente do antigo I (passam a DH)
END FUNCTION
```

### Examples

Dados do anexo (seção 3): CAD = 40 mm, F = 0,50, CAD × F = 20 mm, ETc = 8 mm, P = 0, Sprinkler_Rate = 5 mm/h, plano em 15/04/2026 e primeiro da área, TR = 4, IM = 0.

- **Critério do usuário (3.0).** Plano em 15, TR = 4: 16, 17 e 18 não recomendam e 19 recomenda (15 + 4). Depois da recomendação de 19/04, a próxima só pode ocorrer a partir de 23/04 (19 + 4).
- **3º dia (17/04), sem recomendação anterior.** AFDi = 4, AFDf = −4. Atual: I = 8, `irrigationRecommended = true`, Operating_Time = 1,6 h. Esperado: DH = 20 − (−4) = 24, `irrigationRecommended = false`, `daysSinceReference = 2`, motivo `MIN_IRRIGATION_INTERVAL_NOT_REACHED`, Operating_Time = 0.
- **2º dia (16/04).** Atual: I = 8 e recomenda. Esperado: DH = 20 − 4 = 16, não recomenda, `daysSinceReference = 1`, motivo de intervalo.
- **5º dia (19/04).** Referência 15/04, `daysSinceReference = 4 >= TR`. Esperado: DH = 40, recomenda, Operating_Time = 8,0000000000 h.
- **Depois da recomendação de 19/04.** A referência passa a ser 19/04. Em 20, 21 e 22/04, `daysSinceReference = 1, 2, 3`, não recomenda, motivo de intervalo (DH = 48, 56, 64). Em 23/04, `daysSinceReference = 4`, recomenda com DH = 72 e Operating_Time = 14,4 h.
- **IM não é referência (anexo 3.2, PA-19 confirmado).** Com IM = 40 em 19/04: AFDf = −12 + 40 − 8 = 20, DH = 20 − 20 = 0, não recomenda, sem motivo. IM > 0 não conta como irrigação. A referência de 20/04 continua 15/04 (`daysSinceReference = 5`), e 20/04 recomenda com DH = 8 e Operating_Time = 1,6 h. A partir daí a referência é 20/04: 21, 22 e 23/04 bloqueiam e 24/04 recomenda (DH = 40, 8,0 h). Nota histórica: a alternativa descartada (IM > 0 como referência) levaria a primeira recomendação a 23/04, em vez de 20/04.
- **Troca de plano.** O plano B (TR = 2) começa em 26/04 e o plano A termina em 25/04. Esperado em 26/04: `cycleDay = 1`, AFDi = AFDf de 25/04, DH = AFDi − AFDf, referência = 26/04, `daysSinceReference = 0`, não recomenda (motivo de intervalo se DH > 0). Em 27/04, `daysSinceReference = 1`, ainda bloqueado. Em 28/04, `daysSinceReference = 2`, já pode recomendar. Recomendações do plano A não contam como referência.
- **Primeiro dia do primeiro plano.** `FIRST_DAY_OF_FIRST_CYCLE` com DH preservado, mesmo se DH > 0. Tem precedência sobre o motivo de intervalo.
- **TR = 1.** A partir do 2º dia, `daysSinceReference >= 1` sempre vale: recomenda sempre que DH > 0 (a única diferença para hoje é a fórmula de DH).
- **`cycleDay` no corpo.** `{"date":"2026-04-03","cycleDay":3}` recebe 400 com violação no campo `cycleDay`.
- **TR inválido no plano.** `0`, `11`, `2.5`, `"abc"` e ausente recebem 400 em `minIrrigationIntervalDays`, e o plano não é criado nem alterado.
- **Contrato do IM, atual × esperado.** Atual: `POST /api/v1/areas/{areaId}/applied-irrigation` com `{"date":"2026-04-01","appliedIrrigationMm":0}` responde 200. Esperado: `POST /api/v1/areas/{areaId}/manual-irrigation` com `{"date":"2026-04-01","manualIrrigationMm":0}` responde 200, e a rota antiga deixa de existir (404) `[PA-13, confirmado]`.
- **Pré-condição.** Atual: dia sem registro devolve 422 com `APPLIED_IRRIGATION_MISSING` e "Não há Irrigação Real da área na data 2026-04-03". Esperado: `MANUAL_IRRIGATION_MISSING` e "Não há Irrigação Manual da área na data 2026-04-03". IM = 0 registrado conta como presente.
- **Resposta do balanço.** Atual: `inputs.appliedIrrigationMm` e `results.idealIrrigationMm`. Esperado: `inputs.manualIrrigationMm` e `results.waterDeficitMm`, inclusive nos balanços gravados antes da V8 (as colunas do snapshot foram renomeadas, os valores são os mesmos).
- **Balanço gravado antes da V8.** Linha com `applied_irrigation_mm = 2.750` e `ideal_irrigation_mm = 8.000` continua com 2,750 em `manual_irrigation_mm` e 8,000 em `water_deficit_mm`; `UPDATE` e `DELETE` continuam recusados.

## Expected Behavior

### Preservation Requirements

**Unchanged Behaviors:**
- `ETc = KC × ETP`, `CAD = 0,01 × (CC − PMP) × D × Z`, `AFDi = CAD × F` no primeiro dia do primeiro plano e AFDf do dia anterior nos demais, `AFDf = AFDi + (P + IM − ETc)`, sem arredondamento, limite ou truncamento. O calculador usa IM na fórmula de AFDf e nada mais muda nele por causa da renomeação.
- IM: faixa de 0 a 1.000 mm, até 2 casas decimais, um registro por área e data com upsert, data não posterior à data atual (UTC), valor zero presente na pré-condição, entrada manual `[PA-16, PA-17]`. Só mudam os nomes.
- A política de apresentação (`PresentationRounding.roundMm`, 2 casas, `HALF_UP`) é aplicada a `manualIrrigation` e a `waterDeficit` na resposta, como era aplicada a `appliedIrrigation` e a `idealIrrigation` (conferido em `WaterBalanceOutput.WaterBalanceInputsOutput.from` e `WaterBalanceResultsOutput.from`). O arredondamento só muda de nome de componente.
- `Operating_Time = DH ÷ Sprinkler_Rate`, escala 10, `HALF_EVEN`, quando recomendado. Só o nome do dividendo muda (antes `idealIrrigation`). A apresentação em horas decimais, horas inteiras e minutos não muda. IM não entra no Operating_Time.
- Primeiro dia do primeiro plano: AFDi = CAD × F, sem recomendação, `FIRST_DAY_OF_FIRST_CYCLE`, DH preservado.
- Balanços gravados são lidos, listados e consultados por revisão com os valores gravados. O banco recusa `UPDATE` (exceto `is_current` de true para false) e `DELETE`.
- Reprocessamento: revisão `n + 1` corrente por dia, anterior marcada como não corrente, transação única, 422 com a data se um dia violar pré-condição, bloqueio por área (409).
- Ordem das verificações do cálculo: formato (400), área (404), bloqueio (409), plano da data, duplicidade (422), pré-condições (422), lacuna de histórico (422).
- Validações de plano (F, taxa do aspersor, datas, cultura, solo), plano ativo único, não sobreposição, recusa de trocar cultura ou solo com balanços e recusa de `endDate` anterior ao último dia calculado.
- Meteorologia, áreas, culturas, solos e recomendações do motor: sem mudança de contrato. O contrato do IM muda só nos nomes (tabela, rota, campos, código de pré-condição), conforme a seção "Renomeação IR para IM e I para DH".
- Valores já gravados: linhas de `applied_irrigation` (agora `manual_irrigation`) e as colunas `applied_irrigation_mm` e `ideal_irrigation_mm` de `daily_water_balance` (agora `manual_irrigation_mm` e `water_deficit_mm`) mantêm todos os valores, ids e datas.

**Scope:**
Não são afetados por esta correção:
- Qualquer consulta de balanço já gravado (`GET`), inclusive revisões.
- O primeiro dia do primeiro plano (continua sem recomendação e sem consulta de referência).
- Dias com `cycleDay = 1` de qualquer plano quanto à fórmula de DH (continua `AFDi − AFDf`).
- Dias com DH ≤ 0 (continuam sem recomendação e sem motivo, exceto no primeiro dia do primeiro plano).
- Os endpoints de áreas, culturas, solos, meteorologia e o motor de recomendação. O endpoint do IM muda só de nome e rota, sem mudar valores.

O comportamento correto para os dias afetados está na Property 1 de "Correctness Properties".

## Hypothesized Root Cause

Este é um defeito de regra ausente, não de lógica errada. As causas identificadas no código atual:

1. **TR sem dono no domínio.** `ManagementPlan` não tem o campo. `CycleDay` (`domain/model/valueobjects/CycleDay.java`) aceita qualquer inteiro maior ou igual a 1 e é só registrado (A-04 da spec histórica).
2. **Fórmula do resultado única.** `WaterBalanceCalculator.calculate` calcula `idealIrrigation = afdInitial − afdFinal` em todos os dias. A spec histórica não distinguia o primeiro dia de rega dos seguintes.
3. **Recomendação sem memória.** `recommended = !firstDayOfPlan && idealIrrigation > 0`. O calculador recebe apenas o AFDf anterior e não sabe quando foi a última recomendação do plano nem quantos dias se passaram desde o início dele. `WaterBalanceInputs` não tem onde carregar essa informação.
4. **`cycleDay` informado pelo cliente.** `WaterBalanceService.calculate` lê `input.cycleDay()` e o `reprocess` copia `old.cycleDay()`. Nada o confere com o plano.
5. **`firstDayOfPlan` com significado estreito.** O valor é calculado como `date.equals(firstPlanStart(areaId))`. O início de um plano posterior não é reconhecido como início de ciclo, por isso não há `cycleDay` derivável.
6. **Repositório sem consulta da última recomendação.** `DailyWaterBalanceRepository` não oferece "último dia corrente com `irrigation_recommended = true` no plano antes da data". O reprocessamento também não mantém essa referência ao longo da cadeia, e uma recomendação nova ou removida muda os dias seguintes.
7. **Nomes de IR e de I espalhados pelo código.** A entrada nasceu como "Irrigação Real" (IR) e o resultado como "Irrigação Ideal" (I), e os dois nomes estão em domínio, serviço, persistência, API, testes e documentação. Não é defeito de lógica: a análise do código real mostra que a entrada só é usada em AFDf (`in.precipitation().value().add(in.appliedIrrigation().value())` em `WaterBalanceCalculator`) e que o resultado só alimenta a recomendação e o Operating_Time. Os valores e as fórmulas estão corretos; os nomes não correspondem mais ao domínio, em que a entrada é a Irrigação Manual (IM) e o resultado é o Déficit Hídrico (DH). A correção é só de nomes.

**Hipótese a confirmar nos testes exploratórios:** as seis primeiras causas acima. A causa 7 é confirmada por busca textual (lista exata em "Testes existentes que mudam"). Se o cenário 3.1 falhar em outro ponto (por exemplo, o 3º dia já vier sem recomendação), refazer a análise.

## Correctness Properties

Property 1: Bug Condition - fórmula de DH, cycleDay derivado e bloqueio por intervalo mínimo

_For any_ cálculo ou reprocessamento de um dia em que a condição do defeito vale (isBugCondition retorna true), o sistema corrigido SHALL derivar `cycleDay = data − início do plano + 1` sem aceitar valor do cliente, calcular `DH = AFDi − AFDf` quando `cycleDay = 1` e `DH = (CAD × F) − AFDf` quando `cycleDay >= 2`, e definir `irrigationRecommended = (DH > 0) E (não é o primeiro dia do primeiro plano) E (daysSinceReference >= TR)`, onde `daysSinceReference = data − referência` e a referência é o último dia recomendado do mesmo plano ou, se não houver, o primeiro dia do plano. Depois de uma recomendação em D, a próxima SHALL ocorrer só a partir de D + TR. O IM (mesmo positivo) não SHALL ser referência nem contar como irrigação `[PA-19, confirmado]`. Quando `DH > 0`, o dia não é o primeiro do primeiro plano e `daysSinceReference < TR`, o resultado SHALL ter `irrigationRecommended = false`, motivo `MIN_IRRIGATION_INTERVAL_NOT_REACHED`, DH preservado com sinal e Operating_Time igual a zero. No primeiro dia do primeiro plano o motivo SHALL ser `FIRST_DAY_OF_FIRST_CYCLE`, com precedência sobre o de intervalo. O balanço SHALL ser gravado com `cycle_day`, `min_irrigation_interval_days`, `days_since_reference` e `methodologyVersion` "2.0".

**Validates: Requirements 2.3, 2.4, 2.5, 2.6, 2.7, 2.8, 2.9, 2.11, 2.13**

Property 2: Bug Condition - TR como parâmetro validado do plano

_For any_ criação ou atualização de plano de manejo, o sistema corrigido SHALL aceitar `minIrrigationIntervalDays` somente quando for um inteiro de 1 a 10, devolvê-lo nas respostas do plano e rejeitar valor ausente, não inteiro ou fora da faixa com HTTP 400 e violação no campo `minIrrigationIntervalDays`, sem criar nem alterar o plano. O banco SHALL recusar valores fora de 1 a 10. Planos criados antes da mudança SHALL ser migrados com TR = 1, e a atualização do TR SHALL valer só para cálculos e reprocessamentos posteriores.

**Validates: Requirements 2.1, 2.2, 2.9**

Property 3: Bug Condition - reprocessamento reconstrói cycleDay e referência da cadeia nova

_For any_ cadeia reprocessada a partir de uma data inicial, o sistema corrigido SHALL reconstruir os dias em ordem cronológica, derivar o `cycleDay` de cada dia, usar o TR atual do plano de cada dia, obter o dia de referência (último dia recomendado do mesmo plano) das revisões novas criadas na mesma operação para os dias reprocessados e das revisões correntes anteriores à data inicial para os dias anteriores (inclusive balanços legados, cujo `irrigationRecommended` gravado pela regra antiga serve de referência), aplicar a fórmula de DH e a regra de recomendação novas, e gravar tudo-ou-nada. O resultado do reprocessamento SHALL ser igual ao de calcular os mesmos dias em sequência com os mesmos dados.

**Validates: Requirements 2.10, 2.11**

Property 4: Bug Condition - leitura de balanço legado sem recálculo

_For any_ balanço gravado antes da V7, o sistema corrigido SHALL devolvê-lo com os valores gravados, `methodologyVersion` "1.0", `cycleDay` nulo e TR nulo, sem recalcular. Os valores antes gravados como I e IR SHALL ser devolvidos como DH (`results.waterDeficitMm`) e IM (`inputs.manualIrrigationMm`), sem alteração de valor.

**Validates: Requirements 2.12, 3.4, 3.11**

Property 5: Preservation - cálculo, apresentação e fluxo inalterados

_For any_ entrada em que a condição do defeito não vale, ou para as grandezas que a correção não altera, o sistema corrigido SHALL produzir os mesmos valores de ETc, CAD, AFDi, AFDf, Operating_Time (escala 10, `HALF_EVEN`) e apresentação (`PresentationRounding.roundMm` sobre IM e DH) que o original, SHALL manter AFDi do dia seguinte igual à AFDf do dia anterior, e SHALL manter o primeiro dia do primeiro plano sem recomendação com DH preservado. Com TR = 1, SHALL recomendar sempre que DH > 0 a partir do `cycleDay = 2`.

**Validates: Requirements 3.1, 3.2, 3.3, 3.9**

Property 6: Preservation - imutabilidade, ordem de verificações e demais regras

_For any_ operação que não envolve a regra do intervalo nem a renomeação (leitura de balanços gravados, ordem das verificações do cálculo, validações e regras de plano, meteorologia, áreas, culturas, solos e recomendações do motor, mecânica do reprocessamento), o sistema corrigido SHALL se comportar como o original, e o banco SHALL continuar recusando `UPDATE` (exceto `is_current` de true para false) e `DELETE` em `daily_water_balance`, inclusive depois da V7 e da V8.

**Validates: Requirements 3.4, 3.5, 3.6, 3.7, 3.8**

Property 7: Bug Condition - contrato da Irrigação Manual (IM) no lugar da IR

_For any_ registro, consulta ou uso do valor informado pelo usuário que entra em AFDf, o sistema corrigido SHALL tratá-lo como IM: gravar e consultar em `manual_irrigation` (`manual_irrigation_mm`, `manual_irrigation_date`), expor `POST` com upsert (data no corpo) e `GET ?from&to` somente em `/api/v1/areas/{areaId}/manual-irrigation` com o campo `manualIrrigationMm`, devolver `inputs.manualIrrigationMm` na resposta do balanço, responder 422 com `MANUAL_IRRIGATION_MISSING` e a mensagem "Não há Irrigação Manual da área na data ..." quando não houver registro (zero registrado conta como presente), calcular `AFDf = AFDi + (P + IM − ETc)` sem limitar, e nunca usar o IM como referência do intervalo `[PA-19, confirmado]`. A rota `/applied-irrigation` SHALL deixar de existir (404) `[PA-13, confirmado]`. A faixa de 0 a 1.000 mm e a escala de até 2 casas SHALL continuar valendo, com 400 para valores fora delas.

**Validates: Requirements 1.8, 2.13, 2.14, 3.8, 3.10**

Property 8: Bug Condition - contrato do Déficit Hídrico (DH) no lugar do I

_For any_ gravação, devolução ou uso do resultado calculado do dia, o sistema corrigido SHALL tratá-lo como DH: coluna `daily_water_balance.water_deficit_mm`, campo `results.waterDeficitMm` na resposta e no OpenAPI, `WaterBalanceResult.waterDeficit` no domínio, e os equivalentes em DTOs, entidade e mapeador. O sistema SHALL NOT criar tabela nem endpoint de DH, SHALL NOT aceitar DH como entrada, e nenhum nome do antigo I (`idealIrrigation`, `ideal_irrigation_mm`, `idealIrrigationMm`) SHALL aparecer no código novo, no OpenAPI nem nas respostas. Os valores de DH SHALL ser os mesmos que o I produziria pela mesma fórmula nos dias em que a fórmula não muda (`cycleDay = 1`).

**Validates: Requirements 1.9, 2.5, 2.15, 3.2, 3.11**

Property 9: Preservation - dados e imutabilidade intactos pela migração de renomeação

_For any_ linha de `applied_irrigation` e de `daily_water_balance` existente antes da V8, o sistema corrigido SHALL devolvê-la depois da V8 com os mesmos valores, ids e datas (nas colunas renomeadas), sem nenhum `UPDATE`; o trigger de imutabilidade SHALL continuar recusando `UPDATE` (exceto `is_current` de true para false) e `DELETE`, e as funções do trigger SHALL permanecer idênticas; unicidade por área e data, CHECK `>= 0` e atualização de `updated_at` da tabela renomeada SHALL continuar valendo sob os nomes novos.

**Validates: Requirements 2.14, 2.15, 3.4, 3.10, 3.11**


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
- `appliedIrrigation` (`AppliedIrrigationDepth`) → `manualIrrigation` (`ManualIrrigationDepth`), com a mensagem de nulo "IM não pode ser nula" (hoje "IR não pode ser nula") e o `@param` do Javadoc "IM, irrigação manual aplicada no dia (mm)" (hoje "IR, irrigação real aplicada no dia (mm)"). Só nome e texto: o componente continua entrando apenas em AFDf. Ver "Renomeação IR para IM e I para DH".
- Mantém a regra de `previousAfdFinal` (nulo se e somente se for o primeiro dia do primeiro plano).
- Nova invariante: se `firstDayOfFirstPlan` e `cycleContext != null`, então `cycleDay = 1`.

**Arquivo**: `src/main/java/com/irrigation/domain/waterbalance/WaterBalanceResult.java`

- O componente `idealIrrigation` vira `waterDeficit` (DH). O Javadoc "I = AFDi − AFDf" passa a "DH: `AFDi − AFDf` no `cycleDay = 1` e `(CAD × F) − AFDf` a partir do `cycleDay = 2`; com sinal, sem arredondamento". Os demais componentes (`etc`, `cad`, `afdInitial`, `afdFinal`, `recommended`, `noRecommendationReason`, `operatingTime`) não mudam. Opcionalmente ganha a invariante "motivo de intervalo implica `recommended = false`".

**Arquivo**: `src/main/java/com/irrigation/domain/waterbalance/NoRecommendationReason.java`

- Novo valor `MIN_IRRIGATION_INTERVAL_NOT_REACHED` (35 caracteres, cabe no `VARCHAR(50)` da V6).
- O Javadoc de `FIRST_DAY_OF_FIRST_CYCLE` ("independentemente do sinal de I") passa a "independentemente do sinal de DH". Nenhum nome de constante existente muda.

**Arquivo**: `src/main/java/com/irrigation/domain/waterbalance/WaterBalanceCalculator.java`

- `METHODOLOGY_VERSION = "2.0"`; `METHODOLOGY_ID` não muda.
- `calculate` exige `cycleContext != null` (`IllegalArgumentException` caso contrário, para o chamador nunca recalcular com entrada legada).
- A variável local `idealIrrigation` (hoje nas linhas 60 a 72) vira `waterDeficit`, e o Javadoc e a mensagem de `requireNonNull` citando I passam a citar DH.

```
cad          ← 0,01 × (CC − PMP) × D × Z
afdInitial   ← firstDayOfFirstPlan ? cad × F : previousAfdFinal
afdFinal     ← afdInitial + (P + IM − ETc)                                      // IM = in.manualIrrigation().value(); sem limite
waterDeficit ← cycleDay = 1 ? afdInitial − afdFinal : (cad × F) − afdFinal     // DH, sem arredondamento
positive     ← waterDeficit > 0
blocked      ← positive AND NOT firstDayOfFirstPlan AND daysSinceReference < TR   // referência = última recomendação do plano ou 1º dia do plano
recommended  ← positive AND NOT firstDayOfFirstPlan AND NOT blocked
reason       ← firstDayOfFirstPlan ? FIRST_DAY_OF_FIRST_CYCLE
             : blocked             ? MIN_IRRIGATION_INTERVAL_NOT_REACHED
             : null
operatingTime ← recommended ? waterDeficit ÷ sprinklerRate (escala 10, HALF_EVEN) : 0 (escala 10)
```

- **Só nomes mudam no restante do calculador.** A expressão de AFDf troca `in.appliedIrrigation()` por `in.manualIrrigation()`, e `idealIrrigation` vira `waterDeficit` no cálculo do tempo de funcionamento e na construção do `WaterBalanceResult`. A escala de 10 casas, o `HALF_EVEN` e o zero com escala 10 do Operating_Time não mudam. **Nenhuma fórmula foi alterada além da do DH por `cycleDay`**, que é a regra de bugfix.

**Arquivo**: `src/main/java/com/irrigation/domain/model/DailyWaterBalance.java`

- Remove o componente `CycleDay cycleDay`. O `cycleDay` passa a vir de `inputs.cycleContext()` (nulo em legado). Os construtores e `markNotCurrent` perdem o argumento. Alternativa mais conservadora: manter o componente como anulável. Escolhi remover para não haver duas fontes para o mesmo valor.
- O Javadoc "ETP, P, IR, CC, ..." passa a "ETP, P, IM, CC, ...".

**Arquivo**: `src/main/java/com/irrigation/domain/repository/DailyWaterBalanceRepository.java`

- Novo método para a referência:
  ```
  Optional<LocalDate> findLastRecommendedDate(UUID managementPlanId, LocalDate before)
  // maior balance_date < before, entre as revisões correntes do plano, com irrigation_recommended = true
  ```
  O filtro por plano já isola a área e implementa PA-05 (recomendações do plano anterior não contam). Dispensar `areaId` evita parâmetro redundante. A consulta não usa `manual_irrigation_mm`, `water_deficit_mm` nem a tabela `manual_irrigation`, conforme a regra de síntese (PA-19, confirmado): só a recomendação conta.

  **Decisão sobre o teste de uso do índice (tarefa 4.3):** o teste por `EXPLAIN` foi **mantido** (`LastRecommendedDateIntegrationTest.theExecutionPlanUsesThePartialIndex`). Ele insere cerca de 4.000 linhas, roda `ANALYZE`, usa `SET LOCAL enable_seqscan = off` dentro de uma transação e afirma que o plano da consulta menciona `idx_daily_water_balance_plan_recommended`. Só esse índice atende o filtro por plano (os outros índices da tabela são por área e data), então o resultado não depende de estimativa de custo. Passou nas 4 execuções feitas na tarefa, sem oscilação. Se um dia ficar instável, descartar o teste: a existência e o predicado do índice já são conferidos na V7 (tarefa 4.1).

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
- Passo 1 (formato): coleta `date` (obrigatório) e, se `input.cycleDay() != null`, registra a violação `cycleDay`: "é derivado do plano de manejo e não deve ser informado". As violações continuam acumuladas em um único 400. Remove a exigência de `cycleDay` e o `input == null → cycleDay obrigatório`.
- Passos 2 a 7 sem mudança de ordem. A pré-condição de ausência da entrada passa de `APPLIED_IRRIGATION_MISSING` a `MANUAL_IRRIGATION_MISSING`, com a mensagem "Não há Irrigação Manual da área na data ...".
- Passo 7b, novo, logo antes do cálculo: se `date.equals(plan.getStartDate())`, a referência é o início do plano e não há consulta; senão `balances.findLastRecommendedDate(plan.getId(), date)`, e a referência é o resultado ou, se vazio, o início do plano. A lacuna de histórico já foi verificada, então todos os dias anteriores do plano existem. Nenhuma consulta ao IM serve de referência. O IM do dia continua lido do mesmo modo de hoje (`ManualIrrigationRepository.findByAreaAndDate`, antes `AppliedIrrigationRepository`) e entra só em AFDf. IM > 0 nunca é tratado como irrigação nem como referência `[PA-19]`.
- `buildInputs` recebe o `CycleContext` e o indicador `firstDayOfFirstPlan` (mesmo cálculo de hoje: `date.equals(firstPlanStart(areaId))`).
- A gravação deixa de passar `cycleDay` ao construtor de `DailyWaterBalance`.
- Na classe, `AppliedIrrigationRepository irrigationRepository` vira `ManualIrrigationRepository manualIrrigationRepository`, `DayData.irrigation` vira `DayData.manualIrrigation`, e o Javadoc "Irrigação Real" vira "Irrigação Manual".

**`reprocess`:**
- Remove `old.cycleDay()`. Recalcula a cadeia em ordem cronológica, porque a recomendação de um dia define a referência dos seguintes (anexo, exemplo 3.4). Mantém um `ReferenceTracker` local (classe privada do serviço, `Map<UUID planId, LocalDate lastRecommended>` mais o conjunto de planos já inicializados):
  1. Ao entrar em um plano pela primeira vez na cadeia: se `date.equals(plan.startDate)`, nada a consultar (a referência será o início do plano). Senão (só ocorre no plano do primeiro dia reprocessado, quando a cadeia começa no meio dele) consulta `balances.findLastRecommendedDate(plan.getId(), startDate)`, onde `startDate` é a **data inicial do reprocessamento**. Assim só entram as revisões correntes anteriores à cadeia, que não são alteradas. As revisões antigas dos dias reprocessados, ainda correntes até o fim da operação, ficam de fora porque a consulta é estritamente anterior a `startDate`.
  2. Para cada dia, a referência é `lastRecommended[plan]` (ausente → início do plano). O `cycleDay` e o `daysSinceReference` saem de `buildCycleContext`.
  3. Depois de calcular o dia, se o resultado novo tem `recommended = true`, registra `lastRecommended[plan] = date`. Isso usa a recomendação da **revisão nova**, nunca a da revisão antiga. Se o dia deixa de recomendar, a referência anterior permanece. É isso que produz a cascata do exemplo 3.4: 19/04 deixa de recomendar, 20/04 passa a recomendar com referência 15/04, 21 a 23/04 passam a bloquear e 24/04 recomenda.
  4. **Balanços legados.** Revisões gravadas pela regra antiga e anteriores à data inicial entram pelo `irrigation_recommended` gravado, sem recálculo. Se um reprocessamento começar depois delas dentro do mesmo plano, esse valor serve de referência para a cadeia nova. O dado gravado é o fato histórico, e o comportamento é coberto por teste.
- O TR vem de `plan` (plano atual de `resolvePlan`), conforme 2.10.
- A mecânica restante (bloqueio, `markNotCurrent`, `insertAll`, abortar com 422) fica como está.

**`ManagementPlanService`:** `create` e `update` validam o TR com `v.build("minIrrigationIntervalDays", input.minIrrigationIntervalDays(), MinIrrigationInterval::fromDecimal)` junto das demais violações, antes de qualquer consulta ao banco, e passam o TR ao `ManagementPlan`. Nenhuma checagem nova com balanços gravados (PA-09: a edição do TR vale só para cálculos e reprocessamentos posteriores).

**DTOs de aplicação:**
- `ManagementPlanInput`: novo `BigDecimal minIrrigationIntervalDays`. `ManagementPlanOutput`: novo `int minIrrigationIntervalDays`.
- `CalculateWaterBalanceInput(LocalDate date, Object cycleDay)`. O campo existe só para recusar o valor `[DD-05]`.
- `WaterBalanceOutput`: `cycleDay` vira `Integer` (nulo em legado). `WaterBalanceInputsOutput` ganha `Integer minIrrigationIntervalDays` e `Integer daysSinceReference` (nulos em legado), e troca `appliedIrrigationMm` por `manualIrrigationMm`. `WaterBalanceResultsOutput` troca `idealIrrigationMm` por `waterDeficitMm`.
- `AppliedIrrigationInput/Output` → `ManualIrrigationInput/Output`.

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

-- Consulta do dia de referência: último dia corrente recomendado do plano
CREATE INDEX idx_daily_water_balance_plan_recommended
    ON daily_water_balance (management_plan_id, balance_date)
    WHERE is_current AND irrigation_recommended;
```

**Verificação da V7 contra os nomes da V8.** A V7 **ainda não existe** em `src/main/resources/db/migration` (o diretório tem V1 a V6). A verificação abaixo foi feita sobre o SQL proposto acima: ele cita apenas `management_plans.min_irrigation_interval_days`, `daily_water_balance.cycle_day_tr`, `cycle_day`, `min_irrigation_interval_days`, `days_since_reference`, `is_current`, `irrigation_recommended`, `management_plan_id` e `balance_date`. **Nenhum objeto da V7 cita `ideal_irrigation_mm`, `applied_irrigation_mm` ou a tabela `applied_irrigation`**, inclusive o índice parcial `idx_daily_water_balance_plan_recommended` e as cinco CHECK. A V8 pode renomear essas colunas sem tocar na V7, e a V7 não precisa dos nomes novos. Se o SQL da V7 mudar na implementação, essa verificação precisa ser refeita.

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
     AND b.irrigationRecommended = true AND b.balanceDate < :before
  ```
- `DailyWaterBalanceRepositoryAdapter`: implementa `findLastRecommendedDate` sobre ela.
- **Índice parcial (avaliado e adotado).** `idx_daily_water_balance_plan_recommended` cobre a consulta (`management_plan_id`, `balance_date`, só linhas correntes e recomendadas). O conjunto de linhas recomendadas é pequeno em relação ao total (no máximo uma a cada TR dias por plano), então o índice é pequeno, e o `MAX(balance_date)` com `balance_date < :before` vira uma busca no índice. A criação é DDL e não dispara o trigger de imutabilidade.
- **Necessidade da coluna `days_since_reference`.** A referência depende de outras linhas e muda quando um reprocessamento altera uma recomendação anterior. Gravar o `days_since_reference` fixa, em cada revisão, a decisão tomada com os dados vigentes na época do cálculo. O mapeador reconstrói `WaterBalanceInputs` sem consultar outras linhas, e a leitura de uma revisão antiga continua reproduzível.

**Mapeadores:**
- `ManagementPlanPersistenceMapper`: converte o TR nos dois sentidos (`new MinIrrigationInterval(entity.getMinIrrigationIntervalDays())`).
- `DailyWaterBalancePersistenceMapper.toEntity`: grava `cycleDay`, `minIrrigationIntervalDays` e `daysSinceReference` a partir de `inputs.cycleContext()`. Não grava `cycleDayTr`. Se o contexto for nulo, lança `IllegalStateException` (balanço legado nunca é reinserido). Grava `manualIrrigationMm` (antes `appliedIrrigationMm`) e `waterDeficitMm` (antes `idealIrrigationMm`).
- `DailyWaterBalancePersistenceMapper.toDomain`: se `entity.getCycleDay() != null`, monta o `CycleContext`; senão deixa `cycleContext = null` e ignora `cycle_day_tr` (PA-07: o valor antigo não é exposto). O indicador `firstDayOfFirstPlan` continua reconstruído pelo motivo `FIRST_DAY_OF_FIRST_CYCLE`, e `previousAfdFinal` continua sendo a AFDi. Ambos seguem válidos porque o motivo novo só existe fora do primeiro dia do primeiro plano. Lê `getManualIrrigationMm` e `getWaterDeficitMm`. Atualizar o Javadoc da classe.

#### 3.1 Migração V8: renomeação IR para IM e I para DH `[DD-08, PA-14, PA-15]`

**Arquivo novo**: `src/main/resources/db/migration/V8__rename_applied_irrigation_to_manual_irrigation_and_ideal_irrigation_to_water_deficit.sql`

**Decisão V7 × V8.** A renomeação fica na V8 (DD-08). A V7 não muda por causa dela. A V8 só roda depois da V7, e as duas precisam entrar no mesmo release do código, porque `spring.jpa.hibernate.ddl-auto = validate` (em `application.yml` e `application-test.yml`) faz a aplicação falhar na partida se nome de tabela ou coluna da entidade não existir no banco. Isso também significa que a versão antiga da aplicação não roda sobre o esquema da V8 (sem convivência de versões; PA-13 e PA-14 assumem corte único).

**O que o código real da V5 e da V6 contém (relido para esta revisão):**

| Objeto | Nome atual (V5/V6) | Nome novo (V8) |
|---|---|---|
| Tabela da entrada | `applied_irrigation` | `manual_irrigation` |
| Coluna do valor (`NUMERIC(8,3) NOT NULL`) | `applied_irrigation_mm` | `manual_irrigation_mm` |
| Coluna da data (`DATE NOT NULL`) | `irrigation_date` | `manual_irrigation_date` `[DD-09]` |
| Chave primária (nome implícito do PostgreSQL) | `applied_irrigation_pkey` | `manual_irrigation_pkey` |
| FK da área | `fk_applied_irrigation_area` | `fk_manual_irrigation_area` |
| UNIQUE (`area_id`, data) | `uq_applied_irrigation_area_date` (cria um índice de mesmo nome) | `uq_manual_irrigation_area_date` |
| CHECK `>= 0` | `chk_applied_irrigation_mm` | `chk_manual_irrigation_mm` |
| Trigger de `updated_at` | `trg_applied_irrigation_updated_at` | `trg_manual_irrigation_updated_at` |
| Snapshot da entrada em `daily_water_balance` (`NUMERIC(8,3) NOT NULL`, sem CHECK nem índice) | `applied_irrigation_mm` | `manual_irrigation_mm` |
| Snapshot do resultado em `daily_water_balance` (`NUMERIC NOT NULL`, sem CHECK de sinal nem índice) | `ideal_irrigation_mm` | `water_deficit_mm` |
| Sequências | nenhuma (ids `UUID DEFAULT gen_random_uuid()`) | nenhuma |
| Outros índices em `applied_irrigation` | nenhum além dos de PK e UNIQUE | nenhum |

`ALTER TABLE ... RENAME TO` não renomeia constraints, índices nem triggers, por isso cada um tem seu comando. `RENAME CONSTRAINT` de PK e UNIQUE renomeia também o índice de apoio. As expressões de CHECK e do `WHEN` do trigger guardam a coluna por referência interna e acompanham o rename.

```sql
-- Só RENAME. Nenhum UPDATE, DELETE, DROP nem recriação de função.

-- (a) Entrada: IR vira IM
ALTER TABLE applied_irrigation RENAME TO manual_irrigation;
ALTER TABLE manual_irrigation RENAME COLUMN applied_irrigation_mm TO manual_irrigation_mm;
ALTER TABLE manual_irrigation RENAME COLUMN irrigation_date TO manual_irrigation_date;       -- [DD-09]

ALTER TABLE manual_irrigation RENAME CONSTRAINT applied_irrigation_pkey TO manual_irrigation_pkey;
ALTER TABLE manual_irrigation RENAME CONSTRAINT fk_applied_irrigation_area TO fk_manual_irrigation_area;
ALTER TABLE manual_irrigation RENAME CONSTRAINT uq_applied_irrigation_area_date TO uq_manual_irrigation_area_date;
ALTER TABLE manual_irrigation RENAME CONSTRAINT chk_applied_irrigation_mm TO chk_manual_irrigation_mm;
ALTER TRIGGER trg_applied_irrigation_updated_at ON manual_irrigation RENAME TO trg_manual_irrigation_updated_at;

-- (b) Snapshot imutável: RENAME COLUMN é DDL de catálogo, não reescreve nem atualiza linhas.
ALTER TABLE daily_water_balance RENAME COLUMN applied_irrigation_mm TO manual_irrigation_mm;
ALTER TABLE daily_water_balance RENAME COLUMN ideal_irrigation_mm TO water_deficit_mm;
```

**O trigger de imutabilidade cita alguma dessas colunas pelo nome? Não (verificado em `V6__daily_water_balance.sql` e `V3__updated_at_trigger_and_utc_defaults.sql`).**
- `reject_daily_water_balance_delete()` só executa `RAISE EXCEPTION`, sem referência a coluna.
- `reject_daily_water_balance_update()` cita apenas `OLD.is_current`, `NEW.is_current` e a comparação `(to_jsonb(OLD) - 'is_current') = (to_jsonb(NEW) - 'is_current')`. Nem `applied_irrigation_mm` nem `ideal_irrigation_mm` aparecem pelo nome. A comparação por JSON usa as chaves da própria linha: depois do rename, OLD e NEW passam a ter as chaves `manual_irrigation_mm` e `water_deficit_mm` e continuam iguais entre si.
- Os dois triggers (`trg_daily_water_balance_no_delete` e `trg_daily_water_balance_no_update`) são `FOR EACH ROW` sem `WHEN` e não citam colunas.
- A única busca por `applied_irrigation|ideal_irrigation|irrigation_date` em `db/migration` encontra, fora a definição das colunas, apenas a V5 (tabela da entrada) e, na V6, a coluna `applied_irrigation_mm`, a coluna `ideal_irrigation_mm` e um comentário sobre nomes de FK. Nenhuma função, trigger, CHECK ou índice da V6 as cita.
- Logo, **a V8 não recria nenhuma das duas funções** nem os triggers. O teste de integração confere isso comparando `pg_get_functiondef` antes e depois (ver "Integration Tests"). Se uma revisão futura da função passar a citar uma dessas colunas, a V8 precisará de `CREATE OR REPLACE FUNCTION`, e o teste falhará, que é a intenção.
- A função `set_updated_at()` (V3) só escreve `NEW.updated_at`, e o `WHEN (OLD.* IS DISTINCT FROM NEW.*)` do trigger da tabela renomeada não cita colunas. Nada a recriar.
- O comentário da V6 sobre os nomes `fk_*` (o `ForeignKeyViolationTranslator` verifica `applied_irrigation` antes de `water_balance`) fica como está: migrações aplicadas não são editadas, para não alterar o checksum do Flyway (V1 a V7 permanecem byte a byte). O tradutor é ajustado no código `[DD-10]`.

**Snapshot e dados:**
- Balanços gravados continuam como estão. `RENAME COLUMN` não toca linhas, não dispara trigger de linha e não altera `calculated_at`, `revision` nem `is_current`.
- A `applied_irrigation` existente mantém `id`, `area_id`, data, valor, `created_at` e `updated_at`. A V8 não executa `UPDATE`, então `updated_at` não muda.
- Atomicidade: o PostgreSQL tem DDL transacional e o Flyway executa a V8 em uma transação. Se qualquer `RENAME` falhar, nenhum é aplicado. Os `RENAME` são rápidos (só catálogo), mas pedem `ACCESS EXCLUSIVE` por instantes nas duas tabelas.
- **Rollback.** Não há `undo` no Flyway Community. A reversão manual da V8 é o conjunto inverso de `RENAME`, sem perda de dados, e a da V7 é a remoção das colunas e constraints novas. Por isso estão em migrações separadas. Registrar os dois scripts inversos no README (seção de operação) ou num ADR, sem versioná-los em `db/migration`.
- A V8 não depende da V7 em nenhum objeto (ver "Verificação da V7 contra os nomes da V8").

**Colisões de nomes `[PA-12]`.** O `ForeignKeyViolationTranslator.referenceType` testa trechos do nome da constraint, nesta ordem atual: `management_plan`, `daily_weather`, `applied_irrigation`, `water_balance`, `recommendation`. Com a V8, o terceiro teste passa a ser `manual_irrigation` `[DD-10]`, e a ordem fica `management_plan`, `daily_weather`, `manual_irrigation`, `water_balance`, `recommendation`.
- **Nenhuma constraint de `daily_water_balance` pode conter `manual_irrigation` no nome.** Se contivesse, a exclusão de área bloqueada por um balanço seria traduzida como "irrigações manuais" em vez de "balanços hídricos". As constraints atuais (V6) são `fk_daily_water_balance_area`, `fk_daily_water_balance_crop`, `fk_daily_water_balance_soil_profile`, `fk_daily_water_balance_plan`, `uq_daily_water_balance_revision`, `chk_daily_water_balance_cycle_day`, `chk_daily_water_balance_operating_time` e `chk_daily_water_balance_revision`. As da V7 são `chk_daily_water_balance_cycle_day_derived`, `chk_daily_water_balance_min_interval`, `chk_daily_water_balance_days_since_reference`, `chk_daily_water_balance_interval_all_or_none` e `chk_daily_water_balance_single_cycle_day_origin`. Nenhuma contém `manual_irrigation` (`min_interval` e `min_irrigation_interval` não casam com o trecho), e as colunas renomeadas não dão nome a constraint alguma (nenhuma CHECK nem índice as usa).
- **As constraints da tabela `manual_irrigation` não contêm `management_plan` nem `daily_weather`** (`fk_manual_irrigation_area`, `uq_manual_irrigation_area_date`, `chk_manual_irrigation_mm`), logo caem no ramo certo, que vem antes de `water_balance`. Elas também não contêm `water_balance`.
- `water_deficit` não é trecho testado por nenhum ramo do tradutor, e nenhuma constraint o contém. Mesmo assim, o teste abaixo trava a regra para o futuro.
- **A ordem dos testes continua correta.** O `ForeignKeyViolationTranslatorTest` cobre cada constraint de FK de `daily_water_balance` (`balanços hídricos`), de `management_plans` (`planos de manejo`), de `daily_weather` (`dados meteorológicos diários`) e `fk_manual_irrigation_area` (`irrigações manuais`). Um teste de integração consulta `pg_constraint` e afirma que nenhum nome de constraint de `daily_water_balance` contém `manual_irrigation`.

**Entidades e persistência (nomes novos):**
- `AppliedIrrigationEntity` → `ManualIrrigationEntity`: `@Table(name = "manual_irrigation")`, `@Column(name = "manual_irrigation_date")` no campo `manualIrrigationDate`, `@Column(name = "manual_irrigation_mm", precision = 8, scale = 3)` no campo `manualIrrigationMm`.
- `DailyWaterBalanceEntity`: `appliedIrrigationMm` → `manualIrrigationMm` (`@Column(name = "manual_irrigation_mm", nullable = false, updatable = false, precision = 8, scale = 3)`) e `idealIrrigationMm` → `waterDeficitMm` (`@Column(name = "water_deficit_mm", nullable = false, updatable = false)`), com getters e setters.
- `AppliedIrrigationJpaRepository` → `ManualIrrigationJpaRepository`: o `upsert` nativo (`INSERT INTO applied_irrigation (id, area_id, irrigation_date, applied_irrigation_mm) ... ON CONFLICT (area_id, irrigation_date)`) passa a citar `manual_irrigation (id, area_id, manual_irrigation_date, manual_irrigation_mm) ... ON CONFLICT (area_id, manual_irrigation_date)`. Métodos derivados do Spring Data que citam `irrigationDate` passam a citar `manualIrrigationDate`.
- `AppliedIrrigationRepositoryAdapter` → `ManualIrrigationRepositoryAdapter`; `AppliedIrrigationPersistenceMapper` → `ManualIrrigationPersistenceMapper`.
- `DailyWaterBalancePersistenceMapper`: `getAppliedIrrigationMm`/`setAppliedIrrigationMm` e `AppliedIrrigationDepth` passam a `getManualIrrigationMm`/`setManualIrrigationMm` e `ManualIrrigationDepth`; `getIdealIrrigationMm`/`setIdealIrrigationMm` passam a `getWaterDeficitMm`/`setWaterDeficitMm`.
- `ForeignKeyViolationTranslator.referenceType`: troca o ramo `applied_irrigation` → "irrigações reais" por `manual_irrigation` → "irrigações manuais" `[DD-10]`.

#### 4. API, DTOs e OpenAPI

- `ManagementPlanRequest`: novo `BigDecimal minIrrigationIntervalDays`, `@Schema(description = "Intervalo mínimo de rega (TR) em dias, inteiro de 1 a 10 (obrigatório)", example = "4", minimum = "1", maximum = "10")`. Atualizar o Javadoc ("na atualização, mudam F, taxa, TR e `endDate`"). Sem anotações Bean Validation, no padrão atual.
- `ManagementPlanResponse`: novo `int minIrrigationIntervalDays`. O `ManagementPlanDtoMapper` (MapStruct, `unmappedTargetPolicy = ERROR`) mapeia por nome, desde que o `ManagementPlanOutput` use o mesmo nome `minIrrigationIntervalDays`.
- `CalculateWaterBalanceRequest`: remove a documentação de `cycleDay` como campo do contrato. Mantém `Object cycleDay` com `@Schema(hidden = true)` apenas para detectar o envio `[DD-05]`. A descrição de `date` e a do `@Operation` de `/calculate` passam a dizer que o `cycleDay` é derivado do plano e que enviá-lo gera 400.
- `DailyWaterBalanceResponse`: `cycleDay` vira `Integer`, com descrição "Dia do ciclo derivado do plano (data − início do plano + 1); nulo em balanços anteriores à regra do intervalo", `nullable = true`. `InputsResponse` ganha `Integer minIrrigationIntervalDays` e `Integer daysSinceReference`, ambos `nullable = true` `[DD-01]`, e troca `appliedIrrigationMm` por **`manualIrrigationMm`** (`@Schema(description = "Irrigação manual IM em mm")`, antes "Irrigação real IR em mm"). `ResultsResponse` troca `idealIrrigationMm` por **`waterDeficitMm`** (`@Schema(description = "Déficit hídrico DH (resultado) em mm")`, antes "Irrigação ideal I (resultado) em mm"). O Javadoc da classe ("`idealIrrigationMm` (I, resultado) e `appliedIrrigationMm` (IR, entrada) são distintos") passa a "`waterDeficitMm` (DH, resultado) e `manualIrrigationMm` (IM, entrada) são distintos". O texto de `noRecommendationReason` lista os dois motivos. `methodologyVersion` ganha exemplo "2.0".
- `WaterBalanceDtoMapper`: ajuste do `toInput` (campo `cycleDay`) e do mapeamento da resposta.
- `GlobalExceptionHandler`: sem mudança. A violação de `cycleDay` sai do serviço como `ValidationFailedException`, que já vira 400 com `violations[]`.

**Endpoint do IM `[PA-12, PA-13]`:**

| Antes | Depois |
|---|---|
| `AppliedIrrigationController`, `@RequestMapping("/api/v1/areas/{areaId}/applied-irrigation")`, `@Tag(name = "Irrigação real", description = "Lâmina de irrigação efetivamente aplicada por dia e área")` | `ManualIrrigationController`, `@RequestMapping("/api/v1/areas/{areaId}/manual-irrigation")`, `@Tag(name = "Irrigação manual", description = "Irrigação manual (IM) informada por dia e área, usada em AFDf")` |
| `POST` upsert, data no corpo, 200 | idêntico (200 com o registro persistido), `manualIrrigationMm` no corpo |
| `GET ?from&to`, até 366 dias | idêntico |
| `AppliedIrrigationRequest` / `AppliedIrrigationResponse` (`date`, `appliedIrrigationMm`) | `ManualIrrigationRequest` / `ManualIrrigationResponse` (`date`, `manualIrrigationMm`) |
| `AppliedIrrigationDtoMapper` (MapStruct, `unmappedTargetPolicy = ERROR`) | `ManualIrrigationDtoMapper`, mesmo padrão |
| `AppliedIrrigationInput` / `AppliedIrrigationOutput` (aplicação) | `ManualIrrigationInput` / `ManualIrrigationOutput` |

- **Não existe endpoint de DH.** O DH só aparece na resposta do balanço (`results.waterDeficitMm`). Não há `POST` nem `GET` de DH, e um corpo com `waterDeficitMm` enviado a `/manual-irrigation` não é lido como entrada: `manualIrrigationMm` ausente gera 400 com violação nesse campo.
- **Descrições e exemplos do OpenAPI:** `@Operation` do `POST` ("Registra a irrigação manual de um dia (upsert)"), do `GET` ("Lista a irrigação manual de um período"), `@Schema` de `manualIrrigationMm` ("Irrigação manual IM em mm, de 0 a 1.000, até 2 casas decimais; zero é válido", exemplo `12.50`). O `@Operation` de `/water-balance/calculate` passa a dizer "Exige meteorologia, irrigação manual, plano de manejo e dados de solo e cultura". As mensagens de violação do serviço passam a "irrigação manual não pode ser negativa", "deve ser no máximo 1.000 mm" e "deve ter no máximo 2 casas decimais", e o campo da violação é `manualIrrigationMm`.
- **Endpoint antigo removido (404) `[PA-13, confirmado]`.** `/api/v1/areas/{areaId}/applied-irrigation` não existe mais: sem controlador, sem alias, sem aceitar `appliedIrrigationMm`. Os campos `inputs.appliedIrrigationMm` e `results.idealIrrigationMm` também somem da resposta do balanço. Clientes atuais quebram, o que é registrado como mudança de contrato no README, no mesmo formato do aviso sobre culturas.
- **Risco a verificar no teste do endpoint antigo:** com `ResponseEntityExceptionHandler` (já usado pelo `GlobalExceptionHandler`), um `GET` a rota inexistente gera `NoResourceFoundException` e 404. Para `POST`, o handler de recursos estáticos do Spring Boot pode responder 405 (método não suportado) em vez de 404. **Isso só se resolve rodando o teste**, e não foi verificado neste design. O teste de integração do endpoint antigo cobre `GET` e `POST`. Se o `POST` devolver 405, a correção cabe ao implementador, com aprovação do usuário, e não muda o contrato do IM: opções são aceitar 405 na rota removida (contraria o "404" assumido no PA-13) ou tratar `HttpRequestMethodNotSupportedException` de rotas sem mapeamento como 404 no `GlobalExceptionHandler`.
- **Alternativa ao PA-13 (depreciação):** manter `/applied-irrigation` por um período, como `@Deprecated` (`@Operation(deprecated = true)`) delegando ao `ManualIrrigationService`, com um mapeamento do campo antigo `appliedIrrigationMm` para `manualIrrigationMm` no DTO antigo, e a resposta do balanço devolvendo os dois nomes (`appliedIrrigationMm`/`manualIrrigationMm`, `idealIrrigationMm`/`waterDeficitMm`) por um tempo. Efeito: nenhum cliente quebra de imediato, mas o OpenAPI continua mencionando a terminologia antiga (o teste "OpenAPI sem menção antiga" seria restrito às rotas e campos novos), há dois controladores para manter, e a remoção vira uma segunda mudança de contrato. Não adotado: o usuário confirmou a remoção no PA-13.

#### 5. Renomeação IR para IM e I para DH: domínio, aplicação e testes `[PA-12, PA-18]`

Renomeação mecânica, sem mudança de valores nem de regra. Tarefas em grupo próprio, separado da regra do intervalo.

| Camada | Antes | Depois |
|---|---|---|
| Value object | `domain/model/valueobjects/AppliedIrrigationDepth` (0 a 1.000, até 2 casas, zero válido) | `ManualIrrigationDepth` (mesmas regras; mensagens "irrigação manual ...") |
| Agregado | `domain/model/AppliedIrrigation` (`id`, `areaId`, `date`, `depth`) | `ManualIrrigation` |
| Porta | `domain/repository/AppliedIrrigationRepository` (`upsert`, `findByAreaAndDate`, `findByAreaAndPeriod`) | `ManualIrrigationRepository` (mesmos métodos) |
| Entradas do calculador | `WaterBalanceInputs.appliedIrrigation` | `WaterBalanceInputs.manualIrrigation` |
| Resultado do calculador | `WaterBalanceResult.idealIrrigation` | `WaterBalanceResult.waterDeficit` |
| Cálculo de AFDf | `afdInitial + (P + appliedIrrigation − ETc)` | `afdInitial + (P + manualIrrigation − ETc)`. Mesmo valor. |
| Pré-condição | `PreconditionsNotMetException.Code.APPLIED_IRRIGATION_MISSING`, "Não há Irrigação Real da área na data ..." | `Code.MANUAL_IRRIGATION_MISSING`, "Não há Irrigação Manual da área na data ...". Mesma posição no enum e mesma regra de agregação (`fields` vazio). |
| Serviço da entrada | `AppliedIrrigationService` (entidade "Irrigação real") | `ManualIrrigationService` (entidade "Irrigação manual"). Mesmas verificações: validação (400), área (404); data não posterior à atual em UTC; período de até 366 dias. |
| Serviço do balanço | `WaterBalanceService` (`AppliedIrrigationRepository irrigationRepository`, `DayData.irrigation`, Javadoc "Irrigação Real") | `ManualIrrigationRepository manualIrrigationRepository`, `DayData.manualIrrigation`, Javadoc "Irrigação Manual" |
| DTOs de aplicação | `AppliedIrrigationInput/Output`; `WaterBalanceOutput.appliedIrrigationMm` e `idealIrrigationMm` | `ManualIrrigationInput/Output`; `WaterBalanceOutput.manualIrrigationMm` e `waterDeficitMm`; `PresentationRounding.roundMm` aplicado igual |
| Entidade e coluna do resultado | `DailyWaterBalanceEntity.idealIrrigationMm` / `ideal_irrigation_mm` | `waterDeficitMm` / `water_deficit_mm` |
| Resposta HTTP | `inputs.appliedIrrigationMm`, `results.idealIrrigationMm` | `inputs.manualIrrigationMm`, `results.waterDeficitMm` |
| Javadoc de `DailyWaterBalance` | "ETP, P, IR, CC, ..." | "ETP, P, IM, CC, ..." |

- **Operating_Time, arredondamento e política de apresentação só mudam de nome.** `PresentationRounding.roundMm` (2 casas, `HALF_UP`) continua aplicado ao IM (em `inputs`) e ao DH (em `results`) como era à IR e ao I, o Operating_Time continua `DH ÷ Sprinkler_Rate` (escala 10, `HALF_EVEN`), calculado só quando há recomendação, e nenhuma outra classe de apresentação cita IR ou I. A conferência foi feita em `WaterBalanceOutput` (`roundMm(in.appliedIrrigation().value())` e `roundMm(r.idealIrrigation())`) e em `WaterBalanceCalculator`.
- **IM > 0 não é irrigação para o intervalo.** Nenhuma classe nova ou renomeada trata IM positivo como irrigação aplicada, como referência do intervalo ou como motivo de recomendação `[PA-19]`. A consulta de referência usa apenas `irrigation_recommended` e é coberta por teste que varia só o IM (ver "Property-Based Tests").
- **Reprocessamento.** Só a origem do valor muda de nome: o reprocessamento lê o IM atual por `ManualIrrigationRepository.findByAreaAndDate`. A regra de referência (último dia recomendado, cadeia nova em memória, revisões correntes antes da data inicial) já está descrita em "Serviço" e não muda. Corrigir um IM continua só valendo para o reprocessamento (o balanço gravado guarda o snapshot em `manual_irrigation_mm`).

#### 6. Documentação (fora do código) `[PA-18]`

Atualizar, depois da aprovação deste design:
- Spec `irrigation-water-balance-module`: glossário (TR; IR vira IM; I vira DH), Requisitos 4, 6, 7 (itens 1 e 4), 8.3, 9 (itens 1, 2 e 6), 11, 12.1 e 13, a tabela de colunas (`ideal_irrigation_mm`, `applied_irrigation_mm`), DTOs (`idealIrrigationMm`, `appliedIrrigationMm`), fluxo, DP-03 (resolvido: TR é parâmetro do plano, de 1 a 10), A-04 (substituída por esta spec), design, diagramas, OpenAPI e `tasks.md` (por exemplo a tarefa 19.1).
- `README.md` (confirmado por busca): 
  - linha 129: "irrigação ideal I" → "déficit hídrico DH";
  - linha 140 (passo 3): "irrigação real IR (`appliedIrrigationMm`)" → "irrigação manual IM (`manualIrrigationMm`)";
  - linha 141 (passo 4): `cycleDay` deixa de ser informado (é derivado do plano);
  - linha 142 (passo 5): reprocessamento cita "IR" → "IM";
  - linha 146: "mesmo que I seja positivo" → "mesmo que DH seja positivo";
  - linhas 160 e 161 (tabela de endpoints): `/applied-irrigation` → `/manual-irrigation` ("Registra a irrigação manual do dia (upsert)");
  - linhas 194 a 199 (exemplos `curl`): rota e campo `manualIrrigationMm`;
  - linha 213: `inputs.appliedIrrigationMm` → `inputs.manualIrrigationMm`;
  - linha 219: `results.idealIrrigationMm` → `results.waterDeficitMm`;
  - linha 230: "I = 5,00 mm" → "DH = 5,00 mm", e o corpo com `cycleDay: 2` deixa de existir (só `date`);
  - linhas 284, 288 e 299 (pré-condições): `APPLIED_IRRIGATION_MISSING` → `MANUAL_IRRIGATION_MISSING`, "irrigação real" → "irrigação manual", e a mensagem "Não há Irrigação Manual da área na data ...";
  - exemplo de resposta com versão "2.0", `cycleDay`, `minIrrigationIntervalDays` e o plano com `minIrrigationIntervalDays`;
  - aviso de mudança de contrato (rota e campos do IM e do DH, rota antiga 404), no formato do aviso sobre culturas, e os scripts inversos de rollback das V7 e V8.
- ADR-006 (versão da metodologia "2.0", e menções a Irrigação Real e a I, se houver). A busca nos ADRs 001 a 006 feita na revisão anterior não encontrou "IR", "Irrigação Real" nem `applied`, então a renomeação não os altera; refazer a busca por `ideal` na implementação. Se o usuário quiser, um ADR novo para a regra do intervalo e para a renomeação IR para IM e I para DH (inclui a decisão V7 × V8).

## Testing Strategy

### Validation Approach

Duas fases: primeiro obter contraexemplos no código **não corrigido**, depois verificar a correção e a preservação. Os testes de propriedade usam jqwik 1.9.0, os de integração usam `@Tag("integration")` com Testcontainers, e a meta de cobertura de linha de 80% do JaCoCo continua valendo só para a tarefa `test`.

### Exploratory Bug Condition Checking

**Goal**: mostrar o defeito antes da correção e confirmar ou refutar as seis causas da seção "Hypothesized Root Cause".

**Test Plan**: como o código antigo não tem TR, os testes exploratórios usam a API antiga (enviando `cycleDay = 1, 2, 3...` no `WaterBalanceServiceHarness`) e afirmam os valores **esperados** do anexo. Rodam sobre o código atual e devem falhar. Depois de corrigidos, são reescritos na API nova e passam a ser os testes de regressão. Um teste no calculador atual (`WaterBalanceCalculator`), com as entradas do cenário 3.1, bastaria para as causas 2 e 3.

**Test Cases**:
1. **3º dia com TR = 4** (cenário 3.1): afirma `irrigationRecommended = false` e motivo de intervalo (falha: recomenda com I = 8).
2. **2º dia do plano**: afirma DH = 16 (falha: o resultado atual, I, é 8).
3. **Troca de plano** (cenário 3.3): afirma `cycleDay = 1` no início do plano B e referência reiniciada (falha: depende do valor enviado).
4. **`cycleDay` incompatível**: envia `cycleDay = 1` no 3º dia e afirma 400 (falha: aceita e grava).
5. **Reprocessamento em cascata** (cenário 3.4, IM de 19/04 corrigido de 0 para 40; no código atual, o antigo `appliedIrrigationMm`): afirma que 19/04 deixa de recomendar, 20/04 passa a recomendar, 23/04 passa a bloquear e 24/04 recomenda (falha: reaproveita `old.cycleDay()`, aplica a regra antiga e mantém as recomendações).
6. **Valor limite de TR** (edge): TR = 1 e TR = 10 no plano (não compila ou falha no código atual, o que confirma a causa 1).
7. **Contrato do IM** (causa 7): `POST /api/v1/areas/{areaId}/manual-irrigation` com `manualIrrigationMm = 0` deve responder 200 (falha: 404 no código atual, que só tem `/applied-irrigation`).
8. **Pré-condição renomeada**: dia sem IM deve gerar 422 com `MANUAL_IRRIGATION_MISSING` e a mensagem nova (falha: devolve `APPLIED_IRRIGATION_MISSING`).
9. **Resposta do balanço**: `inputs.manualIrrigationMm` e `results.waterDeficitMm` presentes, `inputs.appliedIrrigationMm` e `results.idealIrrigationMm` ausentes (falha: o inverso).
10. **IM não é referência** (edge, PA-19): IM = 40 em 19/04, cenário 3.2, com a regra nova (só falha depois da regra de intervalo; no código atual a recomendação em dias consecutivos já a esconde).

**Expected Counterexamples**:
- Recomendação em dias consecutivos, resultado igual a `AFDi − AFDf` no 2º dia, `cycleDay` aceito sem conferência, nomes de IR e de I na rota, no esquema e na resposta.
- Possíveis causas: as seis hipóteses. Se o 3º dia já vier sem recomendação, a causa 3 está refutada e é preciso reanalisar.

### Fix Checking

**Goal**: para toda entrada em que a condição do defeito vale, o código corrigido produz o comportamento esperado.

**Pseudocode:**
```
FOR ALL X WHERE isBugCondition(X) DO
  r ← calculate'(X)
  ASSERT r.cycleDay = X.data − X.plano.inicio + 1
  ASSERT (r.cycleDay = 1 AND r.DH = AFDi − AFDf) OR (r.cycleDay >= 2 AND r.DH = CAD×F − AFDf)
  ASSERT r.AFDf = r.AFDi + (P + r.IM − r.ETc)
  ASSERT r.recommended = (r.DH > 0 AND NOT primeiroDiaDoPrimeiroPlano AND r.daysSinceReference >= TR)
  ASSERT (r.DH > 0 AND NOT primeiroDiaDoPrimeiroPlano AND r.daysSinceReference < TR)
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
  ASSERT F(X) = F'(X)    // ETc, CAD, AFDi, AFDf, DH (antes I) do 1º dia, Operating_Time, ordem das validações
END FOR
```

**Testing Approach**: testes de propriedade, porque geram muitas combinações e pegam bordas (DH zero, IM zero, planos de 1 dia). Como `F` deixa de existir depois da correção, o oráculo é um calculador de referência escrito no teste com as fórmulas antigas de ETc, CAD, AFDi, AFDf e Operating_Time (ver Property 5 e Property 6).

**Test Plan**: observar o comportamento no código atual e fixar em testes: primeiro dia do primeiro plano, `cycleDay = 1`, DH ≤ 0, leitura de balanços, ordem de verificações, reprocessamento tudo-ou-nada.

**Test Cases**:
1. **Primeiro dia do primeiro plano**: AFDi = CAD × F, sem recomendação, motivo `FIRST_DAY_OF_FIRST_CYCLE`, DH preservado, para qualquer TR.
2. **TR = 1**: recomenda sempre que DH > 0 a partir do `cycleDay = 2`.
3. **Leitura de balanço legado** (V6): valores gravados, versão "1.0", `cycleDay` e TR nulos.
4. **Imutabilidade**: `UPDATE` e `DELETE` recusados depois da V7 e da V8, e `is_current` true → false aceito.
5. **Ordem das verificações do cálculo**: 400, 404, 409, 422 na sequência atual. A ordem real do código é: formato (400), área (404), bloqueio (409), data fora de plano (422), balanço corrente já existente (422), pré-condições (422) e lacuna de histórico (422).
6. **IM com os mesmos valores**: faixa 0 a 1.000 mm, escala de 2 casas, zero válido, upsert por área e data, data futura (UTC) recusada e 404 em área inexistente: observados no `AppliedIrrigationServiceTest` atual e repetidos no `ManualIrrigationServiceTest` com os mesmos valores esperados.
7. **Valores numéricos da fórmula de AFDf**: os testes de propriedade de AFDf, AFDi e conservação produzem os mesmos números depois da renomeação (só muda o nome do componente, de `appliedIrrigation` para `manualIrrigation`).
8. **Operating_Time e apresentação**: os mesmos valores e a mesma escala depois da renomeação do dividendo (`idealIrrigation` → `waterDeficit`) e dos campos arredondados.

### Unit Tests

- `MinIrrigationInterval`: aceita 1 a 10, rejeita 0, 11, negativos, fracionário (`2.5`) e valores enormes sem `ArithmeticException`; aceita `4.0`.
- `ManagementPlan`: TR obrigatório; `updateParameters` com TR; nada muda se alguma validação falhar.
- `CycleContext`: invariantes (`0 <= daysSinceReference <= cycleDay − 1`, nenhum nulo).
- `WaterBalanceInputs`: combinações de `firstDayOfFirstPlan`, `previousAfdFinal` e `cycleContext`; `manualIrrigation` obrigatório (nulo lança `NullPointerException` com "IM não pode ser nula").
- `WaterBalanceResult`: componente `waterDeficit`.
- `WaterBalanceCalculator`: cenários 3.1 e 3.2 do anexo, dia limite, DH = 0, DH < 0, primeiro dia do primeiro plano com TR alto, `cycleDay = 1` de plano posterior.
- `WaterBalanceService.calculate`: `cycleDay` derivado; violação de `cycleDay` junto com `date` ausente; referência pela última recomendação do plano (`findLastRecommendedDate`); IM > 0 sem recomendação não vira referência; início de plano sem consulta; troca de plano com recomendações do plano anterior ignoradas.
- `WaterBalanceService.reprocess`: referência vinda da cadeia nova (`ReferenceTracker`); recomendação removida mantém a referência anterior; cascata do exemplo 3.4; TR atualizado do plano; abort tudo-ou-nada; **legado:** `irrigation_recommended` gravado pela regra antiga, anterior à data inicial, serve de referência.
- `ManagementPlanService`: criar e atualizar com TR válido e inválido (violações acumuladas com as demais); atualização do TR com balanços gravados.
- Mapeadores: `ManagementPlanPersistenceMapper` e `DailyWaterBalancePersistenceMapper`, balanço novo e legado, com `manualIrrigationMm` e `waterDeficitMm`.
- `ManualIrrigationDepth` (antes `AppliedIrrigationDepth`): aceita 0 e 1.000, rejeita negativo, acima de 1.000 e mais de 2 casas; mensagens "irrigação manual ...".
- `ManualIrrigation` e `ManualIrrigationPersistenceMapper` (round-trip da entidade com `manualIrrigationDate` e `manualIrrigationMm`).
- `ManualIrrigationService`: upsert (200 com id estável na regravação), validação acumulada em `manualIrrigationMm` e `date`, data futura recusada, 404 de área inexistente, período de até 366 dias, `from` posterior a `to` recusado.
- `WaterBalanceService`: pré-condição `MANUAL_IRRIGATION_MISSING` com a mensagem "Não há Irrigação Manual da área na data ..." (inclui o dia com IM = 0 presente e o dia sem registro), agregada com as demais pré-condições na ordem atual.
- `ManualIrrigationController` (MockMvc): 200 no upsert e no GET por período, 400 com `violations[]` em `manualIrrigationMm`, 404 em área inexistente.
- `WaterBalanceController` (MockMvc): `results.waterDeficitMm` e `inputs.manualIrrigationMm` na resposta, distintos entre si; `idealIrrigationMm` e `appliedIrrigationMm` ausentes.
- `ForeignKeyViolationTranslator`: `fk_manual_irrigation_area` produz "irrigações manuais", cada FK de `daily_water_balance` continua produzindo "balanços hídricos", e o nome antigo `fk_applied_irrigation_area` deixa de ter ramo próprio. Afirma a ordem `management_plan`, `daily_weather`, `manual_irrigation`, `water_balance`, `recommendation`.

### Property-Based Tests

Novos testes de propriedade (jqwik), um por regra:

- **Fórmula de DH** (Property 1): para qualquer entrada válida, `waterDeficit` obedece ao ramo de `cycleDay`. Estende `WaterBalanceArbitraries` com `CycleContext` (TR de 1 a 10, `cycleDay` de 1 a 60, `daysSinceReference` de 0 a `cycleDay − 1`).
- **Regra de recomendação** (Property 1): `recommended = (DH > 0) E (não é primeiro dia do primeiro plano) E (daysSinceReference >= TR)`, motivo e Operating_Time coerentes com a tabela de precedência.
- **Monotonia em TR** (Property 1): para as mesmas entradas, se TR1 < TR2 e o dia é recomendado com TR2, também é com TR1.
- **Derivação do `cycleDay` e da referência** (Properties 1 e 3): para qualquer sequência de meteorologia e IM diários e datas de início de plano, o `daysSinceReference` calculado pelo serviço é igual ao de um oráculo simples sobre a sequência de recomendações do próprio plano (último dia recomendado, ou início do plano), e o `cycleDay` é `data − início + 1`. Inclui a propriedade de que, depois de uma recomendação em D, nenhuma outra ocorre antes de D + TR dentro do plano.
- **IM não é irrigação nem referência** (Properties 1 e 7, PA-19): para qualquer sequência de meteorologia e IM, variar só o IM não muda a referência de um dia a não ser pelas recomendações que o próprio IM provoca ao alterar AFDf e, por consequência, DH; em particular, IM > 0 num dia sem recomendação nunca zera `daysSinceReference` desse dia nem dos seguintes. O oráculo do teste usa só a lista de dias recomendados.
- **Equivalência do reprocessamento** (Property 3): reprocessar sem mudar dados reproduz os mesmos valores do cálculo sequencial (adapta `ReprocessChainEquivalencePropertyTest`); reprocessar com IM (ou meteorologia) alterada em um dia equivale a recalcular a cadeia do zero com os dados novos, inclusive quando a mudança remove ou cria recomendações e desloca a referência dos dias seguintes.
- **Validação do TR** (Property 2): aceito se e somente se for inteiro de 1 a 10 (inclui `RangeLimitsPropertyTest` do plano).
- **Continuidade e conservação** (Property 5): `AFDi(d+1) = AFDf(d)` e `AFDf = AFDi + (P + IM − ETc)` em cadeias com troca de plano (adapta `AfdContinuityPropertyTest` e `WaterBalanceConservationPropertyTest`).
- **Preservação com TR = 1** (Property 5): contra o oráculo com as fórmulas antigas, ETc, CAD, AFDi, AFDf e Operating_Time coincidem; DH coincide com o antigo I em `cycleDay = 1`; a recomendação coincide nas entradas com DH > 0 a partir do `cycleDay = 2`.
- **AFDf com IM** (Property 7): `AFDf = AFDi + (P + IM − ETc)` para qualquer IM em 0 a 1.000 (sem limite superior em AFDf), com zero e com IM que leva AFDf a positivo (adapta `WaterBalanceConservationPropertyTest`).
- **Validação do IM** (Property 7): aceito se e somente se estiver em 0 a 1.000 com até 2 casas (adapta `RangeLimitsPropertyTest` e `RangeSpec`).
- **Unicidade por área e data e janela de período** (Property 7): adaptam `DailyInputsUniquenessPropertyTest` e `PeriodQueryPropertyTest` ao IM, sem mudar as propriedades.
- **DH calculado, nunca informado** (Property 8): para qualquer entrada, `waterDeficit` do resultado é função só das entradas do dia, do `cycleContext` e de AFDf; nenhuma entrada de DH existe em `WaterBalanceInputs`.
- **Round-trip de persistência** (Properties 1, 4 e 8): `BalancePersistenceRoundTripPropertyTest` com `CycleContext`, `manualIrrigation` e `waterDeficit`; balanço legado vira `cycleContext = null` e volta igual.

### Integration Tests

- **Migração V7** (`@Tag("integration")`): migrar até a V6 com um plano e balanços (inclusive uma revisão não corrente), aplicar a V7 e verificar: plano com TR = 1; balanço legado intacto (`cycle_day_tr` mantido, colunas novas nulas); `DEFAULT` removido (inserir plano sem TR falha); CHECK de 1 a 10 do plano e as CHECK novas do balanço (inclusive todas-ou-nenhuma e origem única); `UPDATE` de coluna nova e de `cycle_day_tr` recusado pelo trigger; `is_current` true → false aceito; `DELETE` recusado.
- **Ciclo da API** (`WaterBalanceCycleApiIntegrationTest`): cenários 3.1 e 3.2 ponta a ponta com plano de TR = 4, verificando `cycleDay`, `inputs.minIrrigationIntervalDays`, `inputs.daysSinceReference`, `results.waterDeficitMm`, motivo e versão "2.0".
- **Troca de plano**: dois planos em sequência com TRs diferentes (cenário 3.3).
- **Reprocessamento**: cascata do cenário 3.4 ponta a ponta (IM de 19/04 corrigido); TR do plano alterado entre o cálculo e o reprocessamento; dias anteriores à data inicial não mudam e fornecem a referência pelas revisões correntes; revisões `n + 1`.
- **Legado como referência**: balanços V6 com `irrigation_recommended = true` gravado pela regra antiga, dentro do mesmo plano e antes da data inicial; reprocessar a partir de um dia posterior usa esse valor como referência e grava revisões "2.0" coerentes com ele.
- **Consulta de referência** (`findLastRecommendedDate`): só revisões correntes, só o mesmo plano, estritamente antes da data, ignora `manual_irrigation_mm`, `water_deficit_mm` e as revisões não correntes, e usa o índice parcial (conferido por `EXPLAIN` em um teste, se viável).
- **Legado pela API**: balanço V6 devolvido com `cycleDay` e TR nulos e versão "1.0"; reprocessá-lo gera revisão "2.0".
- **Erros** (`WaterBalanceErrorsApiIntegrationTest`): `cycleDay` no corpo gera 400 com violação no campo; TR inválido no plano gera 400 e o plano não muda; a ordem 400, 404, 409 e 422 não muda.
- **Concorrência** (`WaterBalanceConcurrencyIntegrationTest`): continua passando sem o `cycleDay` no corpo e com o IM renomeado.

**Renomeação IR para IM e I para DH (novos testes de integração):**
- **Migração V8 preservando dados e trigger** (`ManualIrrigationRenameMigrationIntegrationTest`, novo, `@Tag("integration")`): migrar até a V7 com uma área, um plano, registros em `applied_irrigation` (inclusive valor 0, valor com 3 casas como 2,750 e duas datas) e balanços em `daily_water_balance` (inclusive uma revisão não corrente, com `applied_irrigation_mm` e `ideal_irrigation_mm` diferentes de zero). Guardar antes: contagem, `id`, `area_id`, datas, valores, `created_at` e `updated_at` da tabela da entrada; todas as colunas dos balanços (em `to_jsonb`, com as duas chaves renomeadas mapeadas para os nomes novos na comparação); e `pg_get_functiondef` de `reject_daily_water_balance_update`, `reject_daily_water_balance_delete` e `set_updated_at`. Aplicar a V8 e verificar:
  - a tabela `applied_irrigation` não existe e `manual_irrigation` tem as mesmas linhas, ids, datas e valores (`manual_irrigation_mm`, `manual_irrigation_date`), com `created_at` e `updated_at` iguais (a V8 não faz `UPDATE`);
  - em `daily_water_balance`, `manual_irrigation_mm` tem exatamente os valores antigos de `applied_irrigation_mm` e `water_deficit_mm` tem exatamente os de `ideal_irrigation_mm`, linha a linha, e todas as demais colunas ficam iguais;
  - **trigger de imutabilidade intacto:** `UPDATE` de qualquer coluna (inclusive `manual_irrigation_mm` e `water_deficit_mm`) recusado com `immutable_daily_water_balance` e SQLSTATE 23000; `DELETE` recusado; `is_current` true → false aceito; **as saídas de `pg_get_functiondef` das duas funções do trigger e de `set_updated_at` são idênticas antes e depois da V8** (a V8 não as recriou), e os dois triggers de `daily_water_balance` continuam existindo em `pg_trigger`;
  - nomes: nenhuma tabela, coluna, constraint, índice, trigger ou sequência com `applied_irrigation` ou `ideal_irrigation` no nome em `pg_class`, `pg_attribute`, `pg_constraint`, `pg_trigger` (consulta única sobre o catálogo) e existência dos nomes novos da tabela "O que o código real da V5 e da V6 contém";
  - **colisão de nomes:** nenhum nome de constraint de `daily_water_balance` contém `manual_irrigation` (consulta a `pg_constraint`);
  - comportamento sob os nomes novos: `uq_manual_irrigation_area_date` recusa duplicata, `chk_manual_irrigation_mm` recusa valor negativo e aceita zero, `fk_manual_irrigation_area` recusa área inexistente, e `UPDATE` na tabela da entrada atualiza `updated_at` (trigger `trg_manual_irrigation_updated_at`);
  - checksums de V1 a V7 inalterados e histórico do Flyway de 1 a 8 sem falha. A V8 em banco **vazio** (migração do zero) também termina sem erro.
- **Falha atômica da V8** (adapta o padrão de `V99__broken_migration.sql`): se um `RENAME` falhar, nenhum dos anteriores permanece (DDL transacional). Opcional, se viável sem fixture nova.
- **Leitura de balanço gravado antes da V8 pela API:** inserir via SQL, em V7, um balanço com IM 2,750 e `ideal_irrigation_mm` 8,000 e consultar `GET .../water-balance/{date}` depois da V8 e do boot completo da aplicação: `inputs.manualIrrigationMm = 2.75`, `results.waterDeficitMm = 8.00` (apresentação) e nenhum campo antigo.
- **Endpoint novo** (`ManualIrrigationApiIntegrationTest`, novo): `POST /manual-irrigation` 200 no upsert (cria e substitui com o mesmo id), `GET ?from&to` por período em ordem crescente, 400 com `violations[]` em `manualIrrigationMm` (ausente, negativo, acima de 1.000, mais de 2 casas) e em `date` (ausente, futura), 404 em área inexistente, e período inválido (`from` > `to`, mais de 366 dias).
- **Endpoint antigo** (mesma classe): `POST` e `GET` em `/api/v1/areas/{areaId}/applied-irrigation` respondem 404 (ver o risco sobre 405 no `POST`, que só se resolve rodando este teste); a resposta do `POST` antigo não grava nada em `manual_irrigation`.
- **Pré-condição:** dia sem IM gera 422 com `MANUAL_IRRIGATION_MISSING` e a mensagem "Não há Irrigação Manual da área na data ..."; **IM = 0 registrado conta como presente** (cálculo com 201); o código antigo não aparece no 422 (`WaterBalanceErrorsApiIntegrationTest`); a agregação com `WEATHER_MISSING` e demais códigos mantém a ordem.
- **`results.waterDeficitMm` na resposta:** o `POST .../calculate` e o `GET` do balanço devolvem `results.waterDeficitMm` com o DH do dia (por exemplo 16,00 em 16/04, cenário 3.1) e não devolvem `results.idealIrrigationMm`.
- **Cenários 3.1 e 3.2 pela rota nova:** IM = 0 e IM = 40 em 19/04 via `/manual-irrigation`, com os valores de AFDf, DH, recomendação e referência do anexo (IM = 40 não vira referência).
- **Reprocessamento com IM corrigido** (cenário 3.4): corrigir o IM de 19/04 de 0 para 40 pela rota nova e reprocessar; cascata esperada do anexo.
- **Exclusão de área com IM:** `DELETE` da área com registro de IM responde 422 com "irrigações manuais" na mensagem (`fk_manual_irrigation_area`); com balanço gravado, "balanços hídricos".
- **OpenAPI sem menção antiga** (`OpenApiTerminologyIntegrationTest`, novo): `GET /v3/api-docs` não contém, em nenhum ponto do JSON (paths, schemas, descrições, exemplos, tags), os textos `applied-irrigation`, `appliedIrrigation`, `AppliedIrrigation`, `APPLIED_IRRIGATION`, `idealIrrigation`, `ideal_irrigation`, `Irrigação real`, `irrigação real`, `Irrigação Real` nem `Irrigação ideal`; contém `/api/v1/areas/{areaId}/manual-irrigation`, `manualIrrigationMm`, `waterDeficitMm` e `MANUAL_IRRIGATION_MISSING` (se o enum de códigos estiver no esquema). Não contém `/water-deficit` (o DH não tem endpoint). O teste verifica o JSON inteiro, não só o endpoint. `irrigationRecommended` continua permitido: é a recomendação.
- **Terminologia antiga fora do código** (teste de arquivo opcional, ou verificação de revisão): `rg` por `applied_irrigation|AppliedIrrigation|applied-irrigation|appliedIrrigation|APPLIED_IRRIGATION|idealIrrigation|ideal_irrigation|idealIrrigationMm|Irrigação Real` em `src/main`, `src/test`, `README.md` e `docs/` só pode retornar as migrações V1 a V6 (históricas, imutáveis por checksum), os testes de migração que migram até V4, V5, V6 ou V7 e o teste da V8, com o nome antigo como estado de origem, e os trechos deste design e do anexo que descrevem o antigo → novo. Idem para `water_deficit` (só como resultado), `daily_water_deficit`, `/water-deficit`, `WaterDeficit` e `WATER_DEFICIT_MISSING`: **não podem aparecer em nenhum lugar** como nomes da entrada.

### Testes existentes que mudam pela regra do intervalo

| Arquivo (em `src/test/java/com/irrigation/`) | Mudança |
|---|---|
| `presentation/WaterBalanceCycleApiIntegrationTest` | Cenário A sem `cycleDay` no corpo, plano com TR, esperados com a fórmula nova de DH, coluna `cycle_day`. |
| `presentation/WaterBalanceReprocessApiIntegrationTest` | Corpo de `calculate`, comparação de `cycle_day_tr` por `cycle_day`, ordem das revisões e a cascata do cenário 3.4. |
| `presentation/WaterBalanceErrorsApiIntegrationTest` | O corpo com `cycleDay` agora gera 400; ajustar esperados e adicionar o caso de TR inválido no plano. |
| `presentation/controller/WaterBalanceControllerTest`, `ManagementPlanControllerTest`, `presentation/advice/GlobalExceptionHandlerWaterBalanceErrorsTest` | JSON de plano com TR; resposta com `cycleDay` anulável e campos novos em `inputs`. |
| `application/service/WaterBalanceServiceTest`, `WaterBalanceReprocessTest`, `WaterBalanceQueryServiceTest`, `WaterBalanceServiceHarness`, `WaterBalanceConcurrencyIntegrationTest`, `CompleteViolationCollectionPropertyTest`, `ReprocessChainEquivalencePropertyTest` | Sem `cycleDay` no input, plano com TR, esperados novos, `CycleDay` e `firstDayOfPlan` removidos ou renomeados. |
| `application/service/ManagementPlanServiceTest` | TR em criar e atualizar; violações acumuladas. |
| `application/waterbalance/PresentationPolicyPropertyTest`, `OperatingTimeConversionPropertyTest` | Construção de `WaterBalanceInputs` com `CycleContext`. |
| `domain/waterbalance/RecommendationRulePropertyTest`, `AfdContinuityPropertyTest`, `FirstDayAfdInitialPropertyTest`, `OperatingTimePropertyTest`, `EtcCadExactnessPropertyTest`, `WaterBalanceConservationPropertyTest`, `CalculatorDeterminismPropertyTest`, `WaterBalanceArbitraries`, `WaterBalanceScenariosTest`, `WaterBalanceEdgeCasesTest` | Novo construtor de `WaterBalanceInputs`; `RecommendationRulePropertyTest` e os cenários trocam a regra de recomendação e a fórmula do resultado; o `tr` ignorado em `AfdContinuityPropertyTest` deixa de existir. |
| `domain/model/ManagementPlanTest`, `WaterBalanceValueObjectsTest` | TR no plano; `CycleDay` sem o sentido de TR; `MinIrrigationInterval`. |
| `infrastructure/persistence/mapper/DailyWaterBalancePersistenceMapperTest`, `BalancePersistenceRoundTripPropertyTest`, `WaterBalanceInputsPersistenceMappersTest` | Colunas novas, balanço legado, ausência de escrita em `cycle_day_tr`. |
| `infrastructure/persistence/repository/DailyWaterBalancePersistenceIntegrationTest`, `infrastructure/persistence/DailyWaterBalanceMigrationIntegrationTest`, `ManagementPlanMigrationIntegrationTest`, `WaterBalanceMigrationIntegrationTest`, `WaterBalanceInputsPersistenceIntegrationTest` | Esquema após a V7, `TestData`, novo teste da migração V7 (inclusive o índice parcial) e da consulta `findLastRecommendedDate`. |
| `support/TestData`, `support/InMemoryDailyWaterBalanceRepository`, `support/InMemoryManagementPlanRepository` | `TestData` com TR e versão "2.0"; o repositório em memória implementa `findLastRecommendedDate` (revisões correntes do plano, `recommended = true`, data anterior). |

### Testes existentes que mudam pela renomeação IR para IM e I para DH

Lista obtida por busca textual no código atual, com contagem de ocorrências por arquivo: grupo "IR" = `applied_irrigation`, `AppliedIrrigation`, `applied-irrigation`, `appliedIrrigation`, `APPLIED_IRRIGATION`, `SCENARIO_A_IRRIGATION`, "Irrigação Real" e "irrigação real"; grupo "I" = ocorrências de `ideal` (inclui texto livre, então a busca por `idealIrrigation|ideal_irrigation|idealIrrigationMm` decide a lista final). A mudança é só de nome, sem alterar valores esperados. Vários arquivos também aparecem na tabela da regra do intervalo, acima: neles as duas mudanças são feitas no mesmo arquivo, mas em grupos de tarefas separados (renomeação mecânica primeiro, regra depois, ou o inverso, sem misturar os commits). Os arquivos sem ocorrência não mudam.

| Camada | Arquivos em `src/test/java/com/irrigation/` | Mudança |
|---|---|---|
| Domínio | `domain/model/WaterBalanceValueObjectsTest` (IR 3) | `AppliedIrrigationDepth` → `ManualIrrigationDepth`; testes de faixa e escala com os mesmos valores. |
| Domínio (IR e I) | `domain/waterbalance/AfdContinuityPropertyTest` (IR 2), `EtcCadExactnessPropertyTest` (IR 2), `FirstDayAfdInitialPropertyTest` (IR 3), `OperatingTimePropertyTest` (IR 2, I 3), `RecommendationRulePropertyTest` (IR 7, I 15), `WaterBalanceArbitraries` (IR 2), `WaterBalanceConservationPropertyTest` (IR 2, I 2), `WaterBalanceEdgeCasesTest` (IR 4, I 6), `WaterBalanceScenariosTest` (IR 3, I 12), `CalculatorDeterminismPropertyTest` (I 2) | Componente `appliedIrrigation` → `manualIrrigation` no construtor de `WaterBalanceInputs`; `idealIrrigation` → `waterDeficit` nas asserções sobre `WaterBalanceResult`; geradores de IM (`WaterBalanceArbitraries`) com a mesma faixa. |
| Serviço (entrada) | `application/service/AppliedIrrigationServiceTest` (IR 43) | Renomeado para `ManualIrrigationServiceTest`; mensagens e campo de violação `manualIrrigationMm`. |
| Serviço (balanço) | `WaterBalanceServiceTest` (IR 13, I 9), `WaterBalanceReprocessTest` (IR 2, I 3), `WaterBalanceQueryServiceTest` (I 1), `WaterBalanceServiceHarness` (IR 6), `WaterBalanceConcurrencyIntegrationTest` (IR 5), `CompleteViolationCollectionPropertyTest` (IR 17), `HistoryImmutabilityPropertyTest` (IR 2), `PeriodQueryPropertyTest` (IR 13), `PreconditionsAggregationPropertyTest` (IR 7), `ReprocessChainEquivalencePropertyTest` (IR 4, I 2) | Repositório e serviço da entrada, `MANUAL_IRRIGATION_MISSING`, mensagem "Não há Irrigação Manual da área na data ..."; `idealIrrigation` → `waterDeficit` nas asserções. |
| Aplicação | `application/DailyInputsUniquenessPropertyTest` (IR 14), `application/RangeLimitsPropertyTest` (IR 16), `application/waterbalance/PresentationPolicyPropertyTest` (IR 3) | Nomes do IM; a política de apresentação não muda. |
| Persistência | `infrastructure/persistence/WaterBalanceInputsPersistenceIntegrationTest` (IR 27), `mapper/BalancePersistenceRoundTripPropertyTest` (IR 4, I 2), `mapper/DailyWaterBalancePersistenceMapperTest` (IR 4, I 12), `mapper/WaterBalanceInputsPersistenceMappersTest` (IR 23), `repository/DailyWaterBalancePersistenceIntegrationTest` (IR 4, I 2) | Entidades `ManualIrrigationEntity` e `DailyWaterBalanceEntity.manualIrrigationMm`/`waterDeficitMm`; mapeador `ManualIrrigationPersistenceMapper`; SQL direto contra o esquema final usa `manual_irrigation`, `manual_irrigation_date`, `manual_irrigation_mm` e `water_deficit_mm`. No `DailyWaterBalancePersistenceIntegrationTest`, a verificação de nomes de FK (`doesNotContain("management_plan", "daily_weather", "applied_irrigation")`, linha 411) passa a `"manual_irrigation"`. |
| Persistência | `repository/ForeignKeyViolationTranslatorTest` (IR 3) | `fk_manual_irrigation_area` → "irrigações manuais" (DD-10); o nome antigo não tem mais ramo; casos de colisão (ver "Unit Tests"). |
| Migração (históricos) | `infrastructure/persistence/DailyWaterBalanceMigrationIntegrationTest` (IR 10, I 3), `ManagementPlanMigrationIntegrationTest` (IR 13) | **Mantêm o nome antigo**: migram só até V4, V5 ou V6 (`migrateTo("5")`, `migrateTo("6")`) e descrevem o estado histórico (inclusive `ideal_irrigation_mm` e `applied_irrigation_mm` inseridos no esquema da V6). Revisar apenas o que roda sobre o esquema final: a lista de tabelas da linha 31 do `DailyWaterBalanceMigrationIntegrationTest` e o teste "histórico é de 1 a 6", se algum asserta o número da última versão. |
| API | `presentation/controller/AppliedIrrigationControllerTest` (IR 26) | Renomeado para `ManualIrrigationControllerTest`; rota `/manual-irrigation` e campo `manualIrrigationMm`. |
| API | `presentation/controller/WaterBalanceControllerTest` (IR 11, I 4), `presentation/advice/GlobalExceptionHandlerWaterBalanceErrorsTest` (IR 2) | JSON da resposta com `inputs.manualIrrigationMm` e `results.waterDeficitMm`; o teste `calculateKeepsIdealIrrigationAndAppliedIrrigationDistinct` passa a manter `waterDeficitMm` e `manualIrrigationMm` distintos; código `MANUAL_IRRIGATION_MISSING`. |
| API (integração) | `presentation/BackwardCompatibilityApiIntegrationTest` (IR 1), `WaterBalanceCycleApiIntegrationTest` (IR 3, I 9), `WaterBalanceErrorsApiIntegrationTest` (IR 6), `WaterBalanceReprocessApiIntegrationTest` (IR 2, I 5) | Chamadas a `/applied-irrigation` com `appliedIrrigationMm` passam a `/manual-irrigation` com `manualIrrigationMm`; leituras de `ideal_irrigation_mm` e `results.idealIrrigationMm` passam a `water_deficit_mm` e `results.waterDeficitMm`. No `BackwardCompatibilityApiIntegrationTest` (linha 287, lista de rotas de entradas), a rota antiga sai da lista e entra o caso do 404. No `WaterBalanceErrorsApiIntegrationTest`, o teste `missingAppliedIrrigationReturns422AndZeroIrrigationCountsAsPresent` vira `missingManualIrrigationReturns422AndZeroIrrigationCountsAsPresent`, e a lista de tabelas limpas (linha 281) usa `manual_irrigation`. |
| Suporte | `support/InMemoryAppliedIrrigationRepository` (IR 15) | Renomeado para `InMemoryManualIrrigationRepository`, implementa `ManualIrrigationRepository` com o mesmo upsert de id estável. |
| Suporte | `support/TestData` (IR 18, I 1), `support/RangeSpec` (IR 3) | Auxiliares `appliedIrrigation`, `appliedIrrigationInput` e `scenarioAppliedIrrigations` viram `manualIrrigation`, `manualIrrigationInput` e `scenarioManualIrrigations`; a constante `SCENARIO_A_IDEAL_IRRIGATION` (hoje `"4", "5", "-1", "5", "-4", "4", "12"`) vira `SCENARIO_A_WATER_DEFICIT` (os valores mudam só pela regra do intervalo, não pela renomeação), `SCENARIO_A_CYCLE_DAYS` (TR informado, `1, 2, 3, 1, 2, 3, 1`) deixa de existir porque o `cycleDay` é derivado e `SCENARIO_A_IRRIGATION` vira `SCENARIO_A_MANUAL_IRRIGATION` (mesmos valores); `RangeSpec` do IM. |
| Fixtures SQL | `src/test/resources/db/failing-migration/V99__broken_migration.sql` e `failing-partial-migration/V99__partially_applied.sql` | Sem menção antiga (busca da revisão anterior confirmou). Não mudam. Os `INSERT`/`DELETE` SQL inline nos testes de migração e de balanço são tratados nas linhas acima. |

**Arquivos de produção afetados pela renomeação** (busca atual em `src/main`, contagens de ocorrências, para dimensionar as tarefas): IR em `AppliedIrrigationService` (27), `AppliedIrrigationEntity` (23), `AppliedIrrigationJpaRepository` (21), `AppliedIrrigationRepositoryAdapter` (19), `AppliedIrrigationPersistenceMapper` (18), `AppliedIrrigationController` (18), `WaterBalanceService` (11), `AppliedIrrigationDtoMapper` (9), `DailyWaterBalanceEntity` (8), `AppliedIrrigation` (8), `AppliedIrrigationDepth` (7), `AppliedIrrigationRepository` (7), `AppliedIrrigationOutput` (7), `WaterBalanceInputs` (6), `DailyWaterBalancePersistenceMapper` (5), `AppliedIrrigationInput` (4), `AppliedIrrigationRequest` (4), `AppliedIrrigationResponse` (4), `WaterBalanceOutput` (3), `DailyWaterBalanceResponse` (3), `ForeignKeyViolationTranslator` (2), `PreconditionsNotMetException` (1), `WaterBalanceCalculator` (1), `WaterBalanceController` (1); I em `DailyWaterBalanceEntity` (8), `WaterBalanceCalculator` (4), `WaterBalanceResult` (3), `WaterBalanceOutput` (3), `DailyWaterBalancePersistenceMapper` (3), `DailyWaterBalanceResponse` (3) e uma menção em `AppliedIrrigationService` (1). Esses números orientam a busca; a lista final sai da busca textual na implementação.

**Testes novos da renomeação** (resumo; descrição em "Integration Tests" e "Unit Tests"): `ManualIrrigationRenameMigrationIntegrationTest` (V8, dados e trigger, `pg_get_functiondef` antes e depois), `ManualIrrigationApiIntegrationTest` (endpoint novo 200, GET por período, 400, 404, e endpoint antigo 404/405), `OpenApiTerminologyIntegrationTest` (OpenAPI sem termos antigos), pré-condição `MANUAL_IRRIGATION_MISSING` com zero presente (em `WaterBalanceErrorsApiIntegrationTest` e `WaterBalanceServiceTest`), `results.waterDeficitMm` na resposta (em `WaterBalanceCycleApiIntegrationTest` e `WaterBalanceControllerTest`), propriedade "IM não é irrigação nem referência", colisão de nomes do tradutor de FK, e os testes unitários de `ManualIrrigationDepth`, `ManualIrrigation`, `ManualIrrigationService` e `ManualIrrigationController`.

**Verificação de completude:** ao fim da renomeação, a busca textual pelos termos antigos em `src/main`, `src/test`, `README.md` e `docs/` só pode retornar as ocorrências históricas listadas em "Terminologia antiga fora do código". A lista acima vale como ponto de partida, e a busca decide a lista final.
