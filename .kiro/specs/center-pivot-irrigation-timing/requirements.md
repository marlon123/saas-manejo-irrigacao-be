# Requirements Document

> Documento de Requisitos (conteúdo em pt-br; os títulos de seção exigidos pelo validador de formato ficam em inglês).

## Introduction

Este documento especifica a funcionalidade **center-pivot-irrigation-timing**, que prepara o backend para o manejo de irrigação por pivô central. A metodologia de cálculo do balanço hídrico (`WATER_BALANCE_AFD`) **não muda**: ETc, CAD, AFDi, AFDf, DH, a regra de recomendação (TR e limiares de DH) e a Lâmina Aplicada (LA) permanecem exatamente como estão. A mudança restringe-se ao **cálculo do tempo de irrigação**.

Quando houver recomendação de irrigação em uma área de pivô central, o sistema deve consultar a Pivot_Depth_Table (tabela fornecida pelo usuário, com 19 configurações), encontrar a primeira configuração cuja lâmina por volta seja maior ou igual ao DH e retornar a velocidade de deslocamento (%) e o tempo de uma volta (horas) dessa configuração. A comparação usa o DH e as lâminas da tabela arredondados a 1 casa decimal (PV-04). Hoje o tempo de funcionamento é `DH ÷ Sprinkler_Rate`, válido para aspersor, e não reflete o funcionamento de um pivô.

Quando o DH (arredondado) for maior que a maior lâmina da tabela (22,0 mm por volta), o sistema aplica a configuração de lâmina máxima (10%, 22,0 mm por volta, 74,40 horas) e informa o status `REIRRIGATION_REQUIRED`, que sinaliza ao cliente que o pivô não consegue aplicar o déficit em uma única volta e que será necessário irrigar novamente. O déficit remanescente não é tratado como múltiplas voltas nem como extrapolação da tabela (PV-02).

A tabela é ordenada por velocidade decrescente e lâmina crescente. Por isso, a primeira configuração com lâmina maior ou igual ao DH é também a de maior velocidade possível que ainda cobre o déficit.

Nenhuma fórmula agronômica foi acrescentada: os valores da tabela são dados de entrada fornecidos pelo usuário e a seleção é uma busca, sem cálculo. As decisões do usuário estão marcadas como `[DECISÃO DO USUÁRIO: PV-xx]`. Onde o pedido deixa lacuna, a lacuna está registrada em "Itens em Aberto e Premissas" com um padrão proposto, marcado como `[PADRÃO ADOTADO, PENDENTE: PV-xx]` nos requisitos que dependem dele.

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
- **Pivot_Area**: Area cujo `irrigationSystemType` é `CENTER_PIVOT`.
- **Daily_Water_Balance**: Registro imutável do cálculo de um dia para uma Area, já existente.
- **Area**, **Management_Plan**: Agregados já existentes.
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
| `Area.irrigationSystemType` (`IrrigationSystemType.CENTER_PIVOT`) | Já existe e é opcional. É o critério de aplicação (PV-03). |
| `daily_water_balance` (V6, imutável) e V9 | Recebem colunas anuláveis aditivas, no mesmo padrão da `applied_depth` da V9. Sem backfill. |
| `DailyWaterBalanceResponse`, `WaterBalanceOutput`, `WaterBalanceDtoMapper`, `PresentationRounding` | Expõem o resultado do pivô no grupo `results`. O arredondamento de apresentação não altera valores persistidos. |
| ADR-006 e ADR-007 | Mantêm o balanço hídrico fora do motor registrado e a regra de migrações separadas e aditivas. |

### Descompassos encontrados

1. **A versão vigente da metodologia é "3.0", não "2.0".** O pedido cita a versão 2.0 e o handoff do projeto (`.kiro/steering/project-handoff.md`) também. O código (`WaterBalanceCalculator.METHODOLOGY_VERSION`) e a spec `afd-final-irrigation-recommendation-correction` mostram "3.0", com a migração V9 (`applied_depth`) já aplicada. Esta spec parte do estado do código: "3.0" (PV-06).
2. **O tempo de funcionamento atual é `DH ÷ Sprinkler_Rate`.** O `operating_time_hours` é `NOT NULL` e `CHECK (>= 0)`, e `Sprinkler_Rate` é obrigatório no plano (`NOT NULL`, de 0 a 500 mm/h). Um pivô não usa taxa de aplicação em mm/h. A decisão do usuário (PV-07) é gravar em `operatingTime` o Pivot_Lap_Time da configuração aplicada, inclusive 74,40 h no caso `REIRRIGATION_REQUIRED`.
3. **O DH que recomenda pode ultrapassar a maior lâmina da tabela.** A recomendação ocorre com `DH >= 3 × TR` (e `DH >= 2` para TR = 1, `DH >= 5` para TR = 2). Com TR de 8 a 10, todo DH recomendado é maior ou igual a 24 mm e excede a maior lâmina da tabela (22,0 mm por volta). Com TR = 7, o limiar é 21 mm, quase no limite. O caso não é raro e, por decisão do usuário (PV-02), resulta em `REIRRIGATION_REQUIRED`. Com TR de 8 a 10, todo dia recomendado de uma Pivot_Area terá esse status.
4. **Todo DH recomendado é positivo e maior ou igual a 2 mm.** O menor limiar de recomendação é 2 mm (TR = 1), menor que a menor lâmina da tabela (2,2 mm por volta). Não existe caso de DH menor ou igual a zero na seleção.
5. **A comparação usa o DH arredondado a 1 casa, e a API exibe o DH com 2 casas (`PresentationRounding`).** O DH persistido não é arredondado. Por isso, o DH exibido e a lâmina selecionada podem divergir em até 0,05 mm (PV-04).
6. **A tabela é consistente internamente.** O produto aproximado `velocidade × lâmina` é constante e `tempo × velocidade` também, dentro do arredondamento dos valores. Isto é só uma conferência dos dados fornecidos. Nenhuma fórmula é derivada ou usada pelo sistema.
7. **O DH não é limitado pela lâmina do pivô.** Em `REIRRIGATION_REQUIRED`, o LA continua `IM + DH` (PV-08), de modo que o déficit não coberto pela volta única permanece contabilizado no balanço e o AFDf do dia não muda.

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

**User Story:** Como mantenedor do sistema, quero que a seleção do pivô seja acionada somente quando há recomendação e que as fórmulas do balanço hídrico permaneçam como estão, para não alterar resultados já validados.

#### Acceptance Criteria

1. `[DECISÃO DO USUÁRIO: PV-03]` QUANDO o Water_Balance_Service calcular ou reprocessar um dia recomendado de uma Pivot_Area, O Water_Balance_Service DEVE acionar o Pivot_Timing_Calculator com o DH do dia e anexar o Pivot_Timing_Result ao resultado do balanço
2. SE o dia não for recomendado, ENTÃO O Water_Balance_Service NÃO DEVE acionar o Pivot_Timing_Calculator e DEVE gravar o resultado do pivô como ausente
3. SE a Area não for uma Pivot_Area (tipo de sistema diferente de `CENTER_PIVOT` ou ausente), ENTÃO O Water_Balance_Service DEVE manter o cálculo do Operating_Time como `DH ÷ Sprinkler_Rate` e gravar o resultado do pivô como ausente
4. O Water_Balance_Calculator DEVE calcular ETc, CAD, AFDi, AFDf, DH, a recomendação e a LA com as mesmas fórmulas, a mesma precisão e os mesmos limiares da metodologia vigente, inclusive para Pivot_Area
5. PARA TODA entrada de cálculo, os valores de ETc, CAD, AFDi, AFDf, DH, recomendação e LA calculados com o Pivot_Timing_Calculator ativo DEVEM ser idênticos aos calculados sem ele, inclusive quando o Pivot_Timing_Status for `REIRRIGATION_REQUIRED` (propriedade de preservação)
6. `[DECISÃO DO USUÁRIO: PV-08]` O Water_Balance_Calculator DEVE manter `LA = IM + DH` quando recomendado, sem substituir o DH pela Pivot_Depth selecionada, inclusive no caso `REIRRIGATION_REQUIRED`
7. A seleção do pivô NÃO DEVE usar nem alterar a eficiência de irrigação da Area, que continua fora das fórmulas
8. A Comparison_Rounding NÃO DEVE alterar o DH persistido, o DH exposto na API, a LA nem o AFDf, e DEVE valer somente dentro do Pivot_Timing_Calculator

### Requirement 5: Tempo de funcionamento em áreas de pivô

**User Story:** Como cliente da API, quero que o campo de tempo de funcionamento continue coerente para áreas de pivô, para não receber um valor sem sentido calculado com taxa de aspersor.

#### Acceptance Criteria

1. `[DECISÃO DO USUÁRIO: PV-07]` QUANDO uma Pivot_Area tiver Pivot_Timing_Status `CONFIGURATION_FOUND`, O Water_Balance_Service DEVE definir o Operating_Time igual ao Pivot_Lap_Time da configuração selecionada, com as horas inteiras e os minutos derivados como no Operating_Time existente
2. `[DECISÃO DO USUÁRIO: PV-07]` QUANDO uma Pivot_Area tiver Pivot_Timing_Status `REIRRIGATION_REQUIRED`, O Water_Balance_Service DEVE definir o Operating_Time igual ao Pivot_Lap_Time da Max_Pivot_Configuration, ou seja, 74,40 horas (74 horas inteiras e 24 minutos), e o cliente DEVE distinguir a necessidade de nova irrigação pelo Pivot_Timing_Status
3. QUANDO uma Pivot_Area tiver dia não recomendado, O Water_Balance_Service DEVE definir o Operating_Time igual a 0 hora, 0 hora inteira e 0 minuto, como na metodologia vigente
4. O Water_Balance_Service NÃO DEVE usar a Sprinkler_Rate no cálculo do tempo de uma Pivot_Area, e a Sprinkler_Rate DEVE continuar obrigatória e validada como hoje no Management_Plan, sem alteração de contrato
5. O Water_Balance_Service DEVE manter a invariante `horas inteiras × 60 + minutos` igual ao Operating_Time em horas × 60 arredondado ao minuto inteiro mais próximo

### Requirement 6: Persistência dos novos campos

**User Story:** Como auditor do manejo, quero que a configuração do pivô usada em cada dia fique gravada no balanço, para que o histórico não mude se a tabela for alterada no futuro.

#### Acceptance Criteria

1. QUANDO o Water_Balance_Service gravar um Daily_Water_Balance com resultado do pivô, O Water_Balance_Service DEVE persistir, na mesma operação atômica do balanço, o Pivot_Timing_Status, a Pivot_Speed_Percent, a Pivot_Depth e o Pivot_Lap_Time
2. O Water_Balance_Module DEVE adicionar os campos por uma migração Flyway nova (V10), aditiva, com colunas anuláveis e sem alterar nem renomear colunas existentes, sem backfill e sem recriar balanços já gravados `[PADRÃO ADOTADO, PENDENTE: PV-05]`
3. O Water_Balance_Module DEVE garantir, por restrição de banco, que as quatro colunas do pivô sejam todas nulas quando o resultado do pivô for ausente e todas preenchidas quando o Pivot_Timing_Status for `CONFIGURATION_FOUND` ou `REIRRIGATION_REQUIRED`, e que o Pivot_Timing_Status aceite somente esses dois valores
4. O Water_Balance_Module DEVE garantir, por restrição de banco, que, quando o Pivot_Timing_Status for `REIRRIGATION_REQUIRED`, a Pivot_Speed_Percent seja 10, a Pivot_Depth seja 22,0 e o Pivot_Lap_Time seja 74,40
5. O Water_Balance_Module DEVE manter a imutabilidade do Daily_Water_Balance: nenhuma coluna do pivô pode ser alterada por `UPDATE` depois da gravação
6. PARA TODO Pivot_Timing_Result gravado, a leitura do Daily_Water_Balance DEVE devolver valores iguais, sem perda de precisão, aos gravados (propriedade de ida e volta da persistência)
7. O Water_Balance_Module DEVE persistir os valores da configuração aplicada, e não uma referência à linha da tabela, de modo que uma alteração futura da Pivot_Depth_Table não altere balanços já gravados

### Requirement 7: Exposição na API e na documentação OpenAPI

**User Story:** Como cliente da API, quero receber a velocidade, o tempo de uma volta e o aviso de nova irrigação junto do balanço recomendado, para programar o pivô sem consultar a tabela.

#### Acceptance Criteria

1. `[PADRÃO ADOTADO, PENDENTE: PV-05]` QUANDO a API devolver um Daily_Water_Balance, O Water_Balance_Module DEVE incluir no grupo `results` o objeto `pivotTiming` com os campos `status`, `speedPercent`, `depthMm` e `lapTimeHours`
2. QUANDO o resultado do pivô for ausente (dia não recomendado, Area que não é Pivot_Area ou balanço anterior a esta funcionalidade), O Water_Balance_Module DEVE devolver `pivotTiming` nulo
3. QUANDO o `status` for `REIRRIGATION_REQUIRED`, O Water_Balance_Module DEVE devolver `speedPercent` 10, `depthMm` 22,0 e `lapTimeHours` 74,40, e `operatingTime` igual a 74,40 horas
4. O Water_Balance_Module DEVE devolver `speedPercent`, `depthMm` e `lapTimeHours` com os valores exatos da Pivot_Configuration, sem arredondamento de apresentação adicional
5. O Water_Balance_Module DEVE aplicar a mesma exposição às respostas de cálculo (HTTP 201), de consulta de um dia, de listagem e de reprocessamento
6. O Water_Balance_Module DEVE documentar `pivotTiming`, cada campo, seus valores possíveis (`CONFIGURATION_FOUND` e `REIRRIGATION_REQUIRED`) e as condições de nulidade no OpenAPI, em pt-br, no estilo das descrições existentes de `DailyWaterBalanceResponse`
7. O Water_Balance_Module DEVE descrever no OpenAPI que `REIRRIGATION_REQUIRED` significa que o pivô não consegue aplicar a lâmina necessária em uma única volta, que a lâmina máxima de 22,0 mm por volta é aplicada e que é necessário irrigar novamente
8. O Water_Balance_Module NÃO DEVE remover nem renomear nenhum campo existente das respostas e NÃO DEVE alterar as requisições, de modo que clientes atuais continuem funcionando
9. O Water_Balance_Module DEVE manter a terminologia IM, DH e LA e usar identificadores de código em inglês para os campos novos

### Requirement 8: Compatibilidade, versão da metodologia e reprocessamento

**User Story:** Como mantenedor do sistema, quero que balanços já gravados continuem legíveis e que o reprocessamento aplique a nova regra de tempo, para ter histórico confiável e migração controlada.

#### Acceptance Criteria

1. O Water_Balance_Module DEVE ler balanços gravados com Methodology_Version "1.0", "2.0" e "3.0" sem erro, devolvendo `pivotTiming` nulo e o Operating_Time exatamente como gravado
2. O Water_Balance_Module NÃO DEVE recalcular automaticamente nenhum balanço histórico ao ser implantado
3. QUANDO o Reprocessamento incluir dias de uma Pivot_Area, O Water_Balance_Service DEVE gerar a nova revisão com o resultado do pivô e o Operating_Time conforme os Requisitos 4 e 5, preservando a revisão anterior como não corrente
4. QUANDO o Reprocessamento incluir dias de uma Area que não é Pivot_Area, O Water_Balance_Service DEVE gerar a nova revisão com Operating_Time `DH ÷ Sprinkler_Rate` e resultado do pivô ausente
5. O Water_Balance_Service DEVE preservar a regra existente de imutabilidade do LA no Reprocessamento (LA gravado pela metodologia 3.0 ou posterior é copiado, e não recalculado), inclusive quando a Methodology_Version das novas revisões for maior que a das revisões substituídas
6. `[PADRÃO ADOTADO, PENDENTE: PV-06]` O Water_Balance_Service DEVE gravar nas novas revisões a Methodology_Version "4.0", mantendo `WATER_BALANCE_AFD` como identificador, para distinguir balanços que usam o tempo por tabela de pivô
7. O Water_Balance_Service DEVE tratar como "LA já gravado" toda Methodology_Version numérica maior ou igual a 3, de modo que a versão "4.0" mantenha a regra do critério 5
8. `[PADRÃO ADOTADO, PENDENTE: PV-09]` QUANDO o `irrigationSystemType` da Area for alterado, O Water_Balance_Module DEVE manter os balanços já gravados como estão e aplicar o novo tipo somente a cálculos e reprocessamentos posteriores
9. O Water_Balance_Module DEVE manter o Calculation_Engine e a entidade `Recommendation` do motor registrado sem alteração (ADR-006)

### Requirement 9: Qualidade, testes e preservação

**User Story:** Como mantenedor do sistema, quero testes que comprovem a seleção, a persistência e a preservação das fórmulas, para evitar regressões no balanço hídrico.

#### Acceptance Criteria

1. O Pivot_Timing_Calculator DEVE ter testes baseados em propriedades (jqwik) para as propriedades dos critérios 7 a 10 do Requisito 2 e dos critérios 3.6, 3.7 e 4.5, com `BigDecimal` gerado com até 4 casas decimais
2. O Pivot_Timing_Calculator DEVE ter testes de exemplo para cada uma das 19 linhas da tabela, nas fronteiras de arredondamento (Rounded_DH igual à Pivot_Depth, DH imediatamente abaixo e imediatamente acima da fronteira de arredondamento, por exemplo 2,2499, 2,25, 2,2501), para DH igual a 2,0, 2,2, 22,0, 22,04, 22,05 e 22,5 e para DH muito acima da tabela (por exemplo 100,0)
3. O Pivot_Timing_Calculator DEVE ter teste de exemplo que comprove que a Comparison_Rounding usa `HALF_UP` sobre o valor exato do DH, sem arredondamento em duas etapas
4. O Water_Balance_Module DEVE ter teste de integração (Testcontainers, PostgreSQL) para a migração V10 aplicada sobre balanços das versões "1.0", "2.0" e "3.0", a leitura desses balanços com `pivotTiming` nulo, as restrições dos Requisitos 6.3 e 6.4 (incluindo o status inválido e `REIRRIGATION_REQUIRED` com valores diferentes da Max_Pivot_Configuration) e o bloqueio de `UPDATE` do Requisito 6.5
5. O Water_Balance_Module DEVE ter teste de integração de API para cálculo e reprocessamento em Pivot_Area e em Area sem pivô, cobrindo `CONFIGURATION_FOUND`, `REIRRIGATION_REQUIRED` (com `operatingTime` de 74,40 horas e `pivotTiming` com 10%, 22,0 e 74,40) e dia não recomendado
6. Os testes de preservação existentes do balanço hídrico DEVEM continuar passando sem alteração dos valores esperados. Só podem mudar nomes, rotas e rótulos
7. O Water_Balance_Module DEVE ter teste ArchUnit que garanta que o Pivot_Timing_Calculator não depende de Spring, JPA nem de infraestrutura
8. O build completo (`clean test integrationTest jacocoTestCoverageVerification`) DEVE passar com a cobertura de linha da tarefa `test` maior ou igual a 80%

## Itens em Aberto e Premissas

Os itens PV-01, PV-02, PV-03, PV-04, PV-07 e PV-08 estão **resolvidos por decisão do usuário**. Os demais continuam pendentes de confirmação, com o padrão adotado indicado.

| ID | Tema | Situação | Decisão ou padrão adotado | Requisitos afetados |
|---|---|---|---|---|
| PV-01 | A tabela é fixa ou configurável por área ou pivô? | **Resolvido (decisão do usuário)** | Tabela fixa e global no domínio, isolada em uma única classe. Alternativas descartadas: tabela por Area cadastrada via API e tabela fixa com sobrescrita por área. A isolação facilita a evolução futura. | 1 |
| PV-02 | O que fazer quando o DH excede a maior lâmina (22,0 mm por volta)? | **Resolvido (decisão do usuário, alterada em relação ao padrão anterior)** | Aplicar a Max_Pivot_Configuration (10%, 22,0 mm por volta, 74,40 h) e informar o status `REIRRIGATION_REQUIRED`, que indica a necessidade de irrigar novamente, porque o pivô não aplica a lâmina em uma única volta. Substitui o status `DEFICIT_EXCEEDS_TABLE` e o retorno com valores nulos. O déficit remanescente não é tratado como múltiplas voltas nem como extrapolação. A recomendação e o DH não mudam, e o dia seguinte continua dependendo do AFDf do dia. Com TR de 8 a 10, todo dia recomendado de Pivot_Area terá esse status. | 3, 5, 6, 7 |
| PV-03 | Quando a seleção do pivô se aplica? | **Resolvido (decisão do usuário)** | Só quando `Area.irrigationSystemType` é `CENTER_PIVOT`. Demais áreas mantêm `DH ÷ Sprinkler_Rate`. | 4, 5, 8 |
| PV-04 | Arredondamento e comparação do DH com a lâmina. | **Resolvido (decisão do usuário, alterada em relação ao padrão anterior)** | DH e lâminas da tabela são comparados ambos arredondados a 1 casa decimal, com a regra "maior ou igual" inclusiva. **Premissa de modo de arredondamento:** `RoundingMode.HALF_UP` sobre o valor exato do DH, em uma única etapa (sugestão adotada, a confirmar). As lâminas da tabela já têm 1 casa, então o arredondamento só altera o DH. O DH persistido e exposto não muda. **Risco conhecido:** o DH arredondado a 1 casa pode ficar abaixo do DH real em até 0,049... mm (por exemplo, DH 2,24 seleciona a linha de 2,2 mm por volta, que aplica 0,04 mm a menos que o déficit), e o DH exibido com 2 casas pode divergir do critério de seleção. Do mesmo modo, DH de 22,04 seleciona `CONFIGURATION_FOUND` com 22,0 mm por volta, e o status `REIRRIGATION_REQUIRED` só ocorre a partir de DH 22,05. | 2, 3, 4, 9 |
| PV-05 | Representação, nomes e tipos dos novos campos. | Pendente | Padrão: colunas aditivas anuláveis (`pivot_timing_status`, `pivot_speed_percent`, `pivot_depth_mm`, `pivot_lap_time_hours`) e objeto `pivotTiming` em `results`, no padrão da V9 (`applied_depth`). Alternativas: JSONB; substituir `operatingTime`. Nomes e tipos finais serão fechados no design. | 6, 7 |
| PV-06 | Versão da metodologia. | Pendente | Padrão: subir para "4.0", porque as fórmulas não mudam, mas o resultado de tempo muda e é preciso distinguir os balanços com tempo por pivô. Alternativas: manter "3.0" ou criar novo identificador. A regra "LA já gravado" usa versão maior ou igual a 3 e continua válida. Atenção: o pedido e o handoff citam "2.0", e o código está em "3.0". | 8 |
| PV-07 | `operatingTime` e `Sprinkler_Rate` em Pivot_Area. | **Resolvido (decisão do usuário, alterada em relação ao padrão anterior)** | `operatingTime` recebe o Pivot_Lap_Time da configuração aplicada. Em `REIRRIGATION_REQUIRED`, recebe 74,40 h (lâmina máxima), e não zero. Dia não recomendado mantém zero. `Sprinkler_Rate` segue obrigatória e sem uso em Pivot_Area. Tornar `Sprinkler_Rate` opcional em plano de pivô pode ser tratado em spec futura. | 5, 7 |
| PV-08 | LA no pivô. | **Resolvido (decisão do usuário)** | LA continua `IM + DH`. Usar a Pivot_Depth na LA alteraria o AFDf do dia seguinte e, portanto, a metodologia. Diferença conhecida: o pivô aplica pelo menos o DH (exceto no caso `REIRRIGATION_REQUIRED` e na diferença de arredondamento do PV-04), e o excesso ou a falta não entram no balanço. | 4 |
| PV-09 | Mudança do tipo de sistema da área e reprocessamento. | Pendente | Padrão: balanços gravados ficam como estão e o novo tipo vale para cálculos futuros. Alternativa: reprocessar automaticamente. | 8 |
| PV-10 | Endpoint para consultar a tabela do pivô. | Pendente | Padrão: fora de escopo. Alternativa: `GET` somente leitura. A tabela fica documentada nesta spec e no OpenAPI. | 7 |
| PV-11 | Significado dos valores da tabela. | Pendente | Confirmar que a lâmina é bruta (sem eficiência de aplicação), que a velocidade é o percentímetro do pivô e que o tempo é de uma volta completa. Premissa: valores usados como fornecidos, sem conversão. Casas decimais: velocidade inteira, lâmina com 1 casa e tempo com 2 casas. | 1, 2 |

## Fora de Escopo

- Cadastro ou edição da Pivot_Depth_Table pela API, e tabelas diferentes por pivô (PV-01).
- Cálculo de múltiplas voltas, cálculo do déficit remanescente, interpolação entre linhas ou extrapolação da tabela (PV-02).
- Alteração de qualquer fórmula de ETc, CAD, AFDi, AFDf, DH, LA ou da regra de recomendação.
- Recálculo automático de balanços históricos.
- Alteração do motor de cálculo registrado (`CalculationEngine`) e da entidade `Recommendation`.
- Uso da eficiência de irrigação ou da vazão do sistema da Area.
