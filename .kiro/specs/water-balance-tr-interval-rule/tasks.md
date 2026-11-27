# Implementation Plan

## Regras de execução (valem para todas as fases)

- Cada tarefa de nível 1 ou 2 abaixo é uma fase. Ao fim de cada fase, execute o **portão de fase**: compilar, rodar os testes, conferir os números nos relatórios, informar o que foi feito, as decisões e as pendências, e **aguardar a aprovação do usuário** antes de iniciar a fase seguinte.
- **Comando de build** (PowerShell, na raiz `C:\dev\saas-manejo-irrigacao`):
  ```powershell
  $env:JAVA_HOME = "C:\Program Files\Java\jdk-21.0.13.0.3"; $env:GRADLE_EXIT_CONSOLE = "1"; .\gradlew.bat clean test integrationTest jacocoTestCoverageVerification --no-daemon --console=plain
  ```
  Fases sem alteração de persistência ou de API podem rodar só `clean test jacocoTestCoverageVerification`. Fases que tocam migração, persistência ou API **exigem** `integrationTest`, com o Docker Desktop aberto (`docker version` deve mostrar a linha do servidor).
- **Conferência dos números** (não basta `BUILD SUCCESSFUL`): ler `build/test-results/test` e `build/test-results/integrationTest` (total, falhas, erros e pulados) e o relatório do JaCoCo (cobertura de linha da tarefa `test`, meta de 80%). Informar os números ao usuário. Linha de base antes desta spec: 219 testes unitários e 41 de integração, cobertura de 88,7%.
- **Não marcar fase como concluída** sem build e testes verificados de fato.
- **Não inventar fórmulas agronômicas.** Todas as regras vêm do `bugfix.md`, do anexo e do `design.md` desta spec. A `FakeCalculationMethod` não é metodologia.
- Documentação nova em pt-br; identificadores de código em inglês. Trabalhar só em `C:\dev\saas-manejo-irrigacao`.
- Se um teste falhar fora do esperado, parar e reportar. Não ajustar o teste para passar.
- **Fases acopladas por compilação** podem virar um único portão (a 4.2 com a 4.3, e todo o grupo da Fase 9). Se isso ocorrer, informar o usuário.
- **Referência do intervalo (PA-01, PA-10 e PA-19):** a referência é o último dia corrente do mesmo plano com `irrigationRecommended = true`; sem ele, o primeiro dia do plano. Só o dia recomendado conta. **O IM (Irrigação Manual, a entrada do usuário) e o DH (Déficit Hídrico, o resultado calculado) não participam da regra do intervalo, e IM > 0 não conta como irrigação** `[PA-19, confirmado]`. A consulta do repositório de balanços é `findLastRecommendedDate(planId, before)`. O IM continua somando em `AFDf = AFDi + (P + IM − ETc)`, sem limite.

### Terminologia e nomes vigentes em cada fase

O mapeamento dos termos é este (PA-10, corrigido):

- **DH (Déficit Hídrico) substitui I (Irrigação Ideal)**: é o **resultado calculado** do dia (`AFDi − AFDf` no `cycleDay = 1`, `CAD × F − AFDf` a partir do `cycleDay = 2`). Nunca é informado. Não tem tabela nem endpoint.
- **IR (Irrigação Real) vira IM (Irrigação Manual)**: é a **entrada do usuário** por área e data, com o mesmo comportamento (0 a 1.000 mm, até 2 casas, zero conta como presente, upsert por área e data, entra em AFDf sem limite).

O mapeamento errado "IR vira DH" (tabela `daily_water_deficit`, rota `/water-deficit`, campo `waterDeficitMm` como entrada, `WaterDeficit*`, `deficit_date`, `WATER_DEFICIT_MISSING`) **não existe mais** nesta spec. O termo `water_deficit` só aparece como nome do **resultado** (`water_deficit_mm`, `waterDeficitMm`, `waterDeficit`).

Como a regra do intervalo (V7) vem antes da renomeação (V8), os **identificadores no código ainda são os antigos até o portão da Fase 9**. Nas Fases 1 a 7, quando uma tarefa cita o IM ou o DH em código, rota, SQL ou JSON, use o nome vigente da tabela abaixo. Depois do portão da Fase 9, valem só os nomes novos. Os termos antigos só aparecem neste arquivo nas tabelas antigo → novo e onde se descreve o estado atual do código.

**IM (entrada)**

| Conceito | Nome vigente (até a Fase 9) | Nome novo (Fase 9 em diante) |
|---|---|---|
| Tabela | `applied_irrigation` | `manual_irrigation` |
| Coluna do valor (tabela da entrada e snapshot em `daily_water_balance`) | `applied_irrigation_mm` | `manual_irrigation_mm` |
| Coluna da data `[DD-09]` | `irrigation_date` | `manual_irrigation_date` |
| Constraints e trigger | `applied_irrigation_pkey`, `fk_applied_irrigation_area`, `uq_applied_irrigation_area_date`, `chk_applied_irrigation_mm`, `trg_applied_irrigation_updated_at` | `manual_irrigation_pkey`, `fk_manual_irrigation_area`, `uq_manual_irrigation_area_date`, `chk_manual_irrigation_mm`, `trg_manual_irrigation_updated_at` |
| Rota | `/api/v1/areas/{areaId}/applied-irrigation` | `/api/v1/areas/{areaId}/manual-irrigation` (a antiga é removida, 404) |
| Campo da API | `appliedIrrigationMm` (e `inputs.appliedIrrigationMm` na resposta do balanço) | `manualIrrigationMm` (e `inputs.manualIrrigationMm`) |
| Value object, agregado, porta | `AppliedIrrigationDepth`, `AppliedIrrigation`, `AppliedIrrigationRepository` | `ManualIrrigationDepth`, `ManualIrrigation`, `ManualIrrigationRepository` |
| Componente de `WaterBalanceInputs` | `appliedIrrigation` | `manualIrrigation` |
| Serviço, controlador, DTOs | `AppliedIrrigationService`, `AppliedIrrigationController`, `AppliedIrrigationRequest/Response/Input/Output`, `AppliedIrrigationDtoMapper` | `ManualIrrigationService`, `ManualIrrigationController`, `ManualIrrigationRequest/Response/Input/Output`, `ManualIrrigationDtoMapper` |
| Persistência | `AppliedIrrigationEntity`, `AppliedIrrigationJpaRepository`, `AppliedIrrigationRepositoryAdapter`, `AppliedIrrigationPersistenceMapper` | `ManualIrrigationEntity`, `ManualIrrigationJpaRepository`, `ManualIrrigationRepositoryAdapter`, `ManualIrrigationPersistenceMapper` |
| Pré-condição | `APPLIED_IRRIGATION_MISSING`, "Não há Irrigação Real da área na data ..." | `MANUAL_IRRIGATION_MISSING`, "Não há Irrigação Manual da área na data ..." |
| Tradutor de FK | ramo `applied_irrigation` → "irrigações reais" | ramo `manual_irrigation` → "irrigações manuais" `[DD-10]` |
| Auxiliares e constantes de teste | `TestData.appliedIrrigation`, `appliedIrrigationInput`, `scenarioAppliedIrrigations`, `SCENARIO_A_IRRIGATION` | `manualIrrigation`, `manualIrrigationInput`, `scenarioManualIrrigations`, `SCENARIO_A_MANUAL_IRRIGATION` |

**DH (resultado calculado, sem tabela nem endpoint)**

| Conceito | Nome vigente (até a Fase 9) | Nome novo (Fase 9 em diante) |
|---|---|---|
| Coluna do snapshot em `daily_water_balance` | `ideal_irrigation_mm` | `water_deficit_mm` |
| Campo da resposta | `results.idealIrrigationMm` | `results.waterDeficitMm` |
| Componente de `WaterBalanceResult` | `idealIrrigation` | `waterDeficit` |
| Entidade, DTOs de saída | `DailyWaterBalanceEntity.idealIrrigationMm`, `WaterBalanceOutput.idealIrrigationMm`, `DailyWaterBalanceResponse.ResultsResponse.idealIrrigationMm` | `waterDeficitMm` nos três |
| Constante de teste | `SCENARIO_A_IDEAL_IRRIGATION` | `SCENARIO_A_WATER_DEFICIT` (os valores mudam pela regra do intervalo, na 4.4; a renomeação muda só o nome) |

**Migração:** nenhuma até a V7 (regra do intervalo). A V8 é `V8__rename_applied_irrigation_to_manual_irrigation_and_ideal_irrigation_to_water_deficit.sql`.

Para reduzir o retrabalho da Fase 9, os testes **novos** escritos nas Fases 1 a 7 devem montar o IM só pelos auxiliares do `TestData`, ler o DH por um único auxiliar de acesso (por exemplo `deficitOf(result)` e `deficitJsonPath()`) e usar uma constante de rota e de campo por classe, em vez de repetir o nome antigo em cada linha. Assim a renomeação toca poucos pontos.

### Ordem das fases: regra do intervalo (V7) antes da renomeação (V8)

Decisão: **regra do intervalo primeiro, renomeação depois.** Alternativa descartada: renomear primeiro para os testes novos já nascerem com os nomes novos.

- **Ordem natural do Flyway.** A V8 só existe depois da V7. Renomear primeiro deixaria a V8 no repositório sem a V7. Isso não impede um banco novo (o Flyway aceita lacunas), mas um banco persistente de desenvolvimento que aplicasse a V8 antes da V7 existir falharia na validação quando a V7 chegasse (o `outOfOrder` está desligado). Com a regra primeiro, os números entram em ordem e nenhum banco fica fora dela.
- **O teste da V8 usa dados da V7**, como o `design.md` pede (migrar até a V7, inserir IM e balanços, aplicar a V8). Isso só é possível depois que a V7 existe.
- **A renomeação é mecânica e fica protegida pela suíte inteira.** Depois da regra, existem os testes de propriedade, de cenário e de integração da regra nova. Eles servem de rede de segurança para a V8 e para o código renomeado, e são renomeados junto na mesma passada.
- **Custo aceito:** os testes novos das Fases 1 a 7 nascem com os nomes antigos do IM e do DH e são renomeados na Fase 9. A mitigação está acima (auxiliares do `TestData` e constantes por classe). O retrabalho é mecânico, feito com renomeação semântica e conferido por busca textual.
- **Efeito nas dependências (Fase 0 respondida):** o usuário confirmou PA-12 a PA-19, DD-09 e DD-10, então nenhuma fase espera por confirmação. A **Fase 8** (exploratório da renomeação, tarefa 5) depende da aprovação da regra do intervalo (tarefa 4), e a **Fase 9** (renomeação, tarefa 6) depende da aprovação da Fase 8. Os testes exploratórios e de preservação das Fases 1 e 2 mantêm a ordem e usam os nomes vigentes; o exploratório da renomeação tem a sua própria fase (Fase 8), antes da correção da Fase 9.

## Tarefas

- [x] 1. Fase 0 (RESPONDIDA): confirmação das suposições da renomeação IR para IM e I para DH (sem código)
  - **Resposta do usuário:** **confirmado** para PA-12, PA-13, PA-14, PA-15, PA-16, PA-17, PA-18, PA-19, DD-09 e DD-10, sem alterações. Tarefa só de confirmação: não há código nem build a verificar.
  - **Por que reabriu:** a confirmação anterior ("confirmado" para PA-12 a PA-18 e DD-08 a DD-10) foi dada sobre nomes do mapeamento errado ("IR vira DH": `daily_water_deficit`, `/water-deficit`, `WaterDeficit*`, `deficit_date`, `WATER_DEFICIT_MISSING`). Ela **não vale** para o mapeamento correto. A confirmação precisa ser refeita, pergunta por pergunta, com os nomes novos.
  - **Regra do checkbox:** esta tarefa **só é marcada depois da resposta do usuário** a todas as perguntas abaixo (confirmado, alterado ou adiado, registrado item a item). Enviar as perguntas não basta, e nenhuma resposta anterior conta.
  - **Estado de PA-10:** fechado com o mapeamento corrigido (instrução direta do usuário): **DH substitui I (resultado calculado)** e **IR vira IM (entrada manual)**, com a mesma fórmula `AFDf = AFDi + (P + IM − ETc)`. PA-01 a PA-09, PA-11 e DD-01 a DD-08 continuam confirmados e não voltam à pauta. A tarefa pergunta só o que está pendente.
  - **Perguntas ao usuário** (suposição adotada entre parênteses; detalhes e alternativas em "Suposições pendentes" do `design.md`):
    - **PA-12 (nomes):** IM com tabela `manual_irrigation`, coluna `manual_irrigation_mm` (na tabela e no snapshot), rota `/api/v1/areas/{areaId}/manual-irrigation`, campo `manualIrrigationMm`, `ManualIrrigationDepth`, `ManualIrrigation`, `ManualIrrigationService`, código `MANUAL_IRRIGATION_MISSING` e mensagem "Não há Irrigação Manual da área na data ...". DH com coluna `water_deficit_mm`, campo `results.waterDeficitMm` e `WaterBalanceResult.waterDeficit`, sem tabela nem endpoint.
    - **PA-13 (endpoint e campos antigos):** `/applied-irrigation`, `inputs.appliedIrrigationMm` e `results.idealIrrigationMm` são **removidos** (rota antiga 404), sem período de depreciação.
    - **PA-14 (dados):** a migração **renomeia** a tabela e as colunas com `RENAME`, preservando os registros, sem `UPDATE`.
    - **PA-15 (snapshot):** as duas colunas de `daily_water_balance` são renomeadas (`applied_irrigation_mm` → `manual_irrigation_mm` e `ideal_irrigation_mm` → `water_deficit_mm`), sem alterar linhas nem recriar as funções do trigger de imutabilidade.
    - **PA-16 (semântica do IM):** o IM segue como **entrada manual** por área e data, sem calcular nem limitar.
    - **PA-17 (faixa do IM):** 0 a 1.000 mm, até 2 casas, zero conta como valor presente, upsert por área e data, código `MANUAL_IRRIGATION_MISSING` para ausência.
    - **PA-18 (escopo):** respostas, OpenAPI, testes, README, ADRs e a spec `irrigation-water-balance-module` acompanham a renomeação, em grupo de tarefas próprio nesta spec.
    - **PA-19 (IM como referência do intervalo):** **IM > 0 não serve de referência**; só a recomendação conta. Informar o efeito da alternativa: se o IM > 0 servisse de referência, no cenário 3.2 (IM = 40 em 19/04, TR = 4) a primeira recomendação cairia em **23/04** (19 + 4) em vez de **20/04**. **Resposta: "IM não serve de referência".** A subquestão sobre o IM do próprio dia como referência deixa de se aplicar.
    - **DD-09:** a coluna `irrigation_date` também é renomeada, para `manual_irrigation_date` (alternativa: manter `irrigation_date`).
    - **DD-10:** o `ForeignKeyViolationTranslator` troca o ramo `applied_irrigation` → "irrigações reais" por `manual_irrigation` → "irrigações manuais", e a constraint `fk_applied_irrigation_area` vira `fk_manual_irrigation_area` na V8.
  - **Dependências:** as **Fases 1 a 7** (tarefas 2, 3 e 4.1 a 4.7) só dependem da regra do intervalo e usam os nomes vigentes (ver "Terminologia e nomes vigentes"), e a confirmação já foi dada. A Fase 8 (tarefa 5) depende da tarefa 4 aprovada, e a Fase 9 (tarefa 6) depende da Fase 8 aprovada.
  - **Efeito de uma resposta diferente** (só vale se o usuário alterar alguma resposta):
    - PA-12: só nomes e rotas mudam nas tarefas 5 e 6, e o risco é colisão (nenhum nome de IM pode conter `water_deficit`, nenhum de DH pode conter `manual_irrigation`).
    - PA-13 por depreciação: a 6.3 passa a manter o controlador antigo delegando ao `ManualIrrigationService`, e o teste do endpoint antigo e o do OpenAPI mudam de expectativa.
    - PA-14 por descarte: a 6.1 troca `RENAME` por tabela nova, e os testes de dados preservados deixam de valer.
    - PA-15 por manter o nome antigo de uma coluna de snapshot: sai a linha de `RENAME COLUMN` correspondente da V8, e a entidade liga o campo novo à coluna antiga. A escolha pode ser diferente para cada coluna.
    - PA-16 e PA-17: mudança de escopo (calcular ou limitar o IM exigiria fórmula agronômica não informada; tratar zero como ausente quebraria os cenários 3.1 e 3.2). Não aplicar sem nova spec.
    - PA-19 com IM > 0 como referência: muda a regra da tarefa 4 (consulta de referência combinando `applied_irrigation` e `daily_water_balance`, `ReferenceTracker` sensível ao IM, índice parcial insuficiente) e os valores esperados do cenário 3.2. Exige revisão do `design.md`, do anexo e das tarefas 2, 4.2, 4.3, 4.5 e 4.6 antes de seguir.
    - DD-08: se for tudo na V7, os grupos 4.1 e 6.1 se fundem e o portão da Fase 9 muda.
    - DD-09: sai a linha `RENAME COLUMN irrigation_date` da V8, e o campo `manualIrrigationDate` volta a `irrigationDate`.
    - DD-10: só afeta a mensagem de exclusão de área, o nome da constraint na V8 e o teste do tradutor.
  - **Registro das respostas:** anotar cada resposta e atualizar `bugfix.md` (cláusulas 2.14 e 2.15 e a nota da Introdução, que ainda dizem "pendente de confirmação"), o anexo (seção 6, PA-12 a PA-19, DD-09 e DD-10) e o `design.md` (marcas "Pendente de confirmação" das tabelas), trocando por "Confirmado" ou pelo valor corrigido. Chamar `validate_spec_format` em cada arquivo alterado.
  - **Portão de fase:** sem build. A fase fecha com o registro das perguntas enviadas e das respostas.
  - _Requirements: 1.8, 1.9, 2.13, 2.14, 2.15, 3.8, 3.10, 3.11_

- [ ] 2. Fase 1: escrever o teste exploratório da condição do defeito (código NÃO corrigido)
  - **Property 1: Bug Condition** - fórmula de DH, `cycleDay` derivado e bloqueio por intervalo mínimo a partir do último dia recomendado
  - **CRITICAL**: este teste DEVE FALHAR no código atual. A falha confirma o defeito.
  - **NÃO corrigir o teste nem o código quando falhar.**
  - **GOAL**: obter contraexemplos que confirmem ou refutem as seis causas da regra do intervalo em "Hypothesized Root Cause" do `design.md`. A causa 7 (nomes de IR e de I) é coberta pelo exploratório da Fase 8.
  - **Nomes no código atual:** os valores esperados abaixo são do **DH**, que no código atual ainda se chama `idealIrrigation` (`WaterBalanceResult.idealIrrigation`, `results.idealIrrigationMm`). O **IM** entra pelo auxiliar do `TestData` (nome vigente `appliedIrrigation`). Isolar o acesso ao DH em um auxiliar do teste para a Fase 9 renomear um ponto só.
  - **Scoped PBT Approach**: defeito determinístico. Escopar a propriedade aos casos concretos do anexo, seção 3: CC = 30 %, PMP = 20 %, D = 1,00, Z = 400 mm (CAD = 40 mm), F = 0,50 (CAD × F = 20 mm), KC = 1,0, ETP = 8 mm (ETc = 8 mm), P = 0, taxa 5 mm/h, **plano começando em 15/04/2026** e primeiro da área, TR = 4. Variar o IM e a data dentro desses cenários.
  - Criar `src/test/java/com/irrigation/application/service/WaterBalanceTrIntervalBugConditionTest.java`, usando o `WaterBalanceServiceHarness` e a API **atual** (enviando `cycleDay = 1, 2, 3...`; o plano atual não tem TR, então o TR = 4 só existe nos valores esperados). Afirmar os valores **esperados** do anexo:
    - **Caso 1, critério 3.0 e cenário 3.1 (IM = 0):** 16, 17 e 18/04 com `irrigationRecommended = false`, motivo `MIN_IRRIGATION_INTERVAL_NOT_REACHED`, Operating_Time = 0, e 19/04 recomendado (15 + 4) com DH = 40 e Operating_Time = 8,0000000000 h. Depois, 20, 21 e 22/04 bloqueados e 23/04 recomendado com DH = 72 e 14,4000000000 h. Falha esperada no código atual: 16/04 já recomenda.
    - **Caso 2, fórmula de DH (cenário 3.1):** DH = 16 em 16/04, 24 em 17/04, 32 em 18/04 e 40 em 19/04. Falha esperada: 8 em todos esses dias (`AFDi − AFDf`).
    - **Caso 3, IM não é referência (cenário 3.2, IM = 40 em 19/04):** 19/04 com AFDf = −12 + 40 − 8 = 20, DH = 0 e sem recomendação; 20/04 recomendado com DH = 8 e 1,6000000000 h (referência 15/04, 5 dias); 21, 22 e 23/04 bloqueados; 24/04 recomendado com DH = 40 e 8,0000000000 h. Falha esperada: o código atual recomenda 21/04 e os dias seguintes sem intervalo. Este caso registra a interpretação de PA-19 (pendente): se o usuário responder o contrário, a primeira recomendação cairia em 23/04.
    - **Caso 4, troca de plano (cenário 3.3):** plano A termina em 25/04, plano B (TR = 2) começa em 26/04. Em 26/04: `cycleDay = 1`, AFDi = AFDf de 25/04 (sem reaplicar CAD × F), referência 26/04, não recomenda. Em 27/04 `cycleDay = 2` e bloqueado, em 28/04 pode recomendar. Recomendações do plano A não contam. Falha esperada: `cycleDay` depende do valor enviado e não há referência.
    - **Caso 5, `cycleDay` no corpo:** `{"date":"2026-04-17","cycleDay":1}` deve gerar 400 com violação em `cycleDay`. Falha esperada: aceita e grava.
    - **Caso 6, reprocessamento em cascata (cenário 3.4):** partir do cenário 3.1 gravado, corrigir o **IM** de 19/04 de 0 para 40 e reprocessar a partir de 19/04. Esperado: 19/04 deixa de recomendar (DH = 0), 20/04 passa a recomendar (referência 15/04), 21 a 23/04 bloqueiam (referência 20/04), 23/04 deixa de recomendar e 24/04 recomenda. Falha esperada: o reprocessamento reaproveita `old.cycleDay()`, aplica a fórmula antiga e mantém as recomendações antigas.
  - **Caso 7 (TR = 1 e TR = 10 no plano):** não compila no código atual porque `ManagementPlan` não tem o campo. Não forçar. Documentar como evidência da causa 1 por inspeção de `ManagementPlan.java`. Entra no teste na tarefa 4.6.
  - Rodar só esta classe: `.\gradlew.bat test --tests "*WaterBalanceTrIntervalBugConditionTest" --no-daemon --console=plain`.
  - **EXPECTED OUTCOME**: os casos 1 a 6 FALHAM. Registrar os contraexemplos (valores obtidos contra esperados) no relatório da fase.
  - Se o caso 1 já vier sem recomendação em 16/04, a causa 3 está refutada: parar e reanalisar o design com o usuário.
  - Para o build seguir verde até a correção, marcar a classe com `@Disabled("Exploração do defeito; reativada na tarefa 4.6")` depois de documentar a falha. O `@Disabled` fica **entre as tarefas 2 e 4.6** e só sai na 4.6.
  - **Portão de fase:** rodar `clean test jacocoTestCoverageVerification`. Informar a falha dos casos 1 a 6 (rodados antes do `@Disabled`), os números do build com a classe desabilitada e a cobertura. Aguardar aprovação.
  - _Requirements: 1.2, 1.3, 1.4, 1.5, 1.6, 1.7, 2.3, 2.4, 2.5, 2.6, 2.7, 2.10, 2.13_

- [ ] 3. Fase 2: escrever os testes de preservação (código NÃO corrigido)
  - **Property 2: Preservation** - cálculo, apresentação, imutabilidade e fluxo inalterados
  - **IMPORTANT**: seguir a metodologia observation-first.
  - **Independência da referência antiga:** nenhum teste desta tarefa pode depender de qual dia é a referência do intervalo, nem da referência antiga, que o código atual nunca implementou. Escolher só entradas em que `isBugCondition` é falsa: primeiro dia do primeiro plano (qualquer TR, qualquer DH), `cycleDay = 1` de plano posterior **com DH ≤ 0**, e as grandezas que a correção não altera (ETc, CAD, AFDi, AFDf, Operating_Time) em qualquer dia. Dia de plano posterior com `cycleDay = 1` e DH > 0 **não** é preservação, porque passa a ser bloqueado. (No código atual o DH ainda se chama `idealIrrigation`.)
  - Observar no código atual e fixar em testes:
    - Primeiro dia do primeiro plano: AFDi = CAD × F, sem recomendação, motivo `FIRST_DAY_OF_FIRST_CYCLE`, DH preservado (qualquer valor).
    - `cycleDay = 1` com DH ≤ 0: DH = AFDi − AFDf, sem recomendação e sem motivo.
    - ETc = KC × ETP, CAD = 0,01 × (CC − PMP) × D × Z, AFDf = AFDi + (P + IM − ETc), AFDi do dia seguinte = AFDf do dia anterior, sem arredondamento. O IM continua somando em AFDf, sem limite.
    - Operating_Time = DH ÷ taxa, escala 10, `HALF_EVEN`, e a apresentação em horas decimais, inteiras e minutos. O IM não entra no Operating_Time, e a apresentação do IM e do DH em mm (`PresentationRounding.roundMm`, 2 casas, `HALF_UP`) não muda.
    - Leitura de balanços gravados (valores e revisões).
    - Imutabilidade: `UPDATE` (exceto `is_current` true → false) e `DELETE` recusados em `daily_water_balance`.
    - Ordem das verificações do cálculo, **como o código faz hoje**: formato (400), área (404), bloqueio (409), data fora de plano (422), balanço corrente já existente (422), pré-condições (422) e lacuna de histórico (422).
    - Reprocessamento tudo-ou-nada, revisão `n + 1`, anterior marcada como não corrente.
    - **Registro do IM (rota e campo vigentes, `/applied-irrigation` e `appliedIrrigationMm`) sem mudança de valores (3.8 e 3.10):** faixa de 0 a 1.000 mm, até 2 casas, zero válido, upsert por área e data com id estável, data futura (UTC) recusada, 404 em área inexistente, período de até 366 dias e pré-condição de dia sem registro com zero presente. Estes testes são a linha de base da renomeação: na Fase 9 mudam só os nomes, e os valores esperados ficam iguais.
  - Escrever como testes de propriedade (jqwik) sempre que houver domínio de entrada (calculador, apresentação, continuidade da AFD). O oráculo é um calculador de referência escrito **no teste** com as fórmulas antigas de ETc, CAD, AFDi, AFDf e Operating_Time. Reaproveitar os testes já existentes que cobrem esses itens e só acrescentar o que faltar (lista em "Testes existentes que mudam pela regra do intervalo" do `design.md`).
  - Novos arquivos: `src/test/java/com/irrigation/domain/waterbalance/TrIntervalPreservationPropertyTest.java` (oráculo antigo) e, se faltar cobertura, um caso de integração para a ordem 400 → 404 → 409 → 422 e a imutabilidade em `src/test/java/com/irrigation/presentation/`.
  - A preservação com TR = 1 (recomenda sempre que DH > 0 a partir de `cycleDay = 2`, cláusula 3.9) não pode ser observada no código atual, que não tem TR. Ela é verificada na tarefa 4.2, contra o oráculo, e não entra aqui.
  - Rodar no código **não corrigido**.
  - **EXPECTED OUTCOME**: todos PASSAM (baseline a preservar). Se algum falhar, o oráculo está errado: corrigir o teste, nunca o código.
  - Anotar quais testes de preservação usam a API atual e precisarão ser adaptados na tarefa 4 (TR no plano, sem `cycleDay` no corpo) e quais precisarão ser renomeados na Fase 9 (IM e DH).
  - **Portão de fase:** `clean test integrationTest jacocoTestCoverageVerification`. Informar totais de `test` e `integrationTest` (linha de base: 219 e 41 mais os novos), pulados (só a classe da tarefa 2) e cobertura. Aguardar aprovação.
  - _Requirements: 3.1, 3.2, 3.3, 3.4, 3.5, 3.6, 3.7, 3.8, 3.10_

- [ ] 4. Correção da regra do intervalo mínimo de rega (TR), do `cycleDay` derivado, da fórmula de DH e da referência pela última recomendação (migração V7)

  - [ ] 4.1 Fase 3: migração V7 e TR no plano de manejo (ponta a ponta)
    - Criar `src/main/resources/db/migration/V7__management_plan_min_irrigation_interval.sql` conforme o `design.md` (seção Persistência): coluna `min_irrigation_interval_days` com `DEFAULT 1` seguido de `DROP DEFAULT`, CHECK de 1 a 10, `cycle_day_tr DROP NOT NULL`, colunas `cycle_day`, `min_irrigation_interval_days` e `days_since_reference` em `daily_water_balance`, as CHECKs (faixa, todas-ou-nenhuma, origem única `[DD-07]`) e o índice parcial `idx_daily_water_balance_plan_recommended` em `(management_plan_id, balance_date) WHERE is_current AND irrigation_recommended`. **Só DDL: nenhum `UPDATE` em `daily_water_balance`** (o trigger da V6 recusaria). Não recriar função nem triggers. **A V7 não cita a tabela do IM nem as colunas `applied_irrigation_mm` e `ideal_irrigation_mm`**, para a V8 não depender dela `[DD-08]`. Se o SQL final divergir do proposto no design, refazer a verificação da seção "Verificação da V7 contra os nomes da V8".
    - Criar `MinIrrigationInterval` (`domain/model/valueobjects`) com `fromDecimal(BigDecimal)`: compara com 1 e 10 antes de converter, rejeita parte fracionária e aceita `4.0` `[DD-04]`.
    - `ManagementPlan`: campo, getter, `validateMinIrrigationInterval` e `updateParameters(factor, rate, interval)`.
    - `ManagementPlanEntity` (coluna nova), `ManagementPlanPersistenceMapper`, `ManagementPlanInput`/`Output`, `ManagementPlanService` (`create` e `update`, violação em `minIrrigationIntervalDays` acumulada com as demais), `ManagementPlanRequest`/`Response` e `@Schema` (1 a 10, obrigatório), `ManagementPlanDtoMapper`.
    - `DailyWaterBalanceEntity`: mapear as três colunas novas como `nullable = true, updatable = false`. `cycleDayTr` vira `Integer` anulável, ainda escrito pelo código antigo neste ponto (a constraint de origem única continua satisfeita).
    - `CycleDay`: só o Javadoc muda (remove "TR", "A-04" e "DP-03").
    - Atualizar `TestData`, os testes que montam plano sem TR e adicionar: `MinIrrigationIntervalTest`, TR em `ManagementPlanTest`, `ManagementPlanServiceTest`, propriedade de validação em `RangeLimitsPropertyTest`, `ManagementPlanControllerTest`.
    - Teste de integração da V7 (`@Tag("integration")`, em `MigrationIntegrationTest` ou classe nova): migrar até a V6 com plano e balanços (inclusive revisão não corrente), aplicar a V7 e verificar plano com TR = 1, balanço legado intacto (`cycle_day_tr` mantido, colunas novas nulas), `DEFAULT` removido (insert sem TR falha), CHECKs do plano e do balanço, **existência e predicado do índice parcial** `idx_daily_water_balance_plan_recommended` (consulta a `pg_indexes`), `UPDATE` de coluna nova e de `cycle_day_tr` recusado, `is_current` true → false aceito, `DELETE` recusado, falha de migração desfeita.
    - Revisar os testes de migração que afirmam o número da última versão do histórico (por exemplo "histórico é de 1 a 6" e a lista de tabelas em `DailyWaterBalanceMigrationIntegrationTest`): passam a valer até a V7.
    - `ApiLifecycleIntegrationTest` e os testes de plano passam a enviar `minIrrigationIntervalDays`; adicionar casos `0`, `11`, `2.5`, `"abc"` e ausente, com 400 em `minIrrigationIntervalDays` e plano inalterado.
    - **Portão de fase:** `clean test integrationTest jacocoTestCoverageVerification` com Docker. Informar totais, cobertura e a evidência de que a V7 passou sobre dados da V6. Aguardar aprovação.
    - _Bug_Condition: isBugCondition(input) where plano não tem TR (causa 1)_
    - _Expected_Behavior: Property 2 do design (TR validado de 1 a 10, migração com TR = 1)_
    - _Preservation: 3.4 (imutabilidade após V7), 3.7 (validações de plano)_
    - _Requirements: 2.1, 2.2, 3.4, 3.7_

  - [ ] 4.2 Fase 4: domínio do balanço (calculador, contexto do ciclo, entradas e porta do repositório)
    - Criar `CycleContext` (`domain/waterbalance`) com as invariantes `0 <= daysSinceReference <= cycleDay − 1` e nenhum nulo `[DD-02]`.
    - `WaterBalanceInputs`: renomear `firstDayOfPlan` para `firstDayOfFirstPlan` `[DD-03]`, adicionar `cycleContext` (nulo só em legado) e a invariante `firstDayOfFirstPlan` ⇒ `cycleDay = 1`. O componente do IM continua com o nome vigente (`appliedIrrigation`) até a Fase 9.
    - `NoRecommendationReason`: novo `MIN_IRRIGATION_INTERVAL_NOT_REACHED`; Javadoc de `FIRST_DAY_OF_FIRST_CYCLE` passa a "independentemente do sinal de DH".
    - `WaterBalanceCalculator`: `METHODOLOGY_VERSION = "2.0"`; exigir `cycleContext != null`; DH = `AFDi − AFDf` se `cycleDay = 1`, senão `(CAD × F) − AFDf`; `recommended = DH > 0 E não é o primeiro dia do primeiro plano E daysSinceReference >= TR`; precedência de motivos (primeiro dia do primeiro plano, depois intervalo); Operating_Time = 0 quando não recomendado. Sem arredondamento de DH. O IM só entra em AFDf. O componente do resultado continua com o nome vigente (`idealIrrigation`) até a Fase 9.
    - `DailyWaterBalance`: remover o componente `cycleDay` (vem de `inputs.cycleContext()`).
    - `DailyWaterBalanceRepository` (porta): novo `Optional<LocalDate> findLastRecommendedDate(UUID managementPlanId, LocalDate before)`, que devolve o maior `balance_date` anterior a `before` entre as revisões **correntes** do plano com `irrigationRecommended = true`. **Não criar `findLastIrrigationDate` nem consultar a tabela do IM.**
    - `InMemoryDailyWaterBalanceRepository` (testes): implementar `findLastRecommendedDate` com o mesmo contrato (revisões correntes do plano, `recommended = true`, data estritamente anterior).
    - Adaptar o que for necessário para o projeto **compilar**: `WaterBalanceArbitraries` (com `CycleContext`, TR de 1 a 10, `cycleDay` de 1 a 60), `TestData` (TR e versão "2.0") e os testes de domínio da lista "Testes existentes que mudam pela regra do intervalo" do `design.md` (`RecommendationRulePropertyTest`, `AfdContinuityPropertyTest`, `FirstDayAfdInitialPropertyTest`, `OperatingTimePropertyTest`, `EtcCadExactnessPropertyTest`, `WaterBalanceConservationPropertyTest`, `CalculatorDeterminismPropertyTest`, `WaterBalanceScenariosTest`, `WaterBalanceEdgeCasesTest`, `PresentationPolicyPropertyTest`, `OperatingTimeConversionPropertyTest`, `ManagementPlanTest`, `WaterBalanceValueObjectsTest`).
    - Novos testes: `CycleContextTest`; cenários 3.1 e 3.2 do anexo no calculador (3º dia bloqueado, dia limite com `daysSinceReference = TR`, DH = 0, DH < 0, primeiro dia do primeiro plano com TR alto, `cycleDay = 1` de plano posterior); propriedades de fórmula de DH, regra de recomendação, monotonia em TR e preservação com TR = 1 contra o oráculo antigo (cláusula 3.9, adiada da tarefa 3). Propriedade "DH calculado, nunca informado": `WaterBalanceInputs` não tem componente de DH, e o DH do resultado é função só das entradas do dia, do `cycleContext` e de AFDf.
    - Como o calculador não é usado sozinho, esta fase só fecha se as camadas de persistência e serviço compilarem. Fazer na 4.3 o que for estritamente necessário para compilar (inclusive o adapter do repositório) e **a 4.2 e a 4.3 podem virar um único portão** se não houver como compilar separadamente. Informar ao usuário se isso ocorrer.
    - **Portão de fase:** `clean test jacocoTestCoverageVerification`. Informar totais e cobertura. Aguardar aprovação.
    - _Bug_Condition: isBugCondition(input) where cycleDay >= 2 OR (DH_novo > 0 AND diasDesdeReferencia < TR) (causas 2, 3 e 6)_
    - _Expected_Behavior: Property 1 do design (fórmula de DH, recomendação, motivo, Operating_Time = 0, versão "2.0")_
    - _Preservation: 3.1, 3.2, 3.3, 3.9 (Property 5 do design)_
    - _Requirements: 2.5, 2.6, 2.7, 2.8, 2.11, 2.13, 3.1, 3.2, 3.3, 3.9_

  - [ ] 4.3 Fase 5: persistência do balanço e serviço (`cycleDay` derivado, referência pela última recomendação e reprocessamento)
    - `DailyWaterBalancePersistenceMapper`: `toEntity` grava `cycleDay`, `minIrrigationIntervalDays` e `daysSinceReference` a partir de `inputs.cycleContext()`, não grava `cycleDayTr`, e lança `IllegalStateException` se o contexto for nulo. `toDomain` monta o `CycleContext` quando `cycleDay != null`, senão deixa `null` e ignora `cycle_day_tr` `[PA-07]`. Atualizar o Javadoc.
    - `DailyWaterBalanceJpaRepository`: consulta JPQL `MAX(balanceDate)` das revisões correntes do plano com `irrigationRecommended = true` e data anterior a `:before`. `DailyWaterBalanceRepositoryAdapter`: implementar `findLastRecommendedDate`. Sem consulta à tabela do IM.
    - **Teste de uso do índice por EXPLAIN (decisão a registrar nesta tarefa):** decidir entre fazer ou descartar o teste que confere o uso de `idx_daily_water_balance_plan_recommended`. Critério: fazer, em integração, com volume de linhas suficiente, `ANALYZE` e `SET LOCAL enable_seqscan = off`, afirmando que o plano da consulta menciona o índice. Descartar se o resultado depender do planejador de forma instável (a V7 já tem o teste de existência e predicado do índice na 4.1). Registrar a decisão e o motivo no relatório da fase e em uma nota curta no `design.md`, na seção da consulta de referência. Não deixar o teste instável no build.
    - `WaterBalanceService.calculate`: deixar de exigir `cycleDay`; recusar `cycleDay` informado com violação no campo `cycleDay`, acumulada com a de `date` no mesmo 400 `[PA-04, DD-05]`; derivar `cycleDay` e `daysSinceReference` em `buildCycleContext(plan, date, referenceDate)`; sem consulta quando a data é o início do plano; fora disso, `findLastRecommendedDate(plan.getId(), date)`, ou o início do plano se vazio; manter a ordem de verificações; não passar `cycleDay` ao `DailyWaterBalance`. O IM do dia só entra em AFDf e nunca é lido para definir a referência.
    - `WaterBalanceService.reprocess`: remover `old.cycleDay()`; calcular os dias em ordem cronológica e manter o `ReferenceTracker` local (mapa de plano para última data recomendada e conjunto de planos já inicializados). Ao entrar em um plano pela primeira vez na cadeia: se a data é o início do plano, não há consulta; senão (só ocorre no plano do primeiro dia reprocessado, quando a cadeia começa no meio dele) a referência vem de `findLastRecommendedDate(plan.getId(), dataInicialDoReprocessamento)`, que só enxerga revisões correntes anteriores à cadeia (inclusive balanços legados, pelo `irrigation_recommended` gravado). Depois de cada dia, **a recomendação da revisão nova** atualiza a referência (se o dia deixa de recomendar, a anterior permanece). O IM não atualiza a referência. Usar o TR atual do plano. Manter bloqueio, `markNotCurrent`, `insertAll` e o abort com 422.
    - `CalculateWaterBalanceInput(LocalDate date, Object cycleDay)`. `WaterBalanceOutput` com `cycleDay` anulável e `WaterBalanceInputsOutput` com `minIrrigationIntervalDays` e `daysSinceReference` anuláveis.
    - Atualizar: `WaterBalanceServiceHarness`, `WaterBalanceServiceTest`, `WaterBalanceReprocessTest`, `WaterBalanceQueryServiceTest`, `CompleteViolationCollectionPropertyTest`, `ReprocessChainEquivalencePropertyTest`, `DailyWaterBalancePersistenceMapperTest`, `BalancePersistenceRoundTripPropertyTest`, `WaterBalanceInputsPersistenceMappersTest`.
    - **Novos testes unitários** (serviço, com `InMemoryDailyWaterBalanceRepository`):
      - `cycleDay` derivado; violação de `cycleDay` junto com `date` ausente.
      - **IM > 0 sem recomendação não vira referência** (cenário 3.2: IM = 40 em 19/04, a referência de 20/04 continua 15/04, `daysSinceReference = 5`) `[PA-19]`.
      - **Recomendação removida mantém a referência anterior** (no reprocessamento, o dia que deixa de recomendar não desloca a referência).
      - **Troca de plano ignora recomendações do plano anterior** (cenário 3.3: `cycleDay` reinicia, referência = início do plano B, TR do plano B).
      - Início de plano sem consulta ao repositório.
      - **Cascata do cenário 3.4 ponta a ponta no reprocessamento:** IM de 19/04 corrigido de 0 para 40; 19/04 deixa de recomendar, 20/04 recomenda, 21 a 23/04 bloqueiam, 24/04 recomenda; dias de 15 a 18/04 inalterados.
      - **Balanço legado servindo de referência:** revisão V6 com `irrigation_recommended = true` anterior à data inicial, no mesmo plano, define a referência da cadeia nova.
      - TR atualizado do plano usado no reprocessamento; abort tudo-ou-nada.
    - **Novos testes de propriedade:**
      - Referência derivada contra um oráculo simples sobre a sequência de recomendações do plano.
      - **IM não é irrigação nem referência `[PA-19]`:** para qualquer sequência de meteorologia e IM, variar só o IM não muda a referência de um dia a não ser pelas recomendações que o próprio IM provoca ao alterar AFDf e, por consequência, o DH. IM > 0 num dia sem recomendação nunca zera `daysSinceReference` desse dia nem dos seguintes. O oráculo usa só a lista de dias recomendados.
      - **Reprocessamento:** reprocessar sem mudança reproduz o cálculo sequencial, e reprocessar com IM ou meteorologia alterados equivale a recalcular a cadeia do zero com os dados novos, inclusive quando recomendações são criadas ou removidas.
      - Depois de uma recomendação em D, nenhuma outra antes de D + TR.
      - Round-trip com balanço novo e legado.
    - **Integração:** `DailyWaterBalancePersistenceIntegrationTest`, `DailyWaterBalanceMigrationIntegrationTest`, `WaterBalanceMigrationIntegrationTest`, `WaterBalanceInputsPersistenceIntegrationTest`, `ManagementPlanMigrationIntegrationTest` e **teste da consulta de referência** `findLastRecommendedDate` (`@Tag("integration")`): revisão não corrente ignorada, outro plano ignorado, balanço com `irrigation_recommended = false` ignorado mesmo com `applied_irrigation_mm` > 0 e `ideal_irrigation_mm` > 0 gravados no snapshot, data limite exclusiva, vazio quando não há recomendação.
    - **Portão de fase:** `clean test integrationTest jacocoTestCoverageVerification` com Docker. Informar totais, cobertura, a decisão sobre o teste EXPLAIN e a confirmação de que nenhum `UPDATE` em `daily_water_balance` foi emitido pela aplicação além de `is_current`. Aguardar aprovação.
    - _Bug_Condition: isBugCondition(input) where cycleDay vem do cliente OR reprocessamento reaproveita old.cycleDay() OR referência inexistente (causas 4, 5 e 6)_
    - _Expected_Behavior: Properties 1, 3 e 4 do design_
    - _Preservation: 3.4, 3.5, 3.6, 3.8 (ordem das verificações; reprocessamento tudo-ou-nada; IM sem mudança de valores)_
    - _Requirements: 2.3, 2.4, 2.9, 2.10, 2.11, 2.12, 2.13, 3.4, 3.5, 3.6, 3.8_

  - [ ] 4.4 Fase 6: API do balanço, OpenAPI e testes de API existentes
    - `CalculateWaterBalanceRequest`: manter `Object cycleDay` com `@Schema(hidden = true)` só para detectar o envio. Atualizar a descrição de `date` e o `@Operation` de `/calculate` (o `cycleDay` é derivado; enviá-lo gera 400).
    - `DailyWaterBalanceResponse`: `cycleDay` como `Integer` anulável com descrição; `InputsResponse` com `minIrrigationIntervalDays` e `daysSinceReference` anuláveis; texto de `noRecommendationReason` com os dois motivos; `methodologyVersion` com exemplo "2.0". Ajustar `WaterBalanceDtoMapper` (`unmappedTargetPolicy = ERROR`). `GlobalExceptionHandler` sem mudança.
    - Atualizar: `WaterBalanceControllerTest`, `GlobalExceptionHandlerWaterBalanceErrorsTest`, `WaterBalanceCycleApiIntegrationTest` (Cenário A sem `cycleDay`, plano com TR, esperados da fórmula nova de DH e da referência pela recomendação, coluna `cycle_day`; a constante `SCENARIO_A_IDEAL_IRRIGATION` recebe os valores novos e `SCENARIO_A_CYCLE_DAYS` deixa de existir porque o `cycleDay` é derivado), `WaterBalanceReprocessApiIntegrationTest` (corpo de `calculate`, `cycle_day` no lugar de `cycle_day_tr`, ordem das revisões), `WaterBalanceErrorsApiIntegrationTest` (corpo com `cycleDay` gera 400; TR inválido no plano) e `WaterBalanceConcurrencyIntegrationTest`.
    - **Portão de fase:** `clean test integrationTest jacocoTestCoverageVerification` com Docker. Informar totais, cobertura e a verificação do OpenAPI (`/v3/api-docs` sem `cycleDay` como campo do contrato). Aguardar aprovação.
    - _Bug_Condition: isBugCondition(input) where o corpo da requisição contém cycleDay_
    - _Expected_Behavior: 400 com violação em `cycleDay`; resposta com `cycleDay`, TR e `daysSinceReference` (Property 1 do design)_
    - _Preservation: 3.6, 3.8 (demais endpoints sem mudança de contrato)_
    - _Requirements: 2.3, 2.9, 2.12, 3.6, 3.8_

  - [ ] 4.5 Fase 7: testes de integração de ponta a ponta da regra nova
    - O IM é informado pela rota e pelo campo vigentes (`/applied-irrigation`, `appliedIrrigationMm`), e o DH é lido de `results.idealIrrigationMm`, ambos por constantes por classe. Na Fase 9 estes testes passam à rota e aos campos novos sem mudar valores.
    - **Critério 3.0 e cenário 3.1 pela API**, plano em 15/04/2026 com TR = 4 e IM = 0: `cycleDay`, `inputs.minIrrigationIntervalDays`, `inputs.daysSinceReference`, motivo, DH (8, 16, 24, 32, 40, 48, 56, 64, 72), Operating_Time e versão "2.0". Recomendações em 19/04 (8,0000000000 h) e 23/04 (14,4000000000 h); 16, 17 e 18/04 bloqueados.
    - **Cenário 3.2 pela API** (IM = 40 em 19/04): 19/04 com DH = 0; 20/04 recomendado (DH = 8, 1,6000000000 h, `daysSinceReference = 5`); 21 a 23/04 bloqueados; 24/04 recomendado (8,0000000000 h). Confirma que o IM não é referência e que soma em AFDf `[PA-19]`.
    - **Troca de plano (cenário 3.3):** dois planos em sequência com TRs diferentes; `cycleDay` reinicia, AFDi continua, a referência reinicia e recomendações do plano A não contam.
    - **Reprocessamento em cascata (cenário 3.4):** IM de 19/04 corrigido de 0 para 40 e reprocessamento a partir de 19/04; resultado igual ao de calcular em sequência; dias de 15 a 18/04 inalterados; revisões `n + 1`; TR do plano alterado entre o cálculo e o reprocessamento.
    - **Legado como referência e legado pela API:** inserir balanços no formato V6 (SQL de teste sobre o esquema pré-V7 ou inserção direta com `cycle_day_tr` e colunas novas nulas). Devolvidos com `cycleDay` e TR nulos e versão "1.0". Um balanço legado com `irrigation_recommended = true` serve de referência para um reprocessamento posterior no mesmo plano, e as revisões novas saem "2.0" `[PA-07]`.
    - TR = 1 e TR = 10 pela API; edição do TR com balanços gravados permitida e sem alterar balanços gravados `[PA-09]`.
    - Ordem das verificações (400, 404, 409, 422) inalterada; `UPDATE` e `DELETE` ainda recusados depois da V7.
    - **Portão de fase:** `clean test integrationTest jacocoTestCoverageVerification` com Docker. Informar totais e cobertura. Aguardar aprovação.
    - _Bug_Condition: isBugCondition(input) (todas as causas da regra do intervalo, ponta a ponta)_
    - _Expected_Behavior: Properties 1, 2, 3 e 4 do design_
    - _Preservation: Property 6 do design_
    - _Requirements: 2.1, 2.2, 2.3, 2.4, 2.5, 2.6, 2.7, 2.8, 2.9, 2.10, 2.11, 2.12, 2.13, 3.4, 3.5, 3.6_

  - [ ] 4.6 Verificar que o teste exploratório da condição do defeito agora passa
    - **Property 1: Expected Behavior** - fórmula de DH, `cycleDay` derivado e bloqueio por intervalo mínimo a partir do último dia recomendado
    - **IMPORTANT**: reexecutar o MESMO teste da tarefa 2. Não escrever teste novo.
    - Remover o `@Disabled` de `WaterBalanceTrIntervalBugConditionTest` e adaptá-lo apenas na forma (API nova: TR = 4 no plano, sem `cycleDay` no corpo), mantendo os valores esperados do anexo (critério 3.0 e cenários 3.1, 3.2, 3.3 e 3.4). O caso 7 (TR = 1 e TR = 10) passa a ser possível e entra agora.
    - O teste passa a ser teste de regressão permanente.
    - **EXPECTED OUTCOME**: os casos 1 a 7 PASSAM (confirma a correção).
    - **Portão de fase:** `clean test integrationTest jacocoTestCoverageVerification`. Informar totais e cobertura. Aguardar aprovação.
    - _Requirements: 2.3, 2.4, 2.5, 2.6, 2.7, 2.8, 2.9, 2.10, 2.11, 2.13_

  - [ ] 4.7 Verificar que os testes de preservação continuam passando
    - **Property 2: Preservation** - cálculo, apresentação, imutabilidade e fluxo inalterados
    - **IMPORTANT**: reexecutar os MESMOS testes da tarefa 3. Não escrever testes novos. Só as adaptações de forma já feitas nas tarefas 4.1 a 4.5 são aceitas (TR no plano, sem `cycleDay` no corpo), sem mudar o que é afirmado.
    - **EXPECTED OUTCOME**: todos PASSAM (sem regressão).
    - Conferir que nenhum teste existente foi removido ou enfraquecido: comparar a contagem com a linha de base (219 unitários e 41 de integração) e justificar cada diferença.
    - **Portão de fase:** `clean test integrationTest jacocoTestCoverageVerification`. Informar totais, pulados (deve ser zero) e cobertura de linha (meta de 80%). Aguardar aprovação.
    - _Requirements: 3.1, 3.2, 3.3, 3.4, 3.5, 3.6, 3.7, 3.8, 3.9, 3.10_

- [ ] 5. Fase 8: escrever o teste exploratório da renomeação IR para IM e I para DH (código NÃO renomeado)
  - **Pré-requisitos:** (1) a regra do intervalo concluída (tarefa 4 aprovada). Esta fase já escreve os **nomes novos** confirmados na Fase 0. **Não iniciar antes de a tarefa 4 estar aprovada.**
  - **Property 1: Bug Condition** - contrato do IM e do DH no lugar da IR e do I (rota, campo, pré-condição, resposta do balanço e OpenAPI)
  - **CRITICAL**: este teste DEVE FALHAR no código atual (regra do intervalo pronta, nomes do IM e do DH ainda antigos). A falha confirma a causa 7 do `design.md`.
  - **NÃO corrigir o teste nem o código quando falhar.**
  - **GOAL**: confirmar que o contrato atual ainda expõe os conceitos antigos. Condição: `X.usaContratoIR` e `X.usaContratoI` em `isBugCondition`.
  - **Scoped PBT Approach:** defeito determinístico. Escopar aos casos concretos do design (seção "Exploratory Bug Condition Checking", casos 7 a 9) e do anexo (cenários 3.1 e 3.2 com IM = 0 e IM = 40).
  - Criar `src/test/java/com/irrigation/presentation/ManualIrrigationContractBugConditionIntegrationTest.java` (`@Tag("integration")`, base `PostgresIntegrationTest`), afirmando os valores **esperados**:
    - **Caso 1, rota nova:** `POST /api/v1/areas/{areaId}/manual-irrigation` com `{"date":"2026-04-01","manualIrrigationMm":0}` responde 200. Falha esperada: a rota não existe. **Registrar o status obtido (404 ou 405)**: é evidência antecipada do risco do `POST` em rota inexistente (ver 6.3, rota antiga removida).
    - **Caso 2, pré-condição:** dia sem IM gera 422 com `MANUAL_IRRIGATION_MISSING` e "Não há Irrigação Manual da área na data 2026-04-03". Falha esperada: devolve `APPLIED_IRRIGATION_MISSING` e "Irrigação Real".
    - **Caso 3, resposta do balanço:** `inputs.manualIrrigationMm` e `results.waterDeficitMm` presentes; `inputs.appliedIrrigationMm` e `results.idealIrrigationMm` ausentes. Falha esperada: o inverso.
    - **Caso 4, OpenAPI:** `/v3/api-docs` não contém `applied-irrigation`, `appliedIrrigation`, `AppliedIrrigation`, `APPLIED_IRRIGATION`, `idealIrrigation`, `ideal_irrigation`, "Irrigação real", "Irrigação Real" nem "Irrigação ideal" (em nenhum ponto do JSON) e contém `/api/v1/areas/{areaId}/manual-irrigation`, `manualIrrigationMm` e `waterDeficitMm`. Não contém `/water-deficit` (o DH não tem endpoint). Falha esperada: o inverso. `irrigationRecommended` continua permitido.
  - Rodar só esta classe: `.\gradlew.bat integrationTest --tests "*ManualIrrigationContractBugConditionIntegrationTest" --no-daemon --console=plain`, com Docker.
  - **EXPECTED OUTCOME**: os casos 1 a 4 FALHAM. Registrar os contraexemplos (status e corpos obtidos contra esperados).
  - Se o caso 1 já responder 200 em `/manual-irrigation`, a premissa de que a rota não existe está refutada: parar e reanalisar com o usuário.
  - Marcar a classe com `@Disabled("Exploração do defeito; reativada na tarefa 6.6")` depois de documentar a falha. O `@Disabled` fica **entre as tarefas 5 e 6.6**.
  - **Baseline da preservação do IM antes da renomeação:** rodar os testes do IM da tarefa 3 (faixa, escala, zero, upsert, data futura, 404, período, pré-condição) na suíte atual e registrar a contagem. É o número de comparação da tarefa 6.7. Não escrever teste novo aqui.
  - **Portão de fase:** `clean test integrationTest jacocoTestCoverageVerification` com Docker. Informar a falha dos casos 1 a 4 (rodados antes do `@Disabled`), os totais com a classe desabilitada, a contagem de baseline do IM e a cobertura. Aguardar aprovação.
  - _Requirements: 1.8, 1.9, 2.13, 2.14, 2.15_

- [ ] 6. Fase 9: renomeação IR para IM e I para DH (migração V8 e código, mudança mecânica sem alterar valores)
  - **Pré-requisitos:** Fase 8 aprovada.
  - **PORTÃO ÚNICO DESTA FASE.** A V8 e o código renomeado **precisam sair no mesmo release**. Com `spring.jpa.hibernate.ddl-auto: validate` (em `application.yml` e `application-test.yml`), a aplicação não sobe se as entidades citarem nomes que o banco não tem, nem se o banco já tiver a V8 e as entidades ainda citarem os nomes antigos. Por isso as sub-tarefas 6.1 a 6.5 **não têm portão próprio**: o estado intermediário (V8 sem código, ou código sem V8) não é entregável e não deve ser tratado como verde. Entre elas, rodar apenas as verificações parciais indicadas (compilação, `test` e a classe da migração) para orientar o trabalho, sem pedir aprovação. O único portão é o da 6.8.
  - A renomeação é só de nomes: nenhum valor, fórmula, faixa ou escala muda, e a V8 só faz `RENAME`. Nenhuma lógica nova.
  - Usar renomeação semântica (ferramenta de refatoração) para classes e membros e conferir por busca textual. Para os testes que montam o IM ou leem o DH, mudar só nomes e rotas, nunca os valores esperados.

  - [ ] 6.1 Migração V8 e teste de migração (dados e trigger preservados)
    - Criar `src/main/resources/db/migration/V8__rename_applied_irrigation_to_manual_irrigation_and_ideal_irrigation_to_water_deficit.sql` conforme o `design.md` (seção "Migração V8"), **só com `RENAME`**, em duas frentes:
      - **(a) Entrada, IR vira IM:** tabela `applied_irrigation` → `manual_irrigation`; colunas `applied_irrigation_mm` → `manual_irrigation_mm` e `irrigation_date` → `manual_irrigation_date` `[DD-09]`; constraints `applied_irrigation_pkey`, `fk_applied_irrigation_area`, `uq_applied_irrigation_area_date` e `chk_applied_irrigation_mm` e o trigger `trg_applied_irrigation_updated_at` com os nomes da tabela de mapeamento acima.
      - **(b) Snapshot de `daily_water_balance`:** `RENAME COLUMN applied_irrigation_mm TO manual_irrigation_mm` e `RENAME COLUMN ideal_irrigation_mm TO water_deficit_mm`.
    - **Sem `UPDATE`, sem `DELETE`, sem `DROP` e sem recriar as funções** `reject_daily_water_balance_update`, `reject_daily_water_balance_delete` e `set_updated_at`: o design verificou na V6 que elas só citam `is_current` e comparam `to_jsonb(OLD)` com `to_jsonb(NEW)`. **Não editar V1 a V7** (checksums do Flyway).
    - Criar `ManualIrrigationRenameMigrationIntegrationTest` (`@Tag("integration")`), que parte de dados da **V7**: uma área, um plano, registros em `applied_irrigation` (valor 0, valor com 3 casas como 2,750, duas datas) e balanços em `daily_water_balance` (inclusive revisão não corrente, com `applied_irrigation_mm` e `ideal_irrigation_mm` diferentes de zero). Guardar antes da V8: contagem, `id`, `area_id`, datas, valores, `created_at` e `updated_at` da tabela da entrada; todas as colunas dos balanços (em `to_jsonb`, com as duas chaves renomeadas mapeadas para os nomes novos na comparação); e `pg_get_functiondef` das três funções. Aplicar a V8 e provar:
      - `applied_irrigation` não existe e `manual_irrigation` tem as mesmas linhas, ids, datas e valores (`manual_irrigation_date`, `manual_irrigation_mm`), com `created_at` e `updated_at` iguais (a V8 não faz `UPDATE`);
      - em `daily_water_balance`, `manual_irrigation_mm` tem exatamente os valores antigos de `applied_irrigation_mm` e `water_deficit_mm` tem exatamente os de `ideal_irrigation_mm`, linha a linha, e as demais colunas ficam iguais;
      - **trigger de imutabilidade:** `UPDATE` de qualquer coluna (inclusive `manual_irrigation_mm` e `water_deficit_mm`) recusado com `immutable_daily_water_balance` e SQLSTATE 23000; `DELETE` recusado; `is_current` true → false aceito; os dois triggers de `daily_water_balance` continuam em `pg_trigger`;
      - **`pg_get_functiondef` das funções do trigger e de `set_updated_at` idêntico antes e depois da V8**;
      - nenhuma tabela, coluna, constraint, índice, trigger ou sequência com `applied_irrigation` ou `ideal_irrigation` no nome em `pg_class`, `pg_attribute`, `pg_constraint` e `pg_trigger` (consulta única ao catálogo), e existência dos nomes novos;
      - **colisão de nomes:** consulta a `pg_constraint` garantindo que **nenhuma constraint de `daily_water_balance` contém `manual_irrigation`** no nome (senão o tradutor de FK traduziria a exclusão de área bloqueada por balanço como "irrigações manuais"), e que nenhuma constraint da tabela `manual_irrigation` contém `management_plan`, `daily_weather` nem `water_balance`;
      - comportamento sob os nomes novos: `uq_manual_irrigation_area_date` recusa duplicata, `chk_manual_irrigation_mm` recusa negativo e aceita zero, `fk_manual_irrigation_area` recusa área inexistente, e `UPDATE` na tabela da entrada atualiza `updated_at` (trigger renomeado);
      - checksums de V1 a V7 inalterados e histórico do Flyway de 1 a 8 sem falha; a V8 em banco **vazio** também termina sem erro.
    - Opcional, se viável sem fixture nova: falha atômica da V8 (se um `RENAME` falhar, nenhum dos anteriores permanece), no padrão de `V99__broken_migration.sql`.
    - Revisar os testes de migração históricos (`DailyWaterBalanceMigrationIntegrationTest`, `ManagementPlanMigrationIntegrationTest`): **mantêm os nomes antigos** onde migram só até V4, V5, V6 ou V7 (estado de origem). Atualizar apenas o que roda sobre o esquema final (lista de tabelas, número da última versão do histórico: agora 1 a 8).
    - Verificação parcial (sem portão): `.\gradlew.bat integrationTest --tests "*ManualIrrigationRenameMigrationIntegrationTest" --no-daemon --console=plain`. Essa classe usa o Flyway direto e não sobe a aplicação. Os demais testes de integração só voltam a passar depois de 6.2 e 6.3.
    - _Bug_Condition: isBugCondition(input) where input.usaContratoIR OR input.usaContratoI (tabela e colunas)_
    - _Expected_Behavior: Properties 8 e 9 do design (dados e imutabilidade intactos)_
    - _Preservation: 3.4 (imutabilidade), 3.10 (valores do IM), 3.11 (valores gravados)_
    - _Requirements: 2.14, 2.15, 3.4, 3.10, 3.11_

  - [ ] 6.2 Renomeação em domínio, aplicação e persistência (código e testes que compilam juntos)
    - **Domínio:** `AppliedIrrigationDepth` → `ManualIrrigationDepth` (mesmas regras: 0 a 1.000, até 2 casas, zero válido; mensagens "irrigação manual ..."); `AppliedIrrigation` → `ManualIrrigation`; `AppliedIrrigationRepository` → `ManualIrrigationRepository` (mesmos métodos `upsert`, `findByAreaAndDate`, `findByAreaAndPeriod`); `WaterBalanceInputs.appliedIrrigation` → `manualIrrigation` (mensagem de nulo "IM não pode ser nula", `@param` "IM, irrigação manual aplicada no dia (mm)"); `WaterBalanceResult.idealIrrigation` → `waterDeficit` (Javadoc "DH: `AFDi − AFDf` no `cycleDay = 1` e `(CAD × F) − AFDf` a partir do `cycleDay = 2`; com sinal, sem arredondamento"); Javadoc de `DailyWaterBalance` ("ETP, P, IM, CC, ..."). O calculador usa `in.manualIrrigation().value()` em AFDf e `waterDeficit` na recomendação, no Operating_Time e na construção do resultado, com os mesmos valores.
    - **Pré-condição:** `PreconditionsNotMetException.Code.APPLIED_IRRIGATION_MISSING` → `MANUAL_IRRIGATION_MISSING`, mensagem "Não há Irrigação Manual da área na data ...", mesma posição no enum e mesma regra de agregação (`fields` vazio). Zero continua contando como presente.
    - **Serviço do IM:** `AppliedIrrigationService` → `ManualIrrigationService` (entidade "Irrigação manual"; mesmas verificações: validação 400, área 404, data não posterior à atual em UTC, período de até 366 dias); mensagens de violação "irrigação manual não pode ser negativa", "deve ser no máximo 1.000 mm", "deve ter no máximo 2 casas decimais", com o campo da violação `manualIrrigationMm`. `AppliedIrrigationInput/Output` → `ManualIrrigationInput/Output`. `WaterBalanceService`: `ManualIrrigationRepository manualIrrigationRepository`, `DayData.manualIrrigation`, Javadoc "Irrigação Manual". `WaterBalanceOutput.appliedIrrigationMm` → `manualIrrigationMm` e `idealIrrigationMm` → `waterDeficitMm`, com `PresentationRounding.roundMm` aplicado igual aos dois.
    - **Persistência:** `AppliedIrrigationEntity` → `ManualIrrigationEntity` (`@Table(name = "manual_irrigation")`, `@Column(name = "manual_irrigation_date")` no campo `manualIrrigationDate`, `@Column(name = "manual_irrigation_mm", precision = 8, scale = 3)` no campo `manualIrrigationMm`); `DailyWaterBalanceEntity.appliedIrrigationMm` → `manualIrrigationMm` (`@Column(name = "manual_irrigation_mm", nullable = false, updatable = false, precision = 8, scale = 3)`) e `idealIrrigationMm` → `waterDeficitMm` (`@Column(name = "water_deficit_mm", nullable = false, updatable = false)`); `AppliedIrrigationJpaRepository` → `ManualIrrigationJpaRepository` (o `upsert` nativo passa a `INSERT INTO manual_irrigation (id, area_id, manual_irrigation_date, manual_irrigation_mm) ... ON CONFLICT (area_id, manual_irrigation_date)`, e métodos derivados que citam `irrigationDate` passam a `manualIrrigationDate`); `AppliedIrrigationRepositoryAdapter` → `ManualIrrigationRepositoryAdapter`; `AppliedIrrigationPersistenceMapper` → `ManualIrrigationPersistenceMapper`; `DailyWaterBalancePersistenceMapper` com `ManualIrrigationDepth`, `getManualIrrigationMm`/`setManualIrrigationMm` e `getWaterDeficitMm`/`setWaterDeficitMm`.
    - **`ForeignKeyViolationTranslator` e mensagem de exclusão de área `[DD-10]`:** trocar o ramo `applied_irrigation` → "irrigações reais" por `manual_irrigation` → "irrigações manuais"; remover a checagem do nome antigo. A ordem fica `management_plan`, `daily_weather`, `manual_irrigation`, `water_balance`, `recommendation`. Conferir que as constraints da tabela renomeada não contêm `management_plan`, `daily_weather` nem `water_balance`, e que nenhuma constraint de `daily_water_balance` contém `manual_irrigation`.
    - O IM continua **sem** entrar na referência do intervalo: nenhuma classe renomeada trata IM positivo como irrigação ou como referência `[PA-19]`.
    - **Em conjunto com a V8 (6.1):** esta sub-tarefa muda os nomes de tabela e coluna das entidades, então só sobe junto com a V8.
    - Verificação parcial (sem portão): `.\gradlew.bat compileJava compileTestJava test --no-daemon --console=plain`.
    - _Bug_Condition: isBugCondition(input) where input.usaContratoIR OR input.usaContratoI (nomes em domínio, serviço e persistência)_
    - _Expected_Behavior: Properties 7 e 8 do design_
    - _Preservation: 3.1 (fórmula de AFDf), 3.2 (Operating_Time), 3.8, 3.10 (faixa, escala, upsert, zero presente)_
    - _Requirements: 2.13, 2.14, 2.15, 3.1, 3.2, 3.8, 3.10_

  - [ ] 6.3 API: controlador, DTOs, OpenAPI, pré-condição na resposta e endpoint antigo removido
    - `AppliedIrrigationController` → `ManualIrrigationController`, `@RequestMapping("/api/v1/areas/{areaId}/manual-irrigation")`, `@Tag(name = "Irrigação manual", description = "Irrigação manual (IM) informada por dia e área, usada em AFDf")`. `POST` com upsert e data no corpo (200 com o registro persistido) e `GET ?from&to` (até 366 dias), como hoje.
    - `AppliedIrrigationRequest/Response` → `ManualIrrigationRequest/Response` (`date`, `manualIrrigationMm`); `AppliedIrrigationDtoMapper` → `ManualIrrigationDtoMapper` (MapStruct, `unmappedTargetPolicy = ERROR`).
    - **OpenAPI:** `@Operation` do `POST` ("Registra a irrigação manual de um dia (upsert)") e do `GET` ("Lista a irrigação manual de um período"); `@Schema` de `manualIrrigationMm` ("Irrigação manual IM em mm, de 0 a 1.000, até 2 casas decimais; zero é válido", exemplo `12.50`); `@Operation` de `/water-balance/calculate` ("Exige meteorologia, irrigação manual, plano de manejo e dados de solo e cultura"); `DailyWaterBalanceResponse.InputsResponse.appliedIrrigationMm` → `manualIrrigationMm` ("Irrigação manual IM em mm") e `ResultsResponse.idealIrrigationMm` → `waterDeficitMm` ("Déficit hídrico DH (resultado) em mm"); Javadoc da classe distinguindo `waterDeficitMm` (DH, resultado) de `manualIrrigationMm` (IM, entrada).
    - **Não há endpoint de DH.** O DH só aparece em `results.waterDeficitMm` da resposta do balanço. Um corpo com `waterDeficitMm` enviado a `/manual-irrigation` não é lido como entrada: `manualIrrigationMm` ausente gera 400 com violação nesse campo.
    - **Endpoint antigo removido (404) `[PA-13]`:** sem controlador, sem alias e sem aceitar `appliedIrrigationMm`. Os campos `inputs.appliedIrrigationMm` e `results.idealIrrigationMm` também somem da resposta. Um corpo com `appliedIrrigationMm` enviado à rota nova gera 400 com violação em `manualIrrigationMm` (campo ausente).
    - **Teste do endpoint antigo, `GET` e `POST`:** `GET` e `POST` em `/api/v1/areas/{areaId}/applied-irrigation` devem responder 404, e o `POST` não pode gravar nada em `manual_irrigation`. **Atenção ao risco:** o handler de recursos estáticos do Spring Boot pode responder **405** ao `POST` em rota inexistente. **Se der 405, PARAR e consultar o usuário** (usar `user_input`). Não ajustar o teste para aceitar 405 e não mexer no `GlobalExceptionHandler` por conta própria. Opções a apresentar: aceitar 405 na rota removida (contraria o "404" assumido no PA-13) ou tratar `HttpRequestMethodNotSupportedException` de rota sem mapeamento como 404 no `GlobalExceptionHandler`. O status observado no caso 1 da Fase 8 já é evidência do comportamento esperado.
    - Verificação parcial (sem portão): `compileJava compileTestJava test`.
    - _Bug_Condition: isBugCondition(input) where input.usaContratoIR OR input.usaContratoI (rota, campos, tag e exemplos)_
    - _Expected_Behavior: Properties 7 e 8 do design (rota nova, campos novos, rota antiga 404, OpenAPI sem menção antiga)_
    - _Preservation: 3.8, 3.10 (contrato do IM muda só nos nomes)_
    - _Requirements: 2.13, 2.14, 2.15, 3.8, 3.10_

  - [ ] 6.4 Testes existentes, suporte e fixtures (renomeação, sem mudar valores esperados)
    - A lista abaixo vem do `design.md` (seção "Testes existentes que mudam pela renomeação IR para IM e I para DH"). Entre parênteses, o número de ocorrências por arquivo no código atual: **IR** = `applied_irrigation`, `AppliedIrrigation`, `applied-irrigation`, `appliedIrrigation`, `APPLIED_IRRIGATION`, `SCENARIO_A_IRRIGATION`, "Irrigação Real"; **I** = `ideal`. **A busca textual decide a lista final.** Todos em `src/test/java/com/irrigation/` salvo indicação.
    - **Domínio:** `domain/model/WaterBalanceValueObjectsTest` (IR 3); `domain/waterbalance/AfdContinuityPropertyTest` (IR 2), `EtcCadExactnessPropertyTest` (IR 2), `FirstDayAfdInitialPropertyTest` (IR 3), `OperatingTimePropertyTest` (IR 2, I 3), `RecommendationRulePropertyTest` (IR 7, I 15), `WaterBalanceArbitraries` (IR 2), `WaterBalanceConservationPropertyTest` (IR 2, I 2), `WaterBalanceEdgeCasesTest` (IR 4, I 6), `WaterBalanceScenariosTest` (IR 3, I 12), `CalculatorDeterminismPropertyTest` (I 2). `appliedIrrigation` → `manualIrrigation` no construtor de `WaterBalanceInputs`; `idealIrrigation` → `waterDeficit` nas asserções; geradores de IM com a mesma faixa.
    - **Serviço:** `application/service/AppliedIrrigationServiceTest` (IR 43), renomeado para `ManualIrrigationServiceTest`, com mensagens e campo `manualIrrigationMm`; `WaterBalanceServiceTest` (IR 13, I 9), `WaterBalanceReprocessTest` (IR 2, I 3), `WaterBalanceQueryServiceTest` (I 1), `WaterBalanceServiceHarness` (IR 6), `WaterBalanceConcurrencyIntegrationTest` (IR 5), `CompleteViolationCollectionPropertyTest` (IR 17), `HistoryImmutabilityPropertyTest` (IR 2), `PeriodQueryPropertyTest` (IR 13), `PreconditionsAggregationPropertyTest` (IR 7), `ReprocessChainEquivalencePropertyTest` (IR 4, I 2).
    - **Aplicação:** `application/DailyInputsUniquenessPropertyTest` (IR 14), `application/RangeLimitsPropertyTest` (IR 16), `application/waterbalance/PresentationPolicyPropertyTest` (IR 3). A política de apresentação não muda.
    - **Persistência:** `infrastructure/persistence/WaterBalanceInputsPersistenceIntegrationTest` (IR 27), `mapper/BalancePersistenceRoundTripPropertyTest` (IR 4, I 2), `mapper/DailyWaterBalancePersistenceMapperTest` (IR 4, I 12), `mapper/WaterBalanceInputsPersistenceMappersTest` (IR 23), `repository/DailyWaterBalancePersistenceIntegrationTest` (IR 4, I 2; a verificação de nomes de FK da linha 411, `doesNotContain("management_plan", "daily_weather", "applied_irrigation")`, passa a `"manual_irrigation"`), `repository/ForeignKeyViolationTranslatorTest` (IR 3; `fk_manual_irrigation_area` → "irrigações manuais", o nome antigo deixa de ter ramo próprio e o teste afirma a ordem do tradutor).
    - **Migração (históricos):** `infrastructure/persistence/DailyWaterBalanceMigrationIntegrationTest` (IR 10, I 3) e `ManagementPlanMigrationIntegrationTest` (IR 13) **mantêm o nome antigo** nos trechos que migram só até V4, V5, V6 ou V7 (estado de origem, inclusive `ideal_irrigation_mm` e `applied_irrigation_mm` inseridos no esquema da V6). Mudam só os trechos sobre o esquema final (lista de tabelas da linha 31 e o número da última versão do histórico).
    - **API:** `presentation/controller/AppliedIrrigationControllerTest` (IR 26), renomeado para `ManualIrrigationControllerTest` (rota `/manual-irrigation`, campo `manualIrrigationMm`); `presentation/controller/WaterBalanceControllerTest` (IR 11, I 4) e `presentation/advice/GlobalExceptionHandlerWaterBalanceErrorsTest` (IR 2): `inputs.manualIrrigationMm`, `results.waterDeficitMm` e `MANUAL_IRRIGATION_MISSING`; o teste `calculateKeepsIdealIrrigationAndAppliedIrrigationDistinct` passa a manter `waterDeficitMm` e `manualIrrigationMm` distintos.
    - **API (integração):** `presentation/BackwardCompatibilityApiIntegrationTest` (IR 1; linha 287, lista de rotas de entradas: a rota antiga sai da lista e entra o caso do 404), `WaterBalanceCycleApiIntegrationTest` (IR 3, I 9), `WaterBalanceErrorsApiIntegrationTest` (IR 6; o teste `missingAppliedIrrigationReturns422AndZeroIrrigationCountsAsPresent` vira `missingManualIrrigationReturns422AndZeroIrrigationCountsAsPresent`, e a lista de tabelas limpas da linha 281 usa `manual_irrigation`), `WaterBalanceReprocessApiIntegrationTest` (IR 2, I 5). Leituras de `ideal_irrigation_mm` e `results.idealIrrigationMm` passam a `water_deficit_mm` e `results.waterDeficitMm`.
    - **Suporte:** `support/InMemoryAppliedIrrigationRepository` (IR 15), renomeado para `InMemoryManualIrrigationRepository`, implementa `ManualIrrigationRepository` com o mesmo upsert de id estável; `support/TestData` (IR 18, I 1): `appliedIrrigation`, `appliedIrrigationInput` e `scenarioAppliedIrrigations` viram `manualIrrigation`, `manualIrrigationInput` e `scenarioManualIrrigations`; `SCENARIO_A_IRRIGATION` vira `SCENARIO_A_MANUAL_IRRIGATION` (mesmos valores) e `SCENARIO_A_IDEAL_IRRIGATION` vira `SCENARIO_A_WATER_DEFICIT` (só o nome muda aqui: os valores já mudaram pela regra do intervalo na 4.4; `SCENARIO_A_CYCLE_DAYS` já deixou de existir); `support/RangeSpec` (IR 3).
    - **Fixtures SQL:** `src/test/resources/db/failing-migration/V99__broken_migration.sql` e `failing-partial-migration/V99__partially_applied.sql` não têm menção antiga e **não mudam**. Os `INSERT` e `DELETE` SQL inline dos testes de migração e de balanço são tratados nas linhas acima.
    - **Testes novos da regra (Fases 3 a 7) que usam o nome antigo:** `WaterBalanceTrIntervalBugConditionTest`, `TrIntervalPreservationPropertyTest`, os testes de referência e de reprocessamento da 4.3 e os de ponta a ponta da 4.5 mudam só os nomes do IM e do DH, pelos auxiliares do `TestData`, pelo auxiliar de acesso ao DH e pelas constantes de rota e campo.
    - Nenhum valor esperado muda. Se um teste só passar mudando um valor, parar e reportar.
    - Verificação parcial (sem portão): `compileJava compileTestJava test`.
    - _Preservation: 3.1, 3.8, 3.10, 3.11 (os mesmos valores esperados sob os nomes novos)_
    - _Requirements: 2.14, 2.15, 3.1, 3.8, 3.10, 3.11_

  - [ ] 6.5 Testes novos da renomeação
    - **Endpoint novo** (`ManualIrrigationApiIntegrationTest`, novo, `@Tag("integration")`): `POST /manual-irrigation` com 200 no upsert (cria e substitui com o mesmo id); `GET ?from&to` por período em ordem crescente; 400 com `violations[]` em `manualIrrigationMm` (ausente, negativo, acima de 1.000, mais de 2 casas) e em `date` (ausente, futura); **404 em área inexistente**; período inválido (`from` > `to`, mais de 366 dias).
    - **Endpoint antigo** (mesma classe): `GET` e `POST` em `/applied-irrigation` com 404 (ver a regra de parada na 6.3 se o `POST` der 405), sem gravar nada em `manual_irrigation`.
    - **Testes unitários novos:** `ManualIrrigationDepth` (aceita 0 e 1.000, rejeita negativo, acima de 1.000 e mais de 2 casas; mensagens "irrigação manual ..."), `ManualIrrigation`, `ManualIrrigationPersistenceMapper` (round-trip com `manualIrrigationDate` e `manualIrrigationMm`), `ManualIrrigationService`, `ManualIrrigationController` (MockMvc) e `ForeignKeyViolationTranslatorTest` (casos de colisão de nomes e ordem).
    - **Pré-condição `MANUAL_IRRIGATION_MISSING`:** dia sem IM gera 422 com o código novo e a mensagem "Não há Irrigação Manual da área na data ..."; o código antigo não aparece; **IM = 0 registrado conta como presente** (cálculo com 201); a agregação com `WEATHER_MISSING` e demais códigos mantém a ordem (em `WaterBalanceErrorsApiIntegrationTest` e `WaterBalanceServiceTest`).
    - **`results.waterDeficitMm` na resposta:** o `POST .../calculate` e o `GET` do balanço devolvem `results.waterDeficitMm` com o DH do dia (por exemplo 16,00 em 16/04, cenário 3.1) e não devolvem `results.idealIrrigationMm` (em `WaterBalanceCycleApiIntegrationTest` e `WaterBalanceControllerTest`).
    - **OpenAPI sem menção antiga** (`OpenApiTerminologyIntegrationTest`, novo): `GET /v3/api-docs` não contém, em nenhum ponto do JSON (paths, schemas, descrições, exemplos, tags), `applied-irrigation`, `appliedIrrigation`, `AppliedIrrigation`, `APPLIED_IRRIGATION`, `idealIrrigation`, `ideal_irrigation`, `Irrigação real`, `irrigação real`, `Irrigação Real` nem `Irrigação ideal`; contém `/api/v1/areas/{areaId}/manual-irrigation`, `manualIrrigationMm`, `waterDeficitMm` e, se o enum de códigos estiver no esquema, `MANUAL_IRRIGATION_MISSING`. **Não contém `/water-deficit`** (o DH não tem endpoint). O teste verifica o JSON inteiro. `irrigationRecommended` continua permitido (é a recomendação).
    - **Propriedade "IM não é irrigação nem referência do intervalo"** (já escrita na 4.3, agora com os nomes novos): reexecutar e confirmar. Acrescentar a variante pela rota nova (IM = 40 em 19/04 via `/manual-irrigation` não muda a referência de 20/04).
    - **Cenários 3.1 e 3.2 pela rota nova** (os testes da 4.5 adaptados): IM = 0 e IM = 40 em 19/04 via `/manual-irrigation`, com os valores de AFDf, DH, recomendação e referência do anexo. **Reprocessamento com IM corrigido** (cenário 3.4) pela rota nova.
    - **Leitura de balanço gravado antes da V8 pela API:** inserir via SQL, em V7, um balanço com IM 2,750 e `ideal_irrigation_mm` 8,000, aplicar a V8, subir a aplicação e consultar `GET .../water-balance/{date}`: `inputs.manualIrrigationMm = 2.75`, `results.waterDeficitMm = 8.00` (apresentação) e nenhum campo antigo.
    - **Exclusão de área:** `DELETE` da área com registro de IM responde 422 com "irrigações manuais" na mensagem (`fk_manual_irrigation_area`) `[DD-10]`; com balanço gravado, "balanços hídricos".
    - **Terminologia antiga fora do código:** busca textual `applied_irrigation|AppliedIrrigation|applied-irrigation|appliedIrrigation|APPLIED_IRRIGATION|idealIrrigation|ideal_irrigation|idealIrrigationMm|Irrigação Real` em `src/main`, `src/test`, `README.md` e `docs/`. Só podem sobrar as migrações V1 a V6 (históricas, imutáveis por checksum), os testes de migração que partem de V4, V5, V6 ou V7 com o nome antigo como estado de origem, o teste da V8, e trechos que descrevem o antigo → novo. Busca complementar: `water_deficit`, `daily_water_deficit`, `/water-deficit`, `WaterDeficit` e `WATER_DEFICIT_MISSING` **só podem aparecer como nome do resultado** (`water_deficit_mm`, `waterDeficitMm`, `waterDeficit`), nunca como nome da entrada. Registrar o resultado das buscas no relatório. O `README.md` e `docs/` são tratados na Fase 10, então a busca neles só fecha depois dela.
    - Verificação parcial (sem portão): `.\gradlew.bat clean test integrationTest --no-daemon --console=plain` com Docker.
    - _Bug_Condition: isBugCondition(input) where input.usaContratoIR OR input.usaContratoI_
    - _Expected_Behavior: Properties 7, 8 e 9 do design_
    - _Preservation: 3.4, 3.8, 3.10, 3.11_
    - _Requirements: 2.13, 2.14, 2.15, 3.4, 3.8, 3.10, 3.11_

  - [ ] 6.6 Verificar que o teste exploratório da renomeação agora passa
    - **Property 1: Expected Behavior** - contrato do IM e do DH no lugar da IR e do I
    - **IMPORTANT**: reexecutar o MESMO teste da tarefa 5. Não escrever teste novo.
    - Remover o `@Disabled` de `ManualIrrigationContractBugConditionIntegrationTest` e rodar a classe.
    - **EXPECTED OUTCOME**: os casos 1 a 4 PASSAM (confirma a renomeação). A classe passa a ser teste de regressão permanente.
    - _Requirements: 2.13, 2.14, 2.15_

  - [ ] 6.7 Verificar que os testes de preservação continuam passando
    - **Property 2: Preservation** - IM e DH com os mesmos valores, imutabilidade e fluxo inalterados
    - **IMPORTANT**: reexecutar os MESMOS testes da tarefa 3 (já renomeados na 6.4) e os da 4.7. Não escrever testes novos.
    - **EXPECTED OUTCOME**: todos PASSAM. Comparar a contagem dos testes do IM com a de baseline da Fase 8 e justificar qualquer diferença. Nenhum teste removido ou enfraquecido.
    - _Requirements: 3.1, 3.4, 3.8, 3.10, 3.11_

  - [ ] 6.8 Portão único da Fase 9
    - Rodar `clean test integrationTest jacocoTestCoverageVerification` com Docker aberto, **depois** de 6.1 a 6.7 e com a V8 e o código no mesmo estado.
    - Conferir em `build/test-results` totais, falhas, erros e pulados (**pulados devem ser zero**) e a cobertura de linha da tarefa `test` (meta de 80%, base de 88,7%). Informar os números.
    - Informar: a evidência da V8 (dados e funções do trigger preservados, nomes do catálogo, nenhuma constraint de `daily_water_balance` com `manual_irrigation`, checksums de V1 a V7), o resultado do teste GET e POST do endpoint antigo (e se foi preciso consultar o usuário sobre o 405), o OpenAPI sem menção antiga, o resultado da busca textual pelos nomes antigos e a lista dos arquivos de teste que mudaram, com as contagens de ocorrências da 6.4.
    - Lembrar ao usuário que V7, V8 e o código precisam ser entregues no mesmo release e que a V8 não tem `undo` (rollback manual por `RENAME` inverso, descrito na Fase 10).
    - Aguardar aprovação.
    - _Requirements: 2.13, 2.14, 2.15, 3.4, 3.8, 3.10, 3.11_

- [ ] 7. Fase 10: atualizar a documentação (spec anterior, README, ADRs e `bugfix.md`)
  - Documentação em pt-br. Não alterar código.
  - **Spec anterior** `.kiro/specs/irrigation-water-balance-module/` (`requirements.md`, `design.md`, `tasks.md`): trocar **IR por IM** (Irrigação Real → Irrigação Manual) e **I por DH** (Irrigação Ideal → Déficit Hídrico) no glossário, nos requisitos, nas fórmulas e nos exemplos. Cobrir o Glossário (TR; IR vira IM; I vira DH), os Requisitos 4, 6, 7 (itens 1 e 4), 8.3, 9 (itens 1, 2 e 6), 11, 12.1 e 13, a tabela de colunas (`ideal_irrigation_mm`, `applied_irrigation_mm`), os DTOs (`idealIrrigationMm`, `appliedIrrigationMm`), o fluxo Mermaid, DP-03 (resolvido: TR é parâmetro do plano, de 1 a 10), A-04 (substituída por esta spec), o design (`CycleDay`, DTOs, diagramas de sequência, enum, OpenAPI) e o `tasks.md` (por exemplo a tarefa 19.1; nota de que a regra e a renomeação foram alteradas por esta spec, sem desmarcar fases já concluídas). Conferir por busca que não sobra "IR" nem "I" como nome de conceito, exceto onde se descreve o antigo → novo. Chamar `validate_spec_format` nos três arquivos alterados.
  - **README.md** (linhas citadas no `design.md`, a conferir com a busca):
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
    - exemplo de resposta com versão "2.0", `cycleDay`, `minIrrigationIntervalDays` e `daysSinceReference`, e o plano com `minIrrigationIntervalDays`; a regra do intervalo (referência = última recomendação; o IM não conta como irrigação para o intervalo);
    - **aviso de mudança de contrato** (rota e campos do IM e do DH, rota antiga responde 404), no formato do aviso sobre culturas, e **os scripts inversos de rollback das V7 e V8** (V8: os `RENAME` inversos; V7: remoção das colunas, constraints e índice novos), sem versioná-los em `db/migration`.
  - **ADR-006** (`docs/adr/ADR-006-balanco-hidrico-fora-do-motor-registrado.md`): registrar a mudança da versão da metodologia para "2.0" e o motivo. A busca nos ADRs 001 a 006 não encontrou "IR", "Irrigação Real" nem `applied`; repetir a busca, agora também por `ideal`, e só alterar o que ela achar. Atualizar `docs/adr/README.md` se necessário.
  - **ADR-007 (opcional, perguntar ao usuário):** `docs/adr/ADR-007-intervalo-minimo-de-rega.md` com a regra do intervalo, a referência pela última recomendação (e a alternativa descartada, o IM > 0 como referência `[PA-19]`), as decisões DD-01 a DD-10, a renomeação IR para IM e I para DH (PA-12 a PA-18) e a decisão V7 × V8 (DD-08), e listar no índice.
  - **Correção do `bugfix.md` (cláusula 3.6):** a cláusula lista as verificações do cálculo em ordem diferente da do código. Reescrever a 3.6 com a ordem real: formato (400), área (404), bloqueio por área (409), data fora de plano (422), balanço corrente já existente para a data (422), pré-condições (422) e lacuna de histórico (422). Manter o restante do texto e conferir que o `design.md` ("Unchanged Behavior" e "Preservation Checking") e as tarefas 3 e 4.5 já usam essa ordem. Chamar `validate_spec_format` em `bugfix.md`.
  - **Busca final:** repetir a busca textual por nomes antigos em `README.md` e `docs/` e registrar o resultado (só podem sobrar menções de estado antigo → novo).
  - Verificar que os exemplos do README conferem com a API de fato (executar as chamadas contra a aplicação via `docker compose up --build`, no processo gerenciado, removendo contêineres no fim, ou justificar a omissão).
  - **Portão de fase:** `clean test jacocoTestCoverageVerification` (a documentação não muda código, mas confirma que o build segue verde). Informar os números. Aguardar aprovação.
  - _Requirements: 2.1, 2.3, 2.4, 2.5, 2.6, 2.7, 2.11, 2.12, 2.13, 2.14, 2.15, 3.6_

- [ ] 8. Checkpoint final - garantir que todos os testes passam
  - Rodar a verificação completa: `clean test integrationTest jacocoTestCoverageVerification` com Docker aberto.
  - Conferir em `build/test-results` os totais, falhas, erros e pulados, e no JaCoCo a cobertura de linha da tarefa `test` (meta de 80%, base de 88,7%). Informar os números ao usuário.
  - Confirmar o estado de PA-12 a PA-19 e de DD-09 e DD-10 (respondidos, ajustados ou ainda pendentes) e listar as demais pendências: itens em aberto da spec histórica ainda não confirmados, validação explícita das credenciais e cobertura combinada de integração.
  - Perguntar ao usuário se há dúvidas ou ajustes antes de encerrar. Não marcar a spec como concluída sem a aprovação dele.
  - _Requirements: 2.1, 2.2, 2.3, 2.4, 2.5, 2.6, 2.7, 2.8, 2.9, 2.10, 2.11, 2.12, 2.13, 2.14, 2.15, 3.1, 3.2, 3.3, 3.4, 3.5, 3.6, 3.7, 3.8, 3.9, 3.10, 3.11_
