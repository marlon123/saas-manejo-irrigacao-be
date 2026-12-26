package com.irrigation.presentation;

import com.irrigation.support.PostgresIntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * O tipo de sistema da área ({@code Area.irrigationSystemType}) é legado e não influencia o balanço: áreas sem o
 * campo, ou com CENTER_PIVOT, SPRINKLER e DRIP, produzem o mesmo corpo de resposta para o mesmo plano, com plano
 * SPRINKLER ou CENTER_PIVOT, e trocar o tipo entre dois cálculos não altera o cálculo seguinte. A área continua
 * aceitando e devolvendo o campo na criação, na atualização (PUT) e na consulta (GET).
 *
 * <p>Dados comuns: CC = 30 %, PMP = 20 %, D = 1,00, Z = 400 mm (CAD = 40 mm), F = 0,50, Kc = 1,0, ETP = 8 mm,
 * P = 0, IM = 0, taxa de 5 mm/h, TR 4 e plano começando em 15/04/2026. Sem irrigação o DH é 8, 16 (recomendado),
 * depois volta a 8, 16 (recomendado) e 8.
 *
 * <p><strong>Validates: Requirements 4.9, 11.1, 11.2, 11.4, 9.13</strong>
 */
@Tag("integration")
class LegacyAreaTypeIgnoredApiIntegrationTest extends PostgresIntegrationTest {

    private static final LocalDate APR_15 = LocalDate.of(2026, 4, 15);
    private static final int DAYS = 5;
    private static final List<String> EXPECTED_DH = List.of("8", "16", "8", "16", "8");

    /** Tipos testados; nulo = campo ausente. */
    private static final List<String> AREA_TYPES = java.util.Arrays.asList(null, "CENTER_PIVOT", "SPRINKLER", "DRIP");

    @Autowired
    MockMvc mvc;

    private record Setup(UUID areaId, UUID cropId, UUID soilId, UUID planId) {
    }

    @ParameterizedTest(name = "plano {0}: mesmo balanço para área sem tipo, CENTER_PIVOT, SPRINKLER e DRIP")
    @ValueSource(strings = {"SPRINKLER", "CENTER_PIVOT"})
    void areaTypeDoesNotChangeTheBalanceForTheSamePlan(String planSystem) throws Exception {
        List<List<Map<String, Object>>> byType = new ArrayList<>();
        for (String type : AREA_TYPES) {
            Setup s = setUp("Tipo " + type + " " + planSystem, type, planSystem);
            List<Map<String, Object>> days = new ArrayList<>();
            for (int i = 0; i < DAYS; i++) {
                registerDay(s.areaId(), APR_15.plusDays(i));
            }
            for (int i = 0; i < DAYS; i++) {
                days.add(normalized(calculate(s.areaId(), APR_15.plusDays(i))));
            }
            byType.add(days);
        }

        assertSanity(byType.get(0), planSystem);
        for (int t = 1; t < AREA_TYPES.size(); t++) {
            assertThat(byType.get(t)).as("balanço da área com tipo %s", AREA_TYPES.get(t))
                    .isEqualTo(byType.get(0));
        }
    }

    @Test
    void areaKeepsAcceptingAndReturningTheFieldOnCreateUpdateAndGet() throws Exception {
        for (String type : List.of("CENTER_PIVOT", "SPRINKLER", "DRIP")) {
            MvcResult created = mvc.perform(post("/api/v1/areas").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"Criada " + type + "\",\"irrigationSystemType\":\"" + type + "\",\"endDate\":\"2999-12-31\",\"active\":true}"))
                    .andExpect(status().isCreated()).andReturn();
            String createdBody = created.getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertThat((String) JsonPath.read(createdBody, "$.irrigationSystemType")).isEqualTo(type);
            UUID id = UUID.fromString(JsonPath.read(createdBody, "$.id"));
            assertThat(areaType(getArea(id))).isEqualTo(type);

            String other = type.equals("DRIP") ? "CENTER_PIVOT" : "DRIP";
            String updated = putArea(id, "Criada " + type, other);
            assertThat(areaType(updated)).isEqualTo(other);
            assertThat(areaType(getArea(id))).isEqualTo(other);
        }

        // campo ausente: criação e consulta sem tipo; PUT com tipo e volta a ausente
        UUID id = create("/api/v1/areas", "{\"name\":\"Sem tipo\"}");
        assertThat(areaType(getArea(id))).isNull();
        assertThat(areaType(putArea(id, "Sem tipo", "SPRINKLER"))).isEqualTo("SPRINKLER");
        assertThat(areaType(getArea(id))).isEqualTo("SPRINKLER");
        assertThat(areaType(putArea(id, "Sem tipo", null))).isNull();
        assertThat(areaType(getArea(id))).isNull();
    }

    @ParameterizedTest(name = "plano {0}: trocar o tipo da área entre cálculos não altera o resultado")
    @ValueSource(strings = {"SPRINKLER", "CENTER_PIVOT"})
    void changingTheAreaTypeBetweenCalculationsDoesNotChangeTheNextCalculation(String planSystem) throws Exception {
        Setup control = setUp("Controle " + planSystem, null, planSystem);
        Setup switching = setUp("Troca " + planSystem, "DRIP", planSystem);
        for (int i = 0; i < DAYS; i++) {
            registerDay(control.areaId(), APR_15.plusDays(i));
            registerDay(switching.areaId(), APR_15.plusDays(i));
        }

        // tipo da área da troca antes de cada dia: DRIP (criação), CENTER_PIVOT, SPRINKLER, ausente, DRIP
        List<String> typeBeforeDay = java.util.Arrays.asList("DRIP", "CENTER_PIVOT", "SPRINKLER", null, "DRIP");
        List<Map<String, Object>> expected = new ArrayList<>();
        for (int i = 0; i < DAYS; i++) {
            LocalDate date = APR_15.plusDays(i);
            if (i > 0) {
                putArea(switching.areaId(), "Troca " + planSystem, typeBeforeDay.get(i));
            }
            Map<String, Object> reference = normalized(calculate(control.areaId(), date));
            Map<String, Object> actual = normalized(calculate(switching.areaId(), date));
            assertThat(actual).as("dia %s com tipo da área %s", date, typeBeforeDay.get(i)).isEqualTo(reference);
            expected.add(reference);
        }
        assertSanity(expected, planSystem);
    }

    // ---------------------------------------------------------------- auxiliares

    /** Garante que a comparação não é vazia: DH esperado, sistema do plano e recomendação nos dias de DH 16. */
    @SuppressWarnings("unchecked")
    private void assertSanity(List<Map<String, Object>> days, String planSystem) {
        assertThat(days).hasSize(DAYS);
        for (int i = 0; i < DAYS; i++) {
            Map<String, Object> inputs = (Map<String, Object>) days.get(i).get("inputs");
            Map<String, Object> results = (Map<String, Object>) days.get(i).get("results");
            assertThat(inputs.get("irrigationSystem")).isEqualTo(planSystem);
            assertThat(new BigDecimal(results.get("waterDeficitMm").toString()))
                    .isEqualByComparingTo(EXPECTED_DH.get(i));
            assertThat(results.get("irrigationRecommended")).isEqualTo(i == 1 || i == 3);
        }
    }

    /** Corpo da resposta sem ids e sem o instante do cálculo, que variam entre áreas por construção. */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> normalized(String json) {
        Map<String, Object> body = JsonPath.parse(json).read("$", Map.class);
        for (String key : List.of("id", "areaId", "managementPlanId", "cropId", "soilProfileId")) {
            body.remove(key);
        }
        ((Map<String, Object>) body.get("control")).remove("calculatedAt");
        return body;
    }

    private static String areaType(String areaJson) {
        Map<String, Object> body = JsonPath.parse(areaJson).read("$", Map.class);
        return (String) body.get("irrigationSystemType");
    }

    private String getArea(UUID id) throws Exception {
        return mvc.perform(get("/api/v1/areas/" + id)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
    }

    private String putArea(UUID id, String name, String type) throws Exception {
        String typeField = type == null ? "" : ",\"irrigationSystemType\":\"" + type + "\"";
        return mvc.perform(put("/api/v1/areas/" + id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\"" + typeField + "}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private String calculate(UUID areaId, LocalDate date) throws Exception {
        return mvc.perform(post("/api/v1/areas/" + areaId + "/water-balance/calculate")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"date\":\"" + date + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
    }

    /** Solo, cultura, área (com ou sem tipo) e plano iniciando em 15/04/2026, com os dados comuns e TR 4. */
    private Setup setUp(String name, String areaType, String planSystem) throws Exception {
        UUID soilId = create("/api/v1/soil-profiles", "{\"soilType\":\"Solo " + name + "\","
                + "\"fieldCapacityGravimetricPct\":30,\"permanentWiltingPointGravimetricPct\":20,"
                + "\"bulkDensity\":1.0}");
        UUID cropId = create("/api/v1/crops", "{\"name\":\"Cultura " + name + "\",\"kc\":1.0,\"rootDepthMm\":400}");
        String typeField = areaType == null ? "" : ",\"irrigationSystemType\":\"" + areaType + "\"";
        UUID areaId = create("/api/v1/areas", "{\"name\":\"" + name + "\"" + typeField + "}");
        UUID planId = create("/api/v1/areas/" + areaId + "/management-plans",
                "{\"cropId\":\"" + cropId + "\",\"soilProfileId\":\"" + soilId + "\",\"startDate\":\"" + APR_15
                        + "\",\"fFactor\":0.50,\"sprinklerRateMmPerHour\":5,\"minIrrigationIntervalDays\":4"
                        + ",\"irrigationSystem\":\"" + planSystem + "\",\"endDate\":\"2999-12-31\",\"active\":true}");
        return new Setup(areaId, cropId, soilId, planId);
    }

    /** ETP = 8 mm, P = 0 e IM = 0. */
    private void registerDay(UUID areaId, LocalDate date) throws Exception {
        mvc.perform(post("/api/v1/areas/" + areaId + "/daily-weather").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + date + "\",\"etpMm\":8,\"precipitationMm\":0}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/areas/" + areaId + "/manual-irrigation").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + date + "\",\"manualIrrigationMm\":0}"))
                .andExpect(status().isOk());
    }

    private UUID create(String path, String body) throws Exception {
        MvcResult result = mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn();
        return UUID.fromString(JsonPath.read(result.getResponse().getContentAsString(), "$.id"));
    }
}
