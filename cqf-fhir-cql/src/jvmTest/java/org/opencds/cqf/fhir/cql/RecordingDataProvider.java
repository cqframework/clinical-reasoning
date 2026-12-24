package org.opencds.cqf.fhir.cql;

import java.util.List;
import org.opencds.cqf.cql.engine.data.CompositeDataProvider;
import org.opencds.cqf.cql.engine.data.DataProvider;
import org.opencds.cqf.cql.engine.runtime.Code;
import org.opencds.cqf.cql.engine.runtime.Interval;
import org.opencds.cqf.cql.engine.runtime.Value;

/** Records each retrieve as {@code dataType/contextValue}. */
class RecordingDataProvider extends CompositeDataProvider {

    private final List<String> retrieves;

    RecordingDataProvider(DataProvider inner, List<String> retrieves) {
        super(inner, inner);
        this.retrieves = retrieves;
    }

    @Override
    public Iterable<Value> retrieve(
            String context,
            String contextPath,
            String contextValue,
            String dataType,
            String templateId,
            String codePath,
            Iterable<Code> codes,
            String valueSet,
            String datePath,
            String dateLowPath,
            String dateHighPath,
            Interval dateRange) {
        retrieves.add(dataType + "/" + contextValue);
        return super.retrieve(
                context,
                contextPath,
                contextValue,
                dataType,
                templateId,
                codePath,
                codes,
                valueSet,
                datePath,
                dateLowPath,
                dateHighPath,
                dateRange);
    }
}
