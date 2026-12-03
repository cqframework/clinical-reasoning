package org.opencds.cqf.fhir.cr.hapi.config.r4;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.context.FhirVersionEnum;
import ca.uhn.fhir.rest.server.RestfulServer;
import java.util.Arrays;
import java.util.Map;
import org.opencds.cqf.fhir.cr.hapi.common.AsyncJobService;
import org.opencds.cqf.fhir.cr.hapi.common.AsyncOperationHelper;
import org.opencds.cqf.fhir.cr.hapi.common.CreateChangelogAsyncJobStatusProvider;
import org.opencds.cqf.fhir.cr.hapi.common.ILibraryProcessorFactory;
import org.opencds.cqf.fhir.cr.hapi.config.CrProcessorConfig;
import org.opencds.cqf.fhir.cr.hapi.config.ProviderLoader;
import org.opencds.cqf.fhir.cr.hapi.config.ProviderSelector;
import org.opencds.cqf.fhir.cr.hapi.r4.library.LibraryCreateChangelogProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration
@Import(CrProcessorConfig.class)
public class CreateChangelogOperationConfig {
    public static final String CREATE_CHANGELOG_ASYNC_JOB_SERVICE = "createChangelogAsyncJobService";
    public static final String CREATE_CHANGELOG_ASYNC_OPERATION_HELPER = "createChangelogAsyncOperationHelper";

    @Bean
    LibraryCreateChangelogProvider r4LibraryCreateChangelogProvider(
            ILibraryProcessorFactory libraryProcessorFactory,
            @Qualifier(CREATE_CHANGELOG_ASYNC_OPERATION_HELPER) AsyncOperationHelper asyncOperationHelper) {
        return new LibraryCreateChangelogProvider(libraryProcessorFactory, asyncOperationHelper);
    }

    @Bean(name = "createChangelogOperationLoader")
    public ProviderLoader createChangelogOperationLoader(
            ApplicationContext applicationContext, FhirContext fhirContext, RestfulServer restfulServer) {
        var selector = new ProviderSelector(
                fhirContext,
                Map.of(
                        FhirVersionEnum.R4,
                        Arrays.asList(
                                LibraryCreateChangelogProvider.class, CreateChangelogAsyncJobStatusProvider.class)));

        return new ProviderLoader(restfulServer, applicationContext, selector);
    }

    @Bean(name = CREATE_CHANGELOG_ASYNC_JOB_SERVICE)
    AsyncJobService createChangelogAsyncJobService() {
        return new AsyncJobService(CreateChangelogAsyncJobStatusProvider.CREATE_CHANGELOG_OPERATION);
    }

    @Bean(name = CREATE_CHANGELOG_ASYNC_OPERATION_HELPER)
    AsyncOperationHelper createChangelogAsyncOperationHelper(
            @Qualifier(CREATE_CHANGELOG_ASYNC_JOB_SERVICE) AsyncJobService createChangelogAsyncJobService) {
        return new AsyncOperationHelper(createChangelogAsyncJobService);
    }

    @Bean
    CreateChangelogAsyncJobStatusProvider createChangelogJobStatusProvider(
            @Qualifier(CREATE_CHANGELOG_ASYNC_JOB_SERVICE) AsyncJobService createChangelogAsyncJobService) {
        return new CreateChangelogAsyncJobStatusProvider(createChangelogAsyncJobService);
    }
}
