package org.opencds.cqf.fhir.cr.hapi.config.r4;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.context.FhirVersionEnum;
import ca.uhn.fhir.rest.server.RestfulServer;
import ca.uhn.fhir.rest.server.provider.ProviderConstants;
import java.util.Arrays;
import java.util.Map;
import org.opencds.cqf.fhir.cr.hapi.common.AsyncJobService;
import org.opencds.cqf.fhir.cr.hapi.common.AsyncOperationHelper;
import org.opencds.cqf.fhir.cr.hapi.common.IGraphDefinitionProcessorFactory;
import org.opencds.cqf.fhir.cr.hapi.common.ILibraryProcessorFactory;
import org.opencds.cqf.fhir.cr.hapi.common.IPlanDefinitionProcessorFactory;
import org.opencds.cqf.fhir.cr.hapi.common.IQuestionnaireProcessorFactory;
import org.opencds.cqf.fhir.cr.hapi.common.IValueSetProcessorFactory;
import org.opencds.cqf.fhir.cr.hapi.common.PackageAsyncJobStatusProvider;
import org.opencds.cqf.fhir.cr.hapi.config.CrProcessorConfig;
import org.opencds.cqf.fhir.cr.hapi.config.ProviderLoader;
import org.opencds.cqf.fhir.cr.hapi.config.ProviderSelector;
import org.opencds.cqf.fhir.cr.hapi.r4.graphdefinition.GraphDefinitionPackageProvider;
import org.opencds.cqf.fhir.cr.hapi.r4.library.LibraryPackageProvider;
import org.opencds.cqf.fhir.cr.hapi.r4.plandefinition.PlanDefinitionPackageProvider;
import org.opencds.cqf.fhir.cr.hapi.r4.questionnaire.QuestionnairePackageProvider;
import org.opencds.cqf.fhir.cr.hapi.r4.valueset.ValueSetPackageProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration
@Import(CrProcessorConfig.class)
public class PackageOperationConfig {
    public static final String PACKAGE_ASYNC_JOB_SERVICE = "packageAsyncJobService";
    public static final String PACKAGE_ASYNC_OPERATION_HELPER = "packageAsyncOperationHelper";

    @Bean
    PlanDefinitionPackageProvider r4PlanDefinitionPackageProvider(
            IPlanDefinitionProcessorFactory planDefinitionProcessorFactory,
            @Qualifier(PACKAGE_ASYNC_OPERATION_HELPER) AsyncOperationHelper asyncOperationHelper) {
        return new PlanDefinitionPackageProvider(planDefinitionProcessorFactory, asyncOperationHelper);
    }

    @Bean
    QuestionnairePackageProvider r4QuestionnairePackageProvider(
            IQuestionnaireProcessorFactory questionnaireProcessorFactory,
            @Qualifier(PACKAGE_ASYNC_OPERATION_HELPER) AsyncOperationHelper asyncOperationHelper) {
        return new QuestionnairePackageProvider(questionnaireProcessorFactory, asyncOperationHelper);
    }

    @Bean
    LibraryPackageProvider r4LibraryPackageProvider(
            ILibraryProcessorFactory libraryProcessorFactory,
            @Qualifier(PACKAGE_ASYNC_OPERATION_HELPER) AsyncOperationHelper asyncOperationHelper) {
        return new LibraryPackageProvider(libraryProcessorFactory, asyncOperationHelper);
    }

    @Bean
    ValueSetPackageProvider r4ValueSetPackageProvider(
            IValueSetProcessorFactory valueSetProcessorFactory,
            @Qualifier(PACKAGE_ASYNC_OPERATION_HELPER) AsyncOperationHelper asyncOperationHelper) {
        return new ValueSetPackageProvider(valueSetProcessorFactory, asyncOperationHelper);
    }

    @Bean
    GraphDefinitionPackageProvider r4GraphDefinitionPackageProvider(
            IGraphDefinitionProcessorFactory graphDefinitionProcessorFactory,
            @Qualifier(PACKAGE_ASYNC_OPERATION_HELPER) AsyncOperationHelper asyncOperationHelper) {
        return new GraphDefinitionPackageProvider(graphDefinitionProcessorFactory, asyncOperationHelper);
    }

    @Bean(name = "packageOperationLoader")
    public ProviderLoader packageOperationLoader(
            ApplicationContext applicationContext, FhirContext fhirContext, RestfulServer restfulServer) {
        var selector = new ProviderSelector(
                fhirContext,
                Map.of(
                        FhirVersionEnum.R4,
                        Arrays.asList(
                                LibraryPackageProvider.class,
                                QuestionnairePackageProvider.class,
                                PlanDefinitionPackageProvider.class,
                                ValueSetPackageProvider.class,
                                GraphDefinitionPackageProvider.class,
                                PackageAsyncJobStatusProvider.class)));

        return new ProviderLoader(restfulServer, applicationContext, selector);
    }

    @Bean(name = PACKAGE_ASYNC_JOB_SERVICE)
    AsyncJobService packageAsyncJobService() {
        return new AsyncJobService(ProviderConstants.CR_OPERATION_PACKAGE);
    }

    @Bean(name = PACKAGE_ASYNC_OPERATION_HELPER)
    AsyncOperationHelper packageAsyncOperationHelper(
            @Qualifier(PACKAGE_ASYNC_JOB_SERVICE) AsyncJobService packageAsyncJobService) {
        return new AsyncOperationHelper(packageAsyncJobService);
    }

    @Bean
    PackageAsyncJobStatusProvider packageJobStatusProvider(
            @Qualifier(PACKAGE_ASYNC_JOB_SERVICE) AsyncJobService packageAsyncJobService) {
        return new PackageAsyncJobStatusProvider(packageAsyncJobService);
    }
}
