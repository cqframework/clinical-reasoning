package org.opencds.cqf.fhir.cr.spring.measure;

import ca.uhn.fhir.repository.IRepository;
import org.opencds.cqf.fhir.cql.EngineFactoryProvider;
import org.opencds.cqf.fhir.cql.RepositoryEngineFactoryProvider;
import org.opencds.cqf.fhir.cr.measure.MeasureService;
import org.opencds.cqf.fhir.cr.measure.core.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.cr.measure.core.dstu3.Dstu3MeasureVersion;
import org.opencds.cqf.fhir.cr.measure.core.r4.R4MeasureVersion;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

@Configuration
@ComponentScan("org.opencds.cqf.fhir.cr.measure")
public class MeasureConfiguration {

    @Bean
    MeasureService<org.hl7.fhir.dstu3.model.Measure, org.hl7.fhir.dstu3.model.MeasureReport> dstu3MeasureService(
            IRepository repository,
            MeasureEvaluationOptions measureEvaluationOptions,
            ObjectProvider<EngineFactoryProvider> engines) {
        return new MeasureService<>(
                new Dstu3MeasureVersion(),
                repository,
                measureEvaluationOptions,
                engines.getIfAvailable(RepositoryEngineFactoryProvider::new));
    }

    @Bean
    MeasureService<org.hl7.fhir.r4.model.Measure, org.hl7.fhir.r4.model.MeasureReport> r4MeasureService(
            IRepository repository,
            MeasureEvaluationOptions measureEvaluationOptions,
            ObjectProvider<EngineFactoryProvider> engines) {
        return new MeasureService<>(
                new R4MeasureVersion(),
                repository,
                measureEvaluationOptions,
                engines.getIfAvailable(RepositoryEngineFactoryProvider::new));
    }
}
