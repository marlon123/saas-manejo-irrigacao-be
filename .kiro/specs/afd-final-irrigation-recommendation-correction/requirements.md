# Spec: Correção do AFDf e da recomendação

## Contexto e escopo

Esta spec trata conjuntamente BE-02 e BE-03. A implementação atual usa `WaterBalanceCalculator`,
`WaterBalanceInputs`, `CycleContext`, `WaterBalanceResult`, `BigDecimal` e `WaterBalanceService`.

- BE-02 altera o cálculo de `AFDf` e introduz a Lâmina Aplicada (`LA`).
- A fórmula e a semântica atuais de `DH` (Déficit Hídrico) permanecem inalteradas.
- Não criar endpoint, renomeação ou regra nova de ausência de recomendação.
- Não recalcular automaticamente balanços históricos; o fato de a cultura ter sido irrigada é imutável.
- Única exceção à política de "sem migração": uma coluna aditiva para persistir `LA` por dia.

## Glossário

`AFDi` é a Água Facilmente Disponível inicial; `AFDf`, a final; `P`, a precipitação; `ETP`, a
evapotranspiração potencial; `IM`, a irrigação manual (`manualIrrigation`), em mm; `CAD`, a Capacidade
de Água Disponível; `F`, o fator de disponibilidade, **decimal** (fração 0–1, nunca percentual);
`DH`, o Déficit Hídrico calculado, nunca uma entrada; `TR`, o turno de rega configurado no plano
(`minIrrigationIntervalDays`, faixa 1–10, em dias de calendário); `LA`, a Lâmina Aplicada do dia.
"Primeiro dia do turno" é `cycleDay = 1` de qualquer plano.

## Requirements

### Requisito 1: Operações

1. O calculador DEVE calcular `Op1 = (AFDi + P) − ETP`. A IM não entra em Op1.
2. O calculador DEVE calcular `Op2 = CAD × F`. F é decimal; não dividir por 100.
3. O calculador DEVE calcular `Op3 = Op1 + LA(dia anterior)`, onde `LA(dia anterior)` é o valor
   persistido do dia imediatamente anterior no mesmo plano; no `cycleDay = 1` de qualquer plano,
   `LA anterior = 0` (não existe dia anterior no plano).
4. As operações DEVEM usar `BigDecimal`, sem arredondamento intermediário, truncamento ou conversão
   binária, e permanecer em mm.

### Requisito 2: Primeiro dia do turno (`cycleDay = 1`)

1. Comparar `Op1` com `AFDi`.
2. Se `Op1 > AFDi`, retornar `AFDf = AFDi`; caso contrário, retornar `AFDf = Op1`.
3. A igualdade `Op1 = AFDi` resulta em `AFDf = Op1`.

### Requisito 3: Demais dias do turno

1. Comparar `Op3` com `Op2`.
2. Se `Op3 > Op2`, retornar `AFDf = Op2`; caso contrário, retornar `AFDf = Op3`.
3. A igualdade `Op3 = Op2` resulta em `AFDf = Op3`.
4. A regra vale para valores negativos, zero e decimais válidos.

### Requisito 4: Lâmina Aplicada (LA)

1. `LA(dia) = IM + DH` quando houver recomendação de irrigação nesse dia; `LA(dia) = 0` quando não
   houver. A recomendação implica aplicação: o DH recomendado é tratado como irrigado.
2. `LA` DEVE ser persistido por dia em coluna aditiva nova de `daily_water_balance`, sem alterar
   colunas existentes.
3. Ao calcular o dia seguinte, o `Op3` DEVE ler o `LA` persistido do dia anterior; no
   reprocessamento, o `LA` de um dia NÃO é recalculado nem atualizado, mesmo que o DH que o originou
   seja recalculado: o fato de a cultura ter sido irrigada é imutável.
4. `LA` sai no snapshot/DTO de leitura do balanço, além do AFDi, AFDf, DH e IM já registrados.

### Requisito 5: Preservação de DH

1. Preservar exatamente a fórmula vigente de `DH`: `AFDi − AFDf` no `cycleDay = 1`;
   `(CAD × F) − AFDf` a partir do `cycleDay = 2`, com sinais e ausência de arredondamento.
2. BE-02 NÃO DEVE substituir DH por `AFDi − AFDf`, `Op2 − AFDf` ou expressão nova.
3. DH continua calculado pelo backend e nunca recebido do cliente.
4. Testes DEVEM comprovar a preservação da fórmula e da escala numérica vigente.

### Requisito 6: Recomendação

1. Recomendar somente quando pelo menos uma condição for verdadeira: `(TR = 1 e DH >= 2)`;
   `(TR = 2 e DH >= 5)`; ou `DH >= (3 × TR)`.
2. Os operadores `>=` são inclusivos. Para TR = 2, o limiar é 5 (mais brando que 3 × TR = 6); a
   segunda condição prevalece sobre a terceira nesse TR.
3. Não existe mais bloqueio do primeiro dia do primeiro plano: um `cycleDay = 1` com TR = 1 e
   `DH >= 2` recomenda.
4. Não alterar DH para satisfazer os limiares.
5. Quando recomendada, a lâmina aplicada recomendada é o próprio DH (terminologia; não existe
   campo separado), e o tempo de operação continua `DH ÷ Sprinkler_Rate` na escala atual.

### Requisito 7: Ausência de recomendação

1. Quando nenhuma condição for satisfeita, `recommended = false` com motivo nulo: não existe
   enumeração para "abaixo do limiar".
2. `NoRecommendationReason.FIRST_DAY_OF_FIRST_CYCLE` e `MIN_IRRIGATION_INTERVAL_NOT_REACHED` deixam
   de ser atribuídos; a enumeração permanece no contrato por compatibilidade, sem novos valores.
3. Sem recomendação, o tempo de operação permanece zero e `LA = 0` (Requisito 4.1).

### Requisito 8: Intervalo e contexto

1. `TR` é `ManagementPlan.minIrrigationIntervalDays`, faixa 1–10, em dias de calendário.
2. `CycleContext.daysSinceReference` e o mecanismo de referência de intervalo são removidos: a
   recomendação usa apenas TR e DH. A troca de plano preserva o TR do plano vigente.
3. A remoção não pode alterar histórico já gravado: `daysSinceReference` não é persistido.

### Requisito 9: Fronteiras, tipos e unidades

1. Testar igualdade em `Op1 = AFDi`, `Op3 = Op2`, `DH = 2`, `DH = 5` e `DH = 3 × TR`, além de
   valores imediatamente abaixo/acima.
2. Testar TR = 1, TR = 2, TR > 2 e a faixa válida (1–10); TR fora da faixa é rejeitado pelo domínio.
3. Testar primeiro dia, subsequente, troca de plano, P = 0, IM = 0, LA = 0, negativos, zero e
   decimais.
4. Verificar mm nas entradas/saídas; F é decimal e multiplica CAD diretamente.

### Requisito 10: Reprocessamento e contratos

1. Cálculos e reprocessamentos devem usar estas regras deterministicamente e em ordem cronológica.
2. Balanços gravados continuam sendo lidos como persistidos, sem recálculo automático; `LA`
   persistido é imutável no reprocessamento (Requisito 4.3).
3. APIs, DTOs e metodologia permanecem inalterados, exceto a exposição aditiva de `LA` e a remoção
   interna de `daysSinceReference`; nomes IM/DH permanecem.
