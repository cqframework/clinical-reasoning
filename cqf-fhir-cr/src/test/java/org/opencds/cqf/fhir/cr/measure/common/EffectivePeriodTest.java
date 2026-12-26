package org.opencds.cqf.fhir.cr.measure.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.hl7.fhir.dstu3.model.DateTimeType;
import org.hl7.fhir.dstu3.model.Measure;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.opencds.cqf.fhir.cr.measure.dstu3.Dstu3MeasureDefBuilder;

class EffectivePeriodTest {

    @ParameterizedTest
    @CsvSource({
        "2024, 2024, 2024-01-01, 2024-12-31",
        "2024-02, 2024-02, 2024-02-01, 2024-02-29",
        "2024-01-01, 2024-12-31, 2024-01-01, 2024-12-31",
        "2024-01-01T00:00:00.000Z, 2024-12-31T23:59:59.999Z, 2024-01-01, 2024-12-31"
    })
    void itHasTheWholeDaysOfAnyPrecision(String start, String end, String first, String last) {
        var period = EffectivePeriod.of(start, end);
        assertEquals(first, period.start().toString());
        assertEquals(last, period.end().toString());
    }

    @Test
    void itNeedsBothEnds() {
        assertNull(EffectivePeriod.of("2024", null));
        assertNull(EffectivePeriod.of(null, "2024"));
    }

    @Test
    void dstu3MeasuresHaveOneToo() {
        var measure = new Measure();
        measure.setId("Measure/m");
        measure.setUrl("http://example.com/Measure/m");
        assertNull(new Dstu3MeasureDefBuilder().build(measure).effectivePeriod());

        measure.getEffectivePeriod().setStartElement(new DateTimeType("2024")).setEndElement(new DateTimeType("2024"));
        assertEquals(
                EffectivePeriod.of("2024", "2024"),
                new Dstu3MeasureDefBuilder().build(measure).effectivePeriod());
    }
}
