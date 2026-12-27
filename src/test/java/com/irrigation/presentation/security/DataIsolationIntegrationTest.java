package com.irrigation.presentation.security;

import com.jayway.jsonpath.JsonPath;
import com.irrigation.support.SecurityIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * Isolamento de dados entre usuários (Req 3.2 a 3.7): dois usuários tentam listar, ler, criar, atualizar e
 * excluir os dados um do outro, em todas as famílias de recurso. Recurso de outro usuário responde exatamente
 * como inexistente (404), listagens trazem só dados do próprio usuário e o proprietário vem da sessão.
 */
class DataIsolationIntegrationTest extends SecurityIntegrationTest {

    private static final LocalDate DAY = LocalDate.of(2026, 4, 1);

    private Browser ana;
    private Browser bia;
    private UUID anaId;
    private UUID biaId;

    private UUID anaArea;
    private UUID anaCrop;
    private UUID anaSoil;
    private UUID anaPlan;
    private UUID biaArea;
    private UUID biaCrop;
    private UUID biaSoil;

    @BeforeEach
    void twoUsersWithTheirOwnData() throws Exception {
        anaId = approvedUser("ana.silva", "ana@example.com", PASSWORD).getId();
        biaId = approvedUser("bia.souza", "bia@example.com", PASSWORD).getId();
        ana = loginAs("ana.silva", PASSWORD);
        bia = loginAs("bia.souza", PASSWORD);

        anaSoil = create(ana, "/api/v1/soil-profiles", soilBody("Solo da Ana"));
        anaCrop = create(ana, "/api/v1/crops", cropBody("Cultura da Ana"));
        anaArea = create(ana, "/api/v1/areas", "{\"name\":\"Talhão da Ana\"}");
        anaPlan = create(ana, plansUrl(anaArea), planBody(anaCrop, anaSoil));
        biaSoil = create(bia, "/api/v1/soil-profiles", soilBody("Solo da Bia"));
        biaCrop = create(bia, "/api/v1/crops", cropBody("Cultura da Bia"));
        biaArea = create(bia, "/api/v1/areas", "{\"name\":\"Talhão da Bia\"}");
    }

    // ---------------------------------------------------------------- áreas, culturas e perfis de solo

    @Test
    void ownerComesFromTheSessionNeverFromThePayload() throws Exception {
        UUID area = create(ana, "/api/v1/areas", "{\"name\":\"Com dono forjado\",\"ownerId\":\"" + biaId + "\"}");

        assertThat(jdbc.queryForObject("SELECT owner_id FROM areas WHERE id = ?", UUID.class, area)).isEqualTo(anaId);
        assertThat(jdbc.queryForObject("SELECT owner_id FROM crops WHERE id = ?", UUID.class, anaCrop)).isEqualTo(anaId);
        assertThat(jdbc.queryForObject("SELECT owner_id FROM soil_profiles WHERE id = ?", UUID.class, anaSoil))
                .isEqualTo(anaId);
        assertThat(jdbc.queryForObject("SELECT owner_id FROM areas WHERE id = ?", UUID.class, biaArea)).isEqualTo(biaId);
    }

    @Test
    void areasOfAnotherUserBehaveAsNonexistent() throws Exception {
        assertThat(status(bia, HttpMethod.GET, "/api/v1/areas/" + anaArea, null)).isEqualTo(404);
        assertThat(status(bia, HttpMethod.PUT, "/api/v1/areas/" + anaArea, "{\"name\":\"Invadida\"}")).isEqualTo(404);
        assertThat(status(bia, HttpMethod.DELETE, "/api/v1/areas/" + anaArea, null)).isEqualTo(404);

        assertThat(body(bia, HttpMethod.GET, "/api/v1/areas", null)).contains("Talhão da Bia")
                .doesNotContain("Talhão da Ana");
        assertThat(totalElements(bia, "/api/v1/areas")).isEqualTo(1);
        assertThat(totalElements(ana, "/api/v1/areas")).isEqualTo(1);
        assertThat(status(ana, HttpMethod.GET, "/api/v1/areas/" + anaArea, null)).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT name FROM areas WHERE id = ?", String.class, anaArea))
                .isEqualTo("Talhão da Ana");
    }

    @Test
    void notFoundResponsesAreIdenticalForAnotherUsersAndForNonexistentResources() throws Exception {
        UUID nobody = UUID.randomUUID();
        for (String family : new String[] {"areas", "crops", "soil-profiles"}) {
            UUID foreign = family.equals("areas") ? anaArea : family.equals("crops") ? anaCrop : anaSoil;
            String foreignBody = body(bia, HttpMethod.GET, "/api/v1/" + family + "/" + foreign, null);
            String missingBody = body(bia, HttpMethod.GET, "/api/v1/" + family + "/" + nobody, null);

            assertThat(foreignBody.replace(foreign.toString(), "ID")).isEqualTo(missingBody.replace(nobody.toString(), "ID"));
            assertThat(foreignBody).doesNotContain("Ana");
        }
    }

    @Test
    void cropsOfAnotherUserBehaveAsNonexistent() throws Exception {
        assertThat(status(bia, HttpMethod.GET, "/api/v1/crops/" + anaCrop, null)).isEqualTo(404);
        assertThat(status(bia, HttpMethod.PUT, "/api/v1/crops/" + anaCrop, cropBody("Invadida"))).isEqualTo(404);
        assertThat(status(bia, HttpMethod.DELETE, "/api/v1/crops/" + anaCrop, null)).isEqualTo(404);
        assertThat(body(bia, HttpMethod.GET, "/api/v1/crops", null)).contains("Cultura da Bia")
                .doesNotContain("Cultura da Ana");
        assertThat(totalElements(bia, "/api/v1/crops")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crops WHERE id = ?", Integer.class, anaCrop)).isEqualTo(1);
    }

    @Test
    void soilProfilesOfAnotherUserBehaveAsNonexistent() throws Exception {
        assertThat(status(bia, HttpMethod.GET, "/api/v1/soil-profiles/" + anaSoil, null)).isEqualTo(404);
        assertThat(status(bia, HttpMethod.PUT, "/api/v1/soil-profiles/" + anaSoil, soilBody("Invadido"))).isEqualTo(404);
        assertThat(status(bia, HttpMethod.DELETE, "/api/v1/soil-profiles/" + anaSoil, null)).isEqualTo(404);
        assertThat(body(bia, HttpMethod.GET, "/api/v1/soil-profiles", null)).contains("Solo da Bia")
                .doesNotContain("Solo da Ana");
        assertThat(totalElements(bia, "/api/v1/soil-profiles")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM soil_profiles WHERE id = ?", Integer.class, anaSoil))
                .isEqualTo(1);
    }

    @Test
    void sameNamesAreAllowedAcrossUsers() throws Exception {
        create(bia, "/api/v1/areas", "{\"name\":\"Talhão da Ana\"}");
        create(bia, "/api/v1/crops", cropBody("Cultura da Ana"));

        assertThat(totalElements(bia, "/api/v1/areas")).isEqualTo(2);
        assertThat(totalElements(ana, "/api/v1/areas")).isEqualTo(1);
    }

    // ---------------------------------------------------------------- planos de manejo

    @Test
    void managementPlansOfAnotherUsersAreaBehaveAsNonexistent() throws Exception {
        assertThat(status(bia, HttpMethod.GET, plansUrl(anaArea), null)).isEqualTo(404);
        assertThat(status(bia, HttpMethod.GET, plansUrl(anaArea) + "/" + anaPlan, null)).isEqualTo(404);
        assertThat(status(bia, HttpMethod.POST, plansUrl(anaArea), planBody(biaCrop, biaSoil))).isEqualTo(404);
        assertThat(status(bia, HttpMethod.PUT, plansUrl(anaArea) + "/" + anaPlan, planBody(biaCrop, biaSoil)))
                .isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM management_plans WHERE area_id = ?", Integer.class,
                anaArea)).isEqualTo(1);
    }

    @Test
    void aPlanCannotUseAnotherUsersCropOrSoilProfile() throws Exception {
        String withForeignCrop = body(bia, HttpMethod.POST, plansUrl(biaArea), planBody(anaCrop, biaSoil));
        String withForeignSoil = body(bia, HttpMethod.POST, plansUrl(biaArea), planBody(biaCrop, anaSoil));

        assertThat(status(bia, HttpMethod.POST, plansUrl(biaArea), planBody(anaCrop, biaSoil))).isEqualTo(404);
        assertThat(status(bia, HttpMethod.POST, plansUrl(biaArea), planBody(biaCrop, anaSoil))).isEqualTo(404);
        assertThat(withForeignCrop).contains("Cultura").contains(anaCrop.toString()).doesNotContain("Cultura da Ana");
        assertThat(withForeignSoil).contains(anaSoil.toString()).doesNotContain("Solo da Ana");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM management_plans WHERE area_id = ?", Integer.class,
                biaArea)).isZero();

        // atualização: trocar para a cultura alheia também é recusada
        UUID biaPlan = create(bia, plansUrl(biaArea), planBody(biaCrop, biaSoil));
        assertThat(status(bia, HttpMethod.PUT, plansUrl(biaArea) + "/" + biaPlan, planBody(anaCrop, biaSoil)))
                .isEqualTo(404);
        assertThat(status(bia, HttpMethod.PUT, plansUrl(biaArea) + "/" + biaPlan, planBody(biaCrop, anaSoil)))
                .isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT crop_id FROM management_plans WHERE id = ?", UUID.class, biaPlan))
                .isEqualTo(biaCrop);
    }

    @Test
    void ownersOwnPlanWorksNormally() throws Exception {
        assertThat(status(ana, HttpMethod.GET, plansUrl(anaArea), null)).isEqualTo(200);
        assertThat(status(ana, HttpMethod.GET, plansUrl(anaArea) + "/" + anaPlan, null)).isEqualTo(200);
        assertThat(status(ana, HttpMethod.PUT, plansUrl(anaArea) + "/" + anaPlan, planBody(anaCrop, anaSoil)))
                .isEqualTo(200);
    }

    // ---------------------------------------------------------------- clima, irrigação manual e balanços

    @Test
    void weatherAndManualIrrigationOfAnotherUsersAreaBehaveAsNonexistent() throws Exception {
        registerDay(ana, anaArea, DAY);
        String weather = "{\"date\":\"" + DAY + "\",\"etpMm\":8,\"precipitationMm\":0}";
        String irrigation = "{\"date\":\"" + DAY + "\",\"manualIrrigationMm\":0}";
        String period = "?from=" + DAY + "&to=" + DAY;

        assertThat(status(bia, HttpMethod.POST, "/api/v1/areas/" + anaArea + "/daily-weather", weather)).isEqualTo(404);
        assertThat(status(bia, HttpMethod.GET, "/api/v1/areas/" + anaArea + "/daily-weather" + period, null))
                .isEqualTo(404);
        assertThat(status(bia, HttpMethod.POST, "/api/v1/areas/" + anaArea + "/manual-irrigation", irrigation))
                .isEqualTo(404);
        assertThat(status(bia, HttpMethod.GET, "/api/v1/areas/" + anaArea + "/manual-irrigation" + period, null))
                .isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM daily_weather WHERE area_id = ?", Integer.class, anaArea))
                .isEqualTo(1);
        assertThat(status(ana, HttpMethod.GET, "/api/v1/areas/" + anaArea + "/daily-weather" + period, null))
                .isEqualTo(200);
    }

    @Test
    void waterBalancesOfAnotherUsersAreaBehaveAsNonexistent() throws Exception {
        registerDay(ana, anaArea, DAY);
        String balances = "/api/v1/areas/" + anaArea + "/water-balance";
        assertThat(status(ana, HttpMethod.POST, balances + "/calculate", "{\"date\":\"" + DAY + "\"}")).isEqualTo(201);

        assertThat(status(bia, HttpMethod.POST, balances + "/calculate", "{\"date\":\"" + DAY + "\"}")).isEqualTo(404);
        assertThat(status(bia, HttpMethod.POST, balances + "/reprocess", "{\"date\":\"" + DAY + "\"}")).isEqualTo(404);
        assertThat(status(bia, HttpMethod.GET, balances, null)).isEqualTo(404);
        assertThat(status(bia, HttpMethod.GET, balances + "/" + DAY, null)).isEqualTo(404);
        assertThat(status(bia, HttpMethod.GET, balances + "/" + DAY + "/revisions", null)).isEqualTo(404);
        assertThat(status(ana, HttpMethod.GET, balances + "/" + DAY, null)).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM daily_water_balance WHERE area_id = ?", Integer.class,
                anaArea)).isEqualTo(1);
    }

    // ---------------------------------------------------------------- recomendações e /calculate

    @Test
    void recommendationsAreIsolatedByTheOwnerOfTheArea() throws Exception {
        UUID anaRecommendation = create(ana, "/api/v1/recommendations/calculate", calculateBody(anaArea));
        UUID biaRecommendation = create(bia, "/api/v1/recommendations/calculate", calculateBody(biaArea));

        // /calculate sobre a área de outro usuário
        assertThat(status(bia, HttpMethod.POST, "/api/v1/recommendations/calculate", calculateBody(anaArea)))
                .isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recommendations WHERE area_id = ?", Integer.class,
                anaArea)).isEqualTo(1);

        // leitura e listagens
        assertThat(status(bia, HttpMethod.GET, "/api/v1/recommendations/" + anaRecommendation, null)).isEqualTo(404);
        assertThat(status(bia, HttpMethod.GET, "/api/v1/recommendations/" + biaRecommendation, null)).isEqualTo(200);
        assertThat(totalElements(bia, "/api/v1/recommendations")).isEqualTo(1);
        assertThat(body(bia, HttpMethod.GET, "/api/v1/recommendations", null)).contains(biaRecommendation.toString())
                .doesNotContain(anaRecommendation.toString());
        assertThat(totalElements(bia, "/api/v1/recommendations?areaId=" + anaArea)).isZero();
        assertThat(totalElements(bia, "/api/v1/recommendations?dateFrom=2000-01-01T00:00:00&dateTo=2999-01-01T00:00:00"))
                .isEqualTo(1);
        assertThat(totalElements(bia, "/api/v1/recommendations?areaId=" + anaArea
                + "&dateFrom=2000-01-01T00:00:00&dateTo=2999-01-01T00:00:00")).isZero();
        assertThat(totalElements(ana, "/api/v1/recommendations")).isEqualTo(1);
    }

    @Test
    void errorMessagesDoNotLeakDataOfOtherUsers() throws Exception {
        create(ana, "/api/v1/recommendations/calculate", calculateBody(anaArea));

        // a própria dona recebe 422 ao excluir a área referenciada; a outra pessoa recebe 404 sem detalhes
        MvcResult own = perform(ana, HttpMethod.DELETE, "/api/v1/areas/" + anaArea, null);
        MvcResult foreign = perform(bia, HttpMethod.DELETE, "/api/v1/areas/" + anaArea, null);

        assertThat(own.getResponse().getStatus()).isEqualTo(422);
        assertThat(foreign.getResponse().getStatus()).isEqualTo(404);
        assertThat(foreign.getResponse().getContentAsString()).doesNotContain("recomenda").doesNotContain("Ana");
    }

    // ---------------------------------------------------------------- administrador

    @Test
    void anAdministratorDoesNotSeeBusinessDataOfOthers() throws Exception {
        approvedAdmin("agrofluxo_adm", "admin@example.com", PASSWORD);
        Browser admin = loginAs("agrofluxo_adm", PASSWORD);

        assertThat(status(admin, HttpMethod.GET, "/api/v1/areas/" + anaArea, null)).isEqualTo(404);
        assertThat(totalElements(admin, "/api/v1/areas")).isZero();
        assertThat(totalElements(admin, "/api/v1/crops")).isZero();
        assertThat(totalElements(admin, "/api/v1/recommendations")).isZero();
        assertThat(status(admin, HttpMethod.GET, plansUrl(anaArea), null)).isEqualTo(404);
    }

    // ---------------------------------------------------------------- auxiliares

    private MvcResult perform(Browser who, HttpMethod method, String path, String json) throws Exception {
        MockHttpServletRequestBuilder builder = request(method, path).session(who.session)
                .header("X-CSRF-TOKEN", who.csrfToken);
        if (json != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return anon.perform(builder).andReturn();
    }

    private int status(Browser who, HttpMethod method, String path, String json) throws Exception {
        return perform(who, method, path, json).getResponse().getStatus();
    }

    private String body(Browser who, HttpMethod method, String path, String json) throws Exception {
        return perform(who, method, path, json).getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    }

    private int totalElements(Browser who, String path) throws Exception {
        MvcResult result = perform(who, HttpMethod.GET, path, null);
        assertThat(result.getResponse().getStatus()).as(path).isEqualTo(200);
        return JsonPath.read(result.getResponse().getContentAsString(), "$.totalElements");
    }

    private UUID create(Browser who, String path, String json) throws Exception {
        MvcResult result = perform(who, HttpMethod.POST, path, json);
        assertThat(result.getResponse().getStatus()).as(path + " " + result.getResponse().getContentAsString())
                .isEqualTo(201);
        return UUID.fromString(JsonPath.read(result.getResponse().getContentAsString(), "$.id"));
    }

    private void registerDay(Browser who, UUID area, LocalDate date) throws Exception {
        assertThat(status(who, HttpMethod.POST, "/api/v1/areas/" + area + "/daily-weather",
                "{\"date\":\"" + date + "\",\"etpMm\":8,\"precipitationMm\":0}")).isEqualTo(200);
        assertThat(status(who, HttpMethod.POST, "/api/v1/areas/" + area + "/manual-irrigation",
                "{\"date\":\"" + date + "\",\"manualIrrigationMm\":0}")).isEqualTo(200);
    }

    private static String plansUrl(UUID area) {
        return "/api/v1/areas/" + area + "/management-plans";
    }

    private static String planBody(UUID crop, UUID soil) {
        return "{\"cropId\":\"" + crop + "\",\"soilProfileId\":\"" + soil + "\",\"startDate\":\"2026-04-01\","
                + "\"endDate\":\"2026-04-30\",\"active\":true,\"fFactor\":0.50,\"sprinklerRateMmPerHour\":5,"
                + "\"minIrrigationIntervalDays\":1,\"irrigationSystem\":\"SPRINKLER\"}";
    }

    private static String soilBody(String name) {
        return "{\"soilType\":\"" + name + "\",\"fieldCapacityGravimetricPct\":30,"
                + "\"permanentWiltingPointGravimetricPct\":20,\"bulkDensity\":1.0}";
    }

    private static String cropBody(String name) {
        return "{\"name\":\"" + name + "\",\"kc\":1.0,\"rootDepthMm\":400}";
    }

    private static String calculateBody(UUID area) {
        return """
                {"areaId":"%s","methodologyId":"fake","inputs":{
                  "eto":5,"kc":1.0,"etc":5,"effectivePrecipitation":0,"currentSoilMoisture":50,
                  "waterStorageCapacity":100,"irrigationEfficiency":0.8,"netIrrigationDepth":20,
                  "grossIrrigationDepth":25,"irrigatedArea":10,"systemFlowRate":100,"irrigationTime":2}}"""
                .formatted(area);
    }
}
