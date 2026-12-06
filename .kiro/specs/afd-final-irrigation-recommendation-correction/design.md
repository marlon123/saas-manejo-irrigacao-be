# Design: Correção do AFDf e da recomendação

## Objetivo e limites

Alterar o calculador puro, a política de recomendação e a persistência aditiva de `LA`. Estão fora do
escopo renomeações, endpoints novos, metodologia, frontend e recálculo de históricos. A coluna `LA`
em `daily_water_balance` é a única mudança de esquema, aditiva.

## Decisões confirmadas (Fase 0 — resolvida)

- `Op2 = CAD × F` com F decimal; sem divisão por 100.
- IM sai de Op1 e existe exclusivamente via LA.
- `LA(dia) = IM + DH` se houver recomendação no dia; senão 0. Recomendação implica aplicação.
- `Op3 = Op1 + LA(dia anterior)`, lido do valor persistido; `LA anterior = 0` no `cycleDay = 1` de
  qualquer plano (o LA do último dia do plano anterior não é considerado).
- "Primeiro dia do turno" é `cycleDay = 1`.
- Recomendação usa apenas TR e DH; bloqueio do primeiro dia removido; `daysSinceReference` e a
  referência de intervalo removidos.
- LA de um dia usa o DH gravado naquele dia e é imutável no reprocessamento: o fato da irrigação não
  é retroativamente desfeito.
- Lâmina recomendada é terminologia do DH; sem campo novo além do LA.

## Sequência proposta

```text
ETc = KC × ETP                         // preservado
CAD = 0,01 × (CC − PMP) × D × Z         // preservado
AFDi = CAD × F no primeiro dia do primeiro plano,
       senão AFDf do dia anterior        // preservado

LA_anterior = LA persistido do dia anterior no mesmo plano; 0 se cycleDay = 1
Op1 = (AFDi + P) − ETP
Op2 = CAD × F
Op3 = Op1 + LA_anterior

se cycleDay = 1: AFDf = AFDi se Op1 > AFDi; senão Op1
senão:           AFDf = Op2 se Op3 > Op2; senão Op3

DH = AFDi − AFDf no cycleDay = 1; (CAD × F) − AFDf nos demais  // preservado

recomendado = (TR = 1 e DH >= 2) ou (TR = 2 e DH >= 5) ou DH >= 3 × TR
LA = IM + DH se recomendado; senão 0
Operating_Time = DH ÷ Sprinkler_Rate se recomendado; senão zero  // preservado
```

Ordem de gravação no dia: calcular balanço, decidir recomendação, derivar LA e persistir LA junto ao
balanço, de modo que o dia seguinte leia o LA persistido.

## Estrutura de código

- `WaterBalanceInputs` ganha o LA do dia anterior — nome sugerido: `previousDayAppliedDepth`
  (mm, BigDecimal, 0 quando `cycleDay = 1`) — e deixa de usar IM direto em AFDf.
- `CycleContext` perde `daysSinceReference` (e a invariante associada); fica com `cycleDay` e TR.
- `WaterBalanceService` deixa de derivar/consultar a referência de intervalo; passa a carregar o LA
  do dia anterior persistido e a gravar o LA do dia corrente.
- `WaterBalanceResult` expõe LA do dia para persistência e snapshot.
- `DailyWaterBalance` (domínio), `DailyWaterBalanceEntity`, mapper e `DailyWaterBalanceResponse`
  ganham o campo `appliedDepth` (LA); migração aditiva `ADD COLUMN`.
- `NoRecommendationReason` permanece no contrato, mas nenhum valor é atribuído na nova regra.

## Tipos, unidades e efeitos

`BigDecimal` exato, sem arredondamento em Op1/Op2/Op3, AFDf, DH e LA. Tempo operacional continua com
escala 10 e `HALF_EVEN`. Apresentação nas camadas atuais. Sem recálculo por leitura: LA persistido é
fonte da verdade para o dia seguinte.

## Testes

- Op1/Op2/Op3 com igualdades e fronteiras; LA = 0, LA = IM + DH, LA anterior = 0 no cycleDay = 1.
- Preservação de DH (fórmula por cycleDay, sinais, escala) e ausência de arredondamento.
- Cada condição de recomendação, combinações, nenhuma condição, DH = 2/5/3×TR e vizinhos, TR 1–10.
- Primeiro dia com recomendação válida (TR = 1, DH ≥ 2) confirma ausência de bloqueio.
- Troca de plano (LA anterior zerado), continuidade AFDi←AFDf, reprocessamento com LA imutável e
  persistência/leitura da coluna nova.

## Riscos

- LA gravado por versão antiga da metodologia (coluna nula): tratar como 0 na leitura, sem
  recalcular.
- A imutabilidade do LA no reprocessamento pode gerar DH recalculado divergente do LA persistido; é
  decisão de negócio registrada, documentar no snapshot.
