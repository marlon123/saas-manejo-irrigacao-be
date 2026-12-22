# ADR-008: Tempo de irrigação do pivô central por tabela, com o tipo de sistema no plano de manejo

- **Status:** Aceito
- **Data:** 22/12/2026

## Contexto

Até a versão "3.0", o tempo de funcionamento era `DH ÷ taxa do aspersor`, válido só para aspersor. Um pivô central não aplica a lâmina pelo tempo: ele dá uma volta em uma velocidade (percentímetro), e cada velocidade aplica uma lâmina fixa por volta. O usuário forneceu uma tabela com 19 configurações (velocidade em %, lâmina por volta em mm e tempo de uma volta em horas), de 100 % (2,2 mm, 7,44 h) a 10 % (22,0 mm, 74,40 h).

O tipo de sistema (aspersor ou pivô) existia só em `areas.irrigation_system_type`. Uma área pode trocar de sistema ao longo do tempo, e o balanço é calculado por plano de manejo, então o tipo precisa acompanhar o plano. A spec é `center-pivot-irrigation-timing`.

## Decisão

- **O tipo de sistema fica no plano, não na área.** O plano ganha `irrigationSystem`, obrigatório, com os valores `SPRINKLER` e `CENTER_PIVOT`. O cálculo e o reprocessamento usam o plano do dia (`resolvePlan`), então uma cadeia que atravessa dois planos usa o tipo de cada plano em cada dia.
- **Campo da área legado.** `irrigationSystemType` da área continua existindo e sendo gravado e lido pelo CRUD da área, mas está obsoleto e nenhum código de cálculo o lê. Nada é copiado da área para o plano.
- **Enum próprio.** `ManagementPlanIrrigationSystem` (`domain.model.enums`) é separado de `IrrigationSystemType`, para não importar o enum errado e deixar claro que o conjunto de valores é do plano. O campo se chama `irrigationSystem` (e não `irrigationSystemType`) para não colidir com o campo legado da área.
- **`String` na requisição e 400 sem valor padrão (PV-12).** `ManagementPlanRequest` recebe `irrigationSystem` como `String`, e a conversão para o enum acontece na aplicação. Valor ausente, em branco ou desconhecido gera 400 com `violations[]`, no campo `irrigationSystem`. Não existe padrão `SPRINKLER` na API: um padrão silencioso faria um plano de pivô criado por cliente antigo calcular o tempo como aspersor, sem aviso. É o mesmo tratamento dado ao TR na V7.
- **Tabela fixa e global.** `PivotDepthTable.standard()` é a única classe com os 19 valores. Ela é imutável, valida as invariantes na construção (velocidade estritamente decrescente, lâmina e tempo estritamente crescentes, valores positivos, lâmina com no máximo 1 casa) e não depende de área, cultura ou plano. Não há endpoint para consultá-la (PV-10); ela fica documentada no OpenAPI e na spec.
- **Seleção por busca.** `PivotTimingCalculator` percorre as linhas, da maior velocidade para a menor, e devolve a primeira cuja lâmina é maior ou igual ao DH. Os valores devolvidos são os da tabela, sem interpolação nem cálculo.
- **Comparação a 1 casa (PV-04).** O DH e a lâmina de cada linha são arredondados a 1 casa decimal com `HALF_UP`, em uma única etapa sobre o valor exato do DH, e comparados por `compareTo`. A igualdade seleciona a própria linha.
- **`REIRRIGATION_REQUIRED`.** Se nenhuma linha cobre o DH, o resultado é a configuração máxima (10 %, 22,0 mm, 74,40 h) com esse status, que indica a necessidade de reirrigar. Os demais casos têm o status `CONFIGURATION_FOUND`.
- **`operatingTime` com o tempo de volta.** Em dia recomendado de plano de pivô, o tempo de funcionamento passa a ser o tempo de uma volta da configuração escolhida (`lapTimeHours`), e não mais `DH ÷ taxa`. Em plano de aspersor, nada muda. A taxa do aspersor continua obrigatória no plano.
- **LA mantido em `IM + DH` (PV-08).** A lâmina aplicada continua sendo `IM + DH`, também no pivô. Usar a lâmina da tabela mudaria o AFDf do dia seguinte e, portanto, a metodologia do balanço. Nenhuma fórmula, limiar ou escala do `WaterBalanceCalculator` muda.
- **Versão "4.0".** `WaterBalanceCalculator.METHODOLOGY_VERSION` passa a "4.0" (o identificador `WATER_BALANCE_AFD` não muda), para distinguir os balanços que usam o tempo por tabela. O pedido original e o handoff citavam "2.0", e o código estava em "3.0" depois da V9. A regra do LA gravado (versão maior ou igual a 3) continua valendo.
- **Migrações aditivas V10 e V11, nesta ordem.**
  - V10 (`V10__management_plan_irrigation_system.sql`): `management_plans.irrigation_system VARCHAR(20) NOT NULL`. As linhas existentes recebem `SPRINKLER` por um `DEFAULT`, que é removido em seguida. Há um CHECK com os dois valores.
  - V11 (`V11__pivot_timing.sql`): em `daily_water_balance`, cinco colunas anuláveis (`pivot_timing_status`, `pivot_speed_percent`, `pivot_depth_mm`, `pivot_lap_time_hours` e `irrigation_system`) e as constraints. Sem `UPDATE` e sem backfill, porque o trigger de imutabilidade da V6 recusaria. A V11 vem depois da V10 porque o balanço grava o tipo do plano.
- **Resposta da API (PV-05).** `results.pivotTiming` traz `status`, `speedPercent`, `depthMm` e `lapTimeHours`, e é nulo quando não há resultado de pivô. `inputs.irrigationSystem` traz o sistema do plano no momento do cálculo (PV-15) e é nulo nos balanços anteriores. Nenhum campo existente foi removido ou renomeado.
- **Troca de tipo sem recálculo (PV-09).** Alterar `irrigationSystem` do plano é permitido a qualquer momento, inclusive com balanços gravados, e não altera nenhum balanço já gravado. Só o cálculo e o reprocessamento seguintes usam o novo tipo. O sistema gravado em cada balanço mostra qual tipo o dia usou.

## Alternativas consideradas

- **Manter o tipo na área.** Rejeitada pelo usuário: a área pode mudar de sistema, e o histórico perderia o tipo usado em cada período.
- **Reaproveitar `IrrigationSystemType` no plano.** Rejeitada: o nome já existe com outros valores, e o enum errado seria importado com facilidade.
- **Valor padrão `SPRINKLER` na API (PV-12).** Rejeitada pelo motivo descrito acima. Fica como padrão adotado, pendente de confirmação.
- **Interpolar entre linhas ou calcular a velocidade.** Rejeitada: a tabela foi fornecida pelo usuário, e inventar uma fórmula agronômica contraria o combinado do projeto.
- **Guardar o resultado do pivô em JSONB (PV-05).** Rejeitada: colunas tipadas permitem constraints e consulta simples, no padrão da V9 (`applied_depth`).
- **Manter a versão "3.0" (PV-06).** Rejeitada: as fórmulas não mudam, mas o resultado do tempo muda, e é preciso distinguir os balanços.
- **Recalcular automaticamente os balanços ao trocar o tipo (PV-09).** Rejeitada pelo usuário: o histórico é imutável e o reprocessamento é explícito.

## Consequências

- **Quebra de contrato do plano.** `POST` e `PUT` de `/api/v1/areas/{areaId}/management-plans` exigem `irrigationSystem`. Cliente antigo recebe 400 com `violations[]`. Os planos existentes viram `SPRINKLER` pela V10.
- **Divergência do arredondamento (PV-04).** O DH arredondado a 1 casa pode ficar até 0,049 mm abaixo do DH real. Por exemplo, DH 2,24 seleciona a linha de 2,2 mm por volta. O DH exibido com 2 casas também pode divergir do critério (DH 22,04 seleciona `CONFIGURATION_FOUND` com 22,0 mm). O `REIRRIGATION_REQUIRED` só ocorre quando o DH arredondado passa de 22,0.
- **Divergência entre o LA copiado e a lâmina escolhida no reprocessamento.** O reprocessamento copia o LA gravado (metodologia 3.0 ou posterior), mas o pivô usa o DH recalculado da nova revisão. Se o DH mudar, o LA gravado e a lâmina escolhida podem divergir. É o mesmo efeito já aceito para o DH recalculado (ADR-006).
- **Efeito do TR de 8 a 10.** A recomendação ocorre com `DH >= 3 × TR`. Com TR de 8 a 10, todo DH recomendado é maior ou igual a 24 mm e excede a maior lâmina da tabela, então todo dia recomendado de plano de pivô terá `REIRRIGATION_REQUIRED`. Com TR = 7, o limiar é 21 mm, quase no limite.
- **O LA não reflete a lâmina real do pivô.** O pivô aplica pelo menos o DH (exceto em `REIRRIGATION_REQUIRED` e na diferença de arredondamento), e o excesso ou a falta não entram no balanço.
- **Rollback manual (padrão do ADR-007).** A V10 é `NOT NULL` sem `DEFAULT`, então reverter só o código exige `DROP COLUMN` ou um `DEFAULT` temporário. As colunas anuláveis da V11 não bloqueiam o código antigo. O README traz os scripts.
- **Padrões adotados, pendentes de confirmação do usuário.**
  - PV-05: nomes e tipos dos campos novos (colunas aditivas e objeto `pivotTiming`).
  - PV-06: versão "4.0".
  - PV-11: significado dos valores da tabela. A premissa é que a lâmina é bruta (sem eficiência de aplicação), que a velocidade é o percentímetro do pivô e que o tempo é de uma volta completa. Os valores são usados como fornecidos.
  - PV-10 (sem endpoint da tabela), PV-12 (400 sem valor padrão) e PV-13 (nomes do enum, campo, coluna e migração) também seguem como padrões adotados.
