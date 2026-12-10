package org.opencds.cqf.fhir.cr.hapi.config.r4;

import static org.opencds.cqf.fhir.utility.Constants.CRMI_OPERATION_RELEASE;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.context.FhirVersionEnum;
import ca.uhn.fhir.rest.server.RestfulServer;
import java.util.List;
import java.util.Map;
import org.opencds.cqf.fhir.cr.hapi.common.AsyncJobService;
import org.opencds.cqf.fhir.cr.hapi.common.AsyncOperationHelper;
import org.opencds.cqf.fhir.cr.hapi.common.IImplementationGuideProcessorFactory;
import org.opencds.cqf.fhir.cr.hapi.common.ILibraryProcessorFactory;
import org.opencds.cqf.fhir.cr.hapi.common.ReleaseAsyncJobStatusProvider;
import org.opencds.cqf.fhir.cr.hapi.config.CrProcessorConfig;
import org.opencds.cqf.fhir.cr.hapi.config.ProviderLoader;
import org.opencds.cqf.fhir.cr.hapi.config.ProviderSelector;
import org.opencds.cqf.fhir.cr.hapi.r4.implementationguide.ImplementationGuideReleaseProvider;
import org.opencds.cqf.fhir.cr.hapi.r4.library.LibraryReleaseProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration
@Import(CrProcessorConfig.class)
public class ReleaseOperationConfig {
    public static final String RELEASE_ASYNC_JOB_SERVICE = "releaseAsyncJobService";
    public static final String RELEASE_ASYNC_OPERATION_HELPER = "releaseAsyncOperationHelper";

    @Bean
    ImplementationGuideReleaseProvider r4ImplementationGuideReleaseProvider(
            IImplementationGuideProcessorFactory implementationGuideProcessorFactory,
            @Qualifier(RELEASE_ASYNC_OPERATION_HELPER) AsyncOperationHelper asyncOperationHelper) {
        return new ImplementationGuideReleaseProvider(implementationGuideProcessorFactory, asyncOperationHelper);
    }

    @Bean
    LibraryReleaseProvider r4LibraryReleaseProvider(
            ILibraryProcessorFactory libraryProcessorFactory,
            @Qualifier(RELEASE_ASYNC_OPERATION_HELPER) AsyncOperationHelper asyncOperationHelper) {
        return new LibraryReleaseProvider(libraryProcessorFactory, asyncOperationHelper);
    }

    @Bean(name = "releaseOperationLoader")
    public ProviderLoader releaseOperationLoader(
            ApplicationContext applicationContext, FhirContext fhirContext, RestfulServer restfulServer) {
        var selector = new ProviderSelector(
                fhirContext,
                Map.of(
                        FhirVersionEnum.R4,
                        List.of(
                                ImplementationGuideReleaseProvider.class,
                                LibraryReleaseProvider.class,
                                ReleaseAsyncJobStatusProvider.class)));

        return new ProviderLoader(restfulServer, applicationContext, selector);
    }

    @Bean(name = RELEASE_ASYNC_JOB_SERVICE)
    AsyncJobService releaseAsyncJobService() {
        return new AsyncJobService(CRMI_OPERATION_RELEASE);
    }

    @Bean(name = RELEASE_ASYNC_OPERATION_HELPER)
    AsyncOperationHelper releaseAsyncOperationHelper(
            @Qualifier(RELEASE_ASYNC_JOB_SERVICE) AsyncJobService releaseAsyncJobService) {
        return new AsyncOperationHelper(releaseAsyncJobService);
    }

    @Bean
    ReleaseAsyncJobStatusProvider releaseJobStatusProvider(
            @Qualifier(RELEASE_ASYNC_JOB_SERVICE) AsyncJobService releaseAsyncJobService) {
        return new ReleaseAsyncJobStatusProvider(releaseAsyncJobService);
    }
}
