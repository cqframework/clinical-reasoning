package org.opencds.cqf.fhir.cr.questionnaireresponse.extract;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.hl7.fhir.instance.model.api.IBaseCoding;
import org.hl7.fhir.instance.model.api.IBaseExtension;
import org.hl7.fhir.instance.model.api.IBaseReference;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.opencds.cqf.fhir.utility.Constants;
import org.opencds.cqf.fhir.utility.adapter.IItemComponentAdapter;
import org.opencds.cqf.fhir.utility.adapter.IQuestionnaireItemComponentAdapter;
import org.opencds.cqf.fhir.utility.adapter.IQuestionnaireResponseItemAnswerComponentAdapter;
import org.opencds.cqf.fhir.utility.adapter.IQuestionnaireResponseItemComponentAdapter;

public class ProcessItem {
    private final ObservationResolver observationResolver;

    public ProcessItem() {
        observationResolver = new ObservationResolver();
    }

    public void processItem(
            ExtractRequest request,
            ItemPair itemPair,
            Map<String, List<IBaseCoding>> questionnaireCodeMap,
            List<IBaseResource> resources,
            IBaseReference subject) {
        if (questionnaireCodeMap == null || questionnaireCodeMap.isEmpty()) {
            throw new IllegalArgumentException(
                    "Unable to retrieve Questionnaire code map for Observation based extraction");
        }
        var categoryExts = getCategoryExtensions(request, itemPair.getResponseItem());
        var answers = itemPair.getResponseItem().getAnswer();
        var questionnaireItem = itemPair.getItem();
        if (!answers.isEmpty()) {
            answers.forEach(answer -> {
                var answerItems = answer.getItem();
                if (!answerItems.isEmpty()) {
                    answerItems.forEach(answerChild -> {
                        var childPair = new ItemPair(itemPair.getItem(), answerChild);
                        processItem(request, childPair, questionnaireCodeMap, resources, subject);
                    });
                } else {
                    var linkId = itemPair.getResponseItem().getLinkId();
                    if (questionnaireCodeMap.get(linkId) != null
                            && !questionnaireCodeMap.get(linkId).isEmpty()) {
                        resources.add(createObservationFromItemAnswer(
                                request,
                                answer,
                                questionnaireItem,
                                linkId,
                                subject,
                                questionnaireCodeMap,
                                categoryExts));
                    }
                }
            });
        }
    }

    private IBaseResource createObservationFromItemAnswer(
            ExtractRequest request,
            IQuestionnaireResponseItemAnswerComponentAdapter answer,
            IQuestionnaireItemComponentAdapter questionnaireItem,
            String linkId,
            IBaseReference subject,
            Map<String, List<IBaseCoding>> questionnaireCodeMap,
            List<IBaseExtension<?, ?>> categoryExts) {
        return observationResolver.resolve(
                request, answer, questionnaireItem, linkId, subject, questionnaireCodeMap, categoryExts);
    }

    // The category extension is defined on Questionnaire and Questionnaire.item, and the nearest level that has it
    // wins. The response item is checked first so responses that already carry the extension keep working.
    private List<IBaseExtension<?, ?>> getCategoryExtensions(
            ExtractRequest request, IQuestionnaireResponseItemComponentAdapter responseItem) {
        List<IBaseExtension<?, ?>> categoryExts =
                responseItem.getExtensionsByUrl(Constants.SDC_QUESTIONNAIRE_OBSERVATION_EXTRACT_CATEGORY);
        if (!categoryExts.isEmpty() || !request.hasQuestionnaire()) {
            return categoryExts;
        }
        var itemPath = new ArrayList<IItemComponentAdapter>();
        findItemPath(request.getQuestionnaireAdapter().getItem(), responseItem.getLinkId(), itemPath);
        for (var i = itemPath.size() - 1; i >= 0; i--) {
            categoryExts = itemPath.get(i).getExtensionsByUrl(Constants.SDC_QUESTIONNAIRE_OBSERVATION_EXTRACT_CATEGORY);
            if (!categoryExts.isEmpty()) {
                return categoryExts;
            }
        }
        return request.getQuestionnaireAdapter()
                .getExtensionsByUrl(Constants.SDC_QUESTIONNAIRE_OBSERVATION_EXTRACT_CATEGORY);
    }

    private boolean findItemPath(
            List<? extends IItemComponentAdapter> items, String linkId, List<IItemComponentAdapter> itemPath) {
        if (items == null) {
            return false;
        }
        for (var item : items) {
            itemPath.add(item);
            if (Objects.equals(item.getLinkId(), linkId) || findItemPath(item.getItem(), linkId, itemPath)) {
                return true;
            }
            itemPath.remove(itemPath.size() - 1);
        }
        return false;
    }
}
