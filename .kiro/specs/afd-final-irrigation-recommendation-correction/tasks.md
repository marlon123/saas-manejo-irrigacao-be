# Tasks: Correção do AFDf e da recomendação

## Fase 0 — Confirmações (concluída)

- [x] 0.1 T → TR: `minIrrigationIntervalDays`, 1–10, dias de calendário.
- [x] 0.2 Primeiro dia do turno = `cycleDay = 1`.
- [x] 0.3 F é decimal; `Op2 = CAD × F` sem divisão por 100.
- [x] 0.4 Lâmina recomendada é o DH (terminologia; sem campo novo).
- [x] 0.5 LA = IM + DH se recomendado; Op3 usa LA persistido do dia anterior, 0 no cycleDay = 1.
- [x] 0.6 IM sai de Op1, existe só via LA.
- [x] 0.7 Bloqueio do primeiro dia removido; recomendação usa só TR e DH.
- [x] 0.8 LA persistido é imutável no reprocessamento; coluna aditiva aprovada.

## Fase 1 — Diagnóstico executável

- [ ] 1.1 Mapear usos de AFDf, DH, recommended, CycleContext, daysSinceReference e IM no balanço.
- [ ] 1.2 Classificar testes que assumem AFDf antigo, bloqueio do primeiro dia e daysSinceReference.
- [ ] 1.3 Criar tabela numérica com unidades e fronteiras (Op1/Op2/Op3, DH 2/5/3×TR).
- [ ] 1.4 Registrar incompatibilidades antes de editar código.

## Fase 2 — BE-02

- [ ] 2.1 Implementar Op1, Op2 e Op3 com BigDecimal, sem arredondamento (LA anterior = 0 em cycleDay = 1).
- [ ] 2.2 Implementar AFDf do primeiro dia e dos demais conforme requisitos.
- [ ] 2.3 Calcular e expor `LA = IM + DH` quando recomendado; senão 0.
- [ ] 2.4 Remover IM do caminho direto de AFDf; IM só via LA.
- [ ] 2.5 Preservar a fórmula vigente de DH e adicionar teste explícito.

## Fase 3 — BE-03

- [ ] 3.1 Implementar as três condições com >= inclusivos, sem bloqueio de primeiro dia.
- [ ] 3.2 Usar DH como lâmina recomendada e preservar Operating_Time = DH ÷ Sprinkler_Rate.
- [ ] 3.3 Motivo nulo na ausência; enum NoRecommendationReason intacto no contrato, sem atribuição.

## Fase 4 — Contexto e persistência

- [ ] 4.1 Remover `daysSinceReference` de CycleContext e a referência de intervalo do serviço.
- [ ] 4.2 Adicionar coluna `applied_depth` (LA) em daily_water_balance (migração aditiva); nulo legido como 0.
- [ ] 4.3 Mapear LA no domínio, entidade, mapper e DTO de leitura.
- [ ] 4.4 Serviço carrega LA do dia anterior persistido e grava LA do dia corrente; reprocessamento
      não altera LA persistido.

## Fase 5 — Testes

- [ ] 5.1 Testar Op1, Op2, Op3, LA e limites de igualdade.
- [ ] 5.2 Testar primeiro dia (com recomendação TR=1, DH≥2), subsequentes, troca de plano (LA zerado).
- [ ] 5.3 Testar DH = 2, DH = 5, DH = 3×TR, abaixo/acima, TR = 1, TR = 2, TR > 2, faixa 1–10.
- [ ] 5.4 Testar IM = 0, LA = 0, negativos, zero, decimais e continuidade AFDi←AFDf.
- [ ] 5.5 Testar reprocessamento com LA imutável e leitura da coluna nova.
- [ ] 5.6 Atualizar contratos somente por efeito observável (LA aditivo, daysSinceReference interno).

## Fase 6 — Verificação

- [ ] 6.1 Executar suíte unitária e de propriedades relevante.
- [ ] 6.2 Executar integração com o banco (docker compose) e registrar resultado.
- [ ] 6.3 Verificar escopo: única migração é a coluna LA; sem commit.
- [ ] 6.4 Registrar decisões, testes e pendências nesta spec.
