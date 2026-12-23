package org.opencds.cqf.fhir.cr.dev.server.config;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.context.FhirVersionEnum;
import ca.uhn.fhir.repository.IRepository;
import ca.uhn.fhir.rest.api.server.IRepositoryFactory;
import ca.uhn.fhir.rest.server.RestfulServer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.opencds.cqf.fhir.cql.EngineFactoryProvider;
import org.opencds.cqf.fhir.cql.EvaluationSettings;
import org.opencds.cqf.fhir.cql.RepositoryEngineFactoryProvider;
import org.opencds.cqf.fhir.cr.CrSettings;
import org.opencds.cqf.fhir.cr.dev.server.ContentRootChanges;
import org.opencds.cqf.fhir.cr.dev.server.ContentRootWatcher;
import org.opencds.cqf.fhir.cr.dev.server.RepositoryRestProviderRegistrar;
import org.opencds.cqf.fhir.cr.hapi.common.StringTimePeriodHandler;
import org.opencds.cqf.fhir.cr.hapi.config.ProviderLoader;
import org.opencds.cqf.fhir.cr.hapi.config.ProviderSelector;
import org.opencds.cqf.fhir.cr.hapi.r4.R4MeasureEvaluatorMultipleFactory;
import org.opencds.cqf.fhir.cr.hapi.r4.R4MeasureEvaluatorSingleFactory;
import org.opencds.cqf.fhir.cr.hapi.r4.measure.MeasureOperationsProvider;
import org.opencds.cqf.fhir.cr.measure.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.cr.measure.common.MeasurePeriodValidator;
import org.opencds.cqf.fhir.cr.measure.r4.R4MultiMeasureService;
import org.opencds.cqf.fhir.utility.client.TerminologyServerClientSettings;
import org.opencds.cqf.fhir.utility.repository.InMemoryFhirRepository;
import org.opencds.cqf.fhir.utility.repository.ig.IgRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * R4 server wiring. Provides every bean needed to stand up a clinical reasoning server backed by
 * an in-memory {@link IRepository}: FHIR context, RestfulServer, the operation provider chain,
 * the CRUD shim, and the servlet mount.
 *
 * <p>This config does not {@code @Import} {@code CrR4Config} because that drags in the JPA
 * {@code RepositoryConfig} (requires {@code DaoRegistry}). The relevant beans are recreated here
 * with {@link IRepositoryFactory} returning the in-memory repository instead.
 */
@SuppressWarnings("UnstableApiUsage")
@Configuration
@EnableConfigurationProperties(ServerProperties.class)
public class ServerR4Config {

    @Bean
    public FhirContext fhirContext(ServerProperties properties) {
        return FhirContext.forCached(FhirVersionEnum.valueOf(properties.getFhirVersion()));
    }

    @Bean
    public RestfulServer restfulServer(FhirContext fhirContext) {
        return new RestfulServer(fhirContext);
    }

    @Bean
    public ServletRegistrationBean<RestfulServer> restfulServerRegistration(
            RestfulServer restfulServer, ServerProperties properties) {
        var basePath = properties.getBasePath();
        var pattern = basePath.endsWith("/") ? basePath + "*" : basePath + "/*";
        var registration = new ServletRegistrationBean<>(restfulServer, pattern);
        registration.setName("fhirServlet");
        return registration;
    }

    @Bean
    public IRepository repository(FhirContext fhirContext, ServerProperties properties) {
        var root = properties.getContentRoot();
        if (root == null || root.isBlank()) {
            return new InMemoryFhirRepository(fhirContext);
        }
        var path = Path.of(root).toAbsolutePath().normalize();
        if (!Files.isDirectory(path)) {
            throw new IllegalArgumentException("cqf.server.content-root is not a directory: " + path);
        }
        // Conventions (IG or KALM) are auto-detected from the folder's layout.
        return new IgRepository(fhirContext, path);
    }

    /** Hand edits to the content root show on the next request (see {@link ContentRootWatcher}). */
    @Bean
    public ContentRootWatcher contentRootWatcher(
            IRepository repository, ServerProperties properties, EvaluationSettings evaluationSettings) {
        if (repository instanceof IgRepository ig && properties.getContentRoot() != null) {
            return new ContentRootWatcher(
                    Path.of(properties.getContentRoot()).toAbsolutePath().normalize(),
                    new ContentRootChanges(ig, evaluationSettings.getLibraryCache(), ig.fhirContext()));
        }
        return null; // in-memory store: nothing to watch
    }

    @Bean
    public IRepositoryFactory repositoryFactory(IRepository repository) {
        // Single shared store; ignore RequestDetails (no per-tenant scoping yet).
        return rd -> repository;
    }

    @Bean
    public RepositoryRestProviderRegistrar repositoryProviderRegistrar(
            RestfulServer restfulServer, IRepositoryFactory repositoryFactory, FhirContext fhirContext) {
        // null = register every concrete resource type known to the FhirContext.
        return new RepositoryRestProviderRegistrar(restfulServer, repositoryFactory, fhirContext, null);
    }

    // -------------------- CR operation chain --------------------
    // Mirrors the bean shape of CrR4Config but without that class's @Import on the JPA
    // RepositoryConfig. When CrR4Config is split upstream, replace this section with an @Import
    // of the operation-only config.

    @Bean
    public EvaluationSettings evaluationSettings() {
        return EvaluationSettings.getDefault()
                .withRegisteredNamespaces(Map.of(
                        "hl7.fhir.uv.cql",
                        "http://hl7.org/fhir/uv/cql",
                        "hl7.fhir.us.cql",
                        "http://hl7.org/fhir/us/cql"));
    }

    @Bean
    public TerminologyServerClientSettings terminologyServerClientSettings() {
        return TerminologyServerClientSettings.getDefault();
    }

    @Bean
    public CrSettings crSettings(
            EvaluationSettings evaluationSettings, TerminologyServerClientSettings terminologySettings) {
        return new CrSettings()
                .withEvaluationSettings(evaluationSettings)
                .withTerminologyServerClientSettings(terminologySettings);
    }

    @Bean
    public MeasureEvaluationOptions measureEvaluationOptions() {
        return MeasureEvaluationOptions.defaultOptions();
    }

    @Bean
    public MeasurePeriodValidator measurePeriodValidator() {
        return new MeasurePeriodValidator();
    }

    @Bean
    public StringTimePeriodHandler stringTimePeriodHandler() {
        return new StringTimePeriodHandler(ZoneOffset.UTC);
    }

    @Bean
    public R4MeasureEvaluatorSingleFactory r4MeasureEvaluatorSingleFactory(
            IRepositoryFactory repositoryFactory,
            MeasureEvaluationOptions evaluationOptions,
            MeasurePeriodValidator measurePeriodValidator,
            ObjectProvider<EngineFactoryProvider> engines) {
        return (requestDetails, environment) -> new R4MultiMeasureService(
                environment.resolve(repositoryFactory.create(requestDetails)),
                evaluationOptions,
                requestDetails.getFhirServerBase(),
                measurePeriodValidator,
                engines.getIfAvailable(RepositoryEngineFactoryProvider::new));
    }

    @Bean
    public R4MeasureEvaluatorMultipleFactory r4MeasureEvaluatorMultipleFactory(
            IRepositoryFactory repositoryFactory,
            MeasureEvaluationOptions evaluationOptions,
            MeasurePeriodValidator measurePeriodValidator,
            ObjectProvider<EngineFactoryProvider> engines) {
        return (requestDetails, environment) -> new R4MultiMeasureService(
                environment.resolve(repositoryFactory.create(requestDetails)),
                evaluationOptions,
                requestDetails.getFhirServerBase(),
                measurePeriodValidator,
                engines.getIfAvailable(RepositoryEngineFactoryProvider::new));
    }

    @Bean
    public MeasureOperationsProvider r4MeasureOperationsProvider(
            R4MeasureEvaluatorSingleFactory single,
            R4MeasureEvaluatorMultipleFactory multi,
            StringTimePeriodHandler timeHandler) {
        return new MeasureOperationsProvider(single, multi, timeHandler);
    }

    @Bean
    public ProviderLoader providerLoader(
            ApplicationContext applicationContext, FhirContext fhirContext, RestfulServer restfulServer) {
        var selector =
                new ProviderSelector(fhirContext, Map.of(FhirVersionEnum.R4, List.of(MeasureOperationsProvider.class)));
        return new ProviderLoader(restfulServer, applicationContext, selector);
    }

    // RestfulServer.init() runs naturally when Tomcat initializes the servlet — at that point
    // ProviderLoader has already registered all providers (it fires on ContextRefreshedEvent,
    // which precedes servlet container startup). Manually pre-warming via @PostConstruct caused
    // double-registration warnings because @PostConstruct runs before ContextRefreshedEvent.
}
