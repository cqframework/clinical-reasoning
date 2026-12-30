package org.opencds.cqf.fhir.cr.hapi.config.dstu3;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.context.FhirVersionEnum;
import ca.uhn.fhir.rest.api.server.IRepositoryFactory;
import ca.uhn.fhir.rest.server.RestfulServer;
import java.util.List;
import java.util.Map;
import org.hl7.fhir.dstu3.model.Measure;
import org.hl7.fhir.dstu3.model.MeasureReport;
import org.opencds.cqf.fhir.cql.EngineFactoryProvider;
import org.opencds.cqf.fhir.cql.RepositoryEngineFactoryProvider;
import org.opencds.cqf.fhir.cr.hapi.common.MeasureServiceFactory;
import org.opencds.cqf.fhir.cr.hapi.config.ProviderLoader;
import org.opencds.cqf.fhir.cr.hapi.config.ProviderSelector;
import org.opencds.cqf.fhir.cr.hapi.config.RepositoryConfig;
import org.opencds.cqf.fhir.cr.hapi.dstu3.measure.MeasureOperationsProvider;
import org.opencds.cqf.fhir.cr.measure.MeasureService;
import org.opencds.cqf.fhir.cr.measure.core.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.cr.measure.core.dstu3.Dstu3MeasureVersion;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@SuppressWarnings("UnstableApiUsage")
@Configuration
@Import({RepositoryConfig.class, CqlOperationConfig.class, EvaluateOperationConfig.class})
public class CrDstu3Config {

    @Bean
    MeasureServiceFactory<Measure, MeasureReport> dstu3MeasureServiceFactory(
            IRepositoryFactory repositoryFactory,
            MeasureEvaluationOptions evaluationOptions,
            ObjectProvider<EngineFactoryProvider> engines) {
        return (requestDetails, environment) -> new MeasureService<>(
                new Dstu3MeasureVersion(),
                environment.resolve(repositoryFactory.create(requestDetails)),
                evaluationOptions,
                engines.getIfAvailable(RepositoryEngineFactoryProvider::new));
    }

    @Bean
    MeasureOperationsProvider dstu3MeasureOperationsProvider(
            MeasureServiceFactory<Measure, MeasureReport> dstu3MeasureServiceFactory) {
        return new MeasureOperationsProvider(dstu3MeasureServiceFactory);
    }

    @Bean
    public ProviderLoader dstu3PdLoader(
            ApplicationContext applicationContext, FhirContext fhirContext, RestfulServer restfulServer) {

        var selector = new ProviderSelector(
                fhirContext, Map.of(FhirVersionEnum.DSTU3, List.of((MeasureOperationsProvider.class))));

        return new ProviderLoader(restfulServer, applicationContext, selector);
    }
}
