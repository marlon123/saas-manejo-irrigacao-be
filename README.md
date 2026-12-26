# irrigation-management-backend

Backend de manejo de irrigação: cadastro de áreas de cultivo, culturas (com estágios e Kc), perfis de solo e recomendações de irrigação com histórico. API REST versionada em `/api/v1`, com erros no padrão Problem Details (RFC 7807) e documentação OpenAPI.

> **Motor de cálculo sem metodologia registrada.** As fórmulas agronômicas ainda não foram definidas (Item em Aberto 1 da spec). Por isso, `POST /api/v1/recommendations/calculate` responde **422** depois de validar a requisição. Ver [ADR-002](docs/adr/ADR-002-strategy-registry-motor-de-calculo.md).

## Stack

Java 21, Spring Boot 3.3.5, Gradle 8.10.2 (Kotlin DSL, via wrapper), PostgreSQL 16, Flyway, Spring Data JPA/Hibernate, Bean Validation, MapStruct, Springdoc OpenAPI e logs JSON (logstash-logback-encoder). Testes com JUnit 5, Mockito, jqwik, ArchUnit, Testcontainers e JaCoCo.

## Pré-requisitos

| Para | Precisa de |
|---|---|
| Rodar com Docker Compose | Docker (Docker Desktop no Windows) com Compose v2 |
| Rodar localmente e desenvolver | JDK 21 e um PostgreSQL acessível (pode ser o do compose) |
| Testes de integração | JDK 21 e Docker em execução |

Não é preciso instalar o Gradle: use o wrapper (`./gradlew` no Linux e macOS, `gradlew.bat` no Windows).

## Configuração

Toda a configuração de ambiente vem de variáveis de ambiente. O repositório não contém credenciais, e **a aplicação não inicia sem `SPRING_DATASOURCE_USERNAME` e `SPRING_DATASOURCE_PASSWORD`**: não há valores padrão para elas.

Se essas variáveis faltarem, o Spring Boot repassa o texto literal ao driver, e a inicialização falha no Flyway com `password authentication failed for user "${SPRING_DATASOURCE_USERNAME}"`. O nome da variável na mensagem indica que ela não foi definida; não se trata de uma senha errada.

| Variável | Obrigatória | Padrão | Uso |
|---|---|---|---|
| `SPRING_DATASOURCE_USERNAME` | sim | — | Usuário do banco (o compose também o usa para criar o usuário no PostgreSQL) |
| `SPRING_DATASOURCE_PASSWORD` | sim | — | Senha do banco |
| `SPRING_DATASOURCE_URL` | não | `jdbc:postgresql://localhost:5432/irrigation_db` | URL JDBC. No compose, é definida para o host interno `postgresql` |
| `POSTGRES_DB` | não | `irrigation_db` | Nome do banco criado pelo compose |
| `POSTGRES_PORT` / `APP_PORT` | não | `5432` / `8080` | Portas publicadas no host pelo compose |
| `SPRING_PROFILES_ACTIVE` | não | — | `dev` ativa logs legíveis e o SQL do Hibernate. Sem perfil, os logs saem em JSON |
| `JAVA_OPTS` | não | `-XX:MaxRAMPercentage=75.0` | Opções da JVM no contêiner |

Para começar, copie o modelo e troque a senha:

```bash
cp .env.example .env            # Linux/macOS
Copy-Item .env.example .env     # Windows (PowerShell)
```

O `.env` está no `.gitignore` e no `.dockerignore`.

## Executar com Docker Compose

```bash
docker compose up --build -d
```

- O backend só inicia depois que o PostgreSQL passa no healthcheck, ou seja, quando aceita conexões TCP. Na inicialização, o Flyway aplica as migrações.
- As portas são publicadas apenas em `127.0.0.1`, para que banco e API não fiquem acessíveis pela rede local.
- O build da imagem roda `gradlew build`, que inclui os testes unitários e a meta de cobertura. Os testes de integração ficam fora do build da imagem.
- Sem `SPRING_DATASOURCE_USERNAME` ou `SPRING_DATASOURCE_PASSWORD` no `.env`, o compose recusa iniciar e diz qual variável falta.

Para verificar:

```bash
curl http://localhost:8080/api/v1/health
# {"status":"healthy","application":"healthy","database":"connected"}
```

Para parar, use `docker compose down`. Para também apagar os dados do banco, acrescente `-v`, que remove o volume `postgres-data`.

## Executar localmente (sem Docker para a aplicação)

É preciso um PostgreSQL acessível. A opção mais simples é subir só o banco do compose:

```bash
docker compose up -d postgresql
```

Depois, defina as variáveis e rode a aplicação. No PowerShell:

```powershell
$env:SPRING_DATASOURCE_USERNAME = "irrigation"
$env:SPRING_DATASOURCE_PASSWORD = "<a senha do seu .env>"
$env:SPRING_PROFILES_ACTIVE = "dev"
.\gradlew.bat bootRun
```

No Linux ou macOS:

```bash
export SPRING_DATASOURCE_USERNAME=irrigation SPRING_DATASOURCE_PASSWORD='<a senha do seu .env>' SPRING_PROFILES_ACTIVE=dev
./gradlew bootRun
```

O Spring Boot não lê o `.env` sozinho: as variáveis precisam estar no ambiente do processo.

## Comandos Gradle

| Comando | O que faz | Docker? |
|---|---|---|
| `./gradlew test` | Testes unitários, de propriedade (jqwik), de controller e de arquitetura | não |
| `./gradlew integrationTest` | Testes de integração (`@Tag("integration")`) com PostgreSQL via Testcontainers | sim |
| `./gradlew jacocoTestReport` | Relatório de cobertura em `build/reports/jacoco/test/html/index.html` | não |
| `./gradlew check` | `test` mais a verificação da meta de 80% de cobertura de linha | não |
| `./gradlew build` | `check` mais o JAR executável `build/libs/irrigation-backend.jar` | não |
| `./gradlew bootRun` | Executa a aplicação | não, mas precisa de um banco |

A cobertura é medida apenas com a tarefa `test`, para que `check` e `build` funcionem sem Docker. No Windows, use `gradlew.bat` no lugar de `./gradlew`. Se um build com falha parar em "Press any key to exit", defina `GRADLE_EXIT_CONSOLE=1`.

## API

Documentação interativa: <http://localhost:8080/swagger-ui.html>. Especificação OpenAPI em JSON: <http://localhost:8080/v3/api-docs>.

| Método | Rota | Descrição |
|---|---|---|
| POST / GET | `/api/v1/areas` | Criar / listar áreas (paginação e `sortBy=name\|areaHectares`, `direction=asc\|desc`) |
| GET / PUT / DELETE | `/api/v1/areas/{id}` | Obter / substituir / excluir (422 se houver recomendações) |
| POST / GET | `/api/v1/crops` | Criar / listar culturas com estágios (`kc` e `rootDepthMm` obrigatórios; ver [Módulo de balanço hídrico](#módulo-de-balanço-hídrico)) |
| GET / PUT / DELETE | `/api/v1/crops/{id}` | Obter / substituir / excluir |
| POST / GET | `/api/v1/soil-profiles` | Criar / listar perfis de solo |
| GET / PUT / DELETE | `/api/v1/soil-profiles/{id}` | Obter / substituir / excluir |
| POST | `/api/v1/recommendations/calculate` | Calcular e armazenar uma recomendação (hoje, 422: sem metodologia) |
| GET | `/api/v1/recommendations` | Listar, com filtros `areaId`, `dateFrom` e `dateTo` (ISO, por exemplo `2025-01-01T00:00:00`) |
| GET | `/api/v1/recommendations/{id}` | Obter uma recomendação |
| GET | `/api/v1/health` | Sempre 200, com `healthy`/`degraded` e o estado do banco |
| GET | `/actuator/health` | Para sondas de orquestração: 503 quando o banco está inacessível |

- **Paginação:** `page` começa em 0, `size` vai de 1 a 100 (padrão 20). Valores fora disso retornam 400.
- **Erros:** respostas em `application/problem+json`. Erros de validação trazem `violations[]` com `field` e `message`.
- **Datas:** em UTC.

## Módulo de balanço hídrico

Calcula, por área e por dia, o balanço hídrico (ETc, CAD, AFD inicial e final, déficit hídrico DH e tempo de funcionamento do aspersor) e guarda cada cálculo como uma revisão imutável. As fórmulas foram fornecidas pelo usuário e ficam no `WaterBalanceCalculator`, fora do `CalculationEngine`.

> **Limitação do módulo.** O `CalculationEngine` continua **sem nenhuma metodologia registrada**, e `POST /api/v1/recommendations/calculate` segue respondendo 422. O balanço hídrico não passa por esse motor. A `FakeCalculationMethod` usada nos testes devolve um resultado fixo e **não é uma metodologia**. Nenhuma fórmula agronômica além das fornecidas pelo usuário foi adicionada. A metodologia do balanço (`WATER_BALANCE_AFD`) está na versão **"5.0"** (cadeia independente por plano).

### Fluxo diário

1. **Cadastros mínimos.**
   - **Solo** (`/soil-profiles`): `soilType`, `bulkDensity` (D, g/cm³) e o par gravimétrico `fieldCapacityGravimetricPct` (CC) e `permanentWiltingPointGravimetricPct` (PMP), em %. O par é "ambos ou nenhum", e o PMP deve ser menor que a CC.
   - **Cultura** (`/crops`): `name`, `kc` e `rootDepthMm` (Z, em mm). Estágios são opcionais (0 a 20).
   - **Área** (`/areas`): apenas `name`.
2. **Plano de manejo** (`POST /areas/{areaId}/management-plans`): liga cultura e solo à área e define `fFactor` (F, adimensional, maior que 0 e até 1), `sprinklerRateMmPerHour` (obrigatória no aspersor e opcional no pivô central), `minIrrigationIntervalDays` (TR, o intervalo mínimo de rega em dias, inteiro de 1 a 10, obrigatório) e `irrigationSystem` (`SPRINKLER` ou `CENTER_PIVOT`, obrigatório), além de `startDate`, `endDate` e `active`, os três obrigatórios. Só a flag `active` define se o plano está ativo, e cada área tem no máximo um plano ativo (422 se já houver outro; não há desativação automática). `endDate` não pode ser anterior a `startDate`, e os períodos de planos da mesma área podem se sobrepor. O cálculo usa só o plano ativo.
3. **Entradas do dia:** meteorologia (`etpMm`, `precipitationMm`) e irrigação manual IM (`manualIrrigationMm`, em mm; zero quando não houve irrigação). Ambas são gravadas por upsert (mesma área e data substitui o registro).
4. **Cálculo** (`POST .../water-balance/calculate`): informa só `date`. O `cycleDay` (dia do plano) é derivado pelo sistema (`data − início do plano + 1`) e **não deve ser enviado**: um corpo com `cycleDay` recebe 400 com a violação no campo `cycleDay`. Os dias de cada plano devem ser calculados em ordem, a partir do início do plano. A data precisa estar no período do plano ativo (422 fora dele).
5. **Reprocessamento** (`POST .../water-balance/reprocess`): depois de corrigir meteorologia, IM ou cadastros, recalcula a cadeia de dias a partir de uma data e grava novas revisões.

> **Mudança de contrato nas culturas.** `kc` e `rootDepthMm` passaram a ser **obrigatórios** em `POST` e `PUT /api/v1/crops`. Clientes antigos que criavam cultura sem esses campos agora recebem 400, com `violations[]` indicando os campos. Culturas já existentes continuam legíveis, e a resposta devolve `kc` e `rootDepthMm` nulos quando não foram preenchidos. Para usá-las em um plano, é preciso atualizá-las com `PUT`; do contrário o cálculo retorna 422 com `CROP_FIELDS_MISSING`.

**Cadeia independente por plano (metodologia "5.0").** O primeiro dia de **qualquer** plano é a data de início dele. Nele, AFDi = CAD × F do plano, e nenhum balanço do plano anterior é lido nem exigido: um plano novo não precisa dos dias entre o plano anterior e ele. Nos demais dias, AFDi é a AFDf corrente do dia anterior **do mesmo plano**, sem arredondamento; faltando um dia do plano, o cálculo responde 422 com a primeira data sem balanço e o início do plano. Não há bloqueio de recomendação no primeiro dia. Antes da "5.0", a AFDi atravessava a troca de plano e o cálculo exigia todos os dias desde o início do primeiro plano da área.

### Fórmulas e regra do intervalo mínimo de rega

Todas as fórmulas foram fornecidas pelo usuário. Os valores não são arredondados no cálculo.

```
ETc  = KC × ETP
CAD  = 0,01 × (CC − PMP) × D × Z                  (CC e PMP em % gravimétrica, D em g/cm³, Z em mm)
AFDi = CAD × F                                    no primeiro dia de cada plano
     = AFDf do dia anterior do mesmo plano        nos demais dias
Op1  = (AFDi + P) − ETc
Op2  = CAD × F
Op3  = Op1 + LA do dia anterior                   (LA anterior = 0 no cycleDay = 1)
AFDf = AFDi se Op1 > AFDi; senão Op1             no cycleDay = 1
     = Op2 se Op3 > Op2; senão Op3               a partir do cycleDay = 2
LA   = IM + DH                                    no dia recomendado; senão 0
DH   = AFDi − AFDf                                no cycleDay = 1
     = (CAD × F) − AFDf                           a partir do cycleDay = 2
Tempo de funcionamento = DH ÷ taxa do aspersor    (escala 10, HALF_EVEN), só no dia recomendado
```

- **`cycleDay`** é `data − início do plano + 1`. Na troca de plano, volta a 1, e a AFDi volta a CAD × F do plano novo.
- **DH** (déficit hídrico) é sempre um resultado calculado, com sinal. Nunca é informado e não tem tabela nem rota. **IM** (irrigação manual) é a entrada do usuário, por área e data (0 a 1.000 mm, até 2 casas). O IM não entra no Op1: entra pelo LA (`IM + DH` no dia recomendado), que soma no Op3 do dia seguinte.
- **Recomenda irrigar** (metodologia "3.0" em diante) só pelo TR (`minIrrigationIntervalDays` do plano) e pelo DH, com `>=` inclusivo: TR = 1 e DH >= 2; TR = 2 e DH >= 5; TR >= 3 e DH >= 3 × TR. Não há bloqueio de primeiro dia nem referência de intervalo. `noRecommendationReason` é sempre nulo; `FIRST_DAY_OF_FIRST_CYCLE` e `MIN_IRRIGATION_INTERVAL_NOT_REACHED` só aparecem em balanços antigos.
- Cada balanço grava o TR usado (`inputs.minIrrigationIntervalDays`) e a metodologia `WATER_BALANCE_AFD` (versão vigente **"5.0"**); `inputs.daysSinceReference` é sempre nulo nos balanços novos. Alterar o TR do plano não muda balanços gravados.
- **Balanços anteriores à regra** (versão "1.0") continuam legíveis com os valores gravados, com `cycleDay`, `minIrrigationIntervalDays` e `daysSinceReference` nulos. Só o reprocessamento aplica a regra nova. Planos anteriores migraram com TR = 1.

> **Mudança de contrato no módulo de balanço hídrico.** A irrigação real (IR) passou a se chamar irrigação manual (IM), e a irrigação ideal (I) passou a se chamar déficit hídrico (DH). Os conceitos não mudaram, mas rotas, campos e códigos sim, **sem período de convivência**: `/applied-irrigation` foi substituída por `/manual-irrigation` (a rota antiga responde 404), `appliedIrrigationMm` virou `manualIrrigationMm` (inclusive em `inputs`), `results.idealIrrigationMm` virou `results.waterDeficitMm` e o código de pré-condição `APPLIED_IRRIGATION_MISSING` virou `MANUAL_IRRIGATION_MISSING`. Além disso, `POST .../water-balance/calculate` não aceita mais `cycleDay` (400), e os planos exigem `minIrrigationIntervalDays` em `POST` e `PUT` (400 se ausente). Os dados existentes foram preservados pelas migrações V7 e V8, sem alterar linhas.

### Endpoints

Todas as rotas ficam sob `/api/v1/areas/{areaId}`. Datas no formato `yyyy-MM-dd`.

| Método | Rota | Resposta | Descrição |
|---|---|---|---|
| POST | `/management-plans` | 201 | Cria um plano de manejo |
| GET | `/management-plans` | 200 | Lista os planos (início decrescente) |
| GET | `/management-plans/{planId}` | 200 | Obtém um plano (404 se for de outra área) |
| PUT | `/management-plans/{planId}` | 200 | Altera `fFactor`, `sprinklerRateMmPerHour`, `minIrrigationIntervalDays`, `irrigationSystem`, `endDate` e `active` (`endDate` e `active` obrigatórios). Cultura e solo só mudam se o plano não tiver balanços; ativar com outro plano ativo na área dá 422 |
| POST | `/daily-weather` | 200 | Registra a meteorologia do dia (upsert) |
| GET | `/daily-weather?from=&to=` | 200 | Lista um período inclusivo de até 366 dias |
| POST | `/manual-irrigation` | 200 | Registra a irrigação manual do dia (upsert) |
| GET | `/manual-irrigation?from=&to=` | 200 | Lista um período inclusivo de até 366 dias |
| POST | `/water-balance/calculate` | 201 | Calcula e grava o balanço de um dia, só com `date` no corpo (cabeçalho `Location` para o dia). `cycleDay` no corpo: 400 |
| POST | `/water-balance/reprocess` | 200 | Reprocessa a partir de uma data e devolve as novas revisões |
| GET | `/water-balance?from=&to=&page=&size=` | 200 | Lista os balanços correntes, paginados (`page` a partir de 0, `size` de 1 a 100, padrão 20) |
| GET | `/water-balance/{date}` | 200 | Obtém o balanço corrente de uma data |
| GET | `/water-balance/{date}/revisions` | 200 | Lista todas as revisões da data, da mais recente para a mais antiga |

### Exemplo: Cenário A (dias 1 e 2)

Parâmetros: CC = 30 %, PMP = 15 %, D = 1,2 g/cm³, Z = 400 mm, Kc = 0,8, F = 0,50, taxa do aspersor de 6 mm/h e TR = 1 (`minIrrigationIntervalDays`). Então CAD = 0,01 × (30 − 15) × 1,2 × 400 = 72 mm e AFDi do dia 1 = 36 mm. Os exemplos abaixo usam `$AREA`, `$CROP`, `$SOIL` e `$PLAN` para os ids devolvidos pelas criações.

```bash
# 1. Cadastros mínimos
curl -X POST http://localhost:8080/api/v1/soil-profiles -H 'Content-Type: application/json' -d '{
  "soilType": "Argiloso",
  "fieldCapacityGravimetricPct": 30,
  "permanentWiltingPointGravimetricPct": 15,
  "bulkDensity": 1.2 }'

curl -X POST http://localhost:8080/api/v1/crops -H 'Content-Type: application/json' -d '{
  "name": "Milho", "kc": 0.8, "rootDepthMm": 400 }'

curl -X POST http://localhost:8080/api/v1/areas -H 'Content-Type: application/json' -d '{
  "name": "Talhão 1" }'

# 2. Plano de manejo (início em 2026-04-01, intervalo mínimo de rega de 1 dia)
curl -X POST http://localhost:8080/api/v1/areas/$AREA/management-plans -H 'Content-Type: application/json' -d '{
  "cropId": "'$CROP'", "soilProfileId": "'$SOIL'", "startDate": "2026-04-01",
  "endDate": "2026-08-31", "active": true, "fFactor": 0.50, "sprinklerRateMmPerHour": 6, "minIrrigationIntervalDays": 1,
  "irrigationSystem": "SPRINKLER" }'

# 3. Entradas dos dias 1 e 2
curl -X POST http://localhost:8080/api/v1/areas/$AREA/daily-weather -H 'Content-Type: application/json' \
  -d '{ "date": "2026-04-01", "etpMm": 5.00, "precipitationMm": 0 }'
curl -X POST http://localhost:8080/api/v1/areas/$AREA/manual-irrigation -H 'Content-Type: application/json' \
  -d '{ "date": "2026-04-01", "manualIrrigationMm": 0 }'
curl -X POST http://localhost:8080/api/v1/areas/$AREA/daily-weather -H 'Content-Type: application/json' \
  -d '{ "date": "2026-04-02", "etpMm": 6.25, "precipitationMm": 0 }'
curl -X POST http://localhost:8080/api/v1/areas/$AREA/manual-irrigation -H 'Content-Type: application/json' \
  -d '{ "date": "2026-04-02", "manualIrrigationMm": 0 }'

# 4. Cálculo do dia 1 e, depois, do dia 2 (só `date`: o cycleDay é derivado do plano)
curl -X POST http://localhost:8080/api/v1/areas/$AREA/water-balance/calculate -H 'Content-Type: application/json' \
  -d '{ "date": "2026-04-01" }'
```

Resposta do dia 1 (`201`). O primeiro dia do plano tem DH = 4,00 mm (AFDi − AFDf); com TR = 1, DH >= 2 recomenda, LA = IM + DH = 4,00 mm e o tempo é DH ÷ 6 mm/h:

```json
{
  "id": "…", "areaId": "…", "date": "2026-04-01", "cycleDay": 1,
  "managementPlanId": "…", "cropId": "…", "soilProfileId": "…",
  "inputs": {
    "etpMm": 5.00, "precipitationMm": 0.00, "manualIrrigationMm": 0.00,
    "fieldCapacityPct": 30.00, "wiltingPointPct": 15.00, "bulkDensityGCm3": 1.20,
    "rootDepthMm": 400.00, "kc": 0.80, "fFactor": 0.50, "sprinklerRateMmPerHour": 6.00,
    "minIrrigationIntervalDays": 1, "daysSinceReference": null, "irrigationSystem": "SPRINKLER"
  },
  "results": {
    "etcMm": 4.00, "cadMm": 72.00, "afdInitialMm": 36.00, "afdFinalMm": 32.00,
    "waterDeficitMm": 4.00, "appliedDepthMm": 4.00, "irrigationRecommended": true,
    "noRecommendationReason": null,
    "operatingTime": { "hours": 0.6667, "wholeHours": 0, "minutes": 40 },
    "pivotTiming": null
  },
  "control": {
    "calculatedAt": "2026-04-01T12:00:00Z", "methodologyId": "WATER_BALANCE_AFD", "methodologyVersion": "5.0",
    "revision": 1, "current": true
  }
}
```

O mesmo `POST .../calculate` com `{ "date": "2026-04-02" }` devolve `cycleDay: 2` e `results` com ETc = 5,00 mm, AFDi = 32,00 mm, Op1 = 27,00 mm, Op3 = 27 + LA do dia 1 (4) = 31,00 mm, AFDf = 31,00 mm, DH = 5,00 mm ((CAD × F) − AFDf = 36 − 31), `irrigationRecommended: true`, LA = 5,00 mm, `noRecommendationReason: null` e `operatingTime` de `{ "hours": 0.8333, "wholeHours": 0, "minutes": 50 }` (5 ÷ 6 h). Os dias 3 a 7 do Cenário A estão no `requirements.md` do módulo (`.kiro/specs/irrigation-water-balance-module/`).

Com `minIrrigationIntervalDays: 4` no mesmo cenário, o limiar passa a DH >= 12 (3 × TR): os dias com DH positivo abaixo dele saem com `irrigationRecommended: false`, tempo zero e `noRecommendationReason: null`. Enviar `cycleDay` no corpo é recusado:

```bash
curl -X POST http://localhost:8080/api/v1/areas/$AREA/water-balance/calculate -H 'Content-Type: application/json' \
  -d '{ "date": "2026-04-03", "cycleDay": 3 }'
# 400, com violations[] contendo {"field":"cycleDay","message":"é derivado do plano de manejo e não deve ser informado"}
```

Consultas:

```bash
curl "http://localhost:8080/api/v1/areas/$AREA/water-balance?from=2026-04-01&to=2026-04-07&page=0&size=20"
# {"content":[ ... ],"page":0,"size":20,"totalElements":2,"totalPages":1}
curl http://localhost:8080/api/v1/areas/$AREA/water-balance/2026-04-02
curl http://localhost:8080/api/v1/areas/$AREA/water-balance/2026-04-02/revisions
```

**Reprocessamento (Cenário E).** Com os 7 dias calculados, corrija a ETP do dia 2 de 6,25 para 7,50 e reprocesse a partir dele:

```bash
curl -X POST http://localhost:8080/api/v1/areas/$AREA/daily-weather -H 'Content-Type: application/json' \
  -d '{ "date": "2026-04-02", "etpMm": 7.50, "precipitationMm": 0 }'
curl -X POST http://localhost:8080/api/v1/areas/$AREA/water-balance/reprocess -H 'Content-Type: application/json' \
  -d '{ "date": "2026-04-02" }'
```

A resposta é a lista das novas revisões (`revision: 2`), em ordem cronológica. No dia 2, ETc passa a 6,00 mm, e a AFDf nova de cada dia vira a AFDi do dia seguinte do mesmo plano. O LA já gravado de cada dia (metodologia "3.0" ou posterior) é preservado, porque registra o fato da irrigação. Os valores do Cenário E com TR = 4 estão em `WaterBalanceReprocessTest`. Corrigir a meteorologia ou o IM não altera balanços já calculados: só o reprocessamento gera novas revisões.

### Tempo de irrigação do pivô central

O tipo de sistema de irrigação é uma informação do **plano de manejo** (`irrigationSystem`: `SPRINKLER` ou `CENTER_PIVOT`), e não da área. O cálculo usa o plano ativo da área, e o reprocessamento usa o plano gravado em cada balanço.

- **Aspersor.** Nada muda: o tempo de funcionamento é `DH ÷ sprinklerRateMmPerHour`.
- **Pivô central.** Em dia com irrigação recomendada, o sistema procura em uma tabela fixa de 19 configurações a primeira cuja lâmina por volta é maior ou igual ao DH. O DH e as lâminas são arredondados a 1 casa decimal (`HALF_UP`) só para essa comparação. A tabela vai de 100 % (2,2 mm por volta, 7,44 h) a 10 % (22,0 mm por volta, 74,40 h) e não tem endpoint próprio.
- **`results.pivotTiming`.** Traz `status`, `speedPercent` (velocidade em %), `depthMm` (lâmina por volta) e `lapTimeHours` (tempo de uma volta). É nulo no aspersor e em dia sem recomendação.
- **`REIRRIGATION_REQUIRED`.** Quando o DH passa da maior lâmina da tabela, o resultado é a configuração máxima (10 %, 22,0 mm, 74,40 h) e é preciso reirrigar. Os demais casos têm `CONFIGURATION_FOUND`. Com TR de 8 a 10, todo dia recomendado cai nesse status.
- **`results.operatingTime`.** No pivô, é o tempo de uma volta da configuração escolhida (por exemplo, 74,40 h = 74 h 24 min), e não mais `DH ÷ taxa`.
- **LA.** A lâmina aplicada continua `IM + DH`. As fórmulas do balanço não mudam; a versão da metodologia subiu para "4.0" por causa do tempo por tabela.
- **`inputs.irrigationSystem`.** Cada balanço grava o sistema do plano usado no cálculo. Fica nulo nos balanços anteriores.
- **Trocar o tipo do plano** não recalcula balanços gravados. Só o cálculo e o reprocessamento seguintes usam o novo tipo.

> **Mudança de contrato no plano de manejo.** `POST /api/v1/areas/{areaId}/management-plans` e `PUT /api/v1/areas/{areaId}/management-plans/{planId}` passam a **exigir** `irrigationSystem`. Cliente antigo que não envia o campo recebe 400, com `violations[]` indicando `irrigationSystem`; não há valor padrão. Os planos existentes viraram `SPRINKLER` pela migração V10. O campo `irrigationSystemType` da área está **obsoleto**: continua aceito e devolvido, mas nenhum cálculo o lê. As respostas do balanço ganham `results.pivotTiming` e `inputs.irrigationSystem`, sem remover nem renomear campos. Decisões e limitações no [ADR-008](docs/adr/ADR-008-tempo-de-irrigacao-do-pivo-por-tabela.md).

### Imutabilidade e revisões

- Cada cálculo grava uma linha em `daily_water_balance`. Uma linha nunca é alterada nem apagada. Um gatilho no banco rejeita `UPDATE` e `DELETE` diretos, com uma única exceção: passar `is_current` de `true` para `false`.
- Cada data tem **uma** revisão corrente. O reprocessamento marca as correntes como não correntes e insere as revisões `n + 1`, na mesma transação. As revisões antigas continuam em `GET .../{date}/revisions`.
- O reprocessamento é tudo-ou-nada. Ele recalcula, em memória, a data inicial e todas as posteriores que já têm balanço corrente, com os cadastros (inclusive o TR do plano), a meteorologia e o IM **atuais**, e as revisões novas saem com a metodologia "5.0". O plano de cada dia é o gravado no balanço, mesmo que esteja inativo, e cada plano é uma cadeia independente (o primeiro dia do plano parte de CAD × F). Se qualquer dia violar uma pré-condição, a resposta é 422 com a data violadora e nada é gravado. Dias nunca calculados não são calculados.
- Cada balanço guarda um instantâneo das entradas (`inputs`). Alterar o F do plano, o solo ou a cultura depois do cálculo não muda balanços existentes.
- Área, solo e cultura referenciados por um plano ou balanço não podem ser excluídos (422).

### Política de arredondamento

- **Cálculo exato:** ETc, CAD, AFDi, AFDf e DH usam `BigDecimal` sem arredondamento, e os valores são gravados como calculados. Cálculos seguintes usam o valor gravado, nunca o apresentado.
- **Tempo de funcionamento:** em plano de aspersor, é a única divisão (DH ÷ taxa do aspersor), calculada e **gravada com 10 casas decimais, HALF_EVEN**.
- **Apresentação (somente nas respostas):** mm com 2 casas, HALF_UP; horas com 4 casas, HALF_UP; minutos inteiros (horas × 60, HALF_UP), com carry para a hora e minutos de 0 a 59. Por exemplo, 2,5 ÷ 4 = 0,6250 h, 37,5 min, que aparece como 0 h 38 min. A mesma regra vale em todos os endpoints do módulo. HALF_UP arredonda metades para longe do zero, inclusive em valores negativos.
- Quando não há recomendação (primeiro dia, intervalo mínimo não cumprido ou DH ≤ 0), o tempo é zero.

### Tratamento de erros

Respostas em `application/problem+json`, na ordem de verificação: 400, 404, 409 e 422.

| Status | Quando | Corpo |
|---|---|---|
| 400 | Campo ausente, fora da faixa ou com formato inválido (por exemplo, `precipitationMm` omitido, ou `endDate` e `active` ausentes no plano) | `violations[]` com `field` e `message`, todas juntas |
| 404 | Área, plano, solo ou cultura inexistente, ou balanço inexistente na data consultada | `title` e `detail` |
| 409 | Já existe um cálculo ou reprocessamento em andamento para a área | `title` e `detail`; repetir a chamada em instantes |
| 422 | Regra de negócio violada: data já calculada (use o reprocessamento), dia anterior do plano sem balanço, área sem plano ativo ou data fora do período do plano ativo, segundo plano ativo na área, reprocesso de data não calculada, exclusão de registro referenciado | `title` e `detail` |
| 422 | Dados do dia incompletos (cálculo e reprocessamento) | Além de `detail`, traz `date` e `preconditions[]` com `code`, `message` e `fields`, todas as faltas juntas |

Códigos de `preconditions[]`:

| `code` | Significado | `fields` |
|---|---|---|
| `WEATHER_MISSING` | Sem meteorologia da área na data | vazio |
| `MANUAL_IRRIGATION_MISSING` | Sem irrigação manual da área na data (zero conta como presente) | vazio |
| `SOIL_FIELDS_MISSING` | O solo do plano não tem CC ou PMP gravimétricos ou densidade | `fieldCapacityGravimetric`, `permanentWiltingPointGravimetric`, `bulkDensity` (os ausentes) |
| `CROP_FIELDS_MISSING` | A cultura do plano não tem `kc` ou profundidade radicular | `kc`, `rootDepth` (os ausentes) |

Exemplo de 422, para um dia sem meteorologia nem irrigação manual (`fields` vazio nesses dois códigos):

```json
{
  "type": "about:blank",
  "title": "Violação de regra de negócio",
  "status": 422,
  "detail": "Pré-condições não atendidas para a data 2026-04-03",
  "date": "2026-04-03",
  "preconditions": [
    { "code": "WEATHER_MISSING", "message": "Não há meteorologia diária (ETP e precipitação) da área na data 2026-04-03", "fields": [] },
    { "code": "MANUAL_IRRIGATION_MISSING", "message": "Não há Irrigação Manual da área na data 2026-04-03", "fields": [] }
  ]
}
```

### Migrações V7 e V8 e rollback manual

| Migração | O que faz | Dados |
|---|---|---|
| `V7__management_plan_min_irrigation_interval.sql` | Acrescenta `management_plans.min_irrigation_interval_days` (1 a 10, planos existentes migram com 1) e, em `daily_water_balance`, `cycle_day`, `min_irrigation_interval_days` e `days_since_reference` (anuláveis), com CHECKs e o índice parcial `idx_daily_water_balance_plan_recommended`. `cycle_day_tr` deixa de ser obrigatória. | Só DDL. Nenhum `UPDATE`: balanços gravados ficam intactos, com as colunas novas nulas. |
| `V8__rename_applied_irrigation_to_manual_irrigation_and_ideal_irrigation_to_water_deficit.sql` | Só `RENAME`: tabela `applied_irrigation` para `manual_irrigation` (colunas, constraints e trigger acompanham) e, em `daily_water_balance`, `applied_irrigation_mm` para `manual_irrigation_mm` e `ideal_irrigation_mm` para `water_deficit_mm`. | Nenhuma linha é lida nem reescrita. |

**V7, V8 e o código vão no mesmo release.** O Hibernate roda com `ddl-auto: validate`: a aplicação nova não sobe sobre o esquema antigo, e a aplicação antiga não sobe sobre o esquema novo. Não existe estado intermediário suportado.

O Flyway Community não tem `undo`, e **a V8 não tem desfazer automático**. Se for preciso voltar a uma versão anterior, reverta nesta ordem (V8 primeiro, depois a V7), com a aplicação parada, depois de um backup do banco, e publique de novo o código anterior. Os scripts abaixo **não ficam em `db/migration`** (o Flyway os trataria como migrações novas). Rode-os com `psql` ou outro cliente. Cada um roda em uma transação e remove o registro da migração em `flyway_schema_history`, para o Flyway voltar a reconhecer o estado do banco.

Rollback da V8 (renomeações inversas, sem perda de dados):

```sql
BEGIN;
ALTER TABLE daily_water_balance RENAME COLUMN water_deficit_mm TO ideal_irrigation_mm;
ALTER TABLE daily_water_balance RENAME COLUMN manual_irrigation_mm TO applied_irrigation_mm;

ALTER TRIGGER trg_manual_irrigation_updated_at ON manual_irrigation RENAME TO trg_applied_irrigation_updated_at;
ALTER TABLE manual_irrigation RENAME CONSTRAINT chk_manual_irrigation_mm TO chk_applied_irrigation_mm;
ALTER TABLE manual_irrigation RENAME CONSTRAINT uq_manual_irrigation_area_date TO uq_applied_irrigation_area_date;
ALTER TABLE manual_irrigation RENAME CONSTRAINT fk_manual_irrigation_area TO fk_applied_irrigation_area;
ALTER TABLE manual_irrigation RENAME CONSTRAINT manual_irrigation_pkey TO applied_irrigation_pkey;
ALTER TABLE manual_irrigation RENAME COLUMN manual_irrigation_date TO irrigation_date;
ALTER TABLE manual_irrigation RENAME COLUMN manual_irrigation_mm TO applied_irrigation_mm;
ALTER TABLE manual_irrigation RENAME TO applied_irrigation;

DELETE FROM flyway_schema_history WHERE version = '8';
COMMIT;
```

Rollback da V7 (remove as colunas, constraints e o índice novos):

```sql
BEGIN;
DROP INDEX idx_daily_water_balance_plan_recommended;

ALTER TABLE daily_water_balance
    DROP CONSTRAINT chk_daily_water_balance_single_cycle_day_origin,
    DROP CONSTRAINT chk_daily_water_balance_interval_all_or_none,
    DROP CONSTRAINT chk_daily_water_balance_days_since_reference,
    DROP CONSTRAINT chk_daily_water_balance_min_interval,
    DROP CONSTRAINT chk_daily_water_balance_cycle_day_derived;
ALTER TABLE daily_water_balance
    DROP COLUMN days_since_reference,
    DROP COLUMN min_irrigation_interval_days,
    DROP COLUMN cycle_day;

ALTER TABLE management_plans DROP CONSTRAINT chk_management_plans_min_irrigation_interval;
ALTER TABLE management_plans DROP COLUMN min_irrigation_interval_days;

-- Só se nenhum balanço tiver sido gravado depois da V7 (cycle_day_tr nulo). O gatilho de
-- imutabilidade impede apagar esses balanços. Se a linha falhar, omita-a: a coluna anulável não atrapalha o código antigo.
ALTER TABLE daily_water_balance ALTER COLUMN cycle_day_tr SET NOT NULL;

DELETE FROM flyway_schema_history WHERE version = '7';
COMMIT;
```

Avisos: o rollback da V7 descarta o `cycleDay`, o TR e os dias desde a referência dos balanços gravados com a regra nova (eles mantêm a metodologia "2.0" e os valores calculados), e os planos perdem o TR. Reverta sempre a V8 antes da V7, porque a V8 é a migração mais recente do histórico.
### Migrações V10 e V11 e rollback manual

| Migração | O que faz | Dados |
|---|---|---|
| `V10__management_plan_irrigation_system.sql` | Acrescenta `management_plans.irrigation_system` (`NOT NULL`, CHECK com `SPRINKLER` e `CENTER_PIVOT`). O `DEFAULT 'SPRINKLER'` só existe durante a migração e é removido em seguida. | Planos existentes viram `SPRINKLER`. Nada é copiado da área. |
| `V11__pivot_timing.sql` | Acrescenta em `daily_water_balance` as colunas anuláveis `pivot_timing_status`, `pivot_speed_percent`, `pivot_depth_mm`, `pivot_lap_time_hours` e `irrigation_system`, com CHECKs. | Só DDL. Balanços gravados ficam com as colunas nulas. |

Como no ADR-007, o Flyway Community não tem `undo`, e V10, V11 e o código vão no mesmo release. Para reverter, pare a aplicação, faça backup e rode os scripts abaixo (fora de `db/migration`), a V11 antes da V10. Reverter só o código exige cuidado: a V10 é `NOT NULL` sem `DEFAULT`, e o código antigo não informa `irrigation_system` ao inserir um plano. Nesse caso, remova a coluna (rollback da V10) ou crie um `DEFAULT` temporário (`ALTER TABLE management_plans ALTER COLUMN irrigation_system SET DEFAULT 'SPRINKLER';`). As colunas anuláveis da V11 não impedem o código antigo de funcionar.

Rollback da V11:

```sql
BEGIN;
ALTER TABLE daily_water_balance
    DROP CONSTRAINT chk_daily_water_balance_pivot_operating_time,
    DROP CONSTRAINT chk_daily_water_balance_pivot_reirrigation,
    DROP CONSTRAINT chk_daily_water_balance_pivot_values,
    DROP CONSTRAINT chk_daily_water_balance_pivot_status,
    DROP CONSTRAINT chk_daily_water_balance_pivot_all_or_none,
    DROP CONSTRAINT chk_daily_water_balance_pivot_system,
    DROP CONSTRAINT chk_daily_water_balance_irrigation_system;
ALTER TABLE daily_water_balance
    DROP COLUMN irrigation_system,
    DROP COLUMN pivot_lap_time_hours,
    DROP COLUMN pivot_depth_mm,
    DROP COLUMN pivot_speed_percent,
    DROP COLUMN pivot_timing_status;
DELETE FROM flyway_schema_history WHERE version = '11';
COMMIT;
```

Rollback da V10:

```sql
BEGIN;
ALTER TABLE management_plans DROP CONSTRAINT chk_management_plans_irrigation_system;
ALTER TABLE management_plans DROP COLUMN irrigation_system;
DELETE FROM flyway_schema_history WHERE version = '10';
COMMIT;
```

Aviso: o rollback da V11 descarta o resultado do pivô e o sistema gravado dos balanços calculados depois dela (eles mantêm a metodologia "4.0" e os valores calculados), e o rollback da V10 descarta o tipo de sistema dos planos. Reverta sempre a V11 antes da V10.

### Migração V12 e rollback manual

| Migração | O que faz | Dados |
|---|---|---|
| `V12__management_plan_active_flag.sql` | Acrescenta `management_plans.active` (`BOOLEAN NOT NULL`, sem `DEFAULT` depois da migração), torna `end_date` `NOT NULL`, troca o CHECK das datas por `end_date >= start_date` e troca o índice único parcial `uq_management_plans_active_area` (`WHERE end_date IS NULL`) por `uq_management_plan_one_active_per_area` (`WHERE active`). | Planos sem data final recebem o último dia com balanço corrente do plano ou, sem balanço, a própria data de início. **Todos os planos ficam inativos:** até alguém ativar um plano por `PUT`, o cálculo da área responde 422. Nenhum balanço é alterado. |

> **Mudança de contrato no plano de manejo (V12).** `POST` e `PUT` dos planos passam a **exigir** `endDate` e `active` (400 com `violations[]` se ausentes, sem valor padrão), e a resposta ganha `active`. A sobreposição de períodos deixa de ser recusada. O cálculo passa a usar só o plano ativo, e a data precisa estar no período dele. O reprocessamento usa o plano gravado em cada balanço, mesmo inativo. Decisões no [ADR-009](docs/adr/ADR-009-cadeia-independente-por-plano-e-plano-ativo-por-flag.md).

A V12 e o código vão no mesmo release. Para reverter, pare a aplicação, faça backup e rode o script abaixo. A data final preenchida pela migração não é desfeita. Se houver mais de um plano sem data final por área depois do rollback, o índice antigo não é recriado: encerre os planos excedentes antes.

```sql
BEGIN;
DROP INDEX uq_management_plan_one_active_per_area;
ALTER TABLE management_plans DROP CONSTRAINT chk_management_plans_dates;
ALTER TABLE management_plans ALTER COLUMN end_date DROP NOT NULL;
ALTER TABLE management_plans
    ADD CONSTRAINT chk_management_plans_dates CHECK (end_date IS NULL OR end_date >= start_date);
ALTER TABLE management_plans DROP COLUMN active;
CREATE UNIQUE INDEX uq_management_plans_active_area ON management_plans (area_id) WHERE end_date IS NULL;
DELETE FROM flyway_schema_history WHERE version = '12';
COMMIT;
```

Os balanços calculados depois da V12 mantêm a metodologia "5.0" e os valores calculados; o código antigo os lê normalmente.

### Migração V13 e rollback manual

| Migração | O que faz | Dados |
|---|---|---|
| `V13__sprinkler_rate_optional_for_center_pivot.sql` | Torna anuláveis `management_plans.sprinkler_rate_mm_h` e `daily_water_balance.sprinkler_rate_mm_h` e cria os CHECKs `chk_management_plans_sprinkler_rate_required` e `chk_daily_water_balance_sprinkler_rate_required` (nulo só com `irrigation_system = 'CENTER_PIVOT'`). | Só DDL. Nenhuma linha muda. |

> **Mudança de contrato no plano de manejo (V13).** `sprinklerRateMmPerHour` passa a ser opcional em `POST` e `PUT` quando `irrigationSystem = CENTER_PIVOT`, porque o tempo do pivô vem da tabela. No aspersor, continua obrigatória (400). Se o sistema vier ausente ou inválido, a taxa também é exigida. Num PUT de pivô sem a taxa, ela é gravada como nula, e trocar para aspersor sem informar a taxa dá 400. Nos planos e balanços de pivô sem taxa, `sprinklerRateMmPerHour` vem nulo na resposta. Nenhum resultado do pivô muda, e a metodologia continua "5.0".

Para reverter, pare a aplicação e faça backup. Antes do script, preencha a taxa dos planos que estiverem sem ela, porque o `SET NOT NULL` falha se houver nulos. Balanços não podem ser atualizados (trigger da V6): se existir balanço sem taxa, o rollback da V13 só é possível descartando esses balanços.

```sql
BEGIN;
ALTER TABLE daily_water_balance DROP CONSTRAINT chk_daily_water_balance_sprinkler_rate_required;
ALTER TABLE daily_water_balance ALTER COLUMN sprinkler_rate_mm_h SET NOT NULL;
ALTER TABLE management_plans DROP CONSTRAINT chk_management_plans_sprinkler_rate_required;
ALTER TABLE management_plans ALTER COLUMN sprinkler_rate_mm_h SET NOT NULL;
DELETE FROM flyway_schema_history WHERE version = '13';
COMMIT;
```
## Estrutura do projeto

```
src/main/java/com/irrigation
├── domain            # regras de negócio em Java puro (sem Spring/JPA)
│   ├── model         #   agregados, value objects e enums
│   ├── calculation   #   motor de cálculo (Strategy + Registry)
│   ├── repository    #   portas de repositório
│   └── exception
├── application       # casos de uso: serviços, DTOs, paginação, validação
├── infrastructure    # adaptadores
│   ├── persistence   #   entidades JPA, repositórios e mappers manuais
│   ├── health        #   verificação do banco
│   └── config        #   JPA, motor de cálculo, Clock
└── presentation      # controllers REST, DTOs de transporte (MapStruct) e tratamento de erros

src/main/resources
├── db/migration      # migrações Flyway (V1 a V3 base, V4 a V6 balanço hídrico, V7 intervalo mínimo de rega, V8 renomeação IM e DH)
├── application.yml   # configuração base (lê as variáveis de ambiente)
└── logback-*.xml     # log JSON (padrão) e legível (perfil dev)

docs/adr              # Architecture Decision Records
.kiro/specs           # requisitos, design e plano de tarefas
```

As camadas dependem apenas das camadas internas, o que é verificado por ArchUnit. Ver [ADR-003](docs/adr/ADR-003-monolito-modular.md).

## Decisões de arquitetura

As decisões principais estão em [`docs/adr`](docs/adr/README.md): separação entre os modelos de domínio e de persistência, motor de cálculo extensível, monólito modular, Problem Details, testes baseados em propriedades, balanço hídrico fora do motor, renomeação IR/IM e I/DH, tempo de irrigação do pivô por tabela (ADR-008) e cadeia independente por plano com plano ativo por flag (ADR-009). A especificação completa (requisitos, design e tarefas) está em `.kiro/specs/irrigation-management-backend/`.
