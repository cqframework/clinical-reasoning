package org.opencds.cqf.fhir.cr.cli.command;

import ca.uhn.fhir.parser.IParser;
import jakarta.annotation.Nullable;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.Measure;
import org.hl7.fhir.r4.model.MeasureReport;
import org.hl7.fhir.r4.model.Parameters;
import org.opencds.cqf.fhir.cr.cli.argument.MeasureCommandArgument;
import org.opencds.cqf.fhir.cr.cli.command.CqlCommand.SubjectContext;
import org.opencds.cqf.fhir.cr.cli.command.EngineFactory.EngineBundle;
import org.opencds.cqf.fhir.cr.measure.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.cr.measure.MeasureService;
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.common.SubjectCql;
import org.opencds.cqf.fhir.cr.measure.helper.DateHelper;
import org.opencds.cqf.fhir.cr.measure.pipeline.MemberResults;
import org.opencds.cqf.fhir.cr.measure.r4.R4MeasureVersion;
import picocli.CommandLine.ArgGroup;
import picocli.CommandLine.Command;

@Command(
        name = "measure",
        mixinStandardHelpOptions = true,
        description = "Evaluate FHIR Measures against FHIR resources.")
public class MeasureCommand implements Callable<Integer> {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(MeasureCommand.class);

    @ArgGroup(multiplicity = "1", exclusive = false)
    public MeasureCommandArgument args;

    @Override
    public Integer call() throws IOException {
        var setupStart = System.nanoTime();
        var result = createMeasureCommandResult(this.args);
        var setupEnd = System.nanoTime();
        var initializationTime = (setupEnd - setupStart) / 1_000_000.0; // Convert to milliseconds

        var evalStart = System.nanoTime();

        AtomicLong counter = new AtomicLong();
        result.measureReports().forEach(x -> {
            counter.incrementAndGet();
        });

        var evalEnd = System.nanoTime();
        var evalTime = (evalEnd - evalStart) / 1_000_000;
        log.info("Completed evaluation for {} measure reports", counter.get());
        log.info("Initialization time: {} ms", initializationTime);
        log.info("Evaluation time: {} ms", evalTime);
        log.info("Average time per measure report: {} ms", evalTime / counter.get());
        return 0;
    }

    public record MeasureCommandResult(Stream<MeasureReport> measureReports, EngineBundle engineBundle) {}

    public static MeasureCommandResult createMeasureCommandResult(MeasureCommandArgument args) throws IOException {
        // Build the engine bundle directly (rather than via CqlCommand's incomplete library-only
        // $evaluate) so that CR owns the full measure evaluation, as the server does.
        var bundle = EngineFactory.createEngineBundle(args.cql);
        var engine = bundle.engine();

        var measure = bundle.repository().read(Measure.class, new IdType(args.measureName));

        var service = new MeasureService<>(
                new R4MeasureVersion(),
                bundle.repository(),
                new MeasureEvaluationOptions().setEvaluationSettings(bundle.evaluationSettings()));

        // Parse period dates once
        var start = args.periodStart != null
                ? LocalDate.parse(args.periodStart, DateTimeFormatter.ISO_LOCAL_DATE)
                        .atStartOfDay(ZoneId.systemDefault())
                : null;

        var end = args.periodEnd != null
                ? LocalDate.parse(args.periodEnd, DateTimeFormatter.ISO_LOCAL_DATE)
                        .atTime(LocalTime.MAX)
                        .atZone(ZoneId.systemDefault())
                : null;

        Path reportOutput = args.reportPath != null ? Path.of(args.reportPath) : null;
        if (reportOutput != null) {
            Files.createDirectories(reportOutput);
        }

        // Preserve the --output-path per-subject CQL expression dump. This used to be produced by
        // CqlCommand; now we write it from the engine-path results instead.
        Path txtOutput = args.cql.outputPath != null ? Path.of(args.cql.outputPath) : null;
        if (txtOutput != null) {
            Files.createDirectories(txtOutput);
        }

        // Subjects come from the -c/-cv context pairs, same source CqlCommand uses.
        var subjectContexts =
                args.cql.parameters.context.stream().map(c -> new SubjectContext(c.contextName, c.contextValue));

        // The same for every subject, so done once. Subjects are evaluated as the stream is consumed.
        var measures = List.of(measure);
        var period = start == null || end == null ? null : DateHelper.buildMeasurementPeriodInterval(start, end);
        var plan = service.plan(measures, period, new Parameters());
        var session = service.open(plan, engine);
        var reports = service.reports(measures, plan, MeasureEvalType.SUBJECT, session);

        var measureResults = subjectContexts
                .map(sc -> {
                    var members = MemberResults.evaluatedBy(session, List.of(sc.subjectId()));
                    if (txtOutput != null) {
                        members = members.onEach(cql -> writeCqlResultsToFile(cql, sc.value(), txtOutput));
                    }
                    return new SubjectAndReport(
                            sc.value(), reports.first(members).report());
                })
                .map(sr -> {
                    if (reportOutput != null) {
                        var json = bundle.parser().encodeResourceToString(sr.report());
                        try {
                            writeMeasureReportToFile(json, sr.subjectId(), reportOutput);
                            log.info("Measure report for {} written to: {}", sr.subjectId(), reportOutput);
                        } catch (IOException e) {
                            throw new RuntimeException("Failed to write measure report for " + sr.subjectId(), e);
                        }
                    } else {
                        System.out.println(bundle.parser().encodeResourceToString(sr.report()));
                    }

                    log.info("✅ Completed {}", sr.subjectId());
                    return sr.report();
                });

        return new MeasureCommandResult(measureResults, bundle);
    }

    @Nullable
    private static Measure getMeasure(IParser parser, String measurePath, String measureName) {
        if (measureName == null || measurePath == null) {
            return null;
        }

        try (var is = Files.newInputStream(Path.of(measurePath, measureName + ".json"))) {
            return (Measure) parser.parseResource(is);
        } catch (IOException e) {
            throw new IllegalArgumentException(
                    "measureName: %s not found at path: %s".formatted(measureName, measurePath), e);
        }
    }

    public record SubjectAndReport(String subjectId, MeasureReport report) {}

    private static void writeMeasureReportToFile(String json, String contextValue, Path path) throws IOException {
        Path outputPath = path.resolve(contextValue + ".json");
        // Ensure parent directories exist
        Files.createDirectories(outputPath.getParent());

        // Write JSON to file
        try (OutputStream out = Files.newOutputStream(
                outputPath,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE)) {
            out.write(json.getBytes());
        }
    }

    /**
     * Writes a subject's CQL expression results to a {@code <output-path>/<contextValue>.txt} file, as
     * CQL returned them.
     */
    private static void writeCqlResultsToFile(SubjectCql cql, String contextValue, Path txtOutput) {
        if (cql.subjectId() == null) {
            // Errors that concern every subject, which the report shows
            return;
        }
        Path outputPath = txtOutput.resolve(contextValue + ".txt");
        try (OutputStream out = Files.newOutputStream(
                outputPath,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE)) {
            for (var measure : cql.measures()) {
                if (measure.results() != null) {
                    Utilities.writeResult(measure.results().getResult(), out);
                }
            }
        } catch (IOException e) {
            throw new RuntimeException("Failed to write CQL results for " + cql.subjectId(), e);
        }
    }
}
