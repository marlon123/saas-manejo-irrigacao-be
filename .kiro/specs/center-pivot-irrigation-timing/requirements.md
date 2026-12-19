# Requirements Document

> Documento de Requisitos (conteúdo em pt-br; os títulos de seção exigidos pelo validador de formato ficam em inglês).

## Introduction

Este documento especifica a funcionalidade **center-pivot-irrigation-timing**, que prepara o backend para o manejo de irrigação por pivô central. O sistema de irrigação (Aspersor ou Pivô) passa a ser uma informação do **plano de manejo** (Management_Plan), e não do cadastro da área: cada plano recebe um campo obrigatório com os valores `SPRINKLER` e `CENTER_PIVOT`, num enum próprio do plano. O campo `irrigationSystemType` da área fica como legado, continua aceito e exposto, é marcado como obsoleto no OpenAPI e deixa de entrar em qualquer cálculo. A metodologia de cálculo do balanço hídrico (`WATER_BALANCE_AFD`) **não muda**: ETc, CAD, AFDi, AFDf, DH, a regra de recomendação (TR e limiares de DH) e a Lâmina Aplicada (LA) permanecem exatamente como estão. A mudança restringe-se ao **cálculo do tempo de irrigação**.

Quando houver recomendação de irrigação em um dia cujo plano de manejo vigente seja de pivô central (Pivot_Plan), o sistema deve consultar a Pivot_Depth_Table (tabela fornecida pelo usuário, com 19 configurações), encontrar a primeira configuração cuja lâmina por volta seja maior ou igual ao DH e retornar a velocidade de deslocamento (%) e o tempo de uma volta (horas) dessa configuração. A comparação usa o DH e as lâminas da tabela arredondados a 1 casa decimal (PV-04). Hoje o tempo de funcionamento é `DH ÷ Sprinkler_Rate`, válido para aspersor, e não reflete o funcionamento de um pivô.

Quando o DH (arredondado) for maior que a maior lâmina da tabela (22,0 mm por volta), o sistema aplica a configuração de lâmina máxima (10%, 22,0 mm por volta, 74,40 horas) e informa o status `REIRRIGATION_REQUIRED`, que sinaliza ao cliente que o pivô não consegue aplicar o déficit em uma única volta e que será necessário irrigar novamente. O déficit remanescente não é tratado como múltiplas voltas nem como extrapolação da tabela (PV-02).

A tabela é ordenada por velocidade decrescente e lâmina crescente. Por isso, a primeira configuração com lâmina maior ou igual ao DH é também a de maior velocidade possível que ainda cobre o déficit.

Nenhuma fórmula agronômica foi acrescentada: os valores da tabela são dados de entrada fornecidos pelo usuário e a seleção é uma busca, sem cálculo. As decisões do usuário estão marcadas como `[DECISÃO DO USUÁRIO: PV-xx]`. Onde o pedido deixa lacuna, a lacuna está registrada em "Itens em Aberto e Premissas" com um padrão proposto, marcado como `[PADRÃO ADOTADO, PENDENTE: PV-xx]` nos requisitos que dependem dele.

Cada Daily_Water_Balance também grava o sistema de irrigação do plano usado no cálculo (Recorded_Irrigation_System), para que o histórico informe se o dia foi calculado como aspersor ou como pivô, mesmo que o plano seja alterado depois (Requisito 12).

Os Requisitos 10, 11 e 12 foram acrescentados nas revisões que moveram o sistema de irrigação para o plano e que passaram a gravá-lo no balanço. Eles foram colocados ao final para preservar a numeração dos Requisitos 1 a 9, que o `design.md` e o `tasks.md` já referenciam. Esses dois documentos precisam ser revisados para refletir a revisão (ver "Impacto na Spec Existente").

Esta etapa produz somente a spec de requisitos para revisão. Nenhum código foi alterado.

## Glossary

- **Water_Balance_Calculator**: Serviço de domínio puro já existente (`WaterBalanceCalculator`) que calcula o balanço hídrico de um dia. Suas fórmulas não mudam.
- **Water_Balance_Service**: Serviço de aplicação já existente (`WaterBalanceService`) que orquestra cálculo, persistência e reprocessamento.
- **Pivot_Timing_Calculator**: Componente de domínio puro novo (sem Spring, JPA ou relógio) que seleciona a Pivot_Configuration para um DH.
- **Pivot_Depth_Table**: Tabela imutável e ordenada de Pivot_Configuration, com os 19 valores definidos no Requisito 1, isolada em uma única classe.
- **Pivot_Configuration**: Linha da Pivot_Depth_Table com Pivot_Speed_Percent, Pivot_Depth e Pivot_Lap_Time.
- **Max_Pivot_Configuration**: Última linha da Pivot_Depth_Table: 10%, 22,0 mm por volta e 74,40 horas.
- **Pivot_Speed_Percent**: Velocidade de deslocamento do pivô, em porcentagem (%), de 10 a 100.
- **Pivot_Depth**: Lâmina aplicada pelo pivô em uma volta, em mm por volta.
- **Pivot_Lap_Time**: Tempo de uma volta completa do pivô, em horas.
- **Comparison_Rounding**: Arredondamento a 1 casa decimal com `RoundingMode.HALF_UP`, aplicado ao DH e à Pivot_Depth somente para a comparação da seleção (PV-04).
- **Rounded_DH**: DH calculado e arredondado pela Comparison_Rounding. Existe apenas para comparação e não é persistido nem exposto.
- **Pivot_Timing_Result**: Resultado da seleção: situação, Pivot_Speed_Percent, Pivot_Depth e Pivot_Lap_Time.
- **Pivot_Timing_Status**: Situação da seleção. `CONFIGURATION_FOUND` quando existe Pivot_Configuration com Pivot_Depth maior ou igual ao Rounded_DH; `REIRRIGATION_REQUIRED` quando o Rounded_DH é maior que a maior Pivot_Depth da tabela. Neste caso a Max_Pivot_Configuration é aplicada e o cliente deve irrigar novamente, porque o pivô não consegue aplicar a lâmina necessária em uma única volta.
- **Plan_Irrigation_System**: Enum novo e próprio do Management_Plan (nome proposto: `ManagementPlanIrrigationSystem`, em `com.irrigation.domain.model.enums`), com somente dois valores: `SPRINKLER` (aspersor) e `CENTER_PIVOT` (pivô central). É independente do enum `IrrigationSystemType` da Area, que não é alterado.
- **Irrigation_System_Field**: Campo obrigatório do Management_Plan com o valor do Plan_Irrigation_System. Nome proposto na API e no código: `irrigationSystem`; coluna `irrigation_system` em `management_plans`. O nome difere de `irrigationSystemType` de propósito, para não ser confundido com o campo legado da Area.
- **Pivot_Plan**: Management_Plan cujo Irrigation_System_Field é `CENTER_PIVOT`.
- **Sprinkler_Plan**: Management_Plan cujo Irrigation_System_Field é `SPRINKLER`.
- **Plan_Of_The_Day**: Management_Plan que cobre a data de um Daily_Water_Balance, resolvido por `WaterBalanceService.resolvePlan(areaId, date)` (a mesma regra de planos e `cycleDay` existente). É o plano usado no cálculo daquele dia, tanto em `calculate` quanto em cada dia de `reprocess`.
- **Recorded_Irrigation_System**: Valor do Irrigation_System_Field do Plan_Of_The_Day gravado no Daily_Water_Balance no momento do cálculo (coluna `irrigation_system` de `daily_water_balance`, campo `irrigationSystem` do grupo `inputs` da resposta). É um instantâneo: não muda quando o plano é alterado depois. É nulo em balanços anteriores a esta funcionalidade, cujo sistema não foi gravado e não é inferido.
- **Legacy_Area_System_Type**: Campo `irrigationSystemType` da Area (enum `IrrigationSystemType`: SPRINKLER, DRIP, FURROW, CENTER_PIVOT etc.). Passa a ser legado: aceito e exposto na API, obsoleto no OpenAPI e sem uso em cálculo.
- **Daily_Water_Balance**: Registro imutável do cálculo de um dia para uma Area, já existente.
- **Management_Plan_Service**: Serviço de aplicação já existente (`ManagementPlanService`) que valida e persiste planos de manejo e acumula violações em `ValidationFailedException`.
- **Area**: Agregado já existente (`Area`).
- **Management_Plan**: Agregado já existente (`ManagementPlan`, com `ManagementPlanEntity`, `ManagementPlanService`, `ManagementPlanInput`/`ManagementPlanOutput` e `ManagementPlanRequest`/`ManagementPlanResponse`). Ganha o Irrigation_System_Field.
- **DH**: Déficit Hídrico do dia, em mm, resultado calculado, com sinal e sem arredondamento persistido. Fórmula inalterada.
- **TR**: Intervalo mínimo de rega do plano, em dias, de 1 a 10 (`minIrrigationIntervalDays`).
- **LA**: Lâmina Aplicada do dia, em mm. `LA = IM + DH` quando recomendado; zero caso contrário. Fórmula inalterada.
- **IM**: Irrigação Manual do dia, em mm.
- **Sprinkler_Rate**: Taxa de aplicação do aspersor, em mm/h, campo obrigatório do Management_Plan.
- **Operating_Time**: Tempo de funcionamento do dia, em horas, com horas inteiras e minutos, já existente (`operatingTime`).
- **Reprocessamento**: Operação explícita que recalcula dias já calculados e gera novas revisões.
- **Methodology_Version**: Versão da metodologia gravada em cada Daily_Water_Balance (`methodologyVersion`).

## Análise do Código Existente

### O que é reaproveitado

| Item existente | Uso nesta funcionalidade |
|---|---|
| `WaterBalanceCalculator` | Continua calculando ETc, CAD, AFDi, AFDf, DH, recomendação e LA. A seleção do pivô entra depois do resultado de DH e da recomendação. |
| `WaterBalanceResult` / `WaterBalanceInputs` | Recebem o resultado do pivô de forma aditiva. As entradas existentes não mudam. |
| `WaterBalanceService.calculate` e `reprocess` | Os dois caminhos de cálculo aplicam a mesma seleção. O reprocessamento já copia o LA gravado (metodologia 3.0 ou posterior). |
| `ManagementPlan`, `ManagementPlanEntity`, `ManagementPlanPersistenceMapper`, `ManagementPlanService`, `ManagementPlanInput`/`Output`, `ManagementPlanRequest`/`Response` | Recebem o Irrigation_System_Field. O padrão é o do TR (`minIrrigationIntervalDays`, V7): campo obrigatório, validado no serviço com acúmulo de violações, e coluna com `DEFAULT` temporário removido em seguida. |
| `WaterBalanceService.resolvePlan` | Já devolve o plano de cada data, inclusive em cada dia de `reprocess`. É o ponto que fornece o Plan_Of_The_Day e o tipo de sistema. |
| `Area.irrigationSystemType` (`IrrigationSystemType`) | Não é alterado. Fica como legado (Requisito 11) e não é critério de cálculo. |
| `daily_water_balance` (V6, imutável) e V9 | Recebem colunas anuláveis aditivas, no mesmo padrão da `applied_depth` da V9. Sem backfill. |
| `DailyWaterBalanceResponse`, `WaterBalanceOutput`, `WaterBalanceDtoMapper`, `PresentationRounding` | Expõem o resultado do pivô no grupo `results`. O arredondamento de apresentação não altera valores persistidos. |
| ADR-006 e ADR-007 | Mantêm o balanço hídrico fora do motor registrado e a regra de migrações separadas e aditivas. |

### Descompassos encontrados

1. **A versão vigente da metodologia é "3.0", não "2.0".** O pedido cita a versão 2.0 e o handoff do projeto (`.kiro/steering/project-handoff.md`) também. O código (`WaterBalanceCalculator.METHODOLOGY_VERSION`) e a spec `afd-final-irrigation-recommendation-correction` mostram "3.0", com a migração V9 (`applied_depth`) já aplicada. Esta spec parte do estado do código: "3.0" (PV-06).
2. **O tempo de funcionamento atual é `DH ÷ Sprinkler_Rate`.** O `operating_time_hours` é `NOT NULL` e `CHECK (>= 0)`, e `Sprinkler_Rate` é obrigatório no plano (`NOT NULL`, de 0 a 500 mm/h). Um pivô não usa taxa de aplicação em mm/h. A decisão do usuário (PV-07) é gravar em `operatingTime` o Pivot_Lap_Time da configuração aplicada, inclusive 74,40 h no caso `REIRRIGATION_REQUIRED`.
3. **O DH que recomenda pode ultrapassar a maior lâmina da tabela.** A recomendação ocorre com `DH >= 3 × TR` (e `DH >= 2` para TR = 1, `DH >= 5` para TR = 2). Com TR de 8 a 10, todo DH recomendado é maior ou igual a 24 mm e excede a maior lâmina da tabela (22,0 mm por volta). Com TR = 7, o limiar é 21 mm, quase no limite. O caso não é raro e, por decisão do usuário (PV-02), resulta em `REIRRIGATION_REQUIRED`. Com TR de 8 a 10, todo dia recomendado de um Pivot_Plan terá esse status.
4. **Todo DH recomendado é positivo e maior ou igual a 2 mm.** O menor limiar de recomendação é 2 mm (TR = 1), menor que a menor lâmina da tabela (2,2 mm por volta). Não existe caso de DH menor ou igual a zero na seleção.
5. **A comparação usa o DH arredondado a 1 casa, e a API exibe o DH com 2 casas (`PresentationRounding`).** O DH persistido não é arredondado. Por isso, o DH exibido e a lâmina selecionada podem divergir em até 0,05 mm (PV-04).
6. **A tabela é consistente internamente.** O produto aproximado `velocidade × lâmina` é constante e `tempo × velocidade` também, dentro do arredondamento dos valores. Isto é só uma conferência dos dados fornecidos. Nenhuma fórmula é derivada ou usada pelo sistema.
7. **O DH não é limitado pela lâmina do pivô.** Em `REIRRIGATION_REQUIRED`, o LA continua `IM + DH` (PV-08), de modo que o déficit não coberto pela volta única permanece contabilizado no balanço e o AFDf do dia não muda.
8. **O critério de aplicação mudou de lugar.** A versão anterior deste documento, o `design.md` (DD-03, que lê a `Area` com `findById` para obter o tipo) e o `tasks.md` usavam `Area.irrigationSystemType` como critério. No código atual esse campo existe só no cadastro da área (`AreaEntity`, `AreaService`, DTOs) e não é lido por nenhum cálculo de balanço. O critério passa a ser o Irrigation_System_Field do Plan_Of_The_Day (PV-03 revisado). O handoff do projeto não registra esse critério e precisa receber a decisão.
9. **Um plano é por área e por período, e a área pode ter planos de tipos diferentes ao longo do tempo.** Há no máximo um plano ativo por área (`uq_management_plans_active_area`), e o `reprocess` resolve o plano de cada dia. Por isso uma cadeia reprocessada que atravessa dois planos usa o tipo de cada plano em cada dia, e o `cycleDay` reinicia na troca de plano.
10. **A migração V10 estava reservada para as colunas do pivô.** As migrações existentes vão de V1 a V9. O `design.md` e o `tasks.md` reservam `V10__pivot_timing.sql` para as colunas de `daily_water_balance`. Como o balanço depende do tipo do plano, a migração do plano é a **V10** (`V10__management_plan_irrigation_system.sql`) e as colunas do pivô passam para a **V11** (`V11__pivot_timing.sql`). Nada disso existe no código ainda, então não há conflito de checksum.
11. **A atualização do plano hoje muda só F, taxa, TR e data final.** O `ManagementPlanInput` e o `ManagementPlan.updateParameters` não alteram mais nada. O Irrigation_System_Field precisa entrar nesse conjunto, porque a decisão do usuário prevê trocar o tipo do plano entre dois cálculos.

## Requirements

### Requirement 1: Tabela de configurações do pivô

**User Story:** Como agrônomo responsável pelo manejo, quero que o sistema use a tabela oficial de lâmina e tempo de volta do pivô, para que o tempo de irrigação reflita o funcionamento real do equipamento.

#### Acceptance Criteria

1. `[DECISÃO DO USUÁRIO: PV-01]` O Pivot_Timing_Calculator DEVE usar uma única Pivot_Depth_Table fixa, imutável em tempo de execução e igual para todas as áreas e pivôs, isolada em uma única classe
2. A Pivot_Depth_Table DEVE conter exatamente as 19 Pivot_Configuration abaixo, nesta ordem, com os valores exatos (Pivot_Speed_Percent em %, Pivot_Depth em mm por volta, Pivot_Lap_Time em horas):

   | Velocidade (%) | Lâmina (mm/volta) | Tempo de 1 volta (h) |
   |---|---|---|
   | 100 | 2,2 | 7,44 |
   | 95 | 2,3 | 7,83 |
   | 90 | 2,4 | 8,27 |
   | 85 | 2,6 | 8,75 |
   | 80 | 2,8 | 9,30 |
   | 75 | 2,9 | 9,92 |
   | 70 | 3,1 | 10,63 |
   | 65 | 3,4 | 11,45 |
   | 60 | 3,7 | 12,40 |
   | 55 | 4,0 | 13,53 |
   | 50 | 4,4 | 14,88 |
   | 45 | 4,9 | 16,53 |
   | 40 | 5,5 | 18,60 |
   | 35 | 6,3 | 21,26 |
   | 30 | 7,3 | 24,80 |
   | 25 | 8,8 | 29,76 |
   | 20 | 11,0 | 37,20 |
   | 15 | 14,7 | 49,60 |
   | 10 | 22,0 | 74,40 |

3. O Pivot_Timing_Calculator DEVE representar Pivot_Depth e Pivot_Lap_Time em `BigDecimal` exato, sem conversão binária e sem arredondamento dos valores da tabela
4. O Pivot_Timing_Calculator DEVE garantir, na construção da Pivot_Depth_Table, que a Pivot_Speed_Percent é estritamente decrescente, a Pivot_Depth é estritamente crescente, o Pivot_Lap_Time é estritamente crescente, todos os valores são maiores que zero e a Pivot_Depth possui no máximo 1 casa decimal
5. SE a Pivot_Depth_Table violar qualquer invariante do critério 4, ENTÃO O Pivot_Timing_Calculator DEVE lançar erro de configuração na construção, de forma que a aplicação falhe na inicialização em vez de calcular com dados inconsistentes
6. O Pivot_Timing_Calculator DEVE pertencer à camada de domínio, sem dependência de Spring, JPA ou relógio

### Requirement 2: Seleção da configuração pelo déficit hídrico

**User Story:** Como agrônomo, quero que o sistema escolha a primeira configuração do pivô cuja lâmina cubra o déficit hídrico, para irrigar na maior velocidade possível sem deixar déficit.

#### Acceptance Criteria

1. QUANDO o Pivot_Timing_Calculator receber um DH positivo cujo Rounded_DH seja menor ou igual à maior Pivot_Depth da tabela, O Pivot_Timing_Calculator DEVE percorrer a Pivot_Depth_Table na ordem do Requisito 1 e retornar a primeira Pivot_Configuration cuja Pivot_Depth seja maior ou igual ao Rounded_DH, com Pivot_Timing_Status `CONFIGURATION_FOUND`
2. `[DECISÃO DO USUÁRIO: PV-04]` O Pivot_Timing_Calculator DEVE aplicar a Comparison_Rounding (1 casa decimal, `RoundingMode.HALF_UP`) ao DH e à Pivot_Depth de cada configuração antes de comparar, e DEVE comparar os valores arredondados por `compareTo` de `BigDecimal` com a regra "maior ou igual" inclusiva, de modo que a igualdade selecione a própria configuração (Rounded_DH igual a 2,3 seleciona a configuração de 95%)
3. O Pivot_Timing_Calculator DEVE aplicar a Comparison_Rounding ao valor exato do DH recebido, e NÃO DEVE arredondar em etapas (por exemplo, 2 casas e depois 1 casa), de modo que o DH 2,2499 resulte em Rounded_DH 2,2 e o DH 2,25 resulte em Rounded_DH 2,3
4. QUANDO o Rounded_DH for menor ou igual à menor Pivot_Depth da tabela (2,2 mm por volta), O Pivot_Timing_Calculator DEVE retornar a configuração de 100%, 2,2 mm por volta e 7,44 horas
5. O Pivot_Timing_Calculator DEVE retornar os três valores da Pivot_Configuration selecionada exatamente como estão na tabela, sem cálculo, interpolação ou arredondamento
6. SE o DH recebido for menor ou igual a zero, ENTÃO O Pivot_Timing_Calculator DEVE rejeitar a chamada com erro de argumento inválido, porque o Water_Balance_Service só aciona a seleção quando há recomendação
7. PARA TODO DH positivo cujo Rounded_DH esteja dentro da faixa da tabela, a Pivot_Depth selecionada DEVE ser maior ou igual ao Rounded_DH, e a Pivot_Depth da configuração imediatamente anterior na tabela, quando existir, DEVE ser menor que o Rounded_DH (propriedade de corretude da seleção)
8. PARA TODO DH positivo cujo Rounded_DH esteja dentro da faixa da tabela, a Pivot_Speed_Percent selecionada DEVE ser a maior entre as configurações com Pivot_Depth maior ou igual ao Rounded_DH (propriedade que relaciona a ordem da tabela à velocidade máxima possível)
9. PARA TODO par de valores de DH, DH1 menor ou igual a DH2, o Pivot_Speed_Percent selecionado para DH1 DEVE ser maior ou igual ao de DH2 e o Pivot_Lap_Time de DH1 DEVE ser menor ou igual ao de DH2, inclusive quando DH2 resulta em `REIRRIGATION_REQUIRED` (propriedade metamórfica de monotonicidade)
10. O Pivot_Timing_Calculator DEVE ser determinístico: a mesma entrada produz o mesmo Pivot_Timing_Result (idempotência)

### Requirement 3: Déficit hídrico acima da maior lâmina da tabela

**User Story:** Como agrônomo, quero que um déficit maior que a maior lâmina do pivô resulte na lâmina máxima aplicável e em um aviso de nova irrigação, para saber que o pivô não cobre o déficit em uma única volta.

#### Acceptance Criteria

1. `[DECISÃO DO USUÁRIO: PV-02]` SE o Rounded_DH for maior que a maior Pivot_Depth da tabela (22,0 mm por volta), ENTÃO O Pivot_Timing_Calculator DEVE retornar a Max_Pivot_Configuration (Pivot_Speed_Percent 10, Pivot_Depth 22,0 e Pivot_Lap_Time 74,40) com Pivot_Timing_Status `REIRRIGATION_REQUIRED`
2. SE o Pivot_Timing_Status for `REIRRIGATION_REQUIRED`, ENTÃO O Water_Balance_Service DEVE concluir o cálculo e gravar o Daily_Water_Balance normalmente, mantendo o dia recomendado, DH, AFDf e LA inalterados, sem falhar a requisição
3. O Pivot_Timing_Calculator NÃO DEVE tratar o déficit remanescente como múltiplas voltas, nem estender a tabela por extrapolação, nem calcular a parcela do DH que excede 22,0 mm
4. QUANDO o Rounded_DH for exatamente igual a 22,0 (DH de 21,95 a 22,0499...), O Pivot_Timing_Calculator DEVE retornar a configuração de 10%, 22,0 mm por volta e 74,40 horas, com Pivot_Timing_Status `CONFIGURATION_FOUND`
5. QUANDO o DH for maior ou igual a 22,05, O Pivot_Timing_Calculator DEVE retornar Pivot_Timing_Status `REIRRIGATION_REQUIRED`, porque o Rounded_DH passa a ser 22,1 ou mais
6. PARA TODO DH positivo, o Pivot_Timing_Status DEVE ser `CONFIGURATION_FOUND` se e somente se o Rounded_DH for menor ou igual a 22,0, e `REIRRIGATION_REQUIRED` caso contrário (propriedade de partição do domínio de entrada)
7. PARA TODO DH positivo, quando o Pivot_Timing_Status for `REIRRIGATION_REQUIRED`, o Pivot_Timing_Result DEVE ser igual à Max_Pivot_Configuration, independentemente do valor do DH

### Requirement 4: Escopo de aplicação e preservação da metodologia

**User Story:** Como mantenedor do sistema, quero que a seleção do pivô seja acionada somente quando há recomendação em um dia de plano de pivô e que as fórmulas do balanço hídrico permaneçam como estão, para não alterar resultados já validados.

#### Acceptance Criteria

1. `[DECISÃO DO USUÁRIO, REVISADA: PV-03]` QUANDO o Water_Balance_Service calcular ou reprocessar um dia recomendado cujo Plan_Of_The_Day seja um Pivot_Plan, O Water_Balance_Service DEVE acionar o Pivot_Timing_Calculator com o DH do dia e anexar o Pivot_Timing_Result ao resultado do balanço
2. SE o dia não for recomendado, ENTÃO O Water_Balance_Service NÃO DEVE acionar o Pivot_Timing_Calculator e DEVE gravar o resultado do pivô como ausente
3. SE o Plan_Of_The_Day for um Sprinkler_Plan, ENTÃO O Water_Balance_Service DEVE manter o cálculo do Operating_Time como `DH ÷ Sprinkler_Rate` e gravar o resultado do pivô como ausente
4. O Water_Balance_Calculator DEVE calcular ETc, CAD, AFDi, AFDf, DH, a recomendação e a LA com as mesmas fórmulas, a mesma precisão e os mesmos limiares da metodologia vigente, inclusive para Pivot_Plan
5. PARA TODA entrada de cálculo, os valores de ETc, CAD, AFDi, AFDf, DH, recomendação e LA calculados com o Pivot_Timing_Calculator ativo DEVEM ser idênticos aos calculados sem ele, inclusive quando o Pivot_Timing_Status for `REIRRIGATION_REQUIRED` (propriedade de preservação)
6. `[DECISÃO DO USUÁRIO: PV-08]` O Water_Balance_Calculator DEVE manter `LA = IM + DH` quando recomendado, sem substituir o DH pela Pivot_Depth selecionada, inclusive no caso `REIRRIGATION_REQUIRED`
7. A seleção do pivô NÃO DEVE usar nem alterar a eficiência de irrigação da Area, que continua fora das fórmulas
8. A Comparison_Rounding NÃO DEVE alterar o DH persistido, o DH exposto na API, a LA nem o AFDf, e DEVE valer somente dentro do Pivot_Timing_Calculator
9. O Water_Balance_Service DEVE obter o Plan_Irrigation_System exclusivamente do Plan_Of_The_Day, de modo que o Legacy_Area_System_Type (qualquer valor ou ausente) não altere o Operating_Time, o resultado do pivô nem qualquer outro valor do balanço

### Requirement 5: Tempo de funcionamento em planos de pivô

**User Story:** Como cliente da API, quero que o campo de tempo de funcionamento continue coerente para planos de pivô, para não receber um valor sem sentido calculado com taxa de aspersor.

#### Acceptance Criteria

1. `[DECISÃO DO USUÁRIO: PV-07]` QUANDO um dia de Pivot_Plan tiver Pivot_Timing_Status `CONFIGURATION_FOUND`, O Water_Balance_Service DEVE definir o Operating_Time igual ao Pivot_Lap_Time da configuração selecionada, com as horas inteiras e os minutos derivados como no Operating_Time existente
2. `[DECISÃO DO USUÁRIO: PV-07]` QUANDO um dia de Pivot_Plan tiver Pivot_Timing_Status `REIRRIGATION_REQUIRED`, O Water_Balance_Service DEVE definir o Operating_Time igual ao Pivot_Lap_Time da Max_Pivot_Configuration, ou seja, 74,40 horas (74 horas inteiras e 24 minutos), e o cliente DEVE distinguir a necessidade de nova irrigação pelo Pivot_Timing_Status
3. QUANDO um dia de Pivot_Plan for não recomendado, O Water_Balance_Service DEVE definir o Operating_Time igual a 0 hora, 0 hora inteira e 0 minuto, como na metodologia vigente
4. O Water_Balance_Service NÃO DEVE usar a Sprinkler_Rate no cálculo do tempo de um dia de Pivot_Plan, e a Sprinkler_Rate DEVE continuar obrigatória e validada como hoje em todo Management_Plan, inclusive no Pivot_Plan
5. O Water_Balance_Service DEVE manter a invariante `horas inteiras × 60 + minutos` igual ao Operating_Time em horas × 60 arredondado ao minuto inteiro mais próximo

### Requirement 6: Persistência dos novos campos

**User Story:** Como auditor do manejo, quero que a configuração do pivô usada em cada dia fique gravada no balanço, para que o histórico não mude se a tabela for alterada no futuro.

#### Acceptance Criteria

1. QUANDO o Water_Balance_Service gravar um Daily_Water_Balance com resultado do pivô, O Water_Balance_Service DEVE persistir, na mesma operação atômica do balanço, o Pivot_Timing_Status, a Pivot_Speed_Percent, a Pivot_Depth e o Pivot_Lap_Time
2. O Water_Balance_Module DEVE adicionar os campos por uma migração Flyway nova (V11, posterior à V10 do plano, Requisito 10), aditiva, com colunas anuláveis e sem alterar nem renomear colunas existentes, sem backfill e sem recriar balanços já gravados `[PADRÃO ADOTADO, PENDENTE: PV-05]`
3. O Water_Balance_Module DEVE garantir, por restrição de banco, que as quatro colunas do pivô sejam todas nulas quando o resultado do pivô for ausente e todas preenchidas quando o Pivot_Timing_Status for `CONFIGURATION_FOUND` ou `REIRRIGATION_REQUIRED`, e que o Pivot_Timing_Status aceite somente esses dois valores
4. O Water_Balance_Module DEVE garantir, por restrição de banco, que, quando o Pivot_Timing_Status for `REIRRIGATION_REQUIRED`, a Pivot_Speed_Percent seja 10, a Pivot_Depth seja 22,0 e o Pivot_Lap_Time seja 74,40
5. O Water_Balance_Module DEVE manter a imutabilidade do Daily_Water_Balance: nenhuma coluna do pivô pode ser alterada por `UPDATE` depois da gravação
6. PARA TODO Pivot_Timing_Result gravado, a leitura do Daily_Water_Balance DEVE devolver valores iguais, sem perda de precisão, aos gravados (propriedade de ida e volta da persistência)
7. O Water_Balance_Module DEVE persistir os valores da configuração aplicada, e não uma referência à linha da tabela, de modo que uma alteração futura da Pivot_Depth_Table não altere balanços já gravados

### Requirement 7: Exposição na API e na documentação OpenAPI

**User Story:** Como cliente da API, quero receber a velocidade, o tempo de uma volta e o aviso de nova irrigação junto do balanço recomendado, para programar o pivô sem consultar a tabela.

#### Acceptance Criteria

1. `[PADRÃO ADOTADO, PENDENTE: PV-05]` QUANDO a API devolver um Daily_Water_Balance, O Water_Balance_Module DEVE incluir no grupo `results` o objeto `pivotTiming` com os campos `status`, `speedPercent`, `depthMm` e `lapTimeHours`
2. QUANDO o resultado do pivô for ausente (dia não recomendado, Plan_Of_The_Day que é Sprinkler_Plan ou balanço anterior a esta funcionalidade), O Water_Balance_Module DEVE devolver `pivotTiming` nulo
3. QUANDO o `status` for `REIRRIGATION_REQUIRED`, O Water_Balance_Module DEVE devolver `speedPercent` 10, `depthMm` 22,0 e `lapTimeHours` 74,40, e `operatingTime` igual a 74,40 horas
4. O Water_Balance_Module DEVE devolver `speedPercent`, `depthMm` e `lapTimeHours` com os valores exatos da Pivot_Configuration, sem arredondamento de apresentação adicional
5. O Water_Balance_Module DEVE aplicar a mesma exposição às respostas de cálculo (HTTP 201), de consulta de um dia, de listagem e de reprocessamento
6. O Water_Balance_Module DEVE documentar `pivotTiming`, cada campo, seus valores possíveis (`CONFIGURATION_FOUND` e `REIRRIGATION_REQUIRED`) e as condições de nulidade no OpenAPI, em pt-br, no estilo das descrições existentes de `DailyWaterBalanceResponse`
7. O Water_Balance_Module DEVE descrever no OpenAPI que `REIRRIGATION_REQUIRED` significa que o pivô não consegue aplicar a lâmina necessária em uma única volta, que a lâmina máxima de 22,0 mm por volta é aplicada e que é necessário irrigar novamente
8. O Water_Balance_Module NÃO DEVE remover nem renomear nenhum campo existente das respostas e NÃO DEVE alterar as requisições do balanço hídrico (cálculo, Irrigação Manual, reprocessamento), de modo que clientes atuais desses endpoints continuem funcionando. A única mudança de requisição desta funcionalidade é o campo novo do plano (Requisito 10)
9. O Water_Balance_Module DEVE manter a terminologia IM, DH e LA e usar identificadores de código em inglês para os campos novos

### Requirement 8: Compatibilidade, versão da metodologia e reprocessamento

**User Story:** Como mantenedor do sistema, quero que balanços já gravados continuem legíveis e que o reprocessamento aplique a nova regra de tempo, para ter histórico confiável e migração controlada.

#### Acceptance Criteria

1. O Water_Balance_Module DEVE ler balanços gravados com Methodology_Version "1.0", "2.0" e "3.0" sem erro, devolvendo `pivotTiming` nulo e o Operating_Time exatamente como gravado
2. O Water_Balance_Module NÃO DEVE recalcular automaticamente nenhum balanço histórico ao ser implantado
3. QUANDO o Reprocessamento incluir dias cujo Plan_Of_The_Day seja um Pivot_Plan, O Water_Balance_Service DEVE gerar a nova revisão com o resultado do pivô e o Operating_Time conforme os Requisitos 4 e 5, preservando a revisão anterior como não corrente
4. QUANDO o Reprocessamento incluir dias cujo Plan_Of_The_Day seja um Sprinkler_Plan, O Water_Balance_Service DEVE gerar a nova revisão com Operating_Time `DH ÷ Sprinkler_Rate` e resultado do pivô ausente
5. O Water_Balance_Service DEVE preservar a regra existente de imutabilidade do LA no Reprocessamento (LA gravado pela metodologia 3.0 ou posterior é copiado, e não recalculado), inclusive quando a Methodology_Version das novas revisões for maior que a das revisões substituídas
6. `[PADRÃO ADOTADO, PENDENTE: PV-06]` O Water_Balance_Service DEVE gravar nas novas revisões a Methodology_Version "4.0", mantendo `WATER_BALANCE_AFD` como identificador, para distinguir balanços que usam o tempo por tabela de pivô
7. O Water_Balance_Service DEVE tratar como "LA já gravado" toda Methodology_Version numérica maior ou igual a 3, de modo que a versão "4.0" mantenha a regra do critério 5
8. `[DECISÃO DO USUÁRIO, REVISADA: PV-09]` QUANDO o Irrigation_System_Field de um Management_Plan for alterado, O Water_Balance_Module DEVE manter os balanços já gravados como estão (sem recálculo automático) e aplicar o novo valor somente a cálculos e reprocessamentos posteriores
9. O Water_Balance_Module DEVE manter o Calculation_Engine e a entidade `Recommendation` do motor registrado sem alteração (ADR-006)
10. QUANDO o Reprocessamento atravessar dois ou mais planos da mesma Area, O Water_Balance_Service DEVE aplicar a cada dia o Plan_Irrigation_System do Plan_Of_The_Day desse dia

### Requirement 9: Qualidade, testes e preservação

**User Story:** Como mantenedor do sistema, quero testes que comprovem a seleção, a persistência e a preservação das fórmulas, para evitar regressões no balanço hídrico.

#### Acceptance Criteria

1. O Pivot_Timing_Calculator DEVE ter testes baseados em propriedades (jqwik) para as propriedades dos critérios 7 a 10 do Requisito 2 e dos critérios 3.6, 3.7 e 4.5, e para a independência do Legacy_Area_System_Type (critério 4.9), com `BigDecimal` gerado com até 4 casas decimais
2. O Pivot_Timing_Calculator DEVE ter testes de exemplo para cada uma das 19 linhas da tabela, nas fronteiras de arredondamento (Rounded_DH igual à Pivot_Depth, DH imediatamente abaixo e imediatamente acima da fronteira de arredondamento, por exemplo 2,2499, 2,25, 2,2501), para DH igual a 2,0, 2,2, 22,0, 22,04, 22,05 e 22,5 e para DH muito acima da tabela (por exemplo 100,0)
3. O Pivot_Timing_Calculator DEVE ter teste de exemplo que comprove que a Comparison_Rounding usa `HALF_UP` sobre o valor exato do DH, sem arredondamento em duas etapas
4. O Water_Balance_Module DEVE ter teste de integração (Testcontainers, PostgreSQL) para a migração V11 aplicada sobre balanços das versões "1.0", "2.0" e "3.0", a leitura desses balanços com `pivotTiming` nulo, as restrições dos Requisitos 6.3 e 6.4 (incluindo o status inválido e `REIRRIGATION_REQUIRED` com valores diferentes da Max_Pivot_Configuration) e o bloqueio de `UPDATE` do Requisito 6.5
5. O Water_Balance_Module DEVE ter teste de integração de API para cálculo e reprocessamento com Pivot_Plan e com Sprinkler_Plan, cobrindo `CONFIGURATION_FOUND`, `REIRRIGATION_REQUIRED` (com `operatingTime` de 74,40 horas e `pivotTiming` com 10%, 22,0 e 74,40) e dia não recomendado
6. Os testes de preservação existentes do balanço hídrico DEVEM continuar passando sem alteração dos valores esperados. Só podem mudar nomes, rotas e rótulos
7. O Water_Balance_Module DEVE ter teste ArchUnit que garanta que o Pivot_Timing_Calculator não depende de Spring, JPA nem de infraestrutura
8. O build completo (`clean test integrationTest jacocoTestCoverageVerification`) DEVE passar com a cobertura de linha da tarefa `test` maior ou igual a 80%
9. O Water_Balance_Module DEVE ter teste de integração (Testcontainers, PostgreSQL) para a migração V10 do plano, que insira planos antes da migração, aplique a V10 e verifique que todos ficaram com `SPRINKLER`, que a coluna ficou `NOT NULL` sem `DEFAULT`, que a constraint recusa valor fora de `SPRINKLER` e `CENTER_PIVOT` e que nenhum balanço foi alterado ou recriado
10. O Water_Balance_Module DEVE ter teste de integração de API do plano que cubra criação, atualização, consulta e listagem com o Irrigation_System_Field, e a resposta 400 com `violations[]` para campo ausente e para valor inválido (incluindo `DRIP`, valor válido de `IrrigationSystemType` e inválido para o plano)
11. O Water_Balance_Module DEVE ter teste de integração de API que troque o Irrigation_System_Field de um plano entre dois cálculos da mesma Area e verifique que o balanço já gravado permanece idêntico, que o cálculo seguinte usa o novo tipo e que só o reprocessamento regrava os dias anteriores
12. O Water_Balance_Module DEVE ter teste de integração de API com um Sprinkler_Plan e um Pivot_Plan sequenciais na mesma Area, em períodos diferentes, que verifique o Operating_Time e o `pivotTiming` de cada período, e o Reprocessamento que atravessa os dois planos
13. O Water_Balance_Module DEVE ter teste (unitário do serviço e de integração) que comprove que a Area com `irrigationSystemType` ausente, `CENTER_PIVOT`, `SPRINKLER` ou `DRIP` produz o mesmo balanço para o mesmo plano
14. O Water_Balance_Module DEVE ter teste de integração de OpenAPI que verifique `deprecated: true` em `irrigationSystemType` de `AreaRequest` e `AreaResponse`, e a descrição do Irrigation_System_Field e de seus dois valores em `ManagementPlanRequest` e `ManagementPlanResponse`
15. Os testes existentes de plano, de balanço hídrico e de migração que criam `ManagementPlanRequest` ou inserem em `management_plans` DEVEM receber o campo novo, e só os dados de entrada e os rótulos podem mudar, nunca os valores esperados
16. O Water_Balance_Module DEVE ter testes baseados em propriedades (jqwik) para o Recorded_Irrigation_System (critérios 12.1, 12.2, 12.6 e 12.7) e teste de integração (Testcontainers, PostgreSQL) para a V11 cobrindo a coluna `irrigation_system`, suas restrições (critérios 12.4 e 12.5), a leitura de balanços "1.0", "2.0" e "3.0" com `irrigationSystem` nulo e o bloqueio de `UPDATE` da coluna
17. O Water_Balance_Module DEVE ter teste de integração de API que verifique `inputs.irrigationSystem` no cálculo, na consulta, na listagem e no reprocessamento, e que, após a troca do Irrigation_System_Field do plano, o balanço já gravado continue exibindo o sistema anterior e a nova revisão reprocessada exiba o novo

### Requirement 10: Tipo de sistema de irrigação do plano de manejo

**User Story:** Como agrônomo responsável pelo manejo, quero informar no plano de manejo se a irrigação é por aspersor ou por pivô central, para que o tempo de irrigação de cada período siga o equipamento realmente usado naquele plano.

#### Acceptance Criteria

1. O Management_Plan DEVE ter o Irrigation_System_Field obrigatório, do tipo Plan_Irrigation_System, com somente os valores `SPRINKLER` e `CENTER_PIVOT`
2. O Plan_Irrigation_System DEVE ser um enum novo e próprio do plano, independente do enum `IrrigationSystemType` da Area, e o `IrrigationSystemType` NÃO DEVE ser alterado `[DECISÃO DO USUÁRIO]`
3. O Water_Balance_Module DEVE adicionar a coluna por uma migração Flyway nova, **V10** (`V10__management_plan_irrigation_system.sql`), aditiva e sem perda de dados, que (a) acrescenta `irrigation_system VARCHAR(20) NOT NULL DEFAULT 'SPRINKLER'` a `management_plans`, (b) remove o `DEFAULT` em seguida e (c) acrescenta a constraint `chk_management_plans_irrigation_system CHECK (irrigation_system IN ('SPRINKLER', 'CENTER_PIVOT'))`, sem `UPDATE`, no mesmo padrão da V7 (`min_irrigation_interval_days`)
4. QUANDO a migração V10 for aplicada, O Water_Balance_Module DEVE atribuir `SPRINKLER` a todo Management_Plan já gravado, de modo que o cálculo `DH ÷ Sprinkler_Rate` e todos os resultados atuais sejam preservados
5. QUANDO a API criar ou atualizar um Management_Plan, O Management_Plan_Service DEVE exigir o Irrigation_System_Field e acumulá-lo com as demais violações do plano
6. SE o Irrigation_System_Field estiver ausente, nulo ou com valor diferente de `SPRINKLER` e `CENTER_PIVOT`, ENTÃO O Management_Plan_Service DEVE rejeitar a requisição com HTTP 400 e `violations[]` no padrão do projeto, com o campo `irrigationSystem` identificado
7. QUANDO a API atualizar um Management_Plan, O Management_Plan_Service DEVE aceitar a mudança do Irrigation_System_Field junto de F, Sprinkler_Rate, TR e data final, e continuar recusando a troca de cultura ou solo nas condições já existentes
8. QUANDO a API devolver um Management_Plan (criação, atualização, consulta e listagem), O Water_Balance_Module DEVE incluir o Irrigation_System_Field na resposta
9. O Water_Balance_Module DEVE documentar no OpenAPI, em pt-br, o Irrigation_System_Field, seus dois valores e o efeito sobre o cálculo do tempo de irrigação (aspersor: `DH ÷ Sprinkler_Rate`; pivô: seleção da Pivot_Depth_Table), e marcar o campo como obrigatório em `ManagementPlanRequest`
10. `[PADRÃO ADOTADO, PENDENTE: PV-12]` SE um cliente existente enviar a requisição de criação ou atualização do plano sem o Irrigation_System_Field, ENTÃO O Management_Plan_Service DEVE responder HTTP 400, sem valor padrão `SPRINKLER` na API
11. O Water_Balance_Module DEVE registrar a mudança de contrato (campo obrigatório novo em `POST` e `PUT` de planos) no README, no ADR da funcionalidade e no handoff, com a lista de endpoints afetados e o comportamento para clientes antigos
12. O Plan_Irrigation_System DEVE pertencer à camada de domínio, sem dependência de Spring nem de JPA, e a persistência DEVE gravá-lo como texto (`EnumType.STRING`)
13. PARA TODO Management_Plan válido, a gravação seguida da leitura DEVE devolver o mesmo Irrigation_System_Field (propriedade de ida e volta da persistência)

### Requirement 11: Tipo de sistema da área como campo legado

**User Story:** Como cliente da API, quero que o campo de tipo de sistema do cadastro da área continue funcionando e indique que está obsoleto, para migrar para o campo do plano sem quebrar integrações existentes.

#### Acceptance Criteria

1. O Water_Balance_Module DEVE continuar aceitando `irrigationSystemType` na criação e na atualização da Area, com os valores atuais do enum `IrrigationSystemType` e com a opcionalidade atual, sem alterar o contrato, a coluna `irrigation_system_type` nem a migração
2. O Water_Balance_Module DEVE continuar expondo `irrigationSystemType` nas respostas da Area
3. O Water_Balance_Module DEVE marcar `irrigationSystemType` como obsoleto (`deprecated`) no OpenAPI, em `AreaRequest` e `AreaResponse`, com descrição em pt-br que indique o Irrigation_System_Field do plano como substituto
4. O Water_Balance_Module NÃO DEVE usar o Legacy_Area_System_Type em nenhum cálculo, validação de balanço, seleção do pivô nem decisão de Operating_Time
5. O Water_Balance_Module NÃO DEVE inferir nem copiar o Legacy_Area_System_Type para o Irrigation_System_Field, nem na migração V10 (todos os planos antigos recebem `SPRINKLER`, independentemente do tipo da área) nem na API
6. A remoção do campo legado e da coluna `irrigation_system_type` DEVE ficar fora do escopo desta funcionalidade, reservada a uma migração futura

### Requirement 12: Registro do sistema de irrigação do plano no balanço

**User Story:** Como auditor do manejo, quero que cada balanço diário guarde o sistema de irrigação (aspersor ou pivô) do plano usado no cálculo, para saber como o tempo de irrigação de cada dia foi calculado, mesmo que o plano seja alterado depois.

#### Acceptance Criteria

1. `[DECISÃO DO USUÁRIO: PV-15]` QUANDO o Water_Balance_Service calcular ou reprocessar um dia, O Water_Balance_Service DEVE gravar no Daily_Water_Balance o Recorded_Irrigation_System, igual ao Irrigation_System_Field do Plan_Of_The_Day, inclusive em dia não recomendado
2. O Water_Balance_Service DEVE gravar o Recorded_Irrigation_System na mesma operação atômica do balanço, e o valor gravado DEVE ser o que decidiu o Operating_Time e o resultado do pivô daquele dia (`CENTER_PIVOT` quando o resultado do pivô está presente)
3. O Water_Balance_Module DEVE adicionar a coluna `irrigation_system` (`VARCHAR(20)`, anulável) a `daily_water_balance` na migração V11, junto das colunas do pivô, sem `UPDATE`, sem backfill e sem alterar colunas existentes
4. O Water_Balance_Module DEVE garantir, por restrição de banco, que `irrigation_system` aceite somente `SPRINKLER`, `CENTER_PIVOT` ou nulo
5. O Water_Balance_Module DEVE garantir, por restrição de banco, que, quando o resultado do pivô estiver presente, `irrigation_system` seja `CENTER_PIVOT`
6. QUANDO o Reprocessamento gerar uma nova revisão, O Water_Balance_Service DEVE gravar nela o Irrigation_System_Field do Plan_Of_The_Day atual do dia, e a revisão anterior DEVE manter o Recorded_Irrigation_System que já tinha
7. QUANDO o Irrigation_System_Field de um Management_Plan for alterado depois do cálculo, O Water_Balance_Module DEVE manter o Recorded_Irrigation_System dos balanços já gravados inalterado
8. O Water_Balance_Module DEVE manter a imutabilidade do Daily_Water_Balance: `irrigation_system` não pode ser alterada por `UPDATE` depois da gravação
9. QUANDO a API devolver um Daily_Water_Balance, O Water_Balance_Module DEVE incluir o campo `irrigationSystem` no grupo `inputs`, ao lado de `sprinklerRateMmPerHour` e `minIrrigationIntervalDays`, com os valores `SPRINKLER` e `CENTER_PIVOT`, na criação (HTTP 201), na consulta de um dia, na listagem e no reprocessamento
10. QUANDO o balanço lido tiver Methodology_Version "1.0", "2.0" ou "3.0", O Water_Balance_Module DEVE devolver `irrigationSystem` nulo, sem inferir o valor a partir do plano atual, da Area ou do Operating_Time
11. O Water_Balance_Module DEVE documentar `irrigationSystem` no OpenAPI, em pt-br, com os dois valores, o significado de instantâneo do plano no momento do cálculo e a nulidade em balanços anteriores à metodologia 4.0
12. PARA TODO Daily_Water_Balance gravado, a leitura DEVE devolver o mesmo Recorded_Irrigation_System, inclusive nulo (propriedade de ida e volta da persistência)
13. O Water_Balance_Module NÃO DEVE usar o Recorded_Irrigation_System como entrada de nenhuma fórmula nem como critério do Reprocessamento, que continua usando o Irrigation_System_Field do plano atual do dia

## Itens em Aberto e Premissas

Os itens PV-01, PV-02, PV-03, PV-04, PV-07, PV-08 e PV-09 estão **resolvidos por decisão do usuário** (o PV-03 e o PV-09 na versão revisada, com o sistema de irrigação no plano). Os demais continuam pendentes de confirmação, com o padrão adotado indicado.

| ID | Tema | Situação | Decisão ou padrão adotado | Requisitos afetados |
|---|---|---|---|---|
| PV-01 | A tabela é fixa ou configurável por área ou pivô? | **Resolvido (decisão do usuário)** | Tabela fixa e global no domínio, isolada em uma única classe. Alternativas descartadas: tabela por Area cadastrada via API e tabela fixa com sobrescrita por área. A isolação facilita a evolução futura. | 1 |
| PV-02 | O que fazer quando o DH excede a maior lâmina (22,0 mm por volta)? | **Resolvido (decisão do usuário, alterada em relação ao padrão anterior)** | Aplicar a Max_Pivot_Configuration (10%, 22,0 mm por volta, 74,40 h) e informar o status `REIRRIGATION_REQUIRED`, que indica a necessidade de irrigar novamente, porque o pivô não aplica a lâmina em uma única volta. Substitui o status `DEFICIT_EXCEEDS_TABLE` e o retorno com valores nulos. O déficit remanescente não é tratado como múltiplas voltas nem como extrapolação. A recomendação e o DH não mudam, e o dia seguinte continua dependendo do AFDf do dia. Com TR de 8 a 10, todo dia recomendado de Pivot_Plan terá esse status. | 3, 5, 6, 7 |
| PV-03 | Quando a seleção do pivô se aplica? | **Resolvido (decisão do usuário, revisada)** | Só quando o Management_Plan vigente do dia (Plan_Of_The_Day, resolvido pela regra de planos e `cycleDay` existente) tem Irrigation_System_Field `CENTER_PIVOT`. Planos `SPRINKLER` mantêm `DH ÷ Sprinkler_Rate`. Substitui o critério anterior, `Area.irrigationSystemType`, que passa a ser legado e sem efeito em cálculo (Requisito 11). O tipo da área, inclusive ausente, deixa de importar. | 4, 5, 8, 10, 11 |
| PV-04 | Arredondamento e comparação do DH com a lâmina. | **Resolvido (decisão do usuário, alterada em relação ao padrão anterior)** | DH e lâminas da tabela são comparados ambos arredondados a 1 casa decimal, com a regra "maior ou igual" inclusiva. **Premissa de modo de arredondamento:** `RoundingMode.HALF_UP` sobre o valor exato do DH, em uma única etapa (sugestão adotada, a confirmar). As lâminas da tabela já têm 1 casa, então o arredondamento só altera o DH. O DH persistido e exposto não muda. **Risco conhecido:** o DH arredondado a 1 casa pode ficar abaixo do DH real em até 0,049... mm (por exemplo, DH 2,24 seleciona a linha de 2,2 mm por volta, que aplica 0,04 mm a menos que o déficit), e o DH exibido com 2 casas pode divergir do critério de seleção. Do mesmo modo, DH de 22,04 seleciona `CONFIGURATION_FOUND` com 22,0 mm por volta, e o status `REIRRIGATION_REQUIRED` só ocorre a partir de DH 22,05. | 2, 3, 4, 9 |
| PV-05 | Representação, nomes e tipos dos novos campos. | Pendente | Padrão: colunas aditivas anuláveis (`pivot_timing_status`, `pivot_speed_percent`, `pivot_depth_mm`, `pivot_lap_time_hours`) e objeto `pivotTiming` em `results`, no padrão da V9 (`applied_depth`). Alternativas: JSONB; substituir `operatingTime`. Nomes e tipos finais serão fechados no design. | 6, 7 |
| PV-06 | Versão da metodologia. | Pendente | Padrão: subir para "4.0", porque as fórmulas não mudam, mas o resultado de tempo muda e é preciso distinguir os balanços com tempo por pivô. Alternativas: manter "3.0" ou criar novo identificador. A regra "LA já gravado" usa versão maior ou igual a 3 e continua válida. Atenção: o pedido e o handoff citam "2.0", e o código está em "3.0". | 8 |
| PV-07 | `operatingTime` e `Sprinkler_Rate` em Pivot_Plan. | **Resolvido (decisão do usuário, alterada em relação ao padrão anterior)** | `operatingTime` recebe o Pivot_Lap_Time da configuração aplicada. Em `REIRRIGATION_REQUIRED`, recebe 74,40 h (lâmina máxima), e não zero. Dia não recomendado mantém zero. `Sprinkler_Rate` segue obrigatória e sem uso em Pivot_Plan. Tornar `Sprinkler_Rate` opcional em plano de pivô pode ser tratado em spec futura. | 5, 7 |
| PV-08 | LA no pivô. | **Resolvido (decisão do usuário)** | LA continua `IM + DH`. Usar a Pivot_Depth na LA alteraria o AFDf do dia seguinte e, portanto, a metodologia. Diferença conhecida: o pivô aplica pelo menos o DH (exceto no caso `REIRRIGATION_REQUIRED` e na diferença de arredondamento do PV-04), e o excesso ou a falta não entram no balanço. | 4 |
| PV-09 | Mudança do tipo de sistema do plano e reprocessamento. | **Resolvido (decisão do usuário, revisada)** | O tipo vem do plano do dia. Alterar o Irrigation_System_Field do plano não altera balanços gravados, e só o reprocessamento aplica o novo tipo. Como o balanço passa a gravar o Recorded_Irrigation_System (PV-15), o histórico mostra qual tipo cada dia usou. Alternativa descartada: reprocessar automaticamente. | 8, 10, 12 |
| PV-15 | O balanço guarda o sistema de irrigação do plano? | **Resolvido (decisão do usuário)** | Sim. Cada balanço grava o Recorded_Irrigation_System (`irrigation_system`, anulável) como instantâneo do plano do dia, exposto em `inputs.irrigationSystem`. Balanços anteriores ficam com nulo, sem backfill: inferir o valor pelo `operatingTime` ou pelo plano atual seria impreciso. Premissa de local: `inputs`, junto dos outros parâmetros do plano copiados para o balanço (taxa do aspersor e TR). Alternativa: grupo `control`. A coluna entra na V11, sem migração nova. | 12 |
| PV-10 | Endpoint para consultar a tabela do pivô. | Pendente | Padrão: fora de escopo. Alternativa: `GET` somente leitura. A tabela fica documentada nesta spec e no OpenAPI. | 7 |
| PV-11 | Significado dos valores da tabela. | Pendente | Confirmar que a lâmina é bruta (sem eficiência de aplicação), que a velocidade é o percentímetro do pivô e que o tempo é de uma volta completa. Premissa: valores usados como fornecidos, sem conversão. Casas decimais: velocidade inteira, lâmina com 1 casa e tempo com 2 casas. | 1, 2 |
| PV-12 | Compatibilidade de clientes antigos com o campo obrigatório novo do plano. | **Pendente, a confirmar** | **Padrão recomendado: sem valor padrão na API; requisição sem `irrigationSystem` recebe 400 com `violations[]`.** É a opção mais segura: um padrão `SPRINKLER` silencioso faria um plano de pivô criado por um cliente antigo calcular o tempo com `DH ÷ Sprinkler_Rate`, sem aviso, e o erro só apareceria no campo. É o mesmo tratamento dado ao TR na V7. **Impacto:** `POST /api/v1/areas/{areaId}/management-plans` e o `PUT` de plano (rotas a confirmar no `ManagementPlanController`) deixam de aceitar o corpo antigo, e os testes e clientes que montam `ManagementPlanRequest` precisam enviar o campo. **Alternativa:** padrão `SPRINKLER` quando ausente, só para criação e atualização, com valor ausente ainda tratado como 400 se vier nulo explícito; evita quebrar clientes, ao custo do risco descrito. Planos já gravados não são afetados em nenhuma das duas (migração V10 com `SPRINKLER`). | 10 |
| PV-13 | Nomes do enum, do campo, da coluna e da migração do plano. | Pendente (padrão adotado) | Enum `ManagementPlanIrrigationSystem` (`com.irrigation.domain.model.enums`). **Justificativa:** o nome `IrrigationSystemType` já existe com outros valores; usar o nome do agregado como prefixo evita importação errada e deixa claro que o conjunto de valores é próprio do plano. Alternativa: `PlanIrrigationSystem`. Campo de API e de código `irrigationSystem` (e não `irrigationSystemType`, para não colidir com o campo legado da área na documentação e nos clientes). Coluna `irrigation_system VARCHAR(20)`. Migração `V10__management_plan_irrigation_system.sql`; as colunas do pivô passam para `V11__pivot_timing.sql`. Nomes finais serão fechados no design. | 10, 6 |
| PV-14 | Remoção do `irrigationSystemType` da área. | Fora de escopo, reservado | O campo e a coluna `areas.irrigation_system_type` ficam como legado e obsoletos no OpenAPI. A remoção exige uma migração futura e um período de aviso aos clientes. | 11 |

## Fora de Escopo

- Backfill do Recorded_Irrigation_System em balanços anteriores a esta funcionalidade (PV-15).
- Cadastro ou edição da Pivot_Depth_Table pela API, e tabelas diferentes por pivô (PV-01).
- Cálculo de múltiplas voltas, cálculo do déficit remanescente, interpolação entre linhas ou extrapolação da tabela (PV-02).
- Alteração de qualquer fórmula de ETc, CAD, AFDi, AFDf, DH, LA ou da regra de recomendação.
- Recálculo automático de balanços históricos.
- Alteração do motor de cálculo registrado (`CalculationEngine`) e da entidade `Recommendation`.
- Uso da eficiência de irrigação ou da vazão do sistema da Area.
- Alteração do enum `IrrigationSystemType` da Area (SPRINKLER, DRIP, FURROW, CENTER_PIVOT etc.).
- Remoção do campo `irrigationSystemType` da Area e da coluna `areas.irrigation_system_type` (PV-14); nesta funcionalidade o campo só é marcado como obsoleto.
- Qualquer uso do Legacy_Area_System_Type em cálculo, inclusive como valor inicial ou sugestão do tipo do plano.
- Outros tipos de sistema no plano (`DRIP`, `FURROW` etc.); o Plan_Irrigation_System tem somente `SPRINKLER` e `CENTER_PIVOT`.
- Recálculo automático de balanços quando o tipo do plano muda (PV-09).

## Impacto na Spec Existente

O `design.md` e o `tasks.md` desta spec foram escritos com o critério anterior (`Area.irrigationSystemType`) e com a V10 para o pivô. Antes da implementação, precisam ser revisados nestes pontos:

- DD-03 do `design.md` (leitura da `Area` com `findById` para obter o tipo): deixa de ser necessário. O tipo vem do `ManagementPlan` já resolvido por `resolvePlan`.
- Migração do pivô de V10 para V11, e nova migração V10 do plano, com entidade, mapeador, serviço, DTOs e OpenAPI do plano.
- Nova tarefa de contrato do plano (Requisito 10), de campo legado da área (Requisito 11) e de documentação (README, ADR, handoff com a mudança de contrato e a decisão PV-12).
- Testes de integração do `design.md` e do `tasks.md` que alteram o `irrigationSystemType` da área entre dois cálculos passam a alterar o tipo do plano.
- Registro do sistema no balanço (Requisito 12): a V11 ganha a coluna `irrigation_system` e suas constraints; `WaterBalanceResult`, a entidade, o mapeador de persistência, `WaterBalanceOutput`, `DailyWaterBalanceResponse.InputsResponse`, o OpenAPI e os testes do balanço passam a levar o campo. A decisão de que "o balanço não guarda o tipo" e a lacuna de rastreio registradas no `design.md` anterior deixam de valer.
