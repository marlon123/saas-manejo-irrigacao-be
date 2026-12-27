package com.irrigation.application.service;

import com.irrigation.support.TestUsers;

import com.irrigation.application.dto.ManualIrrigationInput;
import com.irrigation.application.dto.ManualIrrigationOutput;
import com.irrigation.application.validation.FieldViolation;
import com.irrigation.application.validation.ValidationFailedException;
import com.irrigation.domain.exception.EntityNotFoundException;
import com.irrigation.support.InMemoryManualIrrigationRepository;
import com.irrigation.support.InMemoryAreaRepository;
import com.irrigation.support.InMemoryRecommendationRepository;
import com.irrigation.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static com.irrigation.support.TestData.TODAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Testes unitários do {@link ManualIrrigationService} (Req 6, 11.6), sem Spring nem Docker. */
class ManualIrrigationServiceTest {

    private static final LocalDate DAY = LocalDate.of(2026, 11, 1);

    private InMemoryManualIrrigationRepository repository;
    private InMemoryAreaRepository areas;
    private ManualIrrigationService service;
    private UUID areaId;

    @BeforeEach
    void setUp() {
        repository = new InMemoryManualIrrigationRepository();
        areas = new InMemoryAreaRepository(new InMemoryRecommendationRepository());
        service = new ManualIrrigationService(repository, areas, TestData.fixedClock(), TestUsers.currentUser());
        areaId = areas.save(TestData.area(), TestUsers.USER.getId()).getId();
    }

    private static List<String> fields(ValidationFailedException e) {
        return e.getViolations().stream().map(FieldViolation::field).toList();
    }

    @Test
    void upsertCreatesTheRecord() {
        ManualIrrigationOutput out = service.upsert(areaId, TestData.manualIrrigationInput(DAY, "12.50"));

        assertThat(out.areaId()).isEqualTo(areaId);
        assertThat(out.date()).isEqualTo(DAY);
        assertThat(out.manualIrrigationMm()).isEqualByComparingTo("12.5");
        assertThat(repository.count()).isEqualTo(1);
    }

    @Test
    void upsertReplacesTheValueKeepingASingleRow() {
        ManualIrrigationOutput first = service.upsert(areaId, TestData.manualIrrigationInput(DAY, "10"));

        ManualIrrigationOutput second = service.upsert(areaId, TestData.manualIrrigationInput(DAY, "7.25"));

        assertThat(repository.count()).isEqualTo(1);
        assertThat(second.id()).isEqualTo(first.id());
        assertThat(service.findByDate(areaId, DAY).manualIrrigationMm()).isEqualByComparingTo("7.25");
    }

    @Test
    void explicitZeroIsAccepted() {
        ManualIrrigationOutput out = service.upsert(areaId, TestData.manualIrrigationInput(DAY, "0"));

        assertThat(out.manualIrrigationMm()).isEqualByComparingTo("0");
        assertThat(repository.count()).isEqualTo(1);
    }

    @Test
    void zeroOverwritesAPreviousPositiveValue() {
        service.upsert(areaId, TestData.manualIrrigationInput(DAY, "10"));

        service.upsert(areaId, TestData.manualIrrigationInput(DAY, "0"));

        assertThat(service.findByDate(areaId, DAY).manualIrrigationMm()).isEqualByComparingTo("0");
    }

    @Test
    void omittedIrrigationIsRejectedWithoutAssumingZero() {
        assertThatThrownBy(() -> service.upsert(areaId, new ManualIrrigationInput(DAY, null)))
                .isInstanceOfSatisfying(ValidationFailedException.class, e ->
                        assertThat(fields(e)).containsExactly("manualIrrigationMm"));
        assertThat(repository.count()).isZero();
    }

    @Test
    void omittedIrrigationDoesNotOverwriteAnExistingRecord() {
        service.upsert(areaId, TestData.manualIrrigationInput(DAY, "10"));

        assertThatThrownBy(() -> service.upsert(areaId, new ManualIrrigationInput(DAY, null)))
                .isInstanceOf(ValidationFailedException.class);

        assertThat(service.findByDate(areaId, DAY).manualIrrigationMm()).isEqualByComparingTo("10");
    }

    @Test
    void missingDateAndIrrigationAreReportedTogether() {
        assertThatThrownBy(() -> service.upsert(areaId, new ManualIrrigationInput(null, null)))
                .isInstanceOfSatisfying(ValidationFailedException.class, e ->
                        assertThat(fields(e)).containsExactlyInAnyOrder("date", "manualIrrigationMm"));
        assertThatThrownBy(() -> service.upsert(areaId, null))
                .isInstanceOfSatisfying(ValidationFailedException.class, e ->
                        assertThat(fields(e)).containsExactlyInAnyOrder("date", "manualIrrigationMm"));
    }

    @Test
    void negativeAndOutOfRangeValuesAreRejected() {
        assertThatThrownBy(() -> service.upsert(areaId, TestData.manualIrrigationInput(DAY, "-1")))
                .isInstanceOfSatisfying(ValidationFailedException.class, e ->
                        assertThat(fields(e)).containsExactly("manualIrrigationMm"));
        assertThatThrownBy(() -> service.upsert(areaId, TestData.manualIrrigationInput(DAY, "1000.01")))
                .isInstanceOf(ValidationFailedException.class);
        assertThat(repository.count()).isZero();
    }

    @Test
    void futureDateIsRejectedAndTodayIsAccepted() {
        assertThatThrownBy(() -> service.upsert(areaId, TestData.manualIrrigationInput(TODAY.plusDays(1), "5")))
                .isInstanceOfSatisfying(ValidationFailedException.class, e ->
                        assertThat(fields(e)).containsExactly("date"));
        assertThat(repository.count()).isZero();

        service.upsert(areaId, TestData.manualIrrigationInput(TODAY, "5"));

        assertThat(repository.count()).isEqualTo(1);
    }

    @Test
    void validationErrorWinsOverMissingArea() {
        assertThatThrownBy(() -> service.upsert(UUID.randomUUID(), new ManualIrrigationInput(DAY, null)))
                .isInstanceOf(ValidationFailedException.class);
    }

    @Test
    void upsertForUnknownAreaIs404AndPersistsNothing() {
        assertThatThrownBy(() -> service.upsert(UUID.randomUUID(), TestData.manualIrrigationInput(DAY, "5")))
                .isInstanceOf(EntityNotFoundException.class);
        assertThat(repository.count()).isZero();
    }

    // -------------------------------------------------------------- consulta

    @Test
    void findByPeriodReturnsInclusiveRangeInAscendingOrder() {
        service.upsert(areaId, TestData.manualIrrigationInput(DAY.plusDays(2), "3"));
        service.upsert(areaId, TestData.manualIrrigationInput(DAY, "1"));
        service.upsert(areaId, TestData.manualIrrigationInput(DAY.plusDays(1), "2"));
        service.upsert(areaId, TestData.manualIrrigationInput(DAY.plusDays(5), "9"));

        assertThat(service.findByPeriod(areaId, DAY, DAY.plusDays(2))).extracting(ManualIrrigationOutput::date)
                .containsExactly(DAY, DAY.plusDays(1), DAY.plusDays(2));
    }

    @Test
    void findByPeriodWithoutRecordsIsAnEmptyList() {
        assertThat(service.findByPeriod(areaId, DAY, DAY.plusDays(10))).isEmpty();
    }

    @Test
    void findByPeriodOfUnknownAreaIs404() {
        assertThatThrownBy(() -> service.findByPeriod(UUID.randomUUID(), DAY, DAY.plusDays(1)))
                .isInstanceOf(EntityNotFoundException.class);
    }

    @Test
    void findByPeriodWithFromAfterToIs400() {
        assertThatThrownBy(() -> service.findByPeriod(areaId, DAY.plusDays(1), DAY))
                .isInstanceOfSatisfying(ValidationFailedException.class, e ->
                        assertThat(fields(e)).containsExactly("from"));
    }

    @Test
    void findByPeriodLongerThan366DaysIs400AndExactly366IsAccepted() {
        LocalDate from = LocalDate.of(2026, 1, 1);

        assertThatThrownBy(() -> service.findByPeriod(areaId, from, from.plusDays(366)))
                .isInstanceOfSatisfying(ValidationFailedException.class, e ->
                        assertThat(fields(e)).containsExactly("to"));
        assertThat(service.findByPeriod(areaId, from, from.plusDays(365))).isEmpty();
    }

    @Test
    void periodErrorWinsOverMissingArea() {
        assertThatThrownBy(() -> service.findByPeriod(UUID.randomUUID(), DAY.plusDays(1), DAY))
                .isInstanceOf(ValidationFailedException.class);
    }

    @Test
    void findByDateReturns404WithoutRecordAndForUnknownArea() {
        assertThatThrownBy(() -> service.findByDate(areaId, DAY)).isInstanceOf(EntityNotFoundException.class);
        assertThatThrownBy(() -> service.findByDate(UUID.randomUUID(), DAY))
                .isInstanceOf(EntityNotFoundException.class);
    }
}
