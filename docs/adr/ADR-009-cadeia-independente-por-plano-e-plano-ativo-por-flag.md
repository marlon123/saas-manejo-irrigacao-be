# ADR-009: Cadeia independente por plano de manejo e plano ativo definido por flag

- **Status:** Aceito
- **Data:** 24/12/2026

## Contexto

Até a metodologia "4.0", a AFD inicial só era CAD × F no primeiro dia do **primeiro** plano da área. Nos demais dias, inclusive no primeiro dia de um plano novo, a AFDi era a AFDf do dia anterior, e o cálculo exigia balanços sem lacuna desde o início do primeiro plano da área. Num teste manual pelo frontend, o usuário criou um plano novo e o sistema pediu as datas do plano anterior. O handoff do projeto descrevia a regra como "reinicia na troca de plano", mas isso só valia para o `cycleDay` e o LA do dia anterior.

O plano ativo também era implícito: era o plano com `end_date` nula, havia um índice único parcial sobre essa condição e os períodos de planos da mesma área não podiam se sobrepor. O usuário pediu que só uma flag defina se o plano está ativo e que a data final seja obrigatória. A spec é `water-balance-plan-chain-independence`.

## Decisão

- **Cada plano é uma cadeia independente (metodologia "5.0").** No primeiro dia de qualquer plano (`data = startDate`), AFDi = CAD × F do plano, e nenhum balanço anterior é lido. Nos demais dias, AFDi é a AFDf corrente do dia anterior do **mesmo plano**. Nenhuma fórmula do `WaterBalanceCalculator` muda. Muda a origem da AFDi no primeiro dia de cada plano, e com ela os resultados, o que justifica a versão nova. A entrada `firstDayOfFirstPlan` virou `firstDayOfPlan`. A coluna `first_day_of_first_plan` mantém o nome e passa a guardar o primeiro dia de qualquer plano.
- **Lacunas só dentro do plano.** O cálculo exige balanço corrente do próprio plano (`plan_id`) em todos os dias, do início do plano até o dia anterior (`firstMissingDateForPlan`). Um balanço de outro plano no dia anterior conta como lacuna, para as cadeias de planos sobrepostos não se misturarem. A mensagem do 422 cita o plano e o início dele.
- **Sem bloqueio no primeiro dia.** A recomendação continua a da metodologia "3.0", que usa só TR e DH. O requisito que previa bloquear o primeiro dia do primeiro plano foi removido, porque esse bloqueio já não existia no código.
- **Plano ativo por flag.** O plano ganha `active`, obrigatório no POST e no PUT, sem valor padrão. Só a flag define se o plano está ativo: um plano ativo pode ter `endDate` no passado, e um inativo pode cobrir a data de hoje. `endDate` passa a ser obrigatória, e a validação do período é só `endDate >= startDate`. Períodos de planos da mesma área podem se sobrepor.
- **Um plano ativo por área, recusando a ativação.** Criar ou atualizar um plano com `active = true` quando outro da área já está ativo dá 422, e o outro plano não é desativado automaticamente. A garantia é dupla: validação na aplicação e índice único parcial `uq_management_plan_one_active_per_area ON management_plans (area_id) WHERE active`. Uma violação do índice numa corrida entre requisições é traduzida para o mesmo 422.
- **Cálculo pelo plano ativo.** O cálculo usa o plano ativo da área, e a data precisa estar entre `startDate` e `endDate` dele. Sem plano ativo, ou com a data fora do período, a resposta é 422. Planos inativos são ignorados. O 400 "data anterior ao início do primeiro plano" deixou de existir.
- **Reprocessamento pelo plano gravado.** O reprocessamento usa o plano gravado em cada balanço (`plan_id`), mesmo inativo, para o histórico continuar reprocessável. A cadeia também é por plano: o primeiro dia do plano parte de CAD × F, e um dia anterior de outro plano é recusado com 422. As demais regras continuam: tudo-ou-nada, revisão n+1 e preservação do LA já gravado.
- **Migração V12.** Cria `active` (sem `DEFAULT` depois da migração). Preenche `end_date` dos planos em aberto com o último dia com balanço corrente do plano ou, sem balanço, com a data de início. Torna `end_date` `NOT NULL` e troca o CHECK das datas e o índice parcial. **Todos os planos ficam inativos**, e o usuário ativa o plano desejado por PUT. Nenhum balanço é alterado e não há backfill da versão. Rollback manual no README.

## Alternativas consideradas

- **Continuar a cadeia entre planos (herdar AFDf, `cycleDay` e referência).** Rejeitada pelo usuário: o plano novo não deve ter vínculo com o anterior.
- **Desativar automaticamente o plano ativo ao ativar outro.** Rejeitada pelo usuário: a API recusa enquanto houver outro ativo, para a troca ser explícita.
- **Escolher o plano pela data, entre todos os planos.** Rejeitada: com períodos sobrepostos, a escolha ficaria ambígua. O usuário definiu que só o plano ativo conta.
- **Reprocessar pelo plano ativo.** Rejeitada: os balanços de planos inativos deixariam de ser reprocessáveis.
- **Marcar como ativo, na migração, o plano em aberto.** Rejeitada pelo usuário: todos os planos ficam inativos e a ativação é manual.
- **`endDate` em aberto (nula) como "sem fim".** Rejeitada pelo usuário: a data final é obrigatória.

## Consequências

- Criar um plano novo não exige mais calcular os dias entre o plano anterior e o novo.
- Os balanços gravados até a "4.0" continuam com os valores originais. Reprocessá-los aplica a regra nova, e o primeiro dia de cada plano posterior passa a partir de CAD × F.
- **Mudança de contrato:** POST e PUT do plano exigem `endDate` e `active`, e a resposta inclui `active`. O cálculo pode responder 422 em datas que antes eram aceitas: área sem plano ativo, ou data fora do período do plano ativo.
- Logo depois da V12, nenhuma área tem plano ativo, e o cálculo responde 422 até alguém ativar um plano.

## Adendo (25/12/2026): taxa do aspersor opcional no pivô central

- A taxa do aspersor passa a ser obrigatória só em plano `SPRINKLER`, no POST e no PUT. No `CENTER_PIVOT` ela é opcional, porque o tempo vem da tabela do pivô (ADR-008). Se informada, é aceita e gravada só como informação. Com sistema ausente ou inválido, a taxa continua exigida.
- Sem taxa, o calculador deixa o tempo em zero, e o serviço o substitui pelo tempo de volta. O balanço grava a taxa nula. Nenhum resultado muda, e a versão continua "5.0".
- A V13 torna anuláveis as colunas `sprinkler_rate_mm_h` do plano e do balanço, com CHECKs que só aceitam nulo no pivô.
- Alternativa rejeitada: recusar a taxa no pivô com 400. Ela quebraria clientes que já enviam o campo.
